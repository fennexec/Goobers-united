package dev.nextech.mod.content.network;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.NetworkDevice;
import dev.nextech.api.network.NetworkRole;

import java.util.List;

/**
 * The four player network blocks and what they declare to the network. Cables attach to a face:
 * face i (down, up, north, south, west, east) uses wired interface {@code i mod k}.
 */
public enum NetworkKind {
	/** Router: six faces, each its own LAN group with its own subnet. */
	ROUTER("router", NetworkRole.ROUTER, List.of(InterfaceSpec.wired(0), InterfaceSpec.wired(1), InterfaceSpec.wired(2),
			InterfaceSpec.wired(3), InterfaceSpec.wired(4), InterfaceSpec.wired(5))),
	/** Switch: six wired ports joined into one segment; the way to branch cables. */
	SWITCH("network_switch", NetworkRole.BRIDGE, List.of(InterfaceSpec.wired(), InterfaceSpec.wired(), InterfaceSpec.wired(),
			InterfaceSpec.wired(), InterfaceSpec.wired(), InterfaceSpec.wired())),
	/** Wireless access point: one wired uplink (every face) and a wireless network. */
	ACCESS_POINT("access_point", NetworkRole.BRIDGE, List.of(InterfaceSpec.wired(), InterfaceSpec.accessPoint())),
	/** Terminal: an endpoint with a wired port (every face) and a wireless client for when no cable is attached. */
	TERMINAL("terminal", NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wirelessClient()));

	private final String name;
	private final NetworkDevice device;
	private final DeviceType type;

	NetworkKind(String name, NetworkRole role, List<InterfaceSpec> interfaces) {
		this.name = name;
		this.device = new NetworkDevice() {
			@Override
			public NetworkRole role() {
				return role;
			}

			@Override
			public List<InterfaceSpec> interfaces() {
				return interfaces;
			}
		};
		DeviceType.Builder builder = DeviceType.builder(NamespacedId.of("nextech", name))
				.capability(NexTechCapabilities.NETWORK_DEVICE)
				.capability(NexTechCapabilities.DIAGNOSTICS);
		if (role == NetworkRole.ENDPOINT) {
			builder.capability(NexTechCapabilities.MESSAGE_RECEIVER).capability(NexTechCapabilities.NETWORK_SENDER);
		}
		this.type = builder.build();
	}

	/** @return the registry path */
	public String id() {
		return name;
	}

	/** @return the network declaration (stateless) */
	public NetworkDevice device() {
		return device;
	}

	/** @return the M1 device type */
	public DeviceType type() {
		return type;
	}

	/** @return the index of the access point interface, or -1 */
	public int accessPointInterface() {
		return this == ACCESS_POINT ? 1 : -1;
	}

	/** @return the index of the wireless client interface, or -1 */
	public int wirelessClientInterface() {
		return this == TERMINAL ? 1 : -1;
	}
}
