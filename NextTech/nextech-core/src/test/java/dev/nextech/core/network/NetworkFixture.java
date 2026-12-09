package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceInfo;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.Ipv4Subnet;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkRole;
import org.junit.jupiter.api.AfterEach;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static dev.nextech.api.network.NetworkConfigResult.OK;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Shared helpers: devices are registered online, routers and switches have 16 wired ports. */
abstract class NetworkFixture {
	static final int PORTS = 16;

	/** Replaced (before any device is added) by tests that need other limits. */
	NetworkEngine engine = new NetworkEngine();

	static DeviceId id(int n) {
		return new DeviceId(new UUID(0x4E4554L, n));
	}

	static Ipv4Address ip(String text) {
		return Ipv4Address.parse(text);
	}

	static Ipv4Subnet net(String text) {
		return Ipv4Subnet.parse(text);
	}

	static LanGroupRef g0(DeviceId router) {
		return new LanGroupRef(router, 0);
	}

	static InterfaceRef port(DeviceId device, int index) {
		return new InterfaceRef(device, index);
	}

	static List<InterfaceSpec> wiredPorts(int count, int lanGroup) {
		List<InterfaceSpec> specs = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			specs.add(InterfaceSpec.wired(lanGroup));
		}
		return specs;
	}

	DeviceId add(int n, NetworkRole role, List<InterfaceSpec> interfaces) {
		assertEquals(OK, engine.register(id(n), role, interfaces));
		assertEquals(OK, engine.setOnline(id(n), true));
		return id(n);
	}

	DeviceId router(int n) {
		return add(n, NetworkRole.ROUTER, wiredPorts(PORTS, 0));
	}

	DeviceId bridge(int n) {
		return add(n, NetworkRole.BRIDGE, wiredPorts(PORTS, 0));
	}

	DeviceId endpoint(int n) {
		return add(n, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired()));
	}

	NetworkDeviceInfo info(DeviceId id) {
		return engine.info(id).orElseThrow();
	}

	Optional<Ipv4Address> addr(DeviceId id) {
		return info(id).address();
	}

	/** Returns the lowest wired interface of a device without a cable. */
	InterfaceRef freePort(DeviceId device) {
		for (InterfaceInfo i : info(device).interfaces()) {
			if (i.kind() == dev.nextech.api.network.InterfaceKind.WIRED && i.links().isEmpty()) {
				return i.ref();
			}
		}
		throw new AssertionError("no free port on " + device);
	}

	/** Cables the device's first free port to the hub's first free port. */
	void plug(DeviceId device, DeviceId hub) {
		assertEquals(OK, engine.connect(freePort(device), freePort(hub)));
	}

	/** Removes the cable on the device's interface 0. */
	void unplug(DeviceId device) {
		assertEquals(OK, engine.disconnect(port(device, 0)));
	}

	@AfterEach
	void invariantsHold() {
		engine.verify();
	}
}
