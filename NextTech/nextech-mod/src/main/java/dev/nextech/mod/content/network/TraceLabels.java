package dev.nextech.mod.content.network;

import dev.nextech.api.device.DeviceInfo;
import dev.nextech.mod.device.OwnerKey;

import java.util.UUID;

/**
 * How the Network Analyzer's energy trace names a device to an ordinary player (docs/BATTERY_BANKS.md
 * §16.1): the player's own and deliberately unowned devices with their coordinates, another player's
 * devices without them (as before), and devices whose ownership is unknown marked as such, without
 * coordinates. Operators inspect coordinates through {@code /nextech device ownership}.
 */
public final class TraceLabels {
	private TraceLabels() {
	}

	/**
	 * The label of a device in a trace.
	 *
	 * @param device the device
	 * @param player the tracing player
	 * @return the label
	 */
	public static String label(DeviceInfo device, UUID player) {
		String name = device.typeId().path().replace('_', ' ');
		OwnerKey key = OwnerKey.of(device);
		String at = name + " at " + device.location().x() + " " + device.location().y() + " " + device.location().z();
		return switch (key.state()) {
			case KNOWN_OWNER -> key.owner().equals(player) ? at : "another player's " + name;
			case KNOWN_UNOWNED -> at;
			case OWNERSHIP_UNKNOWN -> name + " (ownership unknown)";
		};
	}
}
