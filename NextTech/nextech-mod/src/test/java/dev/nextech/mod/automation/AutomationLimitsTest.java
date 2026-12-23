package dev.nextech.mod.automation;

import dev.nextech.api.device.DeviceId;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AutomationLimitsTest {
	private static PendingAction waiting(long seq, UUID owner) {
		return new PendingAction(seq, UUID.randomUUID(), owner, 10, 20, new DeviceId(new UUID(1, 1)), Optional.empty(), 0, 10);
	}

	@Test
	void theOwnersLimitThenTheWorldsHold() {
		UUID alex = new UUID(1, 2);
		UUID sam = new UUID(3, 4);
		List<PendingAction> list = new ArrayList<>();
		for (int i = 0; i < Automations.MAX_PENDING_PER_OWNER - 1; i++) {
			list.add(waiting(i, alex));
		}
		assertNull(Automations.limitProblem(list, alex, Automations.MAX_PENDING, Automations.MAX_PENDING_PER_OWNER), "one below: allowed");
		list.add(waiting(1000, alex));
		assertEquals("skipped: its owner has 64 delayed actions waiting",
				Automations.limitProblem(list, alex, Automations.MAX_PENDING, Automations.MAX_PENDING_PER_OWNER));
		assertNull(Automations.limitProblem(list, sam, Automations.MAX_PENDING, Automations.MAX_PENDING_PER_OWNER), "another owner is not limited by it");
		// the world: 1,024 in all, from many owners
		List<PendingAction> world = new ArrayList<>();
		for (int i = 0; i < Automations.MAX_PENDING; i++) {
			world.add(waiting(i, new UUID(100, i / 10)));
		}
		assertEquals("skipped: too many delayed actions waiting (1024)",
				Automations.limitProblem(world, sam, Automations.MAX_PENDING, Automations.MAX_PENDING_PER_OWNER));
		world.removeLast();
		assertNull(Automations.limitProblem(world, sam, Automations.MAX_PENDING, Automations.MAX_PENDING_PER_OWNER), "one below the world limit");
	}
}
