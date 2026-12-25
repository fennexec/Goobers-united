package dev.nextech.mod.content.energy;

import dev.nextech.mod.content.energy.GeneratorStarter.Pull;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeneratorStarterTest {
	/** The first moment the needle is in the middle of the zone. */
	private static float right(GeneratorStarter g, int size) {
		float middle = g.zone() + GeneratorStarter.zoneWidth(size, g.done()) / 2f;
		return middle / GeneratorStarter.TRACK * GeneratorStarter.sweep(size, g.done());
	}

	@Test
	void goodPullsStartIt() {
		for (int size : new int[] {2, 4}) {
			GeneratorStarter g = new GeneratorStarter(size, n -> n - 1); // the zone as far right as it goes
			for (int i = 1; i < GeneratorStarter.pulls(size); i++) {
				float t = right(g, size);
				assertEquals(Pull.GOOD, g.pull(t, (long) t));
				assertEquals(i, g.done());
			}
			float t = right(g, size);
			assertEquals(Pull.STARTED, g.pull(t, (long) t));
		}
	}

	@Test
	void aBadPullCostsOneGoodOne() {
		GeneratorStarter g = new GeneratorStarter(4, n -> 0);
		for (int i = 0; i < 2; i++) {
			g.pull(right(g, 4), (long) right(g, 4));
		}
		assertEquals(Pull.BAD, g.pull(0, 0));
		assertEquals(1, g.done());
		g.pull(0, 0);
		assertEquals(Pull.BAD, g.pull(0, 0));
		assertEquals(0, g.done());
	}

	@Test
	void theMomentThePlayerSawCountsOnlyWhileItIsRecent() {
		GeneratorStarter g = new GeneratorStarter(2, n -> 0);
		float t = right(g, 2);
		assertEquals(Pull.GOOD, g.pull(t, (long) t + 8), "a slow connection");
		t = right(g, 2);
		assertEquals(Pull.BAD, g.pull(t, 0), "a moment that has not come yet");
		t = right(g, 2);
		assertEquals(Pull.BAD, g.pull(t, 2L * GeneratorStarter.sweep(2, 0)), "a moment long gone: the needle is back at 0");
	}

	@Test
	void theNeedleSwingsAndTheZoneStaysOnTheBar() {
		int sweep = GeneratorStarter.sweep(2, 0);
		assertEquals(0, GeneratorStarter.needle(2, 0, 0));
		assertEquals(GeneratorStarter.TRACK, GeneratorStarter.needle(2, 0, sweep));
		assertEquals(0, GeneratorStarter.needle(2, 0, 2 * sweep));
		for (int size : new int[] {2, 4}) {
			for (int done = 0; done < GeneratorStarter.pulls(size); done++) {
				assertTrue(GeneratorStarter.zoneWidth(size, done) >= 15 && GeneratorStarter.sweep(size, done) >= 15, "playable");
			}
		}
	}
}
