package dev.nextech.mod.content.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.DeliveryResult;
import dev.nextech.api.network.Message;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.NetworkEndpoint;
import dev.nextech.api.network.SendReceipt;
import dev.nextech.core.service.RequestLimiter;
import dev.nextech.core.service.ServiceWire;
import dev.nextech.core.service.StatusReport;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * A laptop's side of the services (M11): it sends requests to servers and keeps the last outcome of
 * each, in memory only. It is the transport the Services app (M11.2) shows; it has no screen of its
 * own. M11.2 adds discovery ({@link #discover}), what the laptop learned of its access from the
 * server's replies ({@link #known}) and the status pages it received ({@link #status}), all in memory.
 * At most one request waits per server (a second is refused until the reply comes or
 * {@link #TIMEOUT_TICKS} pass), requests to one server are at least {@link RequestLimiter#SOURCE_INTERVAL}
 * ticks apart (the server's own limit), and at most {@link #MAX_SERVERS} servers are remembered.
 * A reply counts only if it comes from the server the request went to (the network engine
 * authenticates the sender) and carries the request's id; anything else is ignored.
 */
public final class LaptopServices {
	/** How long a request waits for its reply, ticks. */
	public static final int TIMEOUT_TICKS = 40;
	/** Most servers with a waiting request or a remembered outcome (and cached status pages). */
	public static final int MAX_SERVERS = 8;
	/** Most servers discovery lists (the laptop's peer list bound). */
	public static final int MAX_DISCOVERED = dev.nextech.mod.sync.LaptopScreenPayload.MAX_DEVICES;
	/** Ticks a discovery result is reused (it is computed only when asked, by an open Browse view). */
	public static final int DISCOVERY_TICKS = 20;
	/** Most servers whose access this laptop remembers. */
	public static final int MAX_KNOWN = 32;

	/** Whether a server can be used now, as far as the registry and the network say (nothing is loaded to find out). */
	public enum Availability {
		/** Online and reachable from this laptop. */
		ONLINE,
		/** Online, but this laptop has no route to it (or it is in another dimension). */
		UNREACHABLE,
		/** Its device exists but is offline: unloaded or without power. */
		OFFLINE,
		/** Its device was removed, or its block was replaced (a copy or new server has another id). */
		GONE
	}

	/**
	 * A server this laptop can reach.
	 *
	 * @param id       its device id
	 * @param name     its display name
	 * @param address  its address
	 * @param listed   whether it is discoverable (a hidden one is only found by address)
	 */
	public record Found(DeviceId id, String name, String address, boolean listed) {
	}

	/**
	 * What this laptop last learned of its access to a server, from the server's own replies.
	 *
	 * @param access   the access now
	 * @param previous the access before the last change (to tell a revoked grant or an answered request)
	 * @param name     the server's name in its last info reply ("" if none)
	 * @param tick     game time it was learned
	 */
	public record Known(ServiceWire.Access access, ServiceWire.Access previous, String name, long tick) {
	}

	/**
	 * A server's exposed control points as it last listed them (M11.3).
	 *
	 * @param points   the points
	 * @param received game time the list arrived
	 */
	public record ControlList(java.util.List<ServiceWire.ControlState> points, long received) {
	}

	/**
	 * A status page as received.
	 *
	 * @param page     the page
	 * @param received game time it arrived
	 */
	public record CachedPage(StatusReport.Page page, long received) {
	}

	/** Why a request was not sent. */
	public enum SendResult {
		/** Sent. */
		SENT,
		/** The laptop is off. */
		OFF,
		/** The laptop is not on a network. */
		NOT_ON_NETWORK,
		/** A request to that server is still waiting. */
		WAITING,
		/** The last request to that server was sent too recently. */
		TOO_SOON,
		/** Requests to {@link #MAX_SERVERS} servers are waiting. */
		TOO_MANY,
		/** The network refused it (no route, outbox full and so on). */
		NOT_SENT,
		/** M11.4: a control request of a player who may not control through this laptop, or one not sent through {@code control}. */
		NOT_ALLOWED
	}

	/** How a request ended. */
	public enum Kind {
		/** The server answered (see the code). */
		REPLY,
		/** The message did not reach the server (offline, unreachable). */
		UNDELIVERED,
		/** No reply within {@link #TIMEOUT_TICKS}. */
		TIMED_OUT
	}

	/**
	 * The last outcome of a request to one server.
	 *
	 * @param request   the request id
	 * @param operation what was asked
	 * @param kind      how it ended
	 * @param code      the server's code (REPLY)
	 * @param reason    the server's reason, or what went wrong
	 * @param status    the status page (an OK status reply)
	 * @param tick      game time it ended
	 */
	public record Outcome(UUID request, ServiceWire.Operation operation, Kind kind, Optional<ServiceWire.Code> code, String reason,
			Optional<StatusReport.Page> status, long tick, String detail) {
	}

	private record Pending(UUID request, ServiceWire.Operation operation, long sent, String detail) {
	}

	private final LaptopBlockEntity laptop;
	private final Map<UUID, Pending> pending = new HashMap<>();
	private final Map<UUID, Long> lastSent = new HashMap<>();
	private final LinkedHashMap<UUID, Outcome> outcomes = new LinkedHashMap<>(16, 0.75f, true);
	private final LinkedHashMap<UUID, Known> known = new LinkedHashMap<>(16, 0.75f, true);
	private final LinkedHashMap<UUID, java.util.TreeMap<Integer, CachedPage>> status = new LinkedHashMap<>(16, 0.75f, true);
	private final LinkedHashMap<UUID, ControlList> controls = new LinkedHashMap<>(16, 0.75f, true);
	/** The last control operation's outcome per server (M11.3): kept when later requests (the list) end. */
	private final LinkedHashMap<UUID, Outcome> lastControl = new LinkedHashMap<>(16, 0.75f, true);
	private java.util.List<Found> discovered = java.util.List.of();
	private java.util.List<Found> cachedReachable = java.util.List.of();
	private long reachableAt = Long.MIN_VALUE;
	private long discoveredAt = Long.MIN_VALUE;

	LaptopServices(LaptopBlockEntity laptop) {
		this.laptop = laptop;
	}

	private long now() {
		return laptop.getLevel() != null ? laptop.getLevel().getGameTime() : 0;
	}

	/**
	 * Sends a request to a server.
	 *
	 * @param server    the server's device id
	 * @param operation what to ask
	 * @param page      the status page (STATUS)
	 * @return what happened
	 */
	public SendResult request(DeviceId server, ServiceWire.Operation operation, int page) {
		if (operation == ServiceWire.Operation.CONTROL) {
			return SendResult.NOT_ALLOWED; // a control request goes only through control(), with its player check
		}
		return send(server, operation, id -> ServiceWire.request(id, operation, page), "");
	}

	/**
	 * Sends one control request (M11.3): the point and the value only. The server decides, with this
	 * laptop's grant. This is the only way a laptop sends a control request, and it applies the player
	 * rule itself, at the moment of sending, whoever calls it (M11.4): only the laptop's recorded owner
	 * or an operator may control through it ({@link NetworkBlockEntity#mayConfigure}).
	 *
	 * @param player the player acting at this laptop (checked now)
	 * @param server the server
	 * @param point  the exposed point (as the server listed it)
	 * @param value  the value
	 * @param detail what it is, for the outcome ("Switch on")
	 * @return what happened ({@link SendResult#NOT_ALLOWED} for any other player)
	 */
	public SendResult control(net.minecraft.server.level.ServerPlayer player, DeviceId server, UUID point, String value, String detail) {
		if (player == null || !laptop.mayConfigure(player)) {
			return SendResult.NOT_ALLOWED;
		}
		return send(server, ServiceWire.Operation.CONTROL, id -> ServiceWire.control(id, point, value), detail);
	}

	private SendResult send(DeviceId server, ServiceWire.Operation operation, java.util.function.Function<UUID, String> message, String detail) {
		long now = now();
		expire(now);
		if (!laptop.isOn()) {
			return SendResult.OFF;
		}
		Optional<NetworkEndpoint> ep = laptop.networkEndpoint();
		if (ep.isEmpty()) {
			return SendResult.NOT_ON_NETWORK;
		}
		UUID key = server.uuid();
		if (pending.containsKey(key)) {
			return SendResult.WAITING;
		}
		Long last = lastSent.get(key);
		if (last != null && now >= last && now - last < RequestLimiter.SOURCE_INTERVAL) {
			return SendResult.TOO_SOON;
		}
		if (pending.size() >= MAX_SERVERS) {
			return SendResult.TOO_MANY;
		}
		UUID id = UUID.randomUUID();
		SendReceipt receipt = ep.get().send(server, ServerBlockEntity.SERVICE, MessagePayload.ofUtf8(message.apply(id)),
				(messageId, result) -> delivered(key, id, result));
		if (!receipt.result().accepted()) {
			return SendResult.NOT_SENT;
		}
		pending.put(key, new Pending(id, operation, now, detail));
		lastSent.put(key, now);
		if (lastSent.size() > 4 * MAX_SERVERS) {
			lastSent.values().removeIf(t -> now < t || now - t >= RequestLimiter.SOURCE_INTERVAL);
		}
		return SendResult.SENT;
	}

	/** The network's delivery result: a request that did not arrive ends now. */
	private void delivered(UUID server, UUID id, DeliveryResult result) {
		Pending p = pending.get(server);
		if (result == DeliveryResult.DELIVERED || p == null || !p.request().equals(id)) {
			return;
		}
		pending.remove(server);
		remember(server, new Outcome(id, p.operation(), Kind.UNDELIVERED, Optional.empty(),
				result.name().toLowerCase(Locale.ROOT).replace('_', ' '), Optional.empty(), now(), p.detail()));
	}

	/**
	 * A reply arrived on {@link ServerBlockEntity#SERVICE_REPLY}.
	 *
	 * @param message the message (sender authenticated by the network engine)
	 */
	void onReply(Message message) {
		UUID server = message.source().uuid();
		Pending p = pending.get(server);
		if (p == null) {
			return; // nothing asked of that device (or it timed out): ignored
		}
		Optional<ServiceWire.Reply> reply = ServiceWire.parseReply(message.payload().asUtf8());
		if (reply.isEmpty() || !reply.get().id().equals(p.request())) {
			return; // not the answer to our request: the request keeps waiting
		}
		Optional<StatusReport.Page> status = Optional.empty();
		String reason = reply.get().body();
		if (reply.get().code() == ServiceWire.Code.OK && p.operation() == ServiceWire.Operation.STATUS) {
			status = ServiceWire.parseStatus(reply.get().body());
			reason = status.isPresent() ? "" : "the server's reply was malformed";
		}
		pending.remove(server);
		ServiceWire.Code code = reply.get().code();
		long now = now();
		switch (p.operation()) {
			case STATUS -> {
				if (status.isPresent()) {
					cache(server, status.get(), now);
					learn(server, atLeastView(server), "", now);
				} else if (code == ServiceWire.Code.DENIED) {
					learn(server, ServiceWire.Access.NONE, "", now);
				}
			}
			case INFO -> {
				if (code == ServiceWire.Code.OK) {
					Optional<ServiceWire.Info> info = ServiceWire.parseInfo(reply.get().body());
					if (info.isPresent()) {
						learn(server, info.get().access(), info.get().name(), now);
						reason = "";
					} else {
						reason = "the server's reply was malformed";
					}
				} else if (code == ServiceWire.Code.DENIED) {
					learn(server, ServiceWire.Access.NONE, "", now);
				}
			}
			case CONTROLS -> {
				if (code == ServiceWire.Code.OK) {
					Optional<java.util.List<ServiceWire.ControlState>> list = ServiceWire.parseControls(reply.get().body());
					if (list.isPresent()) {
						controls.put(server, new ControlList(list.get(), now));
						while (controls.size() > MAX_SERVERS) {
							controls.remove(controls.keySet().iterator().next());
						}
						learn(server, ServiceWire.Access.CONTROL, "", now);
						reason = "";
					} else {
						reason = "the server's reply was malformed";
					}
				} else if (code == ServiceWire.Code.DENIED) {
					controls.remove(server);
				}
			}
			case CONTROL -> {
				if (code == ServiceWire.Code.DENIED) {
					controls.remove(server); // no longer allowed: nothing old is kept to show
				}
			}
			case ACCESS -> {
				if (code == ServiceWire.Code.GRANTED) {
					learn(server, atLeastView(server), "", now);
				} else if (code == ServiceWire.Code.PENDING) {
					learn(server, ServiceWire.Access.PENDING, "", now);
				}
			}
		}
		remember(server, new Outcome(p.request(), p.operation(), Kind.REPLY, Optional.of(code), reason, status, now, p.detail()));
	}

	private ServiceWire.Access atLeastView(UUID server) {
		Known k = known.get(server);
		return k != null && k.access() == ServiceWire.Access.CONTROL ? ServiceWire.Access.CONTROL : ServiceWire.Access.VIEW;
	}

	/** Records what a server said of this laptop's access; losing access also drops its cached status pages. */
	private void learn(UUID server, ServiceWire.Access access, String name, long now) {
		Known before = known.get(server);
		ServiceWire.Access previous = before == null ? access : before.access() == access ? before.previous() : before.access();
		String keep = !name.isEmpty() ? name : before == null ? "" : before.name();
		known.put(server, new Known(access, previous, keep, now));
		while (known.size() > MAX_KNOWN) {
			known.remove(known.keySet().iterator().next());
		}
		if (access == ServiceWire.Access.NONE || access == ServiceWire.Access.PENDING) {
			status.remove(server); // no longer allowed to see it: nothing old is kept to show
		}
		if (access != ServiceWire.Access.CONTROL) {
			controls.remove(server);
		}
	}

	/** Keeps a page with its arrival time; pages past the report's current length are dropped. */
	private void cache(UUID server, StatusReport.Page page, long now) {
		java.util.TreeMap<Integer, CachedPage> pages = status.computeIfAbsent(server, k -> new java.util.TreeMap<>());
		pages.put(page.page(), new CachedPage(page, now));
		pages.keySet().removeIf(n -> n >= page.pages());
		while (status.size() > MAX_SERVERS) {
			status.remove(status.keySet().iterator().next());
		}
	}

	private void remember(UUID server, Outcome outcome) {
		outcomes.put(server, outcome);
		if (outcome.operation() == ServiceWire.Operation.CONTROL) {
			lastControl.put(server, outcome);
			while (lastControl.size() > MAX_SERVERS) {
				lastControl.remove(lastControl.keySet().iterator().next());
			}
		}
		while (outcomes.size() > MAX_SERVERS) {
			outcomes.remove(outcomes.keySet().iterator().next());
		}
	}

	private void expire(long now) {
		pending.entrySet().removeIf(e -> {
			Pending p = e.getValue();
			if (now >= p.sent() && now - p.sent() < TIMEOUT_TICKS) {
				return false;
			}
			remember(e.getKey(), new Outcome(p.request(), p.operation(), Kind.TIMED_OUT, Optional.empty(), "no reply", Optional.empty(), now, p.detail()));
			return true;
		});
	}

	/**
	 * Whether a request to a server is waiting for its reply.
	 *
	 * @param server the server
	 * @return whether one is waiting
	 */
	public boolean waiting(DeviceId server) {
		expire(now());
		return pending.containsKey(server.uuid());
	}

	/**
	 * The last control operation's outcome for a server (M11.3).
	 *
	 * @param server the server
	 * @return the outcome, if a control request ended
	 */
	public Optional<Outcome> lastControl(DeviceId server) {
		expire(now());
		return Optional.ofNullable(lastControl.get(server.uuid()));
	}

	/**
	 * What a waiting control request asks, if one is waiting (M11.3).
	 *
	 * @param server the server
	 * @return its description ("Switch on")
	 */
	public Optional<String> pendingControl(DeviceId server) {
		expire(now());
		Pending p = pending.get(server.uuid());
		return p != null && p.operation() == ServiceWire.Operation.CONTROL ? Optional.of(p.detail()) : Optional.empty();
	}

	/**
	 * The last outcome of a request to a server.
	 *
	 * @param server the server
	 * @return the outcome, if one ended and is still remembered
	 */
	public Optional<Outcome> last(DeviceId server) {
		expire(now());
		return Optional.ofNullable(outcomes.get(server.uuid()));
	}

	/**
	 * What this laptop last learned of its access to a server.
	 *
	 * @param server the server
	 * @return what it learned, if anything
	 */
	public Optional<Known> known(DeviceId server) {
		return Optional.ofNullable(known.get(server.uuid()));
	}

	/**
	 * A server's control points as it last listed them (only while this laptop has CONTROL access).
	 *
	 * @param server the server
	 * @return the list, if one arrived
	 */
	public Optional<ControlList> controls(DeviceId server) {
		return Optional.ofNullable(controls.get(server.uuid()));
	}

	/**
	 * The status pages received from a server (only while this laptop may view it).
	 *
	 * @param server the server
	 * @return the pages by number (a copy)
	 */
	public java.util.SortedMap<Integer, CachedPage> status(DeviceId server) {
		java.util.TreeMap<Integer, CachedPage> pages = status.get(server.uuid());
		return pages == null ? new java.util.TreeMap<>() : new java.util.TreeMap<>(pages);
	}

	/**
	 * The servers this laptop can list now: online, discoverable, in its dimension and reachable by
	 * the network's routes, at most {@link #MAX_DISCOVERED}, nearest first. Computed at most every
	 * {@link #DISCOVERY_TICKS} ticks, only when asked (the Browse view); nothing is loaded.
	 *
	 * @return the servers
	 */
	public java.util.List<Found> discover() {
		long now = now();
		if (discoveredAt != Long.MIN_VALUE && now >= discoveredAt && now - discoveredAt < DISCOVERY_TICKS) {
			return discovered;
		}
		java.util.List<Found> out = new java.util.ArrayList<>();
		for (Found f : reachable()) {
			if (f.listed() && out.size() < MAX_DISCOVERED) {
				out.add(f);
			}
		}
		discovered = java.util.List.copyOf(out);
		discoveredAt = now;
		return discovered;
	}

	/**
	 * A server by its address, also a hidden one (whoever knows the address may ask it; the server
	 * still decides what it answers).
	 *
	 * @param address the address as typed
	 * @return the server, if one with that address is online and reachable from this laptop
	 */
	public Optional<Found> find(String address) {
		String a = address.strip();
		return reachable().stream().filter(f -> f.address().equals(a)).findFirst();
	}

	/**
	 * A server, if it is online and reachable from this laptop now (listed or hidden).
	 *
	 * @param server the server
	 * @return what is known of it
	 */
	public Optional<Found> lookup(DeviceId server) {
		return reachable().stream().filter(f -> f.id().equals(server)).findFirst();
	}

	/**
	 * Every online server in this laptop's dimension it has a route to, nearest first. The walk (one
	 * route per online server) runs at most every {@link #DISCOVERY_TICKS} ticks; in between the list is
	 * reused, filtered by the engine's online state now, so a server that goes offline or is removed
	 * drops out at once (M11.4: before, every view repeated the walk several times).
	 */
	private java.util.List<Found> reachable() {
		long now = now();
		if (reachableAt == Long.MIN_VALUE || now < reachableAt || now - reachableAt >= DISCOVERY_TICKS) {
			cachedReachable = walk();
			reachableAt = now;
		}
		Optional<dev.nextech.core.network.NetworkEngine> engine = dev.nextech.mod.NexTechRuntime.network().map(w -> w.engine());
		if (engine.isEmpty()) {
			return java.util.List.of();
		}
		return cachedReachable.stream().filter(f -> engine.get().info(f.id()).map(dev.nextech.api.network.NetworkDeviceInfo::online).orElse(false)).toList();
	}

	private java.util.List<Found> walk() {
		java.util.List<Found> out = new java.util.ArrayList<>();
		Optional<DeviceId> self = laptop.deviceId();
		Optional<dev.nextech.mod.network.NetworkWorld> world = dev.nextech.mod.NexTechRuntime.network();
		Optional<dev.nextech.mod.device.DeviceManager> devices = dev.nextech.mod.NexTechRuntime.devices();
		if (self.isEmpty() || world.isEmpty() || world.get().blocks().isEmpty() || devices.isEmpty() || laptop.getLevel() == null) {
			return out;
		}
		dev.nextech.core.network.NetworkEngine engine = world.get().engine();
		net.minecraft.core.BlockPos here = laptop.getBlockPos();
		java.util.List<ServerBlockEntity> hosts = new java.util.ArrayList<>();
		for (DeviceId id : world.get().blocks().get().onlineServers()) {
			Optional<ServerBlockEntity> host = devices.get().liveHost(id).filter(ServerBlockEntity.class::isInstance).map(ServerBlockEntity.class::cast)
					.filter(h -> h.getLevel() == laptop.getLevel());
			if (host.isPresent() && engine.route(self.get(), id).reachable()) {
				hosts.add(host.get());
			}
		}
		hosts.sort(java.util.Comparator.comparingDouble(h -> h.getBlockPos().distSqr(here)));
		for (ServerBlockEntity h : hosts) {
			DeviceId id = h.deviceId().orElseThrow();
			Optional<String> address = engine.info(id).flatMap(dev.nextech.api.network.NetworkDeviceInfo::address).map(Object::toString);
			if (address.isPresent()) {
				out.add(new Found(id, h.displayName(), address.get(), h.state().discoverable()));
			}
		}
		return out;
	}

	/**
	 * Whether a server can be used now (records and the network only; nothing is loaded).
	 *
	 * @param server the server
	 * @return its availability
	 */
	public Availability availability(DeviceId server) {
		Optional<dev.nextech.api.device.DeviceInfo> info = dev.nextech.mod.NexTechRuntime.devices().flatMap(d -> d.find(server));
		if (info.isEmpty() || info.get().status() == dev.nextech.api.device.DeviceStatus.ORPHANED
				|| !info.get().typeId().equals(NetworkKind.SERVER.type().id())) {
			return Availability.GONE;
		}
		boolean online = dev.nextech.mod.NexTechRuntime.network().map(w -> w.engine().info(server).map(dev.nextech.api.network.NetworkDeviceInfo::online)
				.orElse(false)).orElse(false);
		if (!online) {
			return Availability.OFFLINE;
		}
		return lookup(server).isPresent() ? Availability.ONLINE : Availability.UNREACHABLE;
	}

	/** The laptop switched off: everything waiting is dropped and nothing is remembered. */
	void switchedOff() {
		pending.clear();
		outcomes.clear();
		known.clear();
		status.clear();
		controls.clear();
		lastControl.clear();
		discovered = java.util.List.of();
		discoveredAt = Long.MIN_VALUE;
		cachedReachable = java.util.List.of();
		reachableAt = Long.MIN_VALUE;
	}
}
