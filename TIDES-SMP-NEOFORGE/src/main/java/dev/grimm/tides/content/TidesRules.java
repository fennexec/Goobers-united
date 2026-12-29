package dev.grimm.tides.content;

import net.minecraft.world.level.GameRules;

/** World rules, changed in game with {@code /gamerule}. */
public final class TidesRules {

	/** Lifesteal: PvP kills move hearts. Off means no hearts at all. {@code /gamerule tidesLifesteal}. */
	public static final GameRules.Key<GameRules.BooleanValue> LIFESTEAL = GameRules.register("tidesLifesteal",
			GameRules.Category.PLAYER, GameRules.BooleanValue.create(true));

	/** How fast the Art gauge charges, in percent: passively and from hits. 100 is normal, 0 is off. */
	public static final GameRules.Key<GameRules.IntegerValue> CHARGE_SPEED = GameRules.register("tidesChargeSpeed",
			GameRules.Category.PLAYER, GameRules.IntegerValue.create(100));

	private TidesRules() {}

	public static void init() {}
}
