package dev.nextech.core.network.cable;

import dev.nextech.core.network.cable.CableRouter.Outcome;
import dev.nextech.core.network.cable.CableRouter.Route;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static dev.nextech.core.network.cable.CableRouter.BLOCKED;
import static dev.nextech.core.network.cable.CableRouter.HIDDEN;
import static dev.nextech.core.network.cable.CableRouter.OPEN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The way a cable takes between two ends. */
final class CableRouterTest {
	private static CablePos at(int x, int y, int z) {
		return new CablePos(x, y, z);
	}

	/** A floor at y = 0 and below, air above. */
	private static int floor(CablePos p) {
		return p.y() <= 0 ? HIDDEN : OPEN;
	}

	private static void connected(List<CablePos> cells) {
		for (int i = 1; i < cells.size(); i++) {
			CableFace.between(cells.get(i - 1), cells.get(i)); // throws if they do not touch
		}
		assertEquals(cells.size(), Set.copyOf(cells).size(), "no cell twice");
	}

	@Test
	void aShortGapStaysInTheOpenAndALongOneDivesIntoTheFloor() {
		Route near = CableRouter.find(List.of(at(1, 1, 0), at(0, 0, 0)), List.of(at(1, 1, 0), at(2, 0, 0)), CableRouterTest::floor, 256);
		assertEquals(List.of(at(1, 1, 0)), near.cells());
		// machines at x 0 and 10 on the floor, open on the facing side and below
		Route far = CableRouter.find(List.of(at(1, 1, 0), at(0, 0, 0)), List.of(at(9, 1, 0), at(10, 0, 0)), CableRouterTest::floor, 256);
		assertEquals(11, far.cells().size());
		assertTrue(far.cells().stream().allMatch(p -> p.y() == 0 && p.z() == 0), "straight through the floor: " + far.cells());
	}

	@Test
	void goesAroundWhatIsBlockedAndKeepsStraight() {
		Route route = CableRouter.find(List.of(at(0, 0, 0)), List.of(at(8, 0, 0)), p -> p.x() == 4 && p.z() > -3 && p.z() < 6 ? BLOCKED
				: p.y() == 0 ? HIDDEN : BLOCKED, 256);
		assertEquals(Outcome.FOUND, route.outcome());
		connected(route.cells());
		assertEquals(15, route.cells().size(), "the shortest detour, by z = -3");
		int bends = 0;
		for (int i = 2; i < route.cells().size(); i++) {
			bends += CableFace.between(route.cells().get(i - 2), route.cells().get(i - 1))
					== CableFace.between(route.cells().get(i - 1), route.cells().get(i)) ? 0 : 1;
		}
		assertTrue(bends <= 4, "few bends: " + route.cells());
	}

	@Test
	void saysWhyThereIsNoRoute() {
		assertEquals(Outcome.NO_WAY, CableRouter.find(List.of(at(0, 0, 0)), List.of(at(5, 0, 0)), p -> p.x() > 2 || p.x() < -2
				|| Math.abs(p.y()) + Math.abs(p.z()) > 2 ? BLOCKED : OPEN, 256).outcome());
		assertEquals(Outcome.NO_WAY, CableRouter.find(List.of(), List.of(at(5, 0, 0)), p -> OPEN, 256).outcome());
		assertEquals(Outcome.TOO_FAR, CableRouter.find(List.of(at(0, 0, 0)), List.of(at(100_000, 0, 0)), p -> OPEN, 256).outcome());
		assertEquals(Outcome.TOO_FAR, CableRouter.find(List.of(at(0, 0, 0)), List.of(at(5, 0, 0)), p -> p.y() == 0 && p.z() == 0 ? OPEN : BLOCKED, 4).outcome());
	}

	@Test
	void isDeterministicAndAsksOncePerPosition() {
		java.util.Map<CablePos, Integer> asked = new java.util.HashMap<>();
		CableRouter.Ground ground = p -> {
			asked.merge(p, 1, Integer::sum);
			return Math.floorMod(p.x() * 31 + p.y() * 17 + p.z() * 7, 5) == 0 ? BLOCKED : floor(p);
		};
		Route first = CableRouter.find(List.of(at(1, 1, 0)), List.of(at(12, 4, 9)), ground, 256);
		assertEquals(Outcome.FOUND, first.outcome());
		connected(first.cells());
		assertTrue(asked.values().stream().allMatch(n -> n == 1));
		assertEquals(first, CableRouter.find(List.of(at(1, 1, 0)), List.of(at(12, 4, 9)), ground, 256));
	}
}
