package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.AccessAction;
import dev.nextech.api.network.AccessList;
import dev.nextech.api.network.AccessPolicy;
import dev.nextech.api.network.DeliveryCallback;
import dev.nextech.api.network.DeliveryOutcome;
import dev.nextech.api.network.DeliveryResult;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.Message;
import dev.nextech.api.network.MessageFault;
import dev.nextech.api.network.MessageHandler;
import dev.nextech.api.network.MessageLimits;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.MessageTickReport;
import dev.nextech.api.network.MessageView;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.NetworkLimits;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.SendReceipt;
import dev.nextech.api.network.SendResult;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * The message half of {@link NetworkEngine} (docs/NETWORK_SYSTEM.md §7, §8): the queue, handlers,
 * access lists and policies. Which devices and routes exist is asked of the engine
 * ({@link NetworkEngine#messagePath}); nothing about topology or routing is kept here.
 */
final class MessageDispatcher {
	private record Pending(long id, DeviceId source, DeviceId destination, Ipv4Address sourceAddress, Ipv4Address destinationAddress,
			boolean byAddress, NamespacedId channel, MessagePayload payload, long sentTick, DeliveryCallback callback) {
	}

	private final NetworkEngine engine;
	private final MessageLimits limits;
	/** Accepted messages in submission order (ids strictly increasing). */
	private final ArrayDeque<Pending> queue = new ArrayDeque<>();
	/** Queued messages per source; entries at zero are removed. */
	private final Map<DeviceId, Integer> outbox = new HashMap<>();
	private final Map<DeviceId, Map<NamespacedId, MessageHandler>> handlers = new HashMap<>();
	/** Access lists other than {@link AccessList#ALLOW_ALL}. */
	private final Map<DeviceId, AccessList> accessLists = new HashMap<>();
	private final TreeMap<NamespacedId, AccessPolicy> policies = new TreeMap<>();
	private final List<MessageFault> faults = new ArrayList<>();
	private long faultsDropped;
	private long nextId = 1;
	private long tick;
	private boolean ticking;

	MessageDispatcher(NetworkEngine engine, MessageLimits limits) {
		this.engine = engine;
		this.limits = Objects.requireNonNull(limits, "limits");
	}

	MessageLimits limits() {
		return limits;
	}

	long tickCount() {
		return tick;
	}

	int queued() {
		return queue.size();
	}

	// ---------------------------------------------------------------- sending

	SendReceipt send(DeviceId source, DeviceId destination, Ipv4Address address, NamespacedId channel, MessagePayload payload,
			DeliveryCallback callback) {
		Objects.requireNonNull(source, "source");
		Objects.requireNonNull(channel, "channel");
		Objects.requireNonNull(payload, "payload");
		SendResult sourceProblem = engine.checkSender(source);
		if (sourceProblem != null) {
			return SendReceipt.refused(sourceProblem);
		}
		if (payload.size() > limits.maxPayloadBytes()) {
			return SendReceipt.refused(SendResult.MESSAGE_TOO_LARGE);
		}
		NetworkEngine.MessagePath path = destination != null
				? engine.messagePath(source, destination, null, true)
				: engine.resolveAndPath(source, address);
		if (path.failure() != null) {
			return SendReceipt.refused(path.failure());
		}
		if (!permitted(0, source, path, channel, payload.size())) {
			return SendReceipt.refused(SendResult.ACCESS_DENIED);
		}
		int queuedBySource = outbox.getOrDefault(source, 0);
		if (queuedBySource >= limits.maxOutbox() || queue.size() >= limits.maxQueued()) {
			return SendReceipt.refused(SendResult.QUEUE_FULL);
		}
		long id = nextId++;
		outbox.put(source, queuedBySource + 1);
		queue.addLast(new Pending(id, source, path.destination(), path.sourceAddress(), path.destinationAddress(), destination == null,
				channel, payload, tick, callback));
		return new SendReceipt(id, SendResult.ACCEPTED);
	}

	/** Destination list, then each router on the route, then the policies; any deny wins. */
	private boolean permitted(long messageId, DeviceId source, NetworkEngine.MessagePath path, NamespacedId channel, int size) {
		AccessList own = accessLists.get(path.destination());
		if (own != null && own.decide(source, path.sourceAddress(), path.destination(), path.destinationAddress(), channel) == AccessAction.DENY) {
			return false;
		}
		for (DeviceId router : path.routers()) {
			AccessList rules = accessLists.get(router);
			if (rules != null && rules.decide(source, path.sourceAddress(), path.destination(), path.destinationAddress(), channel) == AccessAction.DENY) {
				return false;
			}
		}
		if (policies.isEmpty()) {
			return true;
		}
		MessageView view = new MessageView(source, path.sourceAddress(), path.destination(), path.destinationAddress(), channel, size, path.routers());
		for (Map.Entry<NamespacedId, AccessPolicy> policy : policies.entrySet()) {
			try {
				if (!policy.getValue().permits(view)) {
					return false;
				}
			} catch (Exception e) {
				fault(new MessageFault(messageId, MessageFault.Kind.POLICY, path.destination(), Optional.of(policy.getKey()), e.getClass().getName()));
				return false;
			}
		}
		return true;
	}

	// ---------------------------------------------------------------- delivery

	MessageTickReport tick() {
		if (ticking) {
			throw new IllegalStateException("The network tick is not reentrant");
		}
		ticking = true;
		try {
			tick++;
			long boundary = nextId;
			List<DeliveryOutcome> outcomes = new ArrayList<>();
			int budget = limits.deliveriesPerTick();
			while (budget > 0 && !queue.isEmpty() && queue.peekFirst().id() < boundary) {
				Pending message = queue.pollFirst();
				budget--;
				release(message.source());
				DeliveryResult result = deliver(message);
				outcomes.add(new DeliveryOutcome(message.id(), message.source(), message.destination(), message.channel(), result));
				if (message.callback() != null) {
					try {
						message.callback().completed(message.id(), result);
					} catch (Exception e) {
						fault(new MessageFault(message.id(), MessageFault.Kind.CALLBACK, message.source(), Optional.empty(), e.getClass().getName()));
					}
				}
			}
			MessageTickReport report = new MessageTickReport(tick, outcomes, queue.size(), faults, faultsDropped);
			faults.clear();
			faultsDropped = 0;
			return report;
		} finally {
			ticking = false;
		}
	}

	private DeliveryResult deliver(Pending message) {
		if (tick - message.sentTick() > limits.expiryTicks()) {
			return DeliveryResult.EXPIRED;
		}
		NetworkEngine.MessagePath path = engine.messagePath(message.source(), message.destination(),
				message.byAddress() ? message.destinationAddress() : null, false);
		if (path.failure() != null) {
			return atDelivery(path.failure());
		}
		if (!permitted(message.id(), message.source(), path, message.channel(), message.payload().size())) {
			return DeliveryResult.ACCESS_DENIED;
		}
		Map<NamespacedId, MessageHandler> deviceHandlers = handlers.get(message.destination());
		MessageHandler handler = deviceHandlers == null ? null : deviceHandlers.get(message.channel());
		if (handler == null) {
			return DeliveryResult.NO_HANDLER;
		}
		try {
			handler.receive(new Message(message.id(), message.source(), message.sourceAddress(), message.destination(),
					message.destinationAddress(), message.channel(), message.payload(), message.sentTick()));
			return DeliveryResult.DELIVERED;
		} catch (Exception e) {
			fault(new MessageFault(message.id(), MessageFault.Kind.HANDLER, message.destination(), Optional.empty(), e.getClass().getName()));
			return DeliveryResult.HANDLER_FAILED;
		}
	}

	/** The re-checks at delivery use the send checks; a few mean something more specific there. */
	private static DeliveryResult atDelivery(SendResult failure) {
		return switch (failure) {
			case SOURCE_NOT_FOUND -> DeliveryResult.SOURCE_NOT_FOUND;
			case SOURCE_UNAVAILABLE -> DeliveryResult.SOURCE_UNAVAILABLE;
			case SOURCE_NO_ADDRESS -> DeliveryResult.SOURCE_NO_ADDRESS;
			case DESTINATION_NOT_FOUND -> DeliveryResult.DESTINATION_NOT_FOUND;
			case DESTINATION_UNAVAILABLE -> DeliveryResult.DESTINATION_UNAVAILABLE;
			case DESTINATION_NO_ADDRESS -> DeliveryResult.DESTINATION_NO_ADDRESS;
			case ADDRESS_NOT_ASSIGNED -> DeliveryResult.ADDRESS_CHANGED;
			case UNMANAGED_NETWORK -> DeliveryResult.UNMANAGED_NETWORK;
			case NO_ROUTE -> DeliveryResult.NO_ROUTE;
			case HOP_LIMIT_EXCEEDED -> DeliveryResult.HOP_LIMIT_EXCEEDED;
			default -> throw new IllegalStateException("Not a delivery check: " + failure);
		};
	}

	private void release(DeviceId source) {
		outbox.computeIfPresent(source, (id, count) -> count == 1 ? null : count - 1);
	}

	private void fault(MessageFault fault) {
		if (faults.size() < NetworkLimits.MAX_FAULTS_PER_REPORT) {
			faults.add(fault);
		} else {
			faultsDropped++;
		}
	}

	// ---------------------------------------------------------------- configuration

	NetworkConfigResult listen(DeviceId device, NamespacedId channel, MessageHandler handler) {
		Objects.requireNonNull(channel, "channel");
		Objects.requireNonNull(handler, "handler");
		NetworkRole role = engine.roleOf(device);
		if (role == null) {
			return NetworkConfigResult.UNKNOWN_DEVICE;
		}
		if (role == NetworkRole.ROUTER) {
			return NetworkConfigResult.WRONG_ROLE;
		}
		Map<NamespacedId, MessageHandler> own = handlers.computeIfAbsent(device, d -> new HashMap<>());
		if (own.containsKey(channel)) {
			return NetworkConfigResult.CHANNEL_IN_USE;
		}
		if (own.size() >= NetworkLimits.MAX_HANDLERS_PER_DEVICE) {
			return NetworkConfigResult.LIMIT_REACHED;
		}
		own.put(channel, handler);
		return NetworkConfigResult.OK;
	}

	NetworkConfigResult unlisten(DeviceId device, NamespacedId channel) {
		Objects.requireNonNull(channel, "channel");
		if (engine.roleOf(device) == null) {
			return NetworkConfigResult.UNKNOWN_DEVICE;
		}
		Map<NamespacedId, MessageHandler> own = handlers.get(device);
		if (own == null || own.remove(channel) == null) {
			return NetworkConfigResult.NOT_LISTENING;
		}
		if (own.isEmpty()) {
			handlers.remove(device);
		}
		return NetworkConfigResult.OK;
	}

	NetworkConfigResult setAccessList(DeviceId device, AccessList list) {
		Objects.requireNonNull(list, "list");
		if (engine.roleOf(device) == null) {
			return NetworkConfigResult.UNKNOWN_DEVICE;
		}
		if (list.equals(AccessList.ALLOW_ALL)) {
			accessLists.remove(device);
		} else {
			accessLists.put(device, list);
		}
		return NetworkConfigResult.OK;
	}

	Optional<AccessList> accessList(DeviceId device) {
		if (engine.roleOf(device) == null) {
			return Optional.empty();
		}
		return Optional.of(accessLists.getOrDefault(device, AccessList.ALLOW_ALL));
	}

	NetworkConfigResult addPolicy(NamespacedId id, AccessPolicy policy) {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(policy, "policy");
		if (policies.containsKey(id)) {
			return NetworkConfigResult.POLICY_IN_USE;
		}
		if (policies.size() >= NetworkLimits.MAX_ACCESS_POLICIES) {
			return NetworkConfigResult.LIMIT_REACHED;
		}
		policies.put(id, policy);
		return NetworkConfigResult.OK;
	}

	NetworkConfigResult removePolicy(NamespacedId id) {
		return policies.remove(Objects.requireNonNull(id, "id")) == null ? NetworkConfigResult.UNKNOWN_POLICY : NetworkConfigResult.OK;
	}

	/** A device was unregistered: its handlers and rules go; its queued messages fail at delivery. */
	void forget(DeviceId device) {
		handlers.remove(device);
		accessLists.remove(device);
	}

	/**
	 * Removes every handler of a device (M5.1: the device went offline, or was bound again or
	 * reconfigured) and returns them, so a failed reconfiguration can put them back. Its access list
	 * and queued messages are untouched.
	 */
	Map<NamespacedId, MessageHandler> takeHandlers(DeviceId device) {
		Map<NamespacedId, MessageHandler> removed = handlers.remove(device);
		return removed == null ? Map.of() : removed;
	}

	/** Puts back handlers returned by {@link #takeHandlers} (rollback of a failed reconfiguration only). */
	void restoreHandlers(DeviceId device, Map<NamespacedId, MessageHandler> saved) {
		if (saved.isEmpty()) {
			handlers.remove(device);
		} else {
			handlers.put(device, saved instanceof HashMap<NamespacedId, MessageHandler> map ? map : new HashMap<>(saved));
		}
	}

	int handlerCount(DeviceId device) {
		Map<NamespacedId, MessageHandler> map = handlers.get(device);
		return map == null ? 0 : map.size();
	}

	void verify() {
		Map<DeviceId, Integer> counted = new HashMap<>();
		long previous = 0;
		for (Pending message : queue) {
			check(message.id() > previous && message.id() < nextId, "queue order");
			previous = message.id();
			check(message.sentTick() <= tick, "message from the future");
			counted.merge(message.source(), 1, Integer::sum);
		}
		check(counted.equals(outbox), "outbox counts");
		check(queue.size() <= limits.maxQueued(), "queue bound");
		for (int count : outbox.values()) {
			check(count >= 1 && count <= limits.maxOutbox(), "outbox bound");
		}
		for (Map.Entry<DeviceId, Map<NamespacedId, MessageHandler>> entry : handlers.entrySet()) {
			check(engine.roleOf(entry.getKey()) != null && engine.roleOf(entry.getKey()) != NetworkRole.ROUTER, "handler on a router or removed device");
			check(!entry.getValue().isEmpty() && entry.getValue().size() <= NetworkLimits.MAX_HANDLERS_PER_DEVICE, "handler count");
		}
		for (DeviceId device : accessLists.keySet()) {
			check(engine.roleOf(device) != null, "rules of a removed device");
		}
		check(policies.size() <= NetworkLimits.MAX_ACCESS_POLICIES, "policy count");
		check(faults.size() <= NetworkLimits.MAX_FAULTS_PER_REPORT, "fault bound");
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new IllegalStateException("Message invariant broken: " + what);
		}
	}
}
