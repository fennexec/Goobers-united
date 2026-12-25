package dev.grimm.tides.lifesteal;

import com.mojang.serialization.JsonOps;
import dev.grimm.tides.config.TidesConfig;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static dev.grimm.tides.lifesteal.LifestealRules.Outcome.*;
import static org.junit.jupiter.api.Assertions.*;

class LifestealRulesTest {

	private final TidesConfig.Lifesteal rules = new TidesConfig.Lifesteal();

	/** An ordinary kill, with one thing changed at a time. */
	private static LifestealRules.Kill kill(int victim, int killer, boolean allies, boolean sameAddress,
			int played, boolean pair, int losses, int gains) {
		return new LifestealRules.Kill(victim, killer, allies, sameAddress, played, pair, losses, gains);
	}

	private LifestealRules.Outcome judge(LifestealRules.Kill kill) {
		return LifestealRules.judge(kill, rules);
	}

	@Test
	void releaseDefaults() {
		assertEquals(10, rules.startHearts);
		assertEquals(5, rules.minHearts);
		assertEquals(20, rules.maxHearts);
	}

	@Test
	void anOrdinaryKillSteals() {
		assertEquals(STEAL, judge(kill(10, 10, false, false, 500, false, 0, 0)));
		assertEquals(STEAL, judge(kill(6, 14, false, false, 500, false, 1, 2)), "last step to each limit");
	}

	@Test
	void eachProtectionStopsTheTransfer() {
		assertEquals(ALLIES, judge(kill(10, 10, true, false, 500, false, 0, 0)));
		assertEquals(SAME_ADDRESS, judge(kill(10, 10, false, true, 500, false, 0, 0)));
		assertEquals(NEW_PLAYER, judge(kill(10, 10, false, false, 119, false, 0, 0)));
		assertEquals(VICTIM_AT_MINIMUM, judge(kill(5, 10, false, false, 500, false, 0, 0)));
		assertEquals(SAME_PAIR, judge(kill(10, 10, false, false, 500, true, 0, 0)));
		assertEquals(VICTIM_LIMIT, judge(kill(10, 10, false, false, 500, false, 2, 0)));
		assertEquals(KILLER_LIMIT, judge(kill(10, 10, false, false, 500, false, 0, 3)));
	}

	@Test
	void aFullKillerGetsNothingButTheHeartStillFalls() {
		assertEquals(DROP, judge(kill(10, 20, false, false, 500, false, 0, 0)));
		assertTrue(DROP.movesHeart());
	}

	@Test
	void canBeSwitchedOff() {
		rules.enabled = false;
		assertEquals(DISABLED, judge(kill(10, 10, false, false, 500, false, 0, 0)));
	}

	@Test
	void loopbackIsNotASharedConnection() {
		assertTrue(LifestealService.sameAddress("203.0.113.7", "203.0.113.7"));
		assertFalse(LifestealService.sameAddress("203.0.113.7", "203.0.113.8"));
		assertFalse(LifestealService.sameAddress("127.0.0.1", "127.0.0.1"));
		assertFalse(LifestealService.sameAddress("<unknown>", "<unknown>"));
	}

	@Test
	void theLedgerLooksBackBothWaysAndSurvivesSaving() {
		UUID a = new UUID(1, 1);
		UUID b = new UUID(2, 2);
		LifestealLedger ledger = new LifestealLedger();
		ledger.recordTransfer(a, b, 1000);
		ledger.recordParting(a, b, 2000);
		var saved = LifestealLedger.CODEC.encodeStart(JsonOps.INSTANCE, ledger).getOrThrow();
		LifestealLedger loaded = LifestealLedger.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();

		assertTrue(loaded.movedBetween(b, a, 500), "trading back is the same pair");
		assertFalse(loaded.movedBetween(a, b, 1000), "outside the period");
		assertTrue(loaded.partedSince(b, a, 1500));
		assertEquals(1, loaded.gains(a, 0));
		assertEquals(0, loaded.gains(b, 0));
		assertEquals(1, loaded.losses(b, 0));
		loaded.prune(1000);
		assertEquals(0, loaded.losses(b, 0));
		assertTrue(loaded.partedSince(a, b, 0));
	}
}
