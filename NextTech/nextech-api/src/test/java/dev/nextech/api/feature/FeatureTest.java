package dev.nextech.api.feature;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.id.NamespacedId;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FeatureTest {
	@Test
	void theFiveForms() {
		Feature door = Feature.state("door", "open", "closed");
		assertTrue(door.readable() && door.observable() && !door.controllable());
		assertTrue(Feature.setting("lock", "open", "closed").controllable());
		Feature ring = Feature.command("ring", "short");
		assertTrue(ring.controllable() && !ring.readable() && !ring.observable());
		assertTrue(Feature.level("tank").readable());
		assertTrue(Feature.event("pressed").observable() && !Feature.event("pressed").readable());
		assertEquals("door lock", Feature.setting("door_lock", "open", "closed").label());
	}

	@Test
	void badDeclarationsAreRefused() {
		for (String id : List.of("", "Lock", "1lock", "lock:a", "a b", "x".repeat(21))) {
			assertThrows(IllegalArgumentException.class, () -> Feature.level(id), id);
		}
		assertThrows(IllegalArgumentException.class, () -> Feature.state("s", "one"), "one value is no state");
		assertThrows(IllegalArgumentException.class, () -> Feature.state("s", "a", "a"));
		assertThrows(IllegalArgumentException.class, () -> Feature.state("s", "a", "b,c"));
		assertThrows(IllegalArgumentException.class, () -> Feature.setting("s", "a", "b", "c", "d", "e"), "one row of buttons");
		assertEquals(5, Feature.state("s", "a", "b", "c", "d", "e").values().size());
		assertThrows(IllegalArgumentException.class, () -> Feature.command("c"));
		assertThrows(IllegalArgumentException.class, () -> new Feature("l", Feature.Kind.LEVEL, true, List.of()));
		assertThrows(IllegalArgumentException.class, () -> new Feature("c", Feature.Kind.COMMAND, false, List.of("go")));
	}

	@Test
	void aTypeDeclaresThemWithTheCapability() {
		DeviceType type = DeviceType.builder(NamespacedId.of("example", "door")).feature(Feature.level("a")).feature(Feature.event("b")).build();
		assertTrue(type.declares(NexTechCapabilities.FEATURES));
		assertEquals(List.of("a", "b"), type.features().stream().map(Feature::id).toList());
		assertTrue(type.feature("b").isPresent() && type.feature("c").isEmpty());
		assertFalse(DeviceType.builder(NamespacedId.of("example", "x")).build().declares(NexTechCapabilities.FEATURES));
		DeviceType.Builder twice = DeviceType.builder(NamespacedId.of("example", "y")).feature(Feature.level("a"));
		assertThrows(IllegalArgumentException.class, () -> twice.feature(Feature.event("a")));
		DeviceType.Builder many = DeviceType.builder(NamespacedId.of("example", "z"));
		for (int i = 0; i < Feature.MAX_FEATURES; i++) {
			many.feature(Feature.level("l" + i));
		}
		assertThrows(IllegalArgumentException.class, () -> many.feature(Feature.level("more")));
		assertEquals(FeatureResult.MAX_TEXT, FeatureResult.done("x".repeat(99)).text().length());
	}
}
