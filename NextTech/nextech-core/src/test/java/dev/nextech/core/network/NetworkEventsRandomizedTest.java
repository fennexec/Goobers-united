package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.AddressState;
import dev.nextech.api.network.ConnectionState;
import dev.nextech.api.network.InterfaceInfo;
import dev.nextech.api.network.InterfaceKind;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.Ipv4Subnet;
import dev.nextech.api.network.LanGroupInfo;
import dev.nextech.api.network.LanGroupMode;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkEvent;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.WirelessNetworkConfig;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M4.5: events are complete and never duplicated. A model is built <em>only</em> from the events;
 * every event's "previous" side must equal the model (so nothing was missed or reported twice), and
 * after every drain the model must equal the engine's public views. Random walks cover devices
 * coming and going, availability, cables, wireless, addresses, subnets and restarts.
 */
class NetworkEventsRandomizedTest extends NetworkFixture {
	record Availability(boolean online, boolean enabled) {
	}

	record Address(AddressState state, Optional<Ipv4Address> address) {
	}

	record Membership(boolean attached, Optional<LanGroupRef> gateway) {
	}

	record LinkKey(InterfaceRef a, InterfaceRef b, boolean wireless) {
	}

	record Group(LanGroupMode mode, Optional<Ipv4Subnet> subnet) {
	}

	/** The world as the events describe it. */
	static final class Model {
		final Map<DeviceId, NetworkRole> roles = new HashMap<>();
		final Map<DeviceId, Availability> availability = new HashMap<>();
		final Map<DeviceId, Address> addresses = new HashMap<>();
		final Map<DeviceId, Membership> membership = new HashMap<>();
		final Map<LinkKey, ConnectionState> links = new HashMap<>();
		final Map<LanGroupRef, Group> groups = new HashMap<>();

		void apply(NetworkEvent event) {
			switch (event) {
				case NetworkEvent.DeviceRegistered e -> {
					assertFalse(roles.containsKey(e.device()), "registered twice " + e);
					roles.put(e.device(), e.role());
					availability.put(e.device(), new Availability(false, true));
					if (e.role() != NetworkRole.ROUTER) {
						addresses.put(e.device(), new Address(AddressState.UNASSIGNED, Optional.empty()));
						membership.put(e.device(), new Membership(false, Optional.empty()));
					}
				}
				case NetworkEvent.DeviceUnregistered e -> {
					assertEquals(e.role(), roles.remove(e.device()), "unregistered unknown " + e);
					availability.remove(e.device());
					addresses.remove(e.device());
					membership.remove(e.device());
					groups.keySet().removeIf(g -> g.router().equals(e.device()));
				}
				case NetworkEvent.AvailabilityChanged e -> {
					Availability now = new Availability(e.online(), e.enabled());
					assertTrue(roles.containsKey(e.device()));
					assertFalse(now.equals(availability.put(e.device(), now)), "duplicate " + e);
				}
				case NetworkEvent.AddressChanged e -> assertEquals(new Address(e.previousState(), e.previousAddress()),
						addresses.put(e.device(), new Address(e.state(), e.address())), "previous side of " + e);
				case NetworkEvent.MembershipChanged e -> assertEquals(new Membership(e.previouslyAttached(), e.previousGateway()),
						membership.put(e.device(), new Membership(e.attached(), e.gateway())), "previous side of " + e);
				case NetworkEvent.ConnectionChanged e -> {
					LinkKey key = new LinkKey(e.a(), e.b(), e.wireless());
					assertEquals(e.previous(), links.getOrDefault(key, ConnectionState.NONE), "previous side of " + e);
					if (e.current() == ConnectionState.NONE) {
						links.remove(key);
					} else {
						links.put(key, e.current());
					}
				}
				case NetworkEvent.LanGroupChanged e -> {
					Group before = groups.getOrDefault(e.group(), new Group(LanGroupMode.TRANSIT, Optional.empty()));
					assertEquals(new Group(e.previousMode(), e.previousSubnet()), before, "previous side of " + e);
					groups.put(e.group(), new Group(e.mode(), e.subnet()));
				}
				case NetworkEvent.RoutesChanged e -> assertFalse(e.gateways().isEmpty());
			}
		}
	}

	Model model = new Model();
	final java.util.TreeMap<Integer, Integer> kinds = new java.util.TreeMap<>();

	void drainAndCompare() {
		List<NetworkEvent> events = engine.drainEvents();
		NetworkEventsTest.assertSorted(events);
		for (NetworkEvent event : events) {
			model.apply(event);
			kinds.merge(NetworkEventsTest.rank(event), 1, Integer::sum);
		}
		compare();
	}

	/** The engine's public views, in the model's shape. */
	Model views() {
		Model views = new Model();
		for (DeviceId id : engine.deviceIds()) {
			NetworkDeviceInfo info = info(id);
			views.roles.put(id, info.role());
			views.availability.put(id, new Availability(info.online(), info.enabled()));
			if (info.role() != NetworkRole.ROUTER) {
				views.addresses.put(id, new Address(info.state(), info.address()));
				boolean usable = info.online() && info.enabled();
				boolean attached = usable && info.interfaces().stream().anyMatch(InterfaceInfo::up);
				Optional<LanGroupRef> gateway = usable ? engine.networkOf(id).flatMap(n -> n.gateway()) : Optional.empty();
				views.membership.put(id, new Membership(attached, gateway));
			}
			for (InterfaceInfo iface : info.interfaces()) {
				for (InterfaceRef far : iface.links()) {
					ConnectionState state = iface.activeLinks().contains(far) ? ConnectionState.UP : ConnectionState.DOWN;
					if (iface.kind() == InterfaceKind.WIRED && iface.ref().compareTo(far) < 0) {
						views.links.put(new LinkKey(iface.ref(), far, false), state);
					} else if (iface.kind() == InterfaceKind.WIRELESS_CLIENT) {
						views.links.put(new LinkKey(iface.ref(), far, true), state);
					}
				}
			}
			for (LanGroupInfo group : info.lanGroups()) {
				// Groups that are TRANSIT without a subnet are the published starting point; the model may not list them.
				if (group.mode() != LanGroupMode.TRANSIT || group.subnet().isPresent()) {
					views.groups.put(group.ref(), new Group(group.mode(), group.subnet()));
				}
			}
		}
		return views;
	}

	void compare() {
		Model views = views();
		assertEquals(views.roles, model.roles);
		assertEquals(views.availability, model.availability);
		assertEquals(views.addresses, model.addresses);
		assertEquals(views.membership, model.membership);
		assertEquals(views.links, model.links);
		Map<LanGroupRef, Group> modelGroups = new HashMap<>(model.groups);
		modelGroups.values().removeIf(g -> g.mode() == LanGroupMode.TRANSIT && g.subnet().isEmpty());
		assertEquals(views.groups, modelGroups);
	}

	@Test
	void eventsDescribeEveryChangeExactlyOnce() {
		for (long seed = 1; seed <= 8; seed++) {
			engine = new NetworkEngine();
			model = new Model();
			Random random = new Random(seed);
			List<Integer> numbers = new ArrayList<>();
			for (int n = 1; n <= 30; n++) {
				numbers.add(n);
			}
			for (int step = 0; step < 1_500; step++) {
				int n = numbers.get(random.nextInt(numbers.size()));
				DeviceId x = id(n);
				DeviceId y = id(numbers.get(random.nextInt(numbers.size())));
				boolean known = engine.isRegistered(x);
				switch (random.nextInt(14)) {
					case 0 -> {
						if (!known) {
							NetworkRole role = n <= 5 ? NetworkRole.ROUTER : n <= 9 ? NetworkRole.BRIDGE : NetworkRole.ENDPOINT;
							List<InterfaceSpec> specs = switch (role) {
								case ROUTER -> List.of(InterfaceSpec.wired(0), InterfaceSpec.wired(0), InterfaceSpec.wired(1), InterfaceSpec.accessPoint(0));
								case BRIDGE -> List.of(InterfaceSpec.wired(), InterfaceSpec.wired(), InterfaceSpec.wired(), InterfaceSpec.accessPoint());
								case ENDPOINT -> List.of(InterfaceSpec.wired(), InterfaceSpec.wirelessClient());
							};
							engine.register(x, role, specs);
						} else {
							engine.unregister(x);
						}
					}
					case 1, 2 -> engine.setOnline(x, random.nextInt(4) != 0);
					case 3 -> engine.setEnabled(x, random.nextInt(5) != 0);
					case 4, 5 -> {
						if (known && engine.isRegistered(y)) {
							engine.connect(port(x, random.nextInt(3)), port(y, random.nextInt(3)));
						}
					}
					case 6 -> {
						if (known) {
							engine.disconnect(port(x, random.nextInt(2)));
						}
					}
					case 7 -> {
						if (known && info(x).interfaces().size() == 4) {
							engine.setWirelessNetwork(port(x, 3), random.nextBoolean() ? WirelessNetworkConfig.open("n" + n)
									: new WirelessNetworkConfig("n" + n, Optional.empty(), random.nextBoolean()));
						}
					}
					case 8 -> {
						if (known && engine.isRegistered(y)) {
							engine.associate(port(x, 1), port(y, 3), null);
						}
					}
					case 9 -> engine.setStatic(x, ip("192.168." + (1 + random.nextInt(3)) + "." + (2 + random.nextInt(6))));
					case 10 -> engine.setAutomatic(x);
					case 11 -> engine.releaseAddress(x);
					case 12 -> {
						if (known) {
							switch (random.nextInt(3)) {
								case 0 -> engine.setLanGroupTransit(new LanGroupRef(x, random.nextInt(2)));
								case 1 -> engine.setLanGroupAutomatic(new LanGroupRef(x, random.nextInt(2)));
								default -> engine.setLanGroupSubnet(new LanGroupRef(x, random.nextInt(2)), net("10." + random.nextInt(4) + ".0.0/16"));
							}
						}
					}
					default -> {
						if (known) {
							engine.setInterfaceEnabled(port(x, random.nextInt(2)), random.nextInt(4) != 0);
						}
					}
				}
				if (random.nextInt(3) == 0) {
					drainAndCompare();
				}
				if (step % 500 == 499) {
					// A restart: the restored state becomes the baseline, so the model is the views.
					drainAndCompare();
					NetworkSnapshot saved = engine.snapshot();
					List<DeviceId> online = engine.deviceIds().stream().filter(id -> info(id).online()).toList();
					engine = new NetworkEngine();
					engine.restore(saved);
					assertEquals(List.of(), engine.drainEvents());
					model = views(); // no events: the restored state (everything offline) is the starting point
					for (DeviceId id : online) {
						engine.setOnline(id, true);
					}
					drainAndCompare();
				}
			}
			drainAndCompare();
			engine.verify();
		}
		assertEquals(8, kinds.size(), "every event kind occurred: " + kinds);
		assertTrue(kinds.values().stream().allMatch(count -> count >= 20), "each kind many times: " + kinds);
	}
}
