package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.LanGroupInfo;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkInfo;
import dev.nextech.api.network.NetworkLimits;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.RouteHop;
import dev.nextech.api.network.RouteInfo;
import dev.nextech.api.network.RouteStatus;
import dev.nextech.api.network.Ipv4Address;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * An independent reference for routes, built only from the engine's public views. It computes
 * distances backwards from the destination network over a freshly built router graph, then walks
 * from the source taking the smallest router id, then the smallest egress group, that gets one step
 * closer. That is the definition of the engine's route (fewest routers, then lexicographically
 * smallest (router, egress group) sequence), reached by a different algorithm.
 */
final class ReferenceRoutes {
	private ReferenceRoutes() {
	}

	static RouteInfo route(NetworkEngine engine, List<DeviceId> routers, DeviceId source, DeviceId destination) {
		Optional<RouteInfo> problem = checkSource(engine, source);
		if (problem.isPresent()) {
			return problem.get();
		}
		Optional<NetworkDeviceInfo> to = engine.info(destination);
		if (to.isEmpty() || to.get().role() == NetworkRole.ROUTER) {
			return RouteInfo.of(RouteStatus.DESTINATION_NOT_FOUND);
		}
		if (!to.get().online() || !to.get().enabled()) {
			return RouteInfo.of(RouteStatus.DESTINATION_UNAVAILABLE);
		}
		return route(engine, routers, engine.networkOf(source).orElseThrow(), engine.networkOf(destination).orElseThrow(), false);
	}

	static RouteInfo route(NetworkEngine engine, List<DeviceId> routers, DeviceId source, Ipv4Address destination) {
		Optional<RouteInfo> problem = checkSource(engine, source);
		if (problem.isPresent()) {
			return problem.get();
		}
		Optional<LanGroupRef> owner = engine.subnetOwner(destination);
		if (owner.isEmpty()) {
			return RouteInfo.of(RouteStatus.DESTINATION_NOT_FOUND);
		}
		NetworkDeviceInfo router = engine.info(owner.get().router()).orElseThrow();
		if (!router.online() || !router.enabled()) {
			return RouteInfo.of(RouteStatus.DESTINATION_UNAVAILABLE);
		}
		return route(engine, routers, engine.networkOf(source).orElseThrow(), engine.networkOf(owner.get()).orElseThrow(), true);
	}

	private static Optional<RouteInfo> checkSource(NetworkEngine engine, DeviceId source) {
		Optional<NetworkDeviceInfo> from = engine.info(source);
		if (from.isEmpty() || from.get().role() == NetworkRole.ROUTER) {
			return Optional.of(RouteInfo.of(RouteStatus.SOURCE_NOT_FOUND));
		}
		if (!from.get().online() || !from.get().enabled()) {
			return Optional.of(RouteInfo.of(RouteStatus.SOURCE_UNAVAILABLE));
		}
		return Optional.empty();
	}

	private static RouteInfo route(NetworkEngine engine, List<DeviceId> routers, NetworkInfo source, NetworkInfo target, boolean byAddress) {
		if (source.equals(target)) {
			return RouteInfo.of(RouteStatus.DIRECT);
		}
		if (!source.managed()) {
			return RouteInfo.of(RouteStatus.SOURCE_UNMANAGED);
		}
		if (!byAddress && !target.managed()) {
			return RouteInfo.of(RouteStatus.DESTINATION_UNMANAGED);
		}
		// Fresh bipartite graph: network indexes, and usable routers with their groups by number.
		List<NetworkInfo> networks = engine.networks();
		Map<LanGroupRef, Integer> networkOfGroup = new HashMap<>();
		for (int i = 0; i < networks.size(); i++) {
			for (LanGroupRef g : networks.get(i).routerGroups()) {
				networkOfGroup.put(g, i);
			}
		}
		TreeMap<DeviceId, TreeMap<Integer, Integer>> routerNetworks = new TreeMap<>();
		for (DeviceId id : routers) {
			Optional<NetworkDeviceInfo> info = engine.info(id);
			if (info.isEmpty() || !info.get().online() || !info.get().enabled()) {
				continue;
			}
			TreeMap<Integer, Integer> groups = new TreeMap<>();
			for (LanGroupInfo g : info.get().lanGroups()) {
				groups.put(g.ref().group(), networkOfGroup.get(g.ref()));
			}
			routerNetworks.put(id, groups);
		}
		int from = networks.indexOf(source);
		int to = networks.indexOf(target);
		// Distances in routers, backwards from the target.
		int[] networkDistance = new int[networks.size()];
		java.util.Arrays.fill(networkDistance, -1);
		Map<DeviceId, Integer> routerDistance = new HashMap<>();
		networkDistance[to] = 0;
		ArrayDeque<Integer> queue = new ArrayDeque<>(List.of(to));
		while (!queue.isEmpty()) {
			int n = queue.poll();
			for (Map.Entry<DeviceId, TreeMap<Integer, Integer>> r : routerNetworks.entrySet()) {
				if (routerDistance.containsKey(r.getKey()) || !r.getValue().containsValue(n)) {
					continue;
				}
				routerDistance.put(r.getKey(), networkDistance[n] + 1);
				for (int m : r.getValue().values()) {
					if (networkDistance[m] < 0) {
						networkDistance[m] = networkDistance[n] + 1;
						queue.add(m);
					}
				}
			}
		}
		if (networkDistance[from] < 0) {
			return RouteInfo.of(RouteStatus.NO_ROUTE);
		}
		if (networkDistance[from] > NetworkLimits.MAX_ROUTER_HOPS) {
			return RouteInfo.of(RouteStatus.HOP_LIMIT_EXCEEDED);
		}
		List<RouteHop> hops = new ArrayList<>();
		int at = from;
		while (at != to) {
			int here = at;
			int need = networkDistance[here] - 1;
			DeviceId router = null;
			int ingress = -1;
			for (Map.Entry<DeviceId, TreeMap<Integer, Integer>> r : routerNetworks.entrySet()) {
				Integer d = routerDistance.get(r.getKey());
				if (d == null || d != networkDistance[here] || !r.getValue().containsValue(here)) {
					continue;
				}
				boolean onward = r.getValue().values().stream().anyMatch(m -> networkDistance[m] == need);
				if (onward) {
					router = r.getKey();
					for (Map.Entry<Integer, Integer> g : r.getValue().entrySet()) {
						if (g.getValue() == here) {
							ingress = g.getKey();
							break;
						}
					}
					break;
				}
			}
			int egress = -1;
			for (Map.Entry<Integer, Integer> g : routerNetworks.get(router).entrySet()) {
				if (networkDistance[g.getValue()] == need) {
					egress = g.getKey();
					break;
				}
			}
			hops.add(new RouteHop(router, new LanGroupRef(router, ingress), new LanGroupRef(router, egress)));
			at = routerNetworks.get(router).get(egress);
		}
		return new RouteInfo(RouteStatus.ROUTED, hops);
	}
}
