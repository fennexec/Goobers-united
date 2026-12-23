package dev.nextech.mod.content.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.device.DeviceRecord;
import dev.nextech.core.device.OwnershipState;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** The analyzer trace as an ordinary player sees it (docs/BATTERY_BANKS.md §16.1). */
class TraceLabelsTest {
	static final DeviceLocation AT = new DeviceLocation(NamespacedId.of("minecraft", "overworld"), 123, 45, -678);
	static final UUID ME = new UUID(0, 1);
	static final UUID OTHER = new UUID(0, 2);

	static DeviceRecord rec(OwnershipState state, UUID owner) {
		return new DeviceRecord(new DeviceId(new UUID(1, 1)), NamespacedId.of("nextech", "copper_cable"), AT, owner, state, DeviceStatus.ACTIVE, null, 1, 1);
	}

	@Test
	void ownDevicesAndUnownedDevicesShowCoordinates() {
		assertEquals("copper cable at 123 45 -678", TraceLabels.label(rec(OwnershipState.KNOWN_OWNER, ME), ME));
		assertEquals("copper cable at 123 45 -678", TraceLabels.label(rec(OwnershipState.KNOWN_UNOWNED, null), ME));
	}

	@Test
	void anotherPlayersDeviceKeepsItsExistingLabel() {
		assertEquals("another player's copper cable", TraceLabels.label(rec(OwnershipState.KNOWN_OWNER, OTHER), ME));
	}

	@Test
	void unknownDevicesAreMarkedAndHaveNoCoordinates() {
		String label = TraceLabels.label(rec(OwnershipState.OWNERSHIP_UNKNOWN, null), ME);
		assertEquals("copper cable (ownership unknown)", label);
		for (String part : new String[] {"123", "45", "-678", " at "}) {
			assertFalse(label.contains(part), "no coordinates: " + label);
		}
	}
}
