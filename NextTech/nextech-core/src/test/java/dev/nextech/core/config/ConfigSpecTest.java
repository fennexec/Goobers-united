package dev.nextech.core.config;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigSpecTest {
	final ConfigSpec.Builder builder = ConfigSpec.builder(1);
	final ConfigValue<Boolean> flag = builder.add(ConfigValue.bool("debug.flag", false, "a flag"));
	final ConfigValue<Integer> budget = builder.add(ConfigValue.intRange("perf.budget", 64, 1, 1024, "a budget"));
	final ConfigSpec spec = builder.build();

	@Test
	void missingValuesUseDefaults() {
		ConfigSpec.Snapshot s = spec.load(Map.of());
		assertEquals(false, s.get(flag));
		assertEquals(64, s.get(budget));
		assertTrue(s.problems().isEmpty());
	}

	@Test
	void validValuesAreLoadedIncludingJsonDoubles() {
		ConfigSpec.Snapshot s = spec.load(Map.of("debug.flag", true, "perf.budget", 128.0));
		assertEquals(true, s.get(flag));
		assertEquals(128, s.get(budget));
	}

	@Test
	void invalidValuesFallBackAndAreReported() {
		ConfigSpec.Snapshot s = spec.load(Map.of("debug.flag", "yes", "perf.budget", 5000));
		assertEquals(false, s.get(flag));
		assertEquals(64, s.get(budget));
		assertEquals(2, s.problems().size());
		assertEquals(64, spec.load(Map.of("perf.budget", 1.5)).get(budget));
	}

	@Test
	void unknownKeysArePreserved() {
		ConfigSpec.Snapshot s = spec.load(Map.of("future.key", "keep me"));
		assertEquals(Map.of("future.key", "keep me"), s.unknown());
	}

	@Test
	void invalidDefaultsAndDuplicateKeysAreRejected() {
		assertThrows(IllegalArgumentException.class, () -> ConfigValue.intRange("x", 0, 1, 2, ""));
		ConfigSpec.Builder b = ConfigSpec.builder(1);
		b.add(ConfigValue.bool("k", true, ""));
		assertThrows(IllegalArgumentException.class, () -> b.add(ConfigValue.bool("k", true, "")));
	}
}
