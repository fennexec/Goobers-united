package dev.grimm.tides;

import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.ability.AbilityState;
import dev.grimm.tides.ally.AllyCommands;
import dev.grimm.tides.ally.AllyStorage;
import dev.grimm.tides.combat.CombatTracker;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.lifesteal.LifestealCommands;
import dev.grimm.tides.lifesteal.LifestealService;
import dev.grimm.tides.command.AdminCommands;
import dev.grimm.tides.command.PlayerCommands;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.content.TidesParticles;
import dev.grimm.tides.content.TidesRegistries;
import dev.grimm.tides.contract.ContractCommands;
import dev.grimm.tides.equipment.EquipmentMenu;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.mythic.MythicLedger;
import dev.grimm.tides.network.TidesNetworking;
import dev.grimm.tides.vfx.Vfx;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import dev.grimm.tides.platform.CommandRegistrationCallback;
import dev.grimm.tides.platform.ServerLivingEntityEvents;
import dev.grimm.tides.platform.ServerLifecycleEvents;
import dev.grimm.tides.platform.ServerPlayConnectionEvents;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(TidesSMP.MOD_ID)
public class TidesSMP {
	public static final String MOD_ID = "tides";

	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	public TidesSMP(IEventBus modBus, ModContainer container) {
		dev.grimm.tides.platform.Platform.init(modBus);
		// Registries and content first: everything else reads them.
		TidesRegistries.init(modBus);
		TidesContent.init(modBus);
		dev.grimm.tides.content.TidesRules.init();
		TidesAttachments.init();
		TidesParticles.init();
		Vfx.init();
		java.util.Objects.requireNonNull(EquipmentMenu.TYPE);

		TidesConfig.init();
		CombatTracker.init();
		LifestealService.init();
		AbilityState.init();
		AbilityService.init();
		dev.grimm.tides.combat.Stun.init();
		dev.grimm.tides.patron.Elixirs.init();
		dev.grimm.tides.vfx.SurfaceMark.init();
		dev.grimm.tides.patron.abilities.ClassHooks.init();
		dev.grimm.tides.patron.abilities.Arbiter.init();
		dev.grimm.tides.patron.abilities.Bulwark.init();
		dev.grimm.tides.patron.abilities.Drifter.init();
		dev.grimm.tides.patron.abilities.Mirage.init();
		dev.grimm.tides.patron.abilities.Marauder.init();
		dev.grimm.tides.patron.abilities.Farsight.init();
		dev.grimm.tides.patron.abilities.Hermit.init();
		dev.grimm.tides.patron.abilities.Wraith.init();
		dev.grimm.tides.patron.Resonance.init();
		dev.grimm.tides.patron.Wounds.init();
		dev.grimm.tides.mythic.FrameSlots.register(id("frame_1"));
		dev.grimm.tides.mythic.FrameSlots.register(id("frame_2"));
		dev.grimm.tides.mythic.FrameSlots.register(id("frame_3"));
		dev.grimm.tides.frame.Frames.init();
		ContractCommands.init();
		MythicLedger.init();
		TidesNetworking.init();

		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof ServerPlayer player) {
				EquipmentService.onDeath(player, source);
			}
		});

		// Load ally data with the world. Minecraft saves it on autosave and shutdown.
		ServerLifecycleEvents.SERVER_STARTED.register(server ->
				AllyStorage.load(dev.grimm.tides.platform.DataStorage.of(server), dev.grimm.tides.platform.DataStorage.folder(server)));

		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> {
			AllyCommands.register(dispatcher);
			ContractCommands.register(dispatcher);
			PlayerCommands.register(dispatcher);
			AdminCommands.register(dispatcher);
			LifestealCommands.register(dispatcher);
			Vfx.register(dispatcher);
		});
		ServerPlayConnectionEvents.JOIN.register((listener, sender, server) ->
				AllyCommands.onJoin(server, listener.player));
	}

	public static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
	}
}
