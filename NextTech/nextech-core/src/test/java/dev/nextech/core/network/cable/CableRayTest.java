package dev.nextech.core.network.cable;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The cable tool's ray (H2): which block positions a look ray passes through, in order. */
class CableRayTest {
	private static CablePos p(int x, int y, int z) {
		return new CablePos(x, y, z);
	}

	@Test
	void anAxisRayListsEveryBlockUpToTheReach() {
		assertEquals(List.of(p(0, 0, 0), p(1, 0, 0), p(2, 0, 0), p(3, 0, 0), p(4, 0, 0)), CableRay.walk(0.5, 0.5, 0.5, 1, 0, 0, 4.0));
		// a block entered exactly at the reach counts; one entered just past it does not
		assertEquals(5, CableRay.walk(0.5, 0.5, 0.5, 1, 0, 0, 3.5).size());
		assertEquals(4, CableRay.walk(0.5, 0.5, 0.5, 1, 0, 0, 3.49).size());
	}

	@Test
	void negativeDirectionsAndNegativeCoordinatesStepTheRightWay() {
		assertEquals(List.of(p(-1, 0, 0), p(-2, 0, 0), p(-3, 0, 0)), CableRay.walk(-0.5, 0.5, 0.5, -1, 0, 0, 2.0));
		assertEquals(List.of(p(0, 5, 0), p(0, 4, 0), p(0, 3, 0)), CableRay.walk(0.5, 5.5, 0.5, 0, -1, 0, 2.0));
		assertEquals(List.of(p(0, 0, -1), p(0, 0, -2)), CableRay.walk(0.5, 0.5, -0.5, 0, 0, -1, 1.0));
	}

	@Test
	void theDirectionNeedNotBeNormalised() {
		assertEquals(CableRay.walk(0.5, 0.5, 0.5, 1, 0, 0, 4.0), CableRay.walk(0.5, 0.5, 0.5, 20, 0, 0, 4.0));
	}

	@Test
	void aDiagonalRayVisitsFaceConnectedBlocksWithoutGaps() {
		List<CablePos> ray = CableRay.walk(0.2, 0.7, 0.4, 0.6, 0.3, -0.75, 5.0);
		assertEquals(p(0, 0, 0), ray.get(0));
		for (int i = 1; i < ray.size(); i++) {
			CablePos a = ray.get(i - 1);
			CablePos b = ray.get(i);
			int steps = Math.abs(a.x() - b.x()) + Math.abs(a.y() - b.y()) + Math.abs(a.z() - b.z());
			assertEquals(1, steps, "each step crosses exactly one face: " + a + " -> " + b);
		}
		assertEquals(ray.size(), new HashSet<>(ray).size(), "no block twice");
		// every listed block is really on the ray: sample the segment finely and compare
		HashSet<CablePos> sampled = new HashSet<>();
		double len = Math.sqrt(0.36 + 0.09 + 0.5625);
		for (int i = 0; i <= 50_000; i++) {
			double t = 5.0 * i / 50_000;
			sampled.add(p((int) Math.floor(0.2 + 0.6 / len * t), (int) Math.floor(0.7 + 0.3 / len * t), (int) Math.floor(0.4 - 0.75 / len * t)));
		}
		assertEquals(sampled, new HashSet<>(ray));
	}

	@Test
	void aZeroOrBrokenDirectionListsOnlyTheStart() {
		assertEquals(List.of(p(3, 4, 5)), CableRay.walk(3.5, 4.5, 5.5, 0, 0, 0, 4.0));
		assertEquals(List.of(p(3, 4, 5)), CableRay.walk(3.5, 4.5, 5.5, Double.NaN, 0, 1, 4.0));
		assertEquals(List.of(p(3, 4, 5)), CableRay.walk(3.5, 4.5, 5.5, 1, 0, 0, 0));
		assertTrue(CableRay.walk(3.5, 4.5, 5.5, 1, 0, 0, Double.NaN).size() == 1);
	}
}
