package dev.nextech.api.network;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Read-only view of one interface.
 *
 * @param ref         the interface
 * @param kind        its kind
 * @param lanGroup    its LAN group (always 0 on non-routers)
 * @param enabled     whether the interface is enabled
 * @param up          whether it is usable (device online and enabled, interface enabled) and has
 *                    at least one active link
 * @param links       the configured peers: the other end of the cable, the access point a client is
 *                    associated with (remembered), or the clients of an access point; sorted
 * @param activeLinks the subset of {@code links} that currently carries traffic
 * @param wireless    the hosted wireless network, for an access point that has one
 */
public record InterfaceInfo(InterfaceRef ref, InterfaceKind kind, int lanGroup, boolean enabled, boolean up,
		List<InterfaceRef> links, List<InterfaceRef> activeLinks, Optional<WirelessNetworkConfig> wireless) {

	/**
	 * Validates the view and copies the lists.
	 *
	 * @throws NullPointerException if any component is null
	 */
	public InterfaceInfo {
		Objects.requireNonNull(ref, "ref");
		Objects.requireNonNull(kind, "kind");
		links = List.copyOf(links);
		activeLinks = List.copyOf(activeLinks);
		Objects.requireNonNull(wireless, "wireless");
	}
}
