package dev.nextech.api.network;

import dev.nextech.api.device.DeviceId;

import java.util.Objects;

/**
 * One LAN group of one router: the router's device id and the group number.
 *
 * @param router the router's device id
 * @param group  the group number, 0 to {@link NetworkLimits#MAX_LAN_GROUPS} − 1
 */
public record LanGroupRef(DeviceId router, int group) implements Comparable<LanGroupRef> {

	/**
	 * Validates the reference.
	 *
	 * @throws NullPointerException     if {@code router} is null
	 * @throws IllegalArgumentException if the group number is out of range
	 */
	public LanGroupRef {
		Objects.requireNonNull(router, "router");
		if (group < 0 || group >= NetworkLimits.MAX_LAN_GROUPS) {
			throw new IllegalArgumentException("LAN group out of range: " + group);
		}
	}

	@Override
	public int compareTo(LanGroupRef other) {
		int c = router.compareTo(other.router);
		return c != 0 ? c : Integer.compare(group, other.group);
	}

	@Override
	public String toString() {
		return router + "#" + group;
	}
}
