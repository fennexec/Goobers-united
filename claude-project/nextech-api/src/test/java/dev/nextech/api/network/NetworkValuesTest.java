package dev.nextech.api.network;

import dev.nextech.api.device.DeviceId;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetworkValuesTest {
	static final DeviceId A = new DeviceId(new UUID(0, 1));
	static final DeviceId B = new DeviceId(new UUID(0, 2));

	@Test
	void interfaceSpecsAndRefsValidate() {
		assertEquals(new InterfaceSpec(InterfaceKind.WIRED, 0), InterfaceSpec.wired());
		assertEquals(3, InterfaceSpec.accessPoint(3).lanGroup());
		assertEquals(InterfaceKind.WIRELESS_CLIENT, InterfaceSpec.wirelessClient().kind());
		assertThrows(IllegalArgumentException.class, () -> InterfaceSpec.wired(-1));
		assertThrows(IllegalArgumentException.class, () -> InterfaceSpec.wired(NetworkLimits.MAX_LAN_GROUPS));
		assertThrows(NullPointerException.class, () -> new InterfaceSpec(null, 0));
		assertThrows(IllegalArgumentException.class, () -> new InterfaceRef(A, NetworkLimits.MAX_INTERFACES));
		assertThrows(IllegalArgumentException.class, () -> new InterfaceRef(A, -1));
		List<InterfaceRef> refs = new ArrayList<>(List.of(new InterfaceRef(B, 0), new InterfaceRef(A, 2), new InterfaceRef(A, 1)));
		refs.sort(null);
		assertEquals(List.of(new InterfaceRef(A, 1), new InterfaceRef(A, 2), new InterfaceRef(B, 0)), refs);
		assertEquals(A + "/1", new InterfaceRef(A, 1).toString());
	}

	@Test
	void wirelessConfigValidates() {
		assertEquals(Optional.empty(), WirelessNetworkConfig.open("cafe").key());
		assertTrue(WirelessNetworkConfig.secured("home", "k").enabled());
		assertThrows(IllegalArgumentException.class, () -> WirelessNetworkConfig.open(""));
		assertThrows(IllegalArgumentException.class, () -> WirelessNetworkConfig.open("x".repeat(33)));
		WirelessNetworkConfig.open("x".repeat(32));
		assertThrows(IllegalArgumentException.class, () -> WirelessNetworkConfig.secured("n", ""));
		assertThrows(IllegalArgumentException.class, () -> WirelessNetworkConfig.secured("n", "k".repeat(65)));
		assertThrows(NullPointerException.class, () -> new WirelessNetworkConfig("n", null, true));
	}

	@Test
	void routeValuesValidate() {
		RouteHop hop = new RouteHop(A, new LanGroupRef(A, 0), new LanGroupRef(A, 1));
		RouteInfo routed = new RouteInfo(RouteStatus.ROUTED, List.of(hop));
		assertTrue(routed.reachable());
		assertEquals(1, routed.routerCount());
		assertTrue(RouteInfo.of(RouteStatus.DIRECT).reachable());
		assertEquals(0, RouteInfo.of(RouteStatus.DIRECT).routerCount());
		assertFalse(RouteInfo.of(RouteStatus.NO_ROUTE).reachable());
		assertFalse(RouteInfo.of(RouteStatus.HOP_LIMIT_EXCEEDED).reachable());
		assertThrows(IllegalArgumentException.class, () -> RouteInfo.of(RouteStatus.ROUTED), "ROUTED needs hops");
		assertThrows(IllegalArgumentException.class, () -> new RouteInfo(RouteStatus.NO_ROUTE, List.of(hop)), "hops only for ROUTED");
		assertThrows(IllegalArgumentException.class, () -> new RouteHop(A, new LanGroupRef(B, 0), new LanGroupRef(A, 1)));
		assertThrows(IllegalArgumentException.class, () -> new RouteHop(A, new LanGroupRef(A, 0), new LanGroupRef(B, 1)));
		assertThrows(NullPointerException.class, () -> new RouteInfo(null, List.of()));
	}

	@Test
	void viewsCopyTheirLists() {
		List<DeviceId> members = new ArrayList<>(List.of(A));
		NetworkInfo info = new NetworkInfo(members, List.of(), Optional.empty(), Optional.empty());
		members.add(B);
		assertEquals(List.of(A), info.devices());
		assertFalse(info.managed());
		assertTrue(new NetworkInfo(List.of(), List.of(new LanGroupRef(A, 0)), Optional.of(new LanGroupRef(A, 0)),
				Optional.of(Ipv4Subnet.parse("10.0.0.0/24"))).managed());
		assertThrows(UnsupportedOperationException.class, () -> info.devices().add(B));
	}
}
