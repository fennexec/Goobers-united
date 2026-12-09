package dev.nextech.api.network;

import dev.nextech.api.device.DeviceId;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Meaningful changes of the device network (docs/NETWORK_SYSTEM.md §9.4). Subscribe through
 * {@link dev.nextech.api.NexTechServices#events()}, for example
 * {@code events().subscribe(NetworkEvent.AddressChanged.class, e -> ...)}.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li><b>When:</b> never immediately. Changes are collected and posted once per server tick, in
 *       the {@code NETWORK} tick phase, after that tick's message delivery. Every event describes
 *       the state at that moment.</li>
 *   <li><b>Only real changes:</b> each event compares the current state with the state last
 *       reported. A change that is undone before the phase (a device going offline and online in
 *       the same tick) posts nothing, and nothing is posted twice for the same state.</li>
 *   <li><b>Order:</b> fixed and deterministic. First every {@link DeviceRegistered}, then
 *       {@link AvailabilityChanged}, {@link LanGroupChanged}, {@link ConnectionChanged},
 *       {@link MembershipChanged}, {@link AddressChanged}, at most one {@link RoutesChanged}, and last
 *       every {@link DeviceUnregistered}. Within one kind, events are sorted by device id, then by
 *       interface or LAN group. One exception: a device unregistered and registered again under the
 *       same id within one tick posts its {@link DeviceUnregistered} immediately before the new
 *       {@link DeviceRegistered}.</li>
 *   <li><b>Listeners:</b> run on the server thread. An exception from one listener is logged and
 *       does not stop the others or the network. A listener may change network configuration; the
 *       resulting events are posted in the next tick's phase, never recursively.</li>
 *   <li><b>Restart:</b> loading a saved world posts no events: the loaded state is the starting
 *       point. Devices come back offline, and their return posts {@link AvailabilityChanged}.</li>
 *   <li><b>Messages:</b> there is deliberately no event per message. Use a
 *       {@link DeliveryCallback} for the outcome of a message you sent.</li>
 * </ul>
 * The API network types are provisional until M5 has used them in the world (API 0.2).
 */
public sealed interface NetworkEvent {

	/**
	 * A device joined the network engine (offline, enabled, with default or loaded configuration).
	 *
	 * @param device the device
	 * @param role   its role
	 */
	record DeviceRegistered(DeviceId device, NetworkRole role) implements NetworkEvent {
		/** Validates the fields. */
		public DeviceRegistered {
			Objects.requireNonNull(device, "device");
			Objects.requireNonNull(role, "role");
		}
	}

	/**
	 * A device left the network engine (its M1 record was deleted). Its connections were reported
	 * as {@link ConnectionState#NONE} before this event; nothing else is reported for it.
	 *
	 * @param device the device
	 * @param role   the role it had
	 */
	record DeviceUnregistered(DeviceId device, NetworkRole role) implements NetworkEvent {
		/** Validates the fields. */
		public DeviceUnregistered {
			Objects.requireNonNull(device, "device");
			Objects.requireNonNull(role, "role");
		}
	}

	/**
	 * A device's online flag (its host is loaded and active) or enabled flag changed. For a
	 * {@link NetworkRole#ROUTER} this is the router availability change: routes through it appear or
	 * disappear (see {@link RoutesChanged}).
	 *
	 * @param device  the device
	 * @param role    its role
	 * @param online  whether it is online now
	 * @param enabled whether it is enabled now
	 */
	record AvailabilityChanged(DeviceId device, NetworkRole role, boolean online, boolean enabled) implements NetworkEvent {
		/** Validates the fields. */
		public AvailabilityChanged {
			Objects.requireNonNull(device, "device");
			Objects.requireNonNull(role, "role");
		}

		/**
		 * Whether the device takes part in the network now.
		 *
		 * @return {@code online && enabled}
		 */
		public boolean available() {
			return online && enabled;
		}
	}

	/**
	 * A router LAN group's addressing changed: its mode or its subnet. A new router reports its
	 * group 0 subnet this way (groups start as {@link LanGroupMode#TRANSIT} without a subnet).
	 *
	 * @param group          the LAN group
	 * @param previousMode   the mode before
	 * @param previousSubnet the subnet before
	 * @param mode           the mode now
	 * @param subnet         the subnet now
	 */
	record LanGroupChanged(LanGroupRef group, LanGroupMode previousMode, Optional<Ipv4Subnet> previousSubnet, LanGroupMode mode,
			Optional<Ipv4Subnet> subnet) implements NetworkEvent {
		/** Validates the fields. */
		public LanGroupChanged {
			Objects.requireNonNull(group, "group");
			Objects.requireNonNull(previousMode, "previousMode");
			Objects.requireNonNull(previousSubnet, "previousSubnet");
			Objects.requireNonNull(mode, "mode");
			Objects.requireNonNull(subnet, "subnet");
		}
	}

	/**
	 * A cable or wireless association was added, removed, or went up or down.
	 *
	 * @param a        a cable's lower interface, or the wireless client
	 * @param b        a cable's higher interface, or the access point
	 * @param wireless whether this is a wireless association
	 * @param previous the state before
	 * @param current  the state now
	 */
	record ConnectionChanged(InterfaceRef a, InterfaceRef b, boolean wireless, ConnectionState previous, ConnectionState current)
			implements NetworkEvent {
		/** Validates the fields. */
		public ConnectionChanged {
			Objects.requireNonNull(a, "a");
			Objects.requireNonNull(b, "b");
			Objects.requireNonNull(previous, "previous");
			Objects.requireNonNull(current, "current");
			if (previous == current) {
				throw new IllegalArgumentException("No change: " + current);
			}
		}

		/**
		 * Whether the connection was configured by this change.
		 *
		 * @return {@code true} if it did not exist before
		 */
		public boolean added() {
			return previous == ConnectionState.NONE;
		}

		/**
		 * Whether the connection was removed by this change.
		 *
		 * @return {@code true} if it no longer exists
		 */
		public boolean removed() {
			return current == ConnectionState.NONE;
		}
	}

	/**
	 * An endpoint's or bridge's network membership changed: it became attached or detached, or its
	 * network's gateway changed. <em>Attached</em> means the device is available and has at least
	 * one interface that is up. The gateway is the network's address-managing router LAN group.
	 *
	 * @param device             the device
	 * @param previouslyAttached whether it was attached before
	 * @param previousGateway    its network's gateway before
	 * @param attached           whether it is attached now
	 * @param gateway            its network's gateway now (empty if detached or unmanaged)
	 */
	record MembershipChanged(DeviceId device, boolean previouslyAttached, Optional<LanGroupRef> previousGateway, boolean attached,
			Optional<LanGroupRef> gateway) implements NetworkEvent {
		/** Validates the fields. */
		public MembershipChanged {
			Objects.requireNonNull(device, "device");
			Objects.requireNonNull(previousGateway, "previousGateway");
			Objects.requireNonNull(gateway, "gateway");
		}
	}

	/**
	 * An endpoint's or bridge's reported address or address state changed
	 * ({@link NetworkDeviceInfo#address()} and {@link NetworkDeviceInfo#addressState()}). A device
	 * that goes offline keeps reporting its reserved address, so a chunk unload posts no address event.
	 *
	 * @param device          the device
	 * @param previousState   the state before
	 * @param previousAddress the address before
	 * @param state           the state now
	 * @param address         the address now
	 */
	record AddressChanged(DeviceId device, AddressState previousState, Optional<Ipv4Address> previousAddress, AddressState state,
			Optional<Ipv4Address> address) implements NetworkEvent {
		/** What kind of change this is. */
		public enum Kind {
			/** The device had no address and now has one. */
			ASSIGNED,
			/** The device had an address and now has a different one. */
			CHANGED,
			/** The device had an address and now has none. */
			RELEASED,
			/** Only the state changed (for example {@code UNASSIGNED} to {@code CONFLICT}). */
			STATE
		}

		/** Validates the fields. */
		public AddressChanged {
			Objects.requireNonNull(device, "device");
			Objects.requireNonNull(previousState, "previousState");
			Objects.requireNonNull(previousAddress, "previousAddress");
			Objects.requireNonNull(state, "state");
			Objects.requireNonNull(address, "address");
		}

		/**
		 * Classifies the change.
		 *
		 * @return the kind
		 */
		public Kind kind() {
			if (previousAddress.isEmpty()) {
				return address.isPresent() ? Kind.ASSIGNED : Kind.STATE;
			}
			if (address.isEmpty()) {
				return Kind.RELEASED;
			}
			return previousAddress.equals(address) ? Kind.STATE : Kind.CHANGED;
		}
	}

	/**
	 * The routing domain of these subnet-holding LAN groups changed: the set of router LAN groups
	 * they can reach through routers is now different (a router or uplink appeared or disappeared).
	 * Routes are computed on demand, so a route query after this event sees the new state. A route
	 * can change length without this event when the domain itself stays the same.
	 *
	 * @param gateways the affected LAN groups that have a subnet, sorted
	 */
	record RoutesChanged(List<LanGroupRef> gateways) implements NetworkEvent {
		/** Validates and copies the list. */
		public RoutesChanged {
			gateways = List.copyOf(gateways);
			if (gateways.isEmpty()) {
				throw new IllegalArgumentException("No gateways");
			}
		}
	}
}
