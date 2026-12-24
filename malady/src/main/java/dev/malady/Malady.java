package dev.malady;

import dev.malady.body.Bodies;
import dev.malady.body.BodyCommand;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** The "main" entrypoint. */
public final class Malady implements ModInitializer {
	public static final String ID = "malady";

	@Override
	public void onInitialize() {
		Bodies.register();
		CommandRegistrationCallback.EVENT.register((dispatcher, context, environment) -> BodyCommand.register(dispatcher));
		ServerTickEvents.END_SERVER_TICK.register(server -> server.getPlayerList().getPlayers().forEach(Bodies::tick));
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
