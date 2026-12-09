package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.AccessList;
import dev.nextech.api.network.AddressMode;
import dev.nextech.api.network.InterfaceKind;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.Ipv4Subnet;
import dev.nextech.api.network.LanGroupMode;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.WirelessNetworkConfig;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The durable configuration of a {@link NetworkEngine}: everything needed to rebuild the same
 * network after a restart, and nothing else (docs/NETWORK_SYSTEM.md §9.2). Immutable, keyed by the
 * permanent {@link DeviceId}, and free of Minecraft types; the world-save codec lives in
 * {@code nextech-mod}.
 *
 * <p>Not in a snapshot, by design: online flags, networks, routing domains, the route cache,
 * queued messages and their callbacks, message handlers, global access policies, wireless coverage
 * answers, counters and tick numbers. They are rebuilt or registered again at runtime. In
 * particular, messages queued when the server stopped are gone: they are never delivered after a
 * restart, and their callbacks are never called.
 *
 * <p>The records only reject nulls. Whether the values make sense together is checked by
 * {@link NetworkEngine#restore}, which repairs or rejects what it cannot use and reports it.
 *
 * @param nextSequence the next static-address sequence number
 * @param devices      the devices, in id order when written by {@link NetworkEngine#snapshot()}
 * @param wired        the cables, in (a, b) order
 * @param associations the remembered wireless associations, in client order
 */
public record NetworkSnapshot(long nextSequence, List<DeviceEntry> devices, List<WiredEntry> wired, List<AssociationEntry> associations) {
	/** An engine with nothing in it. */
	public static final NetworkSnapshot EMPTY = new NetworkSnapshot(1, List.of(), List.of(), List.of());

	/** Copies the lists. */
	public NetworkSnapshot {
		devices = List.copyOf(devices);
		wired = List.copyOf(wired);
		associations = List.copyOf(associations);
	}

	/**
	 * One device's configuration.
	 *
	 * @param id            the permanent device id
	 * @param role          the role
	 * @param enabled       the enabled flag
	 * @param interfaces    the interfaces by index
	 * @param mode          the address mode (routers: {@code AUTOMATIC})
	 * @param staticAddress the static address ({@code STATIC} mode only)
	 * @param sequence      when the static address was set; lower wins conflicts
	 * @param reserved      the address held or reserved in a router subnet
	 * @param remembered    the last automatic address, offered again first
	 * @param groups        router LAN groups by number (empty for other roles)
	 * @param access        the access list ({@link AccessList#ALLOW_ALL} if none)
	 */
	public record DeviceEntry(DeviceId id, NetworkRole role, boolean enabled, List<InterfaceEntry> interfaces, AddressMode mode,
			Optional<Ipv4Address> staticAddress, long sequence, Optional<Ipv4Address> reserved, Optional<Ipv4Address> remembered,
			List<GroupEntry> groups, AccessList access) {
		/** Rejects nulls and copies the lists. */
		public DeviceEntry {
			Objects.requireNonNull(id, "id");
			Objects.requireNonNull(role, "role");
			interfaces = List.copyOf(interfaces);
			Objects.requireNonNull(mode, "mode");
			Objects.requireNonNull(staticAddress, "staticAddress");
			Objects.requireNonNull(reserved, "reserved");
			Objects.requireNonNull(remembered, "remembered");
			groups = List.copyOf(groups);
			Objects.requireNonNull(access, "access");
		}
	}

	/**
	 * One interface.
	 *
	 * @param kind     the kind
	 * @param lanGroup the LAN group (0 for anything but routers)
	 * @param enabled  the enabled flag
	 * @param wireless the hosted wireless network (access points only)
	 */
	public record InterfaceEntry(InterfaceKind kind, int lanGroup, boolean enabled, Optional<WirelessNetworkConfig> wireless) {
		/** Rejects nulls. */
		public InterfaceEntry {
			Objects.requireNonNull(kind, "kind");
			Objects.requireNonNull(wireless, "wireless");
		}
	}

	/**
	 * One router LAN group.
	 *
	 * @param group     the group number
	 * @param mode      {@code SUBNET} or {@code TRANSIT}
	 * @param subnet    the subnet; a {@code SUBNET} group without one is a group whose automatic allocation found none free
	 * @param automatic whether the subnet was allocated automatically
	 */
	public record GroupEntry(int group, LanGroupMode mode, Optional<Ipv4Subnet> subnet, boolean automatic) {
		/** Rejects nulls. */
		public GroupEntry {
			Objects.requireNonNull(mode, "mode");
			Objects.requireNonNull(subnet, "subnet");
		}
	}

	/**
	 * One cable.
	 *
	 * @param a       one end (the lower one when written by the engine)
	 * @param b       the other end
	 * @param enabled the enabled flag
	 */
	public record WiredEntry(InterfaceRef a, InterfaceRef b, boolean enabled) {
		/** Rejects nulls. */
		public WiredEntry {
			Objects.requireNonNull(a, "a");
			Objects.requireNonNull(b, "b");
		}
	}

	/**
	 * One remembered wireless association.
	 *
	 * @param client      the wireless client interface
	 * @param accessPoint the access-point interface
	 * @param key         the key the client presented
	 */
	public record AssociationEntry(InterfaceRef client, InterfaceRef accessPoint, Optional<String> key) {
		/** Rejects nulls. */
		public AssociationEntry {
			Objects.requireNonNull(client, "client");
			Objects.requireNonNull(accessPoint, "accessPoint");
			Objects.requireNonNull(key, "key");
		}
	}
}
