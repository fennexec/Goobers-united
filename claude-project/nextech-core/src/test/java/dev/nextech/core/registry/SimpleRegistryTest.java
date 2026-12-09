package dev.nextech.core.registry;

import dev.nextech.api.device.DeviceType;
import dev.nextech.api.id.NamespacedId;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimpleRegistryTest {
	@Test
	void registersLooksUpAndFreezes() {
		SimpleRegistry<DeviceType> r = new SimpleRegistry<>("types");
		DeviceType a = r.register(DeviceType.builder(NamespacedId.of("x", "a")).build());
		DeviceType b = r.register(DeviceType.builder(NamespacedId.of("x", "b")).build());
		assertEquals(a, r.get(NamespacedId.of("x", "a")).orElseThrow());
		assertEquals(List.of(a, b), List.copyOf(r.entries()));
		assertThrows(IllegalArgumentException.class, () -> r.register(DeviceType.builder(NamespacedId.of("x", "a")).build()));
		r.freeze();
		assertTrue(r.isFrozen());
		assertThrows(IllegalStateException.class, () -> r.register(DeviceType.builder(NamespacedId.of("x", "c")).build()));
		assertTrue(r.contains(NamespacedId.of("x", "b")));
	}
}
