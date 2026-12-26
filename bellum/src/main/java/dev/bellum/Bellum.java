package dev.bellum;

import dev.bellum.ballistics.Bullets;
import dev.bellum.bench.Benches;
import dev.bellum.gun.Aiming;
import dev.bellum.gun.BellumItems;
import dev.bellum.gun.BellumSounds;
import dev.bellum.gun.Guns;
import dev.bellum.net.Net;
import dev.bellum.wound.BulletWounds;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.gamerule.v1.GameRuleFactory;
import net.fabricmc.fabric.api.gamerule.v1.GameRuleRegistry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameRules;

public final class Bellum implements ModInitializer {
	public static final String ID = "bellum";
	public static final GameRules.Key<GameRules.BooleanValue> SHOTS_BREAK_GLASS = GameRuleRegistry.register("bellumShotsBreakGlass", GameRules.Category.PLAYER, GameRuleFactory.createBooleanRule(true));

	public static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath(ID, path);
	}

	@Override
	public void onInitialize() {
		BellumSounds.register();
		Benches.register();
		BellumItems.register();
		Aiming.register();
		Net.register();
		Guns.register();
		Bullets.register();
		BulletWounds.register();
	}
}
