package dev.nextech.api.device;

import java.util.Objects;
import java.util.UUID;

/**
 * The persistent, globally unique identity of one physical device.
 *
 * <p>A device keeps its id for its whole life: across chunk unloads, server restarts and
 * explicit relocations, including moves to another dimension. A copy of a device (for
 * example made with {@code /clone}) gets a <em>new</em> id. See {@code docs/DEVICE_API.md}.
 *
 * @param uuid the underlying UUID
 */
public record DeviceId(UUID uuid) implements Comparable<DeviceId> {

	/**
	 * Validates the UUID.
	 *
	 * @throws NullPointerException if {@code uuid} is null
	 */
	public DeviceId {
		Objects.requireNonNull(uuid, "uuid");
	}

	/**
	 * Parses the standard UUID string form.
	 *
	 * @param text the text
	 * @return the id
	 * @throws IllegalArgumentException if the text is not a UUID
	 */
	public static DeviceId parse(String text) {
		return new DeviceId(UUID.fromString(text));
	}

	@Override
	public int compareTo(DeviceId other) {
		return uuid.compareTo(other.uuid);
	}

	@Override
	public String toString() {
		return uuid.toString();
	}
}
