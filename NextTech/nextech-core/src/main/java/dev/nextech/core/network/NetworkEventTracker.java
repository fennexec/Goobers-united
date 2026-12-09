package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.AddressState;
import dev.nextech.api.network.ConnectionState;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.Ipv4Subnet;
import dev.nextech.api.network.LanGroupMode;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.NetworkEvent;
import dev.nextech.api.network.NetworkRole;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;

/**
 * Turns engine changes into {@link NetworkEvent}s (docs/NETWORK_SYSTEM.md §9.4).
 *
 * <p>The engine only <em>marks</em> what it touched (devices, connections, LAN groups, routing
 * domains). {@link #drain} later compares the current state of each marked thing with the state
 * last published, so an event is posted only for a real difference: a change undone before the
 * drain, or the same state reached twice, posts nothing. The work of a drain is proportional to
 * what was marked, never to the size of the world.
 *
 * <p>Marked sets are sorted, so events come out in a fixed order (see {@link NetworkEvent}).
 */
final class NetworkEventTracker {

	/** A cable ({@code a < b}) or an association ({@code a} = client, {@code b} = access point). */
	record LinkKey(InterfaceRef a, InterfaceRef b, boolean wireless) implements Comparable<LinkKey> {
		private static final Comparator<LinkKey> ORDER = Comparator.comparing(LinkKey::a).thenComparing(LinkKey::b)
				.thenComparing(LinkKey::wireless);

		static LinkKey wired(InterfaceRef x, InterfaceRef y) {
			return x.compareTo(y) <= 0 ? new LinkKey(x, y, false) : new LinkKey(y, x, false);
		}

		@Override
		public int compareTo(LinkKey other) {
			return ORDER.compare(this, other);
		}
	}

	/**
	 * What the tracker publishes about a device.
	 *
	 * @param identity the engine's device object: a different object means the id was registered again
	 * @param attached available, with an interface that is up (endpoints and bridges)
	 * @param gateway  its network's gateway (endpoints and bridges; null if none or unavailable)
	 */
	record DeviceView(Object identity, NetworkRole role, boolean online, boolean enabled, AddressState state, Ipv4Address address,
			boolean attached, LanGroupRef gateway) {
		DeviceView baseline() {
			return new DeviceView(identity, role, false, true, AddressState.UNASSIGNED, null, false, null);
		}
	}

	/**
	 * What the tracker publishes about a router LAN group.
	 *
	 * @param identity the engine's group object
	 * @param domain   the engine's routing-domain object (identity only)
	 */
	record GroupView(Object identity, LanGroupMode mode, Ipv4Subnet subnet, Object domain) {
	}

	/** The engine's current state, read during a drain. */
	interface Probe {
		/** The device, or null if not registered. */
		DeviceView device(DeviceId id);

		/** The connection's state. */
		ConnectionState link(LinkKey key);

		/** The group, or null if it does not exist. */
		GroupView group(LanGroupRef ref);

		/** The groups in the routing domain of an existing group, sorted. */
		List<LanGroupRef> domainMembers(LanGroupRef ref);
	}

	private record PublishedGroup(Object identity, LanGroupMode mode, Ipv4Subnet subnet) {
	}

	private final TreeSet<DeviceId> dirtyDevices = new TreeSet<>();
	private final TreeSet<LinkKey> dirtyLinks = new TreeSet<>();
	private final TreeSet<LanGroupRef> dirtyGroups = new TreeSet<>();
	private final TreeSet<LanGroupRef> dirtyRouting = new TreeSet<>();

	private final Map<DeviceId, DeviceView> devices = new HashMap<>();
	private final Map<LinkKey, ConnectionState> links = new HashMap<>();
	private final Map<LanGroupRef, PublishedGroup> groups = new HashMap<>();
	private final Map<LanGroupRef, List<LanGroupRef>> domains = new HashMap<>();

	void device(DeviceId id) {
		dirtyDevices.add(id);
	}

	void link(LinkKey key) {
		dirtyLinks.add(key);
	}

	void group(LanGroupRef ref) {
		dirtyGroups.add(ref);
	}

	void routing(LanGroupRef ref) {
		dirtyRouting.add(ref);
	}

	/** Whether anything is marked. */
	boolean pending() {
		return !dirtyDevices.isEmpty() || !dirtyLinks.isEmpty() || !dirtyGroups.isEmpty() || !dirtyRouting.isEmpty();
	}

	/**
	 * Makes the current state of everything the starting point, without events (after a restore).
	 */
	void resetBaseline(Probe probe, Collection<DeviceId> allDevices, Collection<LinkKey> allLinks, Collection<LanGroupRef> allGroups) {
		devices.clear();
		links.clear();
		groups.clear();
		domains.clear();
		dirtyDevices.addAll(allDevices);
		dirtyLinks.addAll(allLinks);
		dirtyGroups.addAll(allGroups);
		dirtyRouting.addAll(allGroups);
		drain(probe); // the events describe "nothing -> now"; only the published state is kept
	}

	/** Compares everything marked with what was last published and returns the events, in contract order. */
	List<NetworkEvent> drain(Probe probe) {
		List<NetworkEvent> registered = new ArrayList<>();
		List<NetworkEvent> availability = new ArrayList<>();
		List<NetworkEvent> groupEvents = new ArrayList<>();
		List<NetworkEvent> connections = new ArrayList<>();
		List<NetworkEvent> membership = new ArrayList<>();
		List<NetworkEvent> addresses = new ArrayList<>();
		List<NetworkEvent> unregistered = new ArrayList<>();
		TreeSet<LanGroupRef> routes = new TreeSet<>();

		for (DeviceId id : dirtyDevices) {
			DeviceView now = probe.device(id);
			DeviceView before = devices.get(id);
			if (before != null && (now == null || now.identity() != before.identity())) {
				// Gone: reported last. Registered again under the same id: the old device's end is
				// reported right before the new one's registration, so listeners see them in order.
				(now == null ? unregistered : registered).add(new NetworkEvent.DeviceUnregistered(id, before.role()));
				devices.remove(id);
				before = null;
			}
			if (now == null) {
				continue;
			}
			if (before == null) {
				registered.add(new NetworkEvent.DeviceRegistered(id, now.role()));
				before = now.baseline();
			}
			if (before.online() != now.online() || before.enabled() != now.enabled()) {
				availability.add(new NetworkEvent.AvailabilityChanged(id, now.role(), now.online(), now.enabled()));
			}
			if (now.role() != NetworkRole.ROUTER) {
				if (before.attached() != now.attached() || !Objects.equals(before.gateway(), now.gateway())) {
					membership.add(new NetworkEvent.MembershipChanged(id, before.attached(), Optional.ofNullable(before.gateway()),
							now.attached(), Optional.ofNullable(now.gateway())));
				}
				if (before.state() != now.state() || !Objects.equals(before.address(), now.address())) {
					addresses.add(new NetworkEvent.AddressChanged(id, before.state(), Optional.ofNullable(before.address()), now.state(),
							Optional.ofNullable(now.address())));
				}
			}
			devices.put(id, now);
		}
		dirtyDevices.clear();

		for (LinkKey key : dirtyLinks) {
			ConnectionState now = probe.link(key);
			ConnectionState before = links.getOrDefault(key, ConnectionState.NONE);
			if (now != before) {
				connections.add(new NetworkEvent.ConnectionChanged(key.a(), key.b(), key.wireless(), before, now));
			}
			if (now == ConnectionState.NONE) {
				links.remove(key);
			} else {
				links.put(key, now);
			}
		}
		dirtyLinks.clear();

		for (LanGroupRef ref : dirtyGroups) {
			GroupView now = probe.group(ref);
			PublishedGroup before = groups.get(ref);
			if (before != null && (now == null || now.identity() != before.identity())) {
				groups.remove(ref);
				before = null;
			}
			if (now == null) {
				continue;
			}
			LanGroupMode beforeMode = before == null ? LanGroupMode.TRANSIT : before.mode();
			Ipv4Subnet beforeSubnet = before == null ? null : before.subnet();
			if (beforeMode != now.mode() || !Objects.equals(beforeSubnet, now.subnet())) {
				groupEvents.add(new NetworkEvent.LanGroupChanged(ref, beforeMode, Optional.ofNullable(beforeSubnet), now.mode(),
						Optional.ofNullable(now.subnet())));
			}
			groups.put(ref, new PublishedGroup(now.identity(), now.mode(), now.subnet()));
		}
		dirtyGroups.clear();

		// One member list per domain object, and one comparison per (old list, new list) pair: all
		// groups of a domain share both, so an unchanged large domain costs O(groups), not O(groups²).
		Map<Object, List<LanGroupRef>> keys = new IdentityHashMap<>();
		Map<List<LanGroupRef>, Map<List<LanGroupRef>, Boolean>> compared = new IdentityHashMap<>();
		for (LanGroupRef ref : dirtyRouting) {
			GroupView now = probe.group(ref);
			if (now == null) {
				domains.remove(ref);
				continue;
			}
			List<LanGroupRef> key = keys.computeIfAbsent(now.domain(), d -> probe.domainMembers(ref));
			List<LanGroupRef> old = domains.get(ref);
			boolean same = old == key || old != null
					&& compared.computeIfAbsent(old, o -> new IdentityHashMap<>()).computeIfAbsent(key, k -> k.equals(old));
			if (!same) {
				domains.put(ref, key);
				if (now.subnet() != null) {
					routes.add(ref);
				}
			}
		}
		dirtyRouting.clear();

		List<NetworkEvent> events = new ArrayList<>(registered);
		events.addAll(availability);
		events.addAll(groupEvents);
		events.addAll(connections);
		events.addAll(membership);
		events.addAll(addresses);
		if (!routes.isEmpty()) {
			events.add(new NetworkEvent.RoutesChanged(List.copyOf(routes)));
		}
		events.addAll(unregistered);
		return events;
	}
}
