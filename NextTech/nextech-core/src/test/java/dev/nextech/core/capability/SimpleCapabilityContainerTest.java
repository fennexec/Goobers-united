package dev.nextech.core.capability;

import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.capability.CapabilityKey;
import dev.nextech.api.capability.DeviceDiagnostics;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.id.NamespacedId;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimpleCapabilityContainerTest {
	interface Other {
	}

	static final CapabilityKey<Other> OTHER = CapabilityKey.of(NamespacedId.of("x", "other"), Other.class);

	@Test
	void exposesOnlyDeclaredCapabilities() {
		DeviceType type = DeviceType.builder(NamespacedId.of("x", "t")).capability(NexTechCapabilities.DIAGNOSTICS).build();
		DeviceDiagnostics diag = sink -> sink.accept("k", "v");
		CapabilityContainer c = SimpleCapabilityContainer.builder(type).add(NexTechCapabilities.DIAGNOSTICS, diag).build();
		assertSame(diag, c.get(NexTechCapabilities.DIAGNOSTICS).orElseThrow());
		assertTrue(c.get(OTHER).isEmpty());
		assertEquals(Set.of(NexTechCapabilities.DIAGNOSTICS), c.keys());

		assertThrows(IllegalArgumentException.class, () -> SimpleCapabilityContainer.builder(type).add(OTHER, new Other() { }));
		assertThrows(IllegalArgumentException.class, () -> SimpleCapabilityContainer.builder(type)
				.add(NexTechCapabilities.DIAGNOSTICS, diag).add(NexTechCapabilities.DIAGNOSTICS, diag));
		assertSame(CapabilityContainer.EMPTY, SimpleCapabilityContainer.builder(type).build());
	}

	@Test
	void keysMustBeInterfacesAndCompareById() {
		assertThrows(IllegalArgumentException.class, () -> CapabilityKey.of(NamespacedId.of("x", "s"), String.class));
		assertEquals(OTHER, CapabilityKey.of(NamespacedId.of("x", "other"), Other.class));
	}
}
