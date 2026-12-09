package dev.nextech.core.data;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MigrationChainTest {

	static MigrationChain<Map<String, Object>> chain() {
		return MigrationChain.<Map<String, Object>>builder("test", 3)
				.add(new Migration<>(1, "rename a->b", m -> {
					Map<String, Object> copy = new HashMap<>(m);
					copy.put("b", copy.remove("a"));
					return copy;
				}))
				.add(new Migration<>(2, "add c", m -> {
					Map<String, Object> copy = new HashMap<>(m);
					copy.put("c", 1);
					return copy;
				}))
				.build();
	}

	@Test
	void appliesStepsInOrderFromAnySupportedVersion() throws MigrationException {
		MigrationChain.Result<Map<String, Object>> r = chain().migrate(Map.of("a", "x"), 1);
		assertEquals(Map.of("b", "x", "c", 1), r.data());
		assertEquals(2, r.applied().size());
		assertTrue(r.migrated());
		assertEquals(Map.of("b", "y", "c", 1), chain().migrate(Map.of("b", "y"), 2).data());
	}

	@Test
	void currentVersionIsUnchanged() throws MigrationException {
		Map<String, Object> data = Map.of("k", 1);
		MigrationChain.Result<Map<String, Object>> r = chain().migrate(data, 3);
		assertFalse(r.migrated());
		assertEquals(data, r.data());
	}

	@Test
	void futureAndTooOldVersionsAreRejected() {
		MigrationException future = assertThrows(MigrationException.class, () -> chain().migrate(Map.of(), 4));
		assertEquals(MigrationException.Kind.FUTURE_VERSION, future.kind());
		MigrationException old = assertThrows(MigrationException.class, () -> chain().migrate(Map.of(), 0));
		assertEquals(MigrationException.Kind.UNSUPPORTED_VERSION, old.kind());
	}

	@Test
	void failingStepIsReportedWithContext() {
		MigrationChain<String> c = MigrationChain.<String>builder("s", 2)
				.add(new Migration<>(1, "boom", s -> {
					throw new IllegalStateException("bad");
				}))
				.build();
		MigrationException e = assertThrows(MigrationException.class, () -> c.migrate("x", 1));
		assertEquals(MigrationException.Kind.STEP_FAILED, e.kind());
		assertTrue(e.getMessage().contains("1->2"));
	}

	@Test
	void gapsDuplicatesAndOvershootAreRejectedAtBuildTime() {
		assertThrows(IllegalStateException.class, () -> MigrationChain.<String>builder("g", 3)
				.add(new Migration<>(1, "a", s -> s)).build());
		assertThrows(IllegalArgumentException.class, () -> MigrationChain.<String>builder("d", 3)
				.add(new Migration<>(1, "a", s -> s)).add(new Migration<>(1, "b", s -> s)));
		assertThrows(IllegalArgumentException.class, () -> MigrationChain.<String>builder("o", 2)
				.add(new Migration<>(2, "a", s -> s)));
		assertEquals(1, MigrationChain.<String>builder("empty", 1).build().oldestVersion());
	}
}
