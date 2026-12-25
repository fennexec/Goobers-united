package dev.grimm.tides.content;

import dev.grimm.tides.TidesSMP;
import net.fabricmc.fabric.api.gamerule.v1.GameRuleBuilder;
import net.minecraft.world.level.gamerules.GameRule;

/** World rules, changed in game with {@code /gamerule}. */
public final class TidesRules {

	/** Lifesteal: PvP kills move hearts. Off means no hearts at all. */
	public static final GameRule<Boolean> LIFESTEAL = GameRuleBuilder.forBoolean(true)
			.buildAndRegister(TidesSMP.id("lifesteal"));

	/** How fast the Art gauge charges, in percent: passively and from hits. 100 is normal, 0 is off. */
	public static final GameRule<Integer> CHARGE_SPEED = GameRuleBuilder.forInteger(100)
			.buildAndRegister(TidesSMP.id("charge_speed"));

	private TidesRules() {}

	public static void init() {}
}
