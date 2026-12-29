package dev.grimm.tides.content;

import dev.grimm.tides.TidesSMP;
import net.fabricmc.fabric.api.gamerule.v1.GameRuleFactory;
import net.fabricmc.fabric.api.gamerule.v1.GameRuleRegistry;
import net.minecraft.world.level.GameRules;

/**
 * World rules, changed in game with {@code /gamerule}. Minecraft 1.21.9 names rules with plain text, so the
 * namespace is written into the name: {@code /gamerule tides:lifesteal}.
 */
public final class TidesRules {

	/** Lifesteal: PvP kills move hearts. Off means no hearts at all. */
	public static final GameRules.Key<GameRules.BooleanValue> LIFESTEAL = GameRuleRegistry.register(
			TidesSMP.id("lifesteal").toString(), GameRules.Category.MISC, GameRuleFactory.createBooleanRule(true));

	/** How fast the Art gauge charges, in percent: passively and from hits. 100 is normal, 0 is off. */
	public static final GameRules.Key<GameRules.IntegerValue> CHARGE_SPEED = GameRuleRegistry.register(
			TidesSMP.id("charge_speed").toString(), GameRules.Category.MISC, GameRuleFactory.createIntRule(100));

	private TidesRules() {}

	public static void init() {}
}
