package dev.nextech.core.device;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;

import java.util.Objects;
import java.util.UUID;

/**
 * The placement claim a host saves when a real player places it through an item
 * (docs/BATTERY_BANKS.md §8.3): who placed it, where, and when (overworld game time). After the
 * first bind it also names the device id it belongs to. It is kept until the ownership snapshot is
 * confirmed on disk.
 *
 * @param owner    the placing player
 * @param location where the host was placed
 * @param placedAt overworld game time of the placement, {@code >= 0}
 * @param id       the device id it belongs to, or {@code null} before the first bind
 */
public record PlacementClaim(UUID owner, DeviceLocation location, long placedAt, DeviceId id) {
	/** Trust window in ticks: a claim is trusted only if {@code 0 <= now - placedAt <= TRUST_WINDOW}. */
	public static final long TRUST_WINDOW = 72_000;

	/**
	 * Validates the claim.
	 *
	 * @throws IllegalArgumentException if a field is missing or the time is negative
	 */
	public PlacementClaim {
		Objects.requireNonNull(owner, "owner");
		Objects.requireNonNull(location, "location");
		if (placedAt < 0) {
			throw new IllegalArgumentException("placedAt must be >= 0: " + placedAt);
		}
	}

	/**
	 * Returns the claim bound to a device id.
	 *
	 * @param deviceId the id
	 * @return the copy
	 */
	public PlacementClaim boundTo(DeviceId deviceId) {
		return new PlacementClaim(owner, location, placedAt, Objects.requireNonNull(deviceId, "deviceId"));
	}

	/**
	 * Whether the claim's age is inside the strict trust window. A claim dated in the future is
	 * never inside it; a negative clock is never trusted.
	 *
	 * @param now overworld game time
	 * @return {@code true} if {@code 0 <= now - placedAt <= TRUST_WINDOW}
	 */
	public boolean withinWindow(long now) {
		if (now < 0) {
			return false;
		}
		long age = now - placedAt;
		return age >= 0 && age <= TRUST_WINDOW;
	}

	/**
	 * Why the claim may not be trusted at a repair of {@code hostId} at {@code hostLocation}, or
	 * {@code null} if it may (§8.3 rule 5). The caller checks for a removal tombstone first.
	 *
	 * @param hostId       the id the host holds
	 * @param hostLocation where the host is
	 * @param now          overworld game time
	 * @return the failed condition, or {@code null}
	 */
	public String untrustedReason(DeviceId hostId, DeviceLocation hostLocation, long now) {
		if (id == null) {
			return "claim has no device id";
		}
		if (!id.equals(hostId)) {
			return "claim belongs to device " + id;
		}
		if (!location.equals(hostLocation)) {
			return "claim position " + location + " differs from host position " + hostLocation;
		}
		if (!withinWindow(now)) {
			return "claim time " + placedAt + " outside the trust window at " + now;
		}
		return null;
	}
}
