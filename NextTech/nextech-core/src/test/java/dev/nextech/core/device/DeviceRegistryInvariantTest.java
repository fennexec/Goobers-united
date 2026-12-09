package dev.nextech.core.device;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.device.OrphanReason;
import dev.nextech.api.id.NamespacedId;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.RepetitionInfo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Drives the registry with random but reproducible operation sequences and checks its
 * structural invariants after every step.
 */
class DeviceRegistryInvariantTest {
	static final NamespacedId TYPE = NamespacedId.of("nextech", "t");
	static final NamespacedId[] DIMS = {NamespacedId.of("minecraft", "overworld"), NamespacedId.of("minecraft", "the_end")};

	@RepeatedTest(50)
	void randomOperationsPreserveInvariants(RepetitionInfo info) {
		Random random = new Random(info.getCurrentRepetition() * 7919L);
		long[] uuidCounter = {0};
		DeviceRegistry registry = new DeviceRegistry(() -> new UUID(random.nextInt(4), ++uuidCounter[0]), () -> 0, e -> { });
		List<DeviceId> known = new ArrayList<>();

		for (int step = 0; step < 400; step++) {
			DeviceLocation loc = new DeviceLocation(DIMS[random.nextInt(2)], random.nextInt(40), 64, random.nextInt(40));
			DeviceId someId = known.isEmpty() || random.nextInt(5) == 0
					? new DeviceId(new UUID(99, random.nextInt(10)))
					: known.get(random.nextInt(known.size()));
			switch (random.nextInt(8)) {
				case 0, 1 -> known.add(registry.reconcileHost(new HostReport(null, TYPE, loc, null)).record().id());
				case 2 -> known.add(registry.reconcileHost(new HostReport(someId, TYPE, loc, null)).record().id());
				case 3 -> registry.get(someId).ifPresent(r -> registry.markDormant(someId, r.location()));
				case 4 -> registry.get(someId).ifPresent(r -> registry.remove(someId, r.location()));
				case 5 -> registry.markOrphaned(someId, OrphanReason.HOST_LOST);
				case 6 -> registry.relocate(someId, loc);
				default -> {
					ChunkKey chunk = ChunkKey.of(loc);
					Set<DeviceId> present = new HashSet<>();
					for (DeviceRecord r : registry.recordsIn(chunk)) {
						if (random.nextBoolean()) {
							present.add(r.id());
						}
					}
					registry.reconcileChunk(chunk, present);
				}
			}
			assertInvariants(registry);
		}
	}

	static void assertInvariants(DeviceRegistry registry) {
		Map<DeviceLocation, DeviceId> occupants = new HashMap<>();
		int total = 0;
		for (DeviceRecord r : registry.snapshot()) {
			total++;
			assertEquals(r, registry.get(r.id()).orElseThrow());
			assertTrue(registry.recordsIn(ChunkKey.of(r.location())).contains(r), "chunk index missing " + r);
			if (r.status() != DeviceStatus.ORPHANED) {
				DeviceId previous = occupants.put(r.location(), r.id());
				assertEquals(null, previous, "two non-orphan records at " + r.location());
				assertEquals(r.id(), registry.getAt(r.location()).orElseThrow().id());
			}
		}
		assertEquals(total, registry.size());
		assertEquals(total, registry.count(DeviceStatus.ACTIVE) + registry.count(DeviceStatus.DORMANT) + registry.count(DeviceStatus.ORPHANED));
	}
}
