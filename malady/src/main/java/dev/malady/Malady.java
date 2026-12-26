package dev.malady;

import dev.malady.agility.Agility;
import dev.malady.anatomy.Anatomy;
import dev.malady.body.Bodies;
import dev.malady.body.BodyCommand;
import dev.malady.body.BodyRates;
import dev.malady.climate.Climate;
import dev.malady.device.Devices;
import dev.malady.device.HealthApp;
import dev.malady.drinking.Drinking;
import dev.malady.food.MaladyItems;
import dev.malady.food.Meals;
import dev.malady.food.Nutrition;
import dev.malady.hearth.Hearths;
import dev.malady.hearth.Work;
import dev.malady.herbs.Herbs;
import dev.malady.hunting.Hunting;
import dev.malady.injury.Trauma;
import dev.malady.needs.Needs;
import dev.malady.treatment.Kept;
import dev.malady.treatment.Treating;
import dev.malady.water.Waters;
import dev.malady.wear.SmartWatch;
import dev.malady.wear.Wearing;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.EntitySleepEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.registry.DynamicRegistries;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;

/** The "main" entrypoint. */
public final class Malady implements ModInitializer {
	public static final String ID = "malady";

	@Override
	public void onInitialize() {
		Balance.register();
		Anatomy.register();
		Bodies.register();
		BodyRates.register();
		Needs.register();
		Climate.register();
		Trauma.register();
		dev.malady.injury.InnerSigns.register();
		Wearing.register();
		Meals.register();
		Drinking.register();
		Agility.register();
		Treating.register();
		Kept.register();
		MaladyItems.register();
		Waters.register();
		Hearths.register();
		Herbs.register();
		Hunting.register();
		SmartWatch.register();
		Devices.register();
		HealthApp.register();
		DynamicRegistries.registerSynced(Nutrition.REGISTRY, Nutrition.CODEC);
		CommandRegistrationCallback.EVENT.register((dispatcher, context, environment) -> BodyCommand.register(dispatcher));
		ServerTickEvents.END_SERVER_TICK.register(server -> server.getPlayerList().getPlayers().forEach(player -> {
			BodyRates.tick(player);
			Drinking.tick(player);
			Work.tick(player);
			Agility.tick(player);
			Treating.tick(player);
			Climate.tick(player);
			Needs.tick(player);
			Trauma.tick(player);
			SmartWatch.tick(player);
			Bodies.tick(player); // last
		}));
		AttackEntityCallback.EVENT.register((player, level, hand, target, hit) -> {
			if (player instanceof ServerPlayer attacker) {
				Needs.hit(attacker);
			}
			return InteractionResult.PASS;
		});
		EntitySleepEvents.ALLOW_SLEEP_TIME.register((player, bed, night) -> !night && Needs.mayNap(player) ? InteractionResult.SUCCESS : InteractionResult.PASS);
		EntitySleepEvents.ALLOW_RESETTING_TIME.register(player -> !player.level().isBrightOutside());
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> clearExperience(handler.player));
	}

	public static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath(ID, path);
	}

	/** Players of worlds made before Malady was installed still have levels. */
	private static void clearExperience(ServerPlayer player) {
		player.experienceLevel = 0;
		player.totalExperience = 0;
		player.experienceProgress = 0;
	}
}
