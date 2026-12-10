package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.NetworkLimits;
import dev.nextech.core.network.cable.CableObservation.Connected;
import dev.nextech.core.network.cable.CableObservation.Unknown;
import dev.nextech.core.network.cable.CableObservation.UnknownReason;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Three-state cable reconciliation for one dimension (docs/NETWORK_SYSTEM.md §17.9 D and E).
 *
 * <p>Each wired port of a live device is traced and the observation applied to its M4 link:
 * CONNECTED makes or keeps the link (an unchanged link keeps its enabled flag), EMPTY and INVALID
 * remove it, UNKNOWN changes nothing and remembers the chunk that blocked the trace so the port is
 * traced again when that chunk becomes accessible. There is no second registry: the engine's links
 * are the only record of connections, and cells are plain world data.
 *
 * <p>Work is bounded per tick: an operation (probe, device expansion, trace) starts only if its
 * worst case fits in what is left of the budget, except the first of a tick; every operation ends
 * within the tick it starts in. Ports wait in two deterministic rounds (sorted by interface), so the
 * order never depends on chunk load order. Engine mutations have their own cap; a replacement starts
 * only if three mutations remain.
 *
 * <p>A replacement (disconnect, disconnect, connect) is not atomic: each engine call settles at
 * once. If a step fails, the removed links are restored with their enabled flags; if that fails or
 * the engine throws, the reconciler is suspended (no more mutations) and says what state it left.
 * Events are not affected by the intermediate steps: M4 posts the difference from the state it last
 * reported, once per tick.
 */
public final class CableReconciler {
	/** A cell edit to probe around. */
	public record ProbeRequest(CablePos origin, int faces) {
		/** Rejects a null origin. */
		public ProbeRequest {
			Objects.requireNonNull(origin, "origin");
			faces &= CableCell.ALL;
		}
	}

	/**
	 * What one tick did.
	 *
	 * @param units       work units used
	 * @param maxOperation largest single operation this tick
	 * @param probes      probes run
	 * @param expansions  devices expanded into ports
	 * @param traces      ports traced
	 * @param mutations   engine mutations made
	 * @param deferred    ports put back because the mutation cap was reached
	 * @param backlog     ports, devices and probes still waiting
	 */
	public record TickReport(int units, int maxOperation, int probes, int expansions, int traces, int mutations,
			int deferred, int backlog) {
	}

	private final CableView view;
	private final MeteredLinks reads;
	private final CableLinkOps ops;
	private final CableTracer tracer;
	private final WorkMeter meter;
	private final Predicate<InterfaceRef> quarantinedWired;
	private final Consumer<CableReport> reports;

	private final ArrayDeque<ProbeRequest> probes = new ArrayDeque<>();
	private final Set<ProbeRequest> queuedProbes = new HashSet<>();
	private final NavigableSet<DeviceId> devices = new TreeSet<>();
	private final Set<DeviceId> resetFailures = new HashSet<>();
	private NavigableSet<InterfaceRef> current = new TreeSet<>();
	private NavigableSet<InterfaceRef> next = new TreeSet<>();
	private final NavigableSet<DeviceId> live = new TreeSet<>();
	private DeviceId sweepCursor;

	private final Map<Long, NavigableSet<InterfaceRef>> waitingPorts = new HashMap<>();
	private final NavigableMap<InterfaceRef, Long> waitingIndex = new TreeMap<>();
	private final Map<Long, Set<ProbeRequest>> waitingProbes = new HashMap<>();
	private final NavigableMap<InterfaceRef, CableObservation> last = new TreeMap<>();
	private final NavigableMap<InterfaceRef, Integer> failures = new TreeMap<>();
	private boolean suspended;

	private int mutationCap;
	private int mutationsUsed;
	private int deferredThisTick;

	/**
	 * Creates a reconciler.
	 *
	 * @param world            the world (wrapped in a metered view)
	 * @param ops              the engine operations
	 * @param meter            the meter
	 * @param quarantinedWired whether an interface has a quarantined wired setting (M5.1); read only
	 * @param reports          where reports go
	 */
	public CableReconciler(CableWorld world, CableLinkOps ops, WorkMeter meter, Predicate<InterfaceRef> quarantinedWired,
			Consumer<CableReport> reports) {
		this.meter = Objects.requireNonNull(meter, "meter");
		this.view = new CableView(world, meter);
		this.ops = Objects.requireNonNull(ops, "ops");
		this.reads = new MeteredLinks(ops, meter);
		this.tracer = new CableTracer(view, reads);
		this.quarantinedWired = Objects.requireNonNull(quarantinedWired, "quarantinedWired");
		this.reports = Objects.requireNonNull(reports, "reports");
	}

	// ------------------------------------------------------------------ triggers

	/**
	 * A device became live (bound): its ports are traced.
	 *
	 * @param device the device
	 */
	public void deviceLive(DeviceId device) {
		live.add(device);
		devices.add(device);
		resetFailures.add(device);
	}

	/**
	 * A device was registered, reconfigured or readmitted (the M5.1 admission listener).
	 *
	 * @param device the device
	 */
	public void deviceAdmitted(DeviceId device) {
		devices.add(device);
		resetFailures.add(device);
	}

	/**
	 * A device is no longer live: everything waiting for it is dropped. Its saved links stay.
	 *
	 * @param device the device
	 */
	public void deviceGone(DeviceId device) {
		live.remove(device);
		devices.remove(device);
		resetFailures.remove(device);
		InterfaceRef low = new InterfaceRef(device, 0);
		InterfaceRef high = new InterfaceRef(device, NetworkLimits.MAX_INTERFACES - 1);
		current.subSet(low, true, high, true).clear();
		next.subSet(low, true, high, true).clear();
		for (Map.Entry<InterfaceRef, Long> entry : new ArrayList<>(waitingIndex.subMap(low, true, high, true).entrySet())) {
			unindex(entry.getKey());
		}
		last.subMap(low, true, high, true).clear();
		failures.subMap(low, true, high, true).clear();
	}

	/**
	 * Cells changed at a position (placement, removal, link edit, a host placed on a cell).
	 *
	 * @param origin the position
	 * @param faces  the faces to walk: the cell's mask before and after the edit, or-ed
	 */
	public void cellsChanged(CablePos origin, int faces) {
		ProbeRequest request = new ProbeRequest(origin, faces);
		if (queuedProbes.add(request)) {
			probes.add(request);
		}
	}

	/**
	 * A chunk became accessible: ports and probes that waited for it run again.
	 *
	 * @param chunkX chunk x
	 * @param chunkZ chunk z
	 */
	public void chunkAccessible(int chunkX, int chunkZ) {
		long key = CablePos.chunkKey(chunkX, chunkZ);
		NavigableSet<InterfaceRef> ports = waitingPorts.remove(key);
		if (ports != null) {
			for (InterfaceRef port : ports) {
				waitingIndex.remove(port);
				failures.remove(port);
				enqueue(port);
			}
		}
		Set<ProbeRequest> waiting = waitingProbes.remove(key);
		if (waiting != null) {
			for (ProbeRequest request : waiting) {
				if (queuedProbes.add(request)) {
					probes.add(request);
				}
			}
		}
	}

	/**
	 * Queues one port for tracing (also used by tests and the slow sweep).
	 *
	 * @param port the port
	 */
	public void enqueue(InterfaceRef port) {
		if (!current.contains(port)) {
			next.add(port);
		}
	}

	// ------------------------------------------------------------------ tick

	/**
	 * Runs one tick of reconciliation.
	 *
	 * @param budget       the trace budget (clamped into range)
	 * @param mutationCap  the most engine mutations this tick
	 * @return what it did
	 */
	public TickReport tick(int budget, int mutationCap) {
		int limit = CableLimits.clampBudget(budget);
		this.mutationCap = mutationCap;
		this.mutationsUsed = 0;
		this.deferredThisTick = 0;
		sweep();
		int used = 0;
		int maxOp = 0;
		int probeCount = 0;
		int expansionCount = 0;
		int traceCount = 0;
		boolean first = true;
		boolean swapped = false;
		while (true) {
			int cap;
			if (!probes.isEmpty()) {
				cap = CableLimits.PROBE_CAP;
			} else if (!devices.isEmpty()) {
				cap = CableLimits.DEVICE_EXPANSION_COST;
			} else {
				if (current.isEmpty() && !next.isEmpty() && !swapped) {
					NavigableSet<InterfaceRef> swap = current;
					current = next;
					next = swap;
					swapped = true;
				}
				if (current.isEmpty()) {
					break;
				}
				cap = CableLimits.TRACE_CAP;
			}
			if (!first && used + cap > limit) {
				break;
			}
			first = false;
			meter.beginOperation();
			if (!probes.isEmpty()) {
				probe(probes.poll());
				probeCount++;
			} else if (!devices.isEmpty()) {
				expand(devices.pollFirst());
				expansionCount++;
			} else {
				process(current.pollFirst());
				traceCount++;
			}
			int units = meter.endOperation();
			used += units;
			maxOp = Math.max(maxOp, units);
		}
		return new TickReport(used, maxOp, probeCount, expansionCount, traceCount, mutationsUsed, deferredThisTick, backlog());
	}

	/** Slow sweep: one live device per tick is expanded again, catching anything else missed. */
	private void sweep() {
		if (live.isEmpty()) {
			return;
		}
		DeviceId device = sweepCursor == null ? null : live.higher(sweepCursor);
		if (device == null) {
			device = live.first();
		}
		sweepCursor = device;
		devices.add(device);
	}

	private void probe(ProbeRequest request) {
		queuedProbes.remove(request);
		CableProbe found = CableProbe.run(view, request.origin(), request.faces());
		for (InterfaceRef port : found.ports()) {
			failures.remove(port);
			enqueue(port);
		}
		for (long chunk : found.blockingChunks()) {
			waitingProbes.computeIfAbsent(chunk, k -> new LinkedHashSet<>()).add(request);
		}
	}

	private void expand(DeviceId device) {
		boolean reset = resetFailures.remove(device);
		if (view.hostOf(device) == null) {
			return; // not live: stale
		}
		for (CableFace face : CableFace.all()) {
			int iface = view.port(device, face);
			if (iface < 0) {
				continue;
			}
			InterfaceRef port = new InterfaceRef(device, iface);
			if (reset) {
				failures.remove(port);
			}
			if (failures.getOrDefault(port, 0) < CableLimits.MAX_FAILURES) {
				enqueue(port);
			}
		}
	}

	private void process(InterfaceRef port) {
		CableObservation observation = tracer.trace(port);
		unindex(port);
		if (observation instanceof Unknown unknown) {
			if (unknown.reason() == UnknownReason.HOST_NOT_LIVE) {
				last.remove(port);
				return; // stale: the device is not live; its return queues it again
			}
			if (unknown.at() != null
					&& (unknown.reason() == UnknownReason.POSITION || unknown.reason() == UnknownReason.HOST_PENDING)) {
				index(port, unknown.at().chunkKey());
			}
		}
		CableObservation previous = last.put(port, observation);
		if (!observation.equals(previous)) {
			reports.accept(new CableReport(CableReport.Kind.OBSERVATION, port, null, observation, ""));
		}
		if (observation.positive()) {
			apply(port, observation);
		}
	}

	private void apply(InterfaceRef port, CableObservation observation) {
		Optional<InterfaceRef> mine = reads.linkOf(port);
		if (observation instanceof Connected connected) {
			InterfaceRef far = connected.far();
			current.remove(far);
			next.remove(far);
			if (quarantinedWired.test(port) || quarantinedWired.test(far)) {
				reports.accept(new CableReport(CableReport.Kind.QUARANTINED_LINK, port, far, observation,
						"a quarantined wired setting exists; it is left unchanged"));
			}
			if (mine.isPresent() && mine.get().equals(far)) {
				failures.remove(port);
				return; // unchanged: the link and its enabled flag are kept
			}
			Optional<InterfaceRef> theirs = reads.linkOf(far);
			if (suspended) {
				return;
			}
			if (mutationCap - mutationsUsed < CableLimits.REPLACEMENT_MUTATIONS) {
				defer(port);
				return;
			}
			replace(port, mine, far, theirs, observation);
			return;
		}
		if (quarantinedWired.test(port)) {
			reports.accept(new CableReport(CableReport.Kind.QUARANTINED_LINK, port, null, observation,
					"a quarantined wired setting exists; it is left unchanged"));
		}
		if (mine.isEmpty() || suspended) {
			return;
		}
		if (mutationCap - mutationsUsed < 1) {
			defer(port);
			return;
		}
		NetworkConfigResult result;
		try {
			result = ops.disconnect(port);
		} catch (RuntimeException e) {
			mutationsUsed++;
			suspend(port, mine.get(), "disconnect threw " + e);
			return;
		}
		mutationsUsed++;
		if (result == NetworkConfigResult.OK) {
			failures.remove(port);
			reports.accept(new CableReport(CableReport.Kind.DISCONNECTED, port, mine.get(), observation, ""));
		} else {
			failed(port, mine.get(), observation, "disconnect returned " + result);
		}
	}

	private void defer(InterfaceRef port) {
		deferredThisTick++;
		next.add(port);
	}

	/** One undo step: reconnect {@code a} to {@code b} with its flag. */
	private record Undo(InterfaceRef a, InterfaceRef b, boolean enabled) {
	}

	private void replace(InterfaceRef port, Optional<InterfaceRef> mine, InterfaceRef far, Optional<InterfaceRef> theirs,
			CableObservation observation) {
		List<Undo> done = new ArrayList<>();
		String failure = null;
		try {
			boolean mineEnabled = mine.isEmpty() || reads.linkEnabled(port);
			boolean theirsEnabled = theirs.isEmpty() || reads.linkEnabled(far);
			if (mine.isPresent()) {
				NetworkConfigResult r = ops.disconnect(port);
				mutationsUsed++;
				if (r != NetworkConfigResult.OK) {
					failure = "disconnect " + port + " returned " + r;
				} else {
					done.add(new Undo(port, mine.get(), mineEnabled));
				}
			}
			if (failure == null && theirs.isPresent()) {
				NetworkConfigResult r = ops.disconnect(far);
				mutationsUsed++;
				if (r != NetworkConfigResult.OK) {
					failure = "disconnect " + far + " returned " + r;
				} else {
					done.add(new Undo(far, theirs.get(), theirsEnabled));
				}
			}
			if (failure == null) {
				NetworkConfigResult r = ops.connect(port, far);
				mutationsUsed++;
				if (r != NetworkConfigResult.OK) {
					failure = "connect " + port + " to " + far + " returned " + r;
				}
			}
		} catch (RuntimeException e) {
			suspend(port, far, "replacement threw " + e + "; applied " + done + ", nothing undone");
			return;
		}
		if (failure == null) {
			failures.remove(port);
			mine.ifPresent(x -> reports.accept(new CableReport(CableReport.Kind.DISCONNECTED, port, x, observation, "")));
			theirs.ifPresent(y -> reports.accept(new CableReport(CableReport.Kind.DISCONNECTED, far, y, observation, "")));
			reports.accept(new CableReport(CableReport.Kind.CONNECTED, port, far, observation, ""));
			return;
		}
		for (int i = done.size() - 1; i >= 0; i--) {
			Undo undo = done.get(i);
			try {
				NetworkConfigResult r = ops.connect(undo.a(), undo.b());
				mutationsUsed++;
				if (r != NetworkConfigResult.OK) {
					suspend(port, far, failure + "; undo connect " + undo.a() + " to " + undo.b() + " returned " + r
							+ "; still undone: " + done.subList(0, i + 1));
					return;
				}
				if (!undo.enabled()) {
					r = ops.setConnectionEnabled(undo.a(), false);
					mutationsUsed++;
					if (r != NetworkConfigResult.OK) {
						suspend(port, far, failure + "; undo disable " + undo.a() + " returned " + r
								+ "; still undone: " + done.subList(0, i));
						return;
					}
				}
			} catch (RuntimeException e) {
				suspend(port, far, failure + "; undo threw " + e + "; still undone: " + done.subList(0, i + 1));
				return;
			}
		}
		failed(port, far, observation, failure + "; undone");
	}

	private void failed(InterfaceRef port, InterfaceRef other, CableObservation observation, String detail) {
		int count = failures.merge(port, 1, Integer::sum);
		if (count >= CableLimits.MAX_FAILURES) {
			reports.accept(new CableReport(CableReport.Kind.RETRIES_EXHAUSTED, port, other, observation, detail));
		} else {
			reports.accept(new CableReport(CableReport.Kind.REPLACEMENT_UNDONE, port, other, observation, detail));
			next.add(port);
		}
	}

	private void suspend(InterfaceRef port, InterfaceRef other, String detail) {
		suspended = true;
		reports.accept(new CableReport(CableReport.Kind.SUSPENDED, port, other, null, detail));
	}

	private void index(InterfaceRef port, long chunk) {
		waitingIndex.put(port, chunk);
		waitingPorts.computeIfAbsent(chunk, k -> new TreeSet<>()).add(port);
	}

	private void unindex(InterfaceRef port) {
		Long chunk = waitingIndex.remove(port);
		if (chunk != null) {
			NavigableSet<InterfaceRef> set = waitingPorts.get(chunk);
			if (set != null) {
				set.remove(port);
				if (set.isEmpty()) {
					waitingPorts.remove(chunk);
				}
			}
		}
	}

	// ------------------------------------------------------------------ queries

	/** @return whether a failure suspended mutations until restart */
	public boolean suspended() {
		return suspended;
	}

	/**
	 * Returns the last observation of a port.
	 *
	 * @param port the port
	 * @return the observation, or {@code null}
	 */
	public CableObservation observation(InterfaceRef port) {
		return last.get(port);
	}

	/** @return ports, devices and probes waiting to run */
	public int backlog() {
		return current.size() + next.size() + devices.size() + probes.size();
	}

	/** @return ports waiting for a chunk to become accessible */
	public int waitingForChunks() {
		return waitingIndex.size();
	}

	/** @return probes waiting for a chunk to become accessible (counted once per chunk) */
	public int probesWaitingForChunks() {
		int n = 0;
		for (Set<ProbeRequest> set : waitingProbes.values()) {
			n += set.size();
		}
		return n;
	}

	/**
	 * Tells whether a port is queued.
	 *
	 * @param port the port
	 * @return whether it waits in a round
	 */
	public boolean isQueued(InterfaceRef port) {
		return current.contains(port) || next.contains(port);
	}

	/**
	 * Returns a port's consecutive failure count.
	 *
	 * @param port the port
	 * @return the count
	 */
	public int failureCount(InterfaceRef port) {
		return failures.getOrDefault(port, 0);
	}
}
