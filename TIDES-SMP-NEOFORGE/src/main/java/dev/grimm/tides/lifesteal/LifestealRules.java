package dev.grimm.tides.lifesteal;

import dev.grimm.tides.config.TidesConfig;

/**
 * Whether a kill moves a heart. Hearts are only ever moved, never created, and the checks here are
 * what stops them being farmed. Free of Minecraft types so that every rule can be tested.
 */
public final class LifestealRules {

	public enum Outcome {
		/** The victim loses a heart and the killer gains it. */
		STEAL,
		/** The killer is full: the victim's heart falls as an item. */
		DROP,
		DISABLED, ALLIES, SAME_ADDRESS, NEW_PLAYER, VICTIM_AT_MINIMUM, SAME_PAIR, VICTIM_LIMIT, KILLER_LIMIT;

		public boolean movesHeart() {
			return this == STEAL || this == DROP;
		}
	}

	/**
	 * @param allies         allied now, or until recently
	 * @param pairRecently   a heart moved between these two within the pair cooldown
	 * @param victimLosses   hearts the victim lost within the window
	 * @param killerGains    hearts the killer took within the window
	 */
	public record Kill(int victimHearts, int killerHearts, boolean allies, boolean sameAddress,
			int victimPlayMinutes, boolean pairRecently, int victimLosses, int killerGains) {
	}

	private LifestealRules() {}

	public static Outcome judge(Kill kill, TidesConfig.Lifesteal rules) {
		if (!rules.enabled) {
			return Outcome.DISABLED;
		}
		if (kill.allies()) {
			return Outcome.ALLIES;
		}
		if (kill.sameAddress() && rules.blockSameAddress) {
			return Outcome.SAME_ADDRESS;
		}
		if (kill.victimPlayMinutes() < rules.minVictimPlayMinutes) {
			return Outcome.NEW_PLAYER;
		}
		if (kill.victimHearts() <= rules.minHearts) {
			return Outcome.VICTIM_AT_MINIMUM;
		}
		if (kill.pairRecently()) {
			return Outcome.SAME_PAIR;
		}
		if (kill.victimLosses() >= rules.maxLossPerWindow) {
			return Outcome.VICTIM_LIMIT;
		}
		if (kill.killerGains() >= rules.maxGainPerWindow) {
			return Outcome.KILLER_LIMIT;
		}
		return kill.killerHearts() >= rules.maxHearts ? Outcome.DROP : Outcome.STEAL;
	}
}
