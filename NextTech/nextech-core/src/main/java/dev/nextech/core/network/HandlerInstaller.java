package dev.nextech.core.network;

import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.DeliveryCallback;
import dev.nextech.api.network.DeliveryResult;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.Message;
import dev.nextech.api.network.MessageHandler;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.MessageReceiver;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkEndpoint;
import dev.nextech.api.network.NetworkLimits;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.NetworkSender;
import dev.nextech.api.network.SendReceipt;
import dev.nextech.api.network.SendResult;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Installs the message handlers and endpoints of admitted, online network devices (M5.2,
 * docs/NETWORK_SYSTEM.md §17.8). An <em>installation</em> is one device's handlers plus, if it exposes
 * {@link NetworkSender}, its {@link NetworkEndpoint}: created all at once in the network phase after
 * admission and availability, and ended by every path that takes the device offline or rebinds it.
 *
 * <p><b>Inputs</b> (all on the server thread): {@link #liveChanged} for every M1 live-host
 * notification (revokes at once and queues sender discovery), {@link #needsInstallation} from the
 * admission hook (rebound, registered, reconfigured or re-admitted devices), {@link #offline} from the
 * availability step, {@link #forget} when a record is deleted, {@link #close} at server stop.
 *
 * <p><b>Work per {@link #tick}</b> with install budget {@code B} (clamped to
 * [{@link #MIN_BUDGET}, {@link #MAX_BUDGET}]): {@code 8B} discovery steps, {@code 8B} index units,
 * {@value #RESOLUTIONS_PER_TICK} resolution items, {@value #VALIDATIONS_PER_TICK} validation checks,
 * {@code 8B} cheap checks and {@code B} handler registrations. A device costs {@code max(1, handlers)}
 * and is never split across ticks; every tick starts with at least 64 units, so the first waiting device
 * always fits. Unfinished work stays queued in {@link DeviceId} order.
 *
 * <p>Pure Java. Handlers, endpoints and callbacks are never saved.
 */
public final class HandlerInstaller {
	/** Smallest install budget: a device with {@link NetworkLimits#MAX_HANDLERS_PER_DEVICE} handlers always fits. */
	public static final int MIN_BUDGET = NetworkLimits.MAX_HANDLERS_PER_DEVICE;
	/** Default install budget (handler registrations per tick). */
	public static final int DEFAULT_BUDGET = 256;
	/** Hard upper bound of the install budget. */
	public static final int MAX_BUDGET = 4096;
	/** Discovery steps, index units and cheap checks allowed per budget unit. */
	public static final int WORK_PER_UNIT = 8;
	/** Resolution items processed per tick. */
	public static final int RESOLUTIONS_PER_TICK = 64;
	/** Sender claims validated per tick. */
	public static final int VALIDATIONS_PER_TICK = 16;
	/** First retry delay after a failed installation, in ticks. */
	public static final int RETRY_FIRST = 20;
	/** Longest retry delay, in ticks. */
	public static final int RETRY_MAX = 1200;
	/** Problems listed per report. */
	public static final int MAX_LISTED_PROBLEMS = 64;

	/** Looks up a device's live binding. Must not load chunks. */
	@FunctionalInterface
	public interface Bindings {
		/**
		 * Returns the live binding of a device.
		 *
		 * @param id the device
		 * @return the binding, or null if its host is not live; may throw
		 */
		BindingToken binding(DeviceId id);
	}

	/** A device's installation state, for diagnostics. */
	public enum InstallState {
		/** Not registered with the network, or offline. */
		OFFLINE,
		/** Online and admitted, waiting (pending, sender discovery, or a scheduled retry). */
		AWAITING_INSTALLATION,
		/** Installed without handlers. */
		INSTALLED_NO_HANDLERS,
		/** Installed with handlers. */
		INSTALLED,
		/** The declaration is invalid or the installation failed. */
		FAILED,
		/** The device's sender object is shared with another live device. */
		SHARED_SENDER_CONFLICT
	}

	/** Whether a device's endpoint can be used. */
	public enum EndpointState {
		/** No endpoint (no sender, or not installed). */
		NONE,
		/** Usable. */
		USABLE,
		/** Installed but suspended while newly bound devices are checked. */
		SUSPENDED
	}

	/** Why an installation failed. */
	public enum FailureKind {
		/** The declaration is invalid; retried on the next binding, reconfiguration or re-admission. */
		INVALID_DECLARATION,
		/** Something threw or was refused; retried with a backoff of 20 to 1 200 ticks. */
		INSTALL_FAILED,
		/** The sender object is shared; retried when the conflict ends. */
		SHARED_SENDER
	}

	/**
	 * A device's installation state.
	 *
	 * @param state    the state
	 * @param handlers installed handlers
	 * @param endpoint the endpoint state
	 * @param detail   a short explanation (empty if none)
	 */
	public record Status(InstallState state, int handlers, EndpointState endpoint, String detail) {
		/** Formats the state for the diagnostic line. */
		public String describe() {
			String base = switch (state) {
				case OFFLINE -> "offline";
				case AWAITING_INSTALLATION -> "awaiting installation";
				case INSTALLED_NO_HANDLERS -> "installed, no handlers";
				case INSTALLED -> "installed, " + handlers + (handlers == 1 ? " handler" : " handlers");
				case FAILED -> "installation failed";
				case SHARED_SENDER_CONFLICT -> "shared sender";
			};
			String ep = endpoint == EndpointState.NONE ? "" : ", endpoint " + endpoint.name().toLowerCase(java.util.Locale.ROOT);
			return base + ep + (detail.isEmpty() ? "" : " (" + detail + ")");
		}
	}

	/**
	 * A change worth reporting (logged once, on the change).
	 *
	 * @param device the device
	 * @param kind   what happened
	 * @param detail a short explanation
	 */
	public record Problem(DeviceId device, String kind, String detail) {
	}

	/**
	 * What one {@link #tick} did.
	 *
	 * @param tick              the installer's tick count
	 * @param installed         installations committed
	 * @param installUnits      handler registrations charged
	 * @param cheapChecks       cheap checks used
	 * @param discoverySteps    discovery steps used
	 * @param indexUnits        index units used
	 * @param resolutions       resolution items processed
	 * @param validations       claims validated
	 * @param pending           devices waiting for installation
	 * @param discoveryBacklog  ids waiting for discovery
	 * @param placements        placements outstanding
	 * @param gateOpen          whether endpoints may be used
	 * @param problems          the first {@link #MAX_LISTED_PROBLEMS} changes worth reporting
	 * @param problemsDropped   further changes not listed
	 */
	public record Report(long tick, int installed, int installUnits, int cheapChecks, int discoverySteps, int indexUnits, int resolutions,
			int validations, int pending, int discoveryBacklog, long placements, boolean gateOpen, List<Problem> problems, int problemsDropped) {
		/** Copies the list. */
		public Report {
			problems = List.copyOf(problems);
		}
	}

	enum State {
		PROVISIONAL,
		COMMITTED,
		REVOKED
	}

	/** One device's installation. Holds no strong reference to its host. */
	static final class Installation {
		final HandlerInstaller owner;
		final DeviceId id;
		final long generation;
		final long epochAtStart;
		final WeakReference<BindingToken> binding;
		/** Null if the device exposes no sender. */
		final WeakReference<NetworkSender> sender;
		final int handlers;
		State state = State.PROVISIONAL;
		/** Callbacks of accepted sends, by slot (maxOutbox slots); null without a sender or once revoked. */
		Object[] callbacks;
		/** Free slots (a stack); null without a sender or once revoked. */
		int[] free;
		int freeTop;

		Installation(HandlerInstaller owner, DeviceId id, long generation, long epochAtStart, WeakReference<BindingToken> binding,
				WeakReference<NetworkSender> sender, int handlers, int slots) {
			this.owner = owner;
			this.id = id;
			this.generation = generation;
			this.epochAtStart = epochAtStart;
			this.binding = binding;
			this.sender = sender;
			this.handlers = handlers;
			if (sender != null) {
				callbacks = new Object[slots];
				free = new int[slots];
				for (int s = slots - 1; s >= 0; s--) {
					free[freeTop++] = s;
				}
			}
		}

		/** Takes a free slot; -1 if none (or revoked). */
		int allocate() {
			if (free == null || freeTop == 0) {
				return -1;
			}
			return free[--freeTop];
		}

		void release(int slot) {
			free[freeTop++] = slot;
		}

		/** Ends the installation: drops the callback table and free list in O(1). */
		void drop() {
			state = State.REVOKED;
			callbacks = null;
			free = null;
			freeTop = 0;
		}
	}

	/**
	 * The callback wrapper given to the engine. It holds exactly the installation, its slot, the
	 * installation's generation and a done flag; never the callback table or the callback itself, so a
	 * revoked installation's callbacks become unreachable at once (docs/NETWORK_SYSTEM.md §17.8.6).
	 */
	static final class GuardedCallback implements DeliveryCallback {
		final Installation inst;
		final int slot;
		final long generation;
		boolean done;

		GuardedCallback(Installation inst, int slot, long generation) {
			this.inst = inst;
			this.slot = slot;
			this.generation = generation;
		}

		@Override
		public void completed(long messageId, DeliveryResult result) {
			if (done) {
				return;
			}
			done = true;
			HandlerInstaller owner = inst.owner;
			Object[] table = inst.callbacks;
			if (table == null) {
				owner.suppressedCallbacks++;
				return;
			}
			DeliveryCallback callback = (DeliveryCallback) table[slot];
			table[slot] = null;
			inst.release(slot);
			if (inst.generation != generation || !owner.bindingLive(inst)) {
				owner.suppressedCallbacks++;
				if (owner.current.get(inst.id) == inst) {
					owner.revoke(inst.id, Reason.STALE);
				}
				return;
			}
			callback.completed(messageId, result); // exceptions reach M4's catch (Exception): CALLBACK fault
		}
	}

	/** Wraps a device's handler: never runs it for a binding that is no longer live. */
	static final class InstalledHandler implements MessageHandler {
		private final HandlerInstaller owner;
		final Installation inst;
		private final MessageHandler handler;

		InstalledHandler(HandlerInstaller owner, Installation inst, MessageHandler handler) {
			this.owner = owner;
			this.inst = inst;
			this.handler = handler;
		}

		@Override
		public void receive(Message message) {
			if (!owner.bindingLive(inst)) {
				owner.staleHandlersBlocked++;
				if (owner.current.get(inst.id) == inst) {
					owner.revoke(inst.id, Reason.STALE);
				}
				throw new StaleHandlerException("handler of device " + inst.id + " belongs to a binding that is no longer live");
			}
			handler.receive(message);
		}
	}

	/** Thrown by a blocked stale handler: M4 records it as HANDLER_FAILED with a HANDLER fault. */
	static final class StaleHandlerException extends RuntimeException {
		StaleHandlerException(String message) {
			super(message, null, false, false);
		}
	}

	/** The endpoint given to a device's {@link NetworkSender}. */
	static final class EndpointImpl implements NetworkEndpoint {
		private final HandlerInstaller owner;
		final Installation inst;

		EndpointImpl(HandlerInstaller owner, Installation inst) {
			this.owner = owner;
			this.inst = inst;
		}

		@Override
		public DeviceId device() {
			return inst.id;
		}

		@Override
		public boolean isValid() {
			owner.checkThread();
			return !owner.closed && owner.usability(inst, false) == null;
		}

		@Override
		public SendReceipt send(DeviceId destination, NamespacedId channel, MessagePayload payload) {
			return send(destination, channel, payload, null);
		}

		@Override
		public SendReceipt send(DeviceId destination, NamespacedId channel, MessagePayload payload, DeliveryCallback callback) {
			Objects.requireNonNull(destination, "destination");
			return owner.send(inst, destination, null, channel, payload, callback);
		}

		@Override
		public SendReceipt send(Ipv4Address destination, NamespacedId channel, MessagePayload payload) {
			return send(destination, channel, payload, null);
		}

		@Override
		public SendReceipt send(Ipv4Address destination, NamespacedId channel, MessagePayload payload, DeliveryCallback callback) {
			Objects.requireNonNull(destination, "destination");
			return owner.send(inst, null, destination, channel, payload, callback);
		}

		@Override
		public String toString() {
			return "NetworkEndpoint[" + inst.id + "]";
		}
	}

	enum Reason {
		/** The binding started, ended or changed (M1 notification), or the record was deleted: the claim goes too. */
		LIFECYCLE,
		/** The device went offline (availability step); its binding and claim stay. */
		OFFLINE,
		/** Admission asked for a fresh installation (rebind, registration, reconfiguration, re-admission). */
		REINSTALL,
		/** A liveness check failed (silent unbind, changed sender). */
		STALE,
		/** The sender object became shared. */
		CONFLICT
	}

	private record Failure(FailureKind kind, SenderIndex.Claim claim, long retryAt, int attempts, String detail) {
	}

	private enum Kind {
		/** Not eligible now: dropped from pending (marked again when it is). */
		DROP,
		/** Waiting for sender discovery: back to the next round. */
		DEFER,
		/** Over the remaining budget: stays first. */
		STOP,
		/** Finished (installed or failed). */
		DONE
	}

	private record Step(Kind kind, int cost) {
		static final Step DROP = new Step(Kind.DROP, 0);
		static final Step DEFER = new Step(Kind.DEFER, 0);
		static final Step STOP = new Step(Kind.STOP, 0);
	}

	private final NetworkEngine engine;
	private final Predicate<DeviceId> admitted;
	private final Bindings bindings;
	private final BooleanSupplier serverThread;
	final SenderIndex index;

	final HashMap<DeviceId, Installation> current = new HashMap<>();
	private final HashMap<DeviceId, Long> epochs = new HashMap<>();
	private long nextGeneration = 1;
	private TreeSet<DeviceId> pendingCurrent = new TreeSet<>();
	private TreeSet<DeviceId> pendingNext = new TreeSet<>();
	private final HashMap<DeviceId, Failure> failures = new HashMap<>();
	private final TreeMap<Long, TreeSet<DeviceId>> retryAt = new TreeMap<>();
	private long tick;
	private boolean closed;
	private final List<Problem> problems = new ArrayList<>();
	private int problemsDropped;

	// Cumulative counters (diagnostics, tests, benchmark).
	long suppressedCallbacks;
	long staleHandlersBlocked;
	long suspendedSends;
	long conflictRevocations;
	long lookupFailures;
	long installsCommitted;
	long reentrantAborts;

	/**
	 * Creates the installer.
	 *
	 * @param engine       the engine
	 * @param admitted     whether a device is admitted now
	 * @param bindings     live binding lookup
	 * @param serverThread whether the caller is on the server thread
	 */
	public HandlerInstaller(NetworkEngine engine, Predicate<DeviceId> admitted, Bindings bindings, BooleanSupplier serverThread) {
		this(engine, admitted, bindings, serverThread, System::identityHashCode, SenderIndex.DEFAULT_WEAK);
	}

	HandlerInstaller(NetworkEngine engine, Predicate<DeviceId> admitted, Bindings bindings, BooleanSupplier serverThread,
			ToIntFunction<Object> hasher, SenderIndex.WeakFactory weak) {
		this.engine = Objects.requireNonNull(engine, "engine");
		this.admitted = Objects.requireNonNull(admitted, "admitted");
		this.bindings = Objects.requireNonNull(bindings, "bindings");
		this.serverThread = Objects.requireNonNull(serverThread, "serverThread");
		this.index = new SenderIndex(bindings::binding, new SenderIndex.Events() {
			@Override
			public void conflictStarted(DeviceId earlierClaimant) {
				Installation inst = current.get(earlierClaimant);
				if (inst != null && inst.sender != null) {
					conflictRevocations++;
					revoke(earlierClaimant, Reason.CONFLICT);
				}
				if (eligible(earlierClaimant)) {
					recordFailure(earlierClaimant, FailureKind.SHARED_SENDER, index.claim(earlierClaimant),
							"sender object shared with another live device");
				}
			}

			@Override
			public void staleClaim(DeviceId id) {
				Installation inst = current.get(id);
				if (inst != null && !bindingLive(inst)) {
					revoke(id, Reason.STALE);
				}
			}

			@Override
			public void resolved(DeviceId id, SenderIndex.Claim claim) {
				Failure f = failures.get(id);
				if (f != null && f.kind() == FailureKind.SHARED_SENDER && f.claim() == claim) {
					clearFailure(id);
					problem(id, "sender conflict resolved", "");
				}
				if (current.get(id) == null && eligible(id)) {
					markPending(id);
				}
			}
		}, hasher, weak);
	}

	/**
	 * Clamps a requested install budget to [{@link #MIN_BUDGET}, {@link #MAX_BUDGET}].
	 *
	 * @param requested the requested budget
	 * @return the budget used
	 */
	public static int clampBudget(long requested) {
		return (int) Math.max(MIN_BUDGET, Math.min(MAX_BUDGET, requested));
	}

	// ---------------------------------------------------------------- inputs

	/**
	 * An M1 live-host notification: the device's binding started, ended or changed. Revokes its
	 * installation at once and queues sender discovery; a failed lookup counts as possibly bound (the
	 * notification is never dropped).
	 *
	 * @param id the device
	 */
	public void liveChanged(DeviceId id) {
		Objects.requireNonNull(id, "id");
		revoke(id, Reason.LIFECYCLE);
		boolean may;
		try {
			may = bindings.binding(id) != null;
		} catch (RuntimeException e) {
			may = true;
			lookupFailures++;
		}
		index.enqueueDiscovery(id, may);
	}

	/**
	 * The admission hook: the device was admitted with a fresh binding, registered, reconfigured or
	 * admitted again. Its old installation goes and a new one is queued; failures are forgotten.
	 *
	 * @param id the device
	 */
	public void needsInstallation(DeviceId id) {
		revoke(id, Reason.REINSTALL);
		clearFailure(id);
		markPending(id);
	}

	/**
	 * The availability step found the device offline: its installation goes (handlers removed).
	 * Idempotent.
	 *
	 * @param id the device
	 */
	public void offline(DeviceId id) {
		revoke(id, Reason.OFFLINE);
	}

	/**
	 * The device's record was deleted.
	 *
	 * @param id the device
	 */
	public void forget(DeviceId id) {
		revoke(id, Reason.LIFECYCLE);
		pendingCurrent.remove(id);
		pendingNext.remove(id);
		epochs.remove(id);
		index.cancelDiscovery(id);
	}

	/** Ends every installation and refuses all further use (server stop). */
	public void close() {
		closed = true;
		for (Installation inst : current.values()) {
			inst.drop();
			engine.unlistenAll(inst.id);
		}
		current.clear();
		index.clear();
		pendingCurrent.clear();
		pendingNext.clear();
		failures.clear();
		retryAt.clear();
	}

	/**
	 * Returns whether {@link #close} was called.
	 *
	 * @return {@code true} after server stop
	 */
	public boolean isClosed() {
		return closed;
	}

	// ---------------------------------------------------------------- tick

	/**
	 * Runs one network phase's installation work (after admission and availability, before delivery).
	 *
	 * @param requestedBudget the install budget (clamped)
	 * @return what was done
	 */
	public Report tick(int requestedBudget) {
		if (closed) {
			throw new IllegalStateException("installer closed");
		}
		tick++;
		int budget = clampBudget(requestedBudget);
		int work = budget * WORK_PER_UNIT;
		int discovery = index.runDiscovery(work);
		int indexUnits = index.runPlacements(work);
		int resolutions = index.runResolution(RESOLUTIONS_PER_TICK);
		int validations = index.runValidation(VALIDATIONS_PER_TICK);
		int cheap = moveDueRetries(work);
		int units = 0;
		int installed = 0;
		List<DeviceId> deferred = new ArrayList<>();
		while (cheap < work) {
			if (pendingCurrent.isEmpty()) {
				if (pendingNext.isEmpty()) {
					break;
				}
				TreeSet<DeviceId> t = pendingCurrent;
				pendingCurrent = pendingNext;
				pendingNext = t;
			}
			DeviceId id = pendingCurrent.first();
			long before = installsCommitted;
			Step step = installOne(id, budget - units);
			if (step.kind() == Kind.STOP) {
				break;
			}
			pendingCurrent.pollFirst();
			cheap++;
			units += step.cost();
			installed += (int) (installsCommitted - before);
			if (step.kind() == Kind.DEFER) {
				deferred.add(id);
			}
		}
		pendingNext.addAll(deferred);
		Report report = new Report(tick, installed, units, cheap, discovery, indexUnits, resolutions, validations, pendingCount(),
				index.discoveryBacklog(), index.placementsOutstanding(), index.gateOpen(), problems, problemsDropped);
		problems.clear();
		problemsDropped = 0;
		return report;
	}

	private int moveDueRetries(int limit) {
		int used = 0;
		while (used < limit && !retryAt.isEmpty() && retryAt.firstKey() <= tick) {
			Map.Entry<Long, TreeSet<DeviceId>> first = retryAt.firstEntry();
			DeviceId id = first.getValue().pollFirst();
			if (first.getValue().isEmpty()) {
				retryAt.pollFirstEntry();
			}
			used++;
			Failure f = failures.get(id);
			if (f != null) {
				failures.put(id, new Failure(f.kind(), f.claim(), -1, f.attempts(), f.detail()));
			}
			markPending(id);
		}
		return used;
	}

	private void markPending(DeviceId id) {
		if (!pendingCurrent.contains(id)) {
			pendingNext.add(id);
		}
	}

	private Step installOne(DeviceId id, int remaining) {
		NetworkDeviceInfo info = engine.info(id).orElse(null);
		if (info == null || !info.online() || !admittedSafe(id)) {
			return Step.DROP;
		}
		BindingToken token;
		CapabilityContainer caps;
		MessageReceiver receiver;
		NetworkSender sender;
		try {
			token = bindings.binding(id);
			if (token == null) {
				return Step.DROP;
			}
			caps = token.capabilities();
			receiver = caps.get(NexTechCapabilities.MESSAGE_RECEIVER).orElse(null);
			sender = caps.get(NexTechCapabilities.NETWORK_SENDER).orElse(null);
		} catch (RuntimeException e) {
			lookupFailures++;
			recordFailure(id, FailureKind.INSTALL_FAILED, null, "binding lookup failed: " + e);
			return new Step(Kind.DONE, 0);
		}
		if (info.role() == NetworkRole.ROUTER && (receiver != null || sender != null)) {
			recordFailure(id, FailureKind.INVALID_DECLARATION, null, "routers cannot receive or send messages");
			return new Step(Kind.DONE, 0);
		}
		if (sender != null) {
			if (!index.gateOpen()) {
				return Step.DEFER;
			}
			switch (index.claimState(id, token, sender)) {
				case NONE, UNRESOLVED -> {
					return Step.DEFER;
				}
				case CONFLICT -> {
					recordFailure(id, FailureKind.SHARED_SENDER, index.claim(id), "sender object shared with another live device");
					return new Step(Kind.DONE, 0);
				}
				case SOLE -> {
				}
			}
		}
		TreeMap<NamespacedId, MessageHandler> snapshot = new TreeMap<>();
		if (receiver != null) {
			try {
				Map<NamespacedId, MessageHandler> declared = receiver.handlers();
				if (declared == null) {
					recordFailure(id, FailureKind.INVALID_DECLARATION, null, "handlers() returned null");
					return new Step(Kind.DONE, 1);
				}
				int seen = 0;
				for (Map.Entry<NamespacedId, MessageHandler> entry : declared.entrySet()) {
					if (++seen > NetworkLimits.MAX_HANDLERS_PER_DEVICE) {
						recordFailure(id, FailureKind.INVALID_DECLARATION, null, "more than " + NetworkLimits.MAX_HANDLERS_PER_DEVICE + " handlers");
						return new Step(Kind.DONE, 1);
					}
					if (entry.getKey() == null || entry.getValue() == null) {
						recordFailure(id, FailureKind.INVALID_DECLARATION, null, "a null channel or handler");
						return new Step(Kind.DONE, 1);
					}
					if (snapshot.putIfAbsent(entry.getKey(), entry.getValue()) != null) {
						recordFailure(id, FailureKind.INVALID_DECLARATION, null, "channel " + entry.getKey() + " declared twice");
						return new Step(Kind.DONE, 1);
					}
				}
			} catch (RuntimeException e) {
				recordFailure(id, FailureKind.INSTALL_FAILED, null, "handlers() threw " + e);
				return new Step(Kind.DONE, 1);
			}
		}
		int cost = Math.max(1, snapshot.size());
		if (cost > remaining) {
			return Step.STOP;
		}
		long epoch = epoch(id);
		Installation inst = new Installation(this, id, nextGeneration++, epoch, new WeakReference<>(token),
				sender == null ? null : new WeakReference<>(sender), snapshot.size(), engine.messageLimits().maxOutbox());
		current.put(id, inst);
		boolean ok = false;
		try {
			engine.unlistenAll(id);
			for (Map.Entry<NamespacedId, MessageHandler> entry : snapshot.entrySet()) {
				NetworkConfigResult result = engine.listen(id, entry.getKey(), new InstalledHandler(this, inst, entry.getValue()));
				if (result != NetworkConfigResult.OK) {
					recordFailure(id, FailureKind.INSTALL_FAILED, null, "listen " + entry.getKey() + ": " + result);
					return new Step(Kind.DONE, cost);
				}
			}
			if (sender != null) {
				sender.attached(new EndpointImpl(this, inst)); // device code: may revoke reentrantly
			}
			if (inst.state != State.PROVISIONAL || current.get(id) != inst || epoch(id) != epoch) {
				reentrantAborts++;
				return new Step(Kind.DONE, cost);
			}
			BindingToken now = bindingOrNull(id);
			if (now != token || (sender != null && now.capabilities().get(NexTechCapabilities.NETWORK_SENDER).orElse(null) != sender)) {
				reentrantAborts++;
				return new Step(Kind.DONE, cost);
			}
			NetworkDeviceInfo after = engine.info(id).orElse(null);
			if (after == null || !after.online() || !admittedSafe(id) || engine.handlerCount(id) != snapshot.size()) {
				reentrantAborts++;
				return new Step(Kind.DONE, cost);
			}
			if (sender != null) {
				SenderIndex.ClaimState claim = index.claimState(id, token, sender);
				if (claim != SenderIndex.ClaimState.SOLE) {
					reentrantAborts++;
					return new Step(Kind.DONE, cost);
				}
			}
			inst.state = State.COMMITTED;
			ok = true;
			installsCommitted++;
			if (failures.containsKey(id)) {
				clearFailure(id);
				problem(id, "installed", snapshot.size() + " handlers");
			}
			return new Step(Kind.DONE, cost);
		} catch (RuntimeException e) {
			recordFailure(id, FailureKind.INSTALL_FAILED, null, (sender != null ? "installation threw " : "listen threw ") + e);
			return new Step(Kind.DONE, cost);
		} finally {
			if (!ok) {
				abort(inst); // also before an Error propagates: never partial handlers
			}
		}
	}

	private boolean admittedSafe(DeviceId id) {
		try {
			return admitted.test(id);
		} catch (RuntimeException e) {
			return false;
		}
	}

	private boolean eligible(DeviceId id) {
		NetworkDeviceInfo info = engine.info(id).orElse(null);
		return info != null && info.online() && admittedSafe(id);
	}

	private BindingToken bindingOrNull(DeviceId id) {
		try {
			return bindings.binding(id);
		} catch (RuntimeException e) {
			lookupFailures++;
			return null;
		}
	}

	// ---------------------------------------------------------------- revocation

	private long epoch(DeviceId id) {
		return epochs.getOrDefault(id, 0L);
	}

	void revoke(DeviceId id, Reason reason) {
		Installation inst = current.remove(id);
		epochs.merge(id, 1L, Long::sum);
		if (inst != null) {
			inst.drop();
		}
		engine.unlistenAll(id);
		if (reason == Reason.LIFECYCLE) {
			index.unclaim(id);
			clearFailure(id);
		}
	}

	private void abort(Installation inst) {
		if (current.get(inst.id) == inst) {
			current.remove(inst.id);
		}
		epochs.merge(inst.id, 1L, Long::sum);
		inst.drop();
		engine.unlistenAll(inst.id);
	}

	private void recordFailure(DeviceId id, FailureKind kind, SenderIndex.Claim claim, String detail) {
		Failure old = failures.get(id);
		int attempts = old != null && old.kind() == kind ? old.attempts() + 1 : 1;
		if (old != null && old.retryAt() >= 0) {
			removeRetry(id, old.retryAt());
		}
		long retry = -1;
		if (kind == FailureKind.INSTALL_FAILED) {
			long delay = RETRY_FIRST;
			for (int i = 1; i < attempts && delay < RETRY_MAX; i++) {
				delay *= 2;
			}
			retry = tick + Math.min(RETRY_MAX, delay);
			retryAt.computeIfAbsent(retry, t -> new TreeSet<>()).add(id);
		}
		failures.put(id, new Failure(kind, claim, retry, attempts, detail));
		if (old == null || old.kind() != kind || !old.detail().equals(detail)) {
			problem(id, kind.name(), detail);
		}
	}

	private void clearFailure(DeviceId id) {
		Failure f = failures.remove(id);
		if (f != null && f.retryAt() >= 0) {
			removeRetry(id, f.retryAt());
		}
	}

	private void removeRetry(DeviceId id, long at) {
		TreeSet<DeviceId> ids = retryAt.get(at);
		if (ids != null) {
			ids.remove(id);
			if (ids.isEmpty()) {
				retryAt.remove(at);
			}
		}
	}

	private void problem(DeviceId id, String kind, String detail) {
		if (problems.size() < MAX_LISTED_PROBLEMS) {
			problems.add(new Problem(id, kind, detail));
		} else {
			problemsDropped++;
		}
	}

	// ---------------------------------------------------------------- liveness and endpoints

	void checkThread() {
		if (!serverThread.getAsBoolean()) {
			throw new IllegalStateException("NexTech network endpoints and services must be used on the server thread");
		}
	}

	/** Whether the installation is committed, current and still bound to the same live binding and sender. */
	boolean bindingLive(Installation inst) {
		if (inst.state != State.COMMITTED || current.get(inst.id) != inst || epoch(inst.id) != inst.epochAtStart) {
			return false;
		}
		BindingToken live;
		try {
			live = bindings.binding(inst.id);
			if (live == null || live != inst.binding.get()) {
				return false;
			}
			return inst.sender == null || live.capabilities().get(NexTechCapabilities.NETWORK_SENDER).orElse(null) == inst.sender.get();
		} catch (RuntimeException e) {
			lookupFailures++;
			return false;
		}
	}

	/**
	 * Whether an endpoint is usable; null if it is, otherwise why not. With {@code act}, a committed
	 * installation found stale or conflicted is revoked and a suspended send is counted.
	 */
	private String usability(Installation inst, boolean act) {
		if (inst.state == State.PROVISIONAL) {
			return "provisional";
		}
		if (inst.state == State.REVOKED || current.get(inst.id) != inst) {
			return "revoked";
		}
		if (!bindingLive(inst)) {
			if (act) {
				revoke(inst.id, Reason.STALE);
			}
			return "stale";
		}
		if (!index.gateOpen()) {
			if (act) {
				suspendedSends++;
			}
			return "suspended";
		}
		SenderIndex.ClaimState claim = index.claimState(inst.id, inst.binding.get(), inst.sender.get());
		if (claim == SenderIndex.ClaimState.SOLE) {
			return null;
		}
		if (act) {
			if (claim == SenderIndex.ClaimState.CONFLICT) {
				conflictRevocations++;
				revoke(inst.id, Reason.CONFLICT);
			} else {
				revoke(inst.id, Reason.STALE);
			}
		}
		return claim == SenderIndex.ClaimState.CONFLICT ? "conflict" : "stale";
	}

	private SendReceipt send(Installation inst, DeviceId destination, Ipv4Address address, NamespacedId channel, MessagePayload payload,
			DeliveryCallback callback) {
		checkThread();
		if (closed) {
			throw new IllegalStateException("the server's network has stopped");
		}
		Objects.requireNonNull(channel, "channel");
		Objects.requireNonNull(payload, "payload");
		if (usability(inst, true) != null) {
			return SendReceipt.refused(SendResult.SOURCE_UNAVAILABLE);
		}
		if (callback == null) {
			return destination != null ? engine.send(inst.id, destination, channel, payload) : engine.send(inst.id, address, channel, payload);
		}
		int slot = inst.allocate();
		if (slot < 0) {
			return SendReceipt.refused(SendResult.QUEUE_FULL);
		}
		inst.callbacks[slot] = callback;
		GuardedCallback guarded = new GuardedCallback(inst, slot, inst.generation);
		SendReceipt receipt = destination != null
				? engine.send(inst.id, destination, channel, payload, guarded)
				: engine.send(inst.id, address, channel, payload, guarded);
		if (!receipt.accepted()) {
			if (inst.callbacks != null) {
				inst.callbacks[slot] = null;
				inst.release(slot);
			}
			guarded.done = true;
		}
		return receipt;
	}

	// ---------------------------------------------------------------- diagnostics

	/**
	 * Returns a device's installation state.
	 *
	 * @param id the device
	 * @return the state
	 */
	public Status status(DeviceId id) {
		NetworkDeviceInfo info = engine.info(id).orElse(null);
		int sharers = index.claimants(id);
		if (closed || info == null || !info.online()) {
			return new Status(InstallState.OFFLINE, 0, EndpointState.NONE, sharers >= 2 ? "shared sender, " + sharers + " devices" : "");
		}
		Installation inst = current.get(id);
		if (inst != null && inst.state == State.COMMITTED) {
			EndpointState endpoint = inst.sender == null ? EndpointState.NONE
					: usability(inst, false) == null ? EndpointState.USABLE : EndpointState.SUSPENDED;
			return new Status(inst.handlers == 0 ? InstallState.INSTALLED_NO_HANDLERS : InstallState.INSTALLED, inst.handlers, endpoint, "");
		}
		Failure f = failures.get(id);
		if (sharers >= 2 || f != null && f.kind() == FailureKind.SHARED_SENDER) {
			return new Status(InstallState.SHARED_SENDER_CONFLICT, 0, EndpointState.NONE,
					Math.max(sharers, 2) + " devices, retry when resolved");
		}
		if (f != null) {
			String retry = f.kind() == FailureKind.INVALID_DECLARATION ? "retry on next binding"
					: f.retryAt() >= 0 ? "retry at tick " + f.retryAt() : "retry pending";
			return new Status(InstallState.FAILED, 0, EndpointState.NONE, f.detail() + "; " + retry);
		}
		String reason = !index.gateOpen() ? "sender discovery" : "pending";
		return new Status(InstallState.AWAITING_INSTALLATION, 0, EndpointState.NONE, reason);
	}

	/**
	 * Returns the number of devices waiting for installation.
	 *
	 * @return the count
	 */
	public int pendingCount() {
		return pendingCurrent.size() + pendingNext.size();
	}

	/**
	 * Returns the number of committed installations.
	 *
	 * @return the count
	 */
	public int installedCount() {
		return current.size();
	}

	/**
	 * Returns the number of failed installations waiting for a retry or a lifecycle event.
	 *
	 * @return the count
	 */
	public int failureCount() {
		return failures.size();
	}

	/**
	 * Returns whether endpoints may be used now (no sender discovery or placement outstanding).
	 *
	 * @return {@code true} if open
	 */
	public boolean gateOpen() {
		return index.gateOpen();
	}

	/**
	 * Returns cumulative counters: suppressed callbacks, blocked stale handlers, suspended sends,
	 * conflict revocations, lookup failures, installations committed, reentrant aborts.
	 *
	 * @return the counters by name
	 */
	public Map<String, Long> counters() {
		Map<String, Long> m = new java.util.LinkedHashMap<>();
		m.put("suppressedCallbacks", suppressedCallbacks);
		m.put("staleHandlersBlocked", staleHandlersBlocked);
		m.put("suspendedSends", suspendedSends);
		m.put("conflictRevocations", conflictRevocations);
		m.put("lookupFailures", lookupFailures + index.lookupFailures);
		m.put("installsCommitted", installsCommitted);
		m.put("reentrantAborts", reentrantAborts);
		m.put("conflictsStarted", index.conflictsStarted);
		m.put("staleClaimsRemoved", index.staleClaimsRemoved);
		m.put("staleResolutionItems", index.staleResolutionItems);
		m.put("claims", (long) index.claimCount());
		return m;
	}

	/** Endpoint of a committed installation (tests). */
	Optional<Installation> installation(DeviceId id) {
		return Optional.ofNullable(current.get(id));
	}

	/** Checks the installer and index invariants (tests). */
	void verify() {
		index.verify();
		for (Map.Entry<DeviceId, Installation> e : current.entrySet()) {
			Installation inst = e.getValue();
			check(inst.id.equals(e.getKey()), "installation under another id");
			check(inst.state == State.COMMITTED, "a current installation that is not committed outside an installation");
			check(engine.handlerCount(inst.id) == inst.handlers, "installed handler count");
			if (inst.callbacks != null) {
				int used = 0;
				for (Object o : inst.callbacks) {
					if (o != null) {
						used++;
					}
				}
				check(used + inst.freeTop == inst.callbacks.length, "callback slots (I7)");
			}
		}
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new IllegalStateException("Installer invariant broken: " + what);
		}
	}
}
