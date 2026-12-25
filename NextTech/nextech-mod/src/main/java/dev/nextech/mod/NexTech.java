package dev.nextech.mod;

import dev.nextech.api.NexTechApi;
import dev.nextech.api.plugin.NexTechPlugin;
import dev.nextech.mod.command.NexTechCommands;
import dev.nextech.mod.config.NexTechConfig;
import dev.nextech.mod.content.NexTechContent;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.persist.DeviceRegistrySavedData;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.network.NetworkStateSavedData;
import dev.nextech.mod.network.NetworkWorld;
import dev.nextech.mod.persist.DataFiles;
import dev.nextech.mod.platform.NexTechServicesImpl;
import dev.nextech.mod.platform.tick.ServerTickPipeline;
import dev.nextech.mod.platform.tick.TickPhase;
import dev.nextech.mod.sync.DeviceSnapshotPayload;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Common (client and dedicated server) entrypoint. Wires services, plugins, registries,
 * persistence and tick work. Contains no gameplay logic.
 */
public final class NexTech implements ModInitializer {
	/** Mod id. */
	public static final String MOD_ID = "nextech";

	private static final ServerTickPipeline TICK = new ServerTickPipeline();

	@Override
	public void onInitialize() {
		NexTechConfig.load(FabricLoader.getInstance().getConfigDir().resolve("nextech.json"));

		NexTechServicesImpl services = new NexTechServicesImpl();
		runPlugins(services);
		services.freeze();
		NexTechApi.install(services);
		NexTechLog.MAIN.info("NexTech API {} ready: {} device types, {} capabilities",
				dev.nextech.api.ApiVersion.string(), services.deviceTypes().entries().size(), services.capabilities().entries().size());

		NexTechContent.register();
		PayloadTypeRegistry.playS2C().register(dev.nextech.mod.sync.CableTypesPayload.TYPE, dev.nextech.mod.sync.CableTypesPayload.CODEC);
		net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
				sender.sendPacket(new dev.nextech.mod.sync.CableTypesPayload(dev.nextech.mod.cable.CableTypes.kinds())));
		PayloadTypeRegistry.playS2C().register(dev.nextech.mod.sync.PipeContentsPayload.TYPE, dev.nextech.mod.sync.PipeContentsPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(DeviceSnapshotPayload.TYPE, DeviceSnapshotPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(dev.nextech.mod.sync.LaptopScreenPayload.TYPE, dev.nextech.mod.sync.LaptopScreenPayload.CODEC);
		PayloadTypeRegistry.playC2S().register(dev.nextech.mod.sync.LaptopActionPayload.TYPE, dev.nextech.mod.sync.LaptopActionPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(dev.nextech.mod.sync.LaptopAppPayload.TYPE, dev.nextech.mod.sync.LaptopAppPayload.CODEC);
		PayloadTypeRegistry.playC2S().register(dev.nextech.mod.sync.LaptopAppActionPayload.TYPE, dev.nextech.mod.sync.LaptopAppActionPayload.CODEC);
		dev.nextech.mod.laptop.LaptopApps.registerBuiltins();
		dev.nextech.mod.sync.LaptopActions.register();

		ServerWorldEvents.LOAD.register((server, level) -> {
			if (level.dimension() == Level.OVERWORLD) {
				dev.nextech.mod.cable.CableTypes.start(server);
				DeviceManager devices = new DeviceManager(server, services.deviceTypes(), services.events());
				NexTechRuntime.start(devices, new EnergyWorld(server, devices),
						new NetworkWorld(server, devices, services.events(), services.accessPolicies()));
				dev.nextech.mod.automation.Automations.start(server);
			}
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			dev.nextech.mod.automation.Automations.stop();
			NexTechRuntime.stop();
			dev.nextech.mod.cable.CableTypes.stop();
		});
		ServerLifecycleEvents.BEFORE_SAVE.register((server, flush, force) -> {
			// Live storage charge goes into the device state store before vanilla writes it.
			NexTechRuntime.energy().ifPresent(EnergyWorld::flushAll);
			NexTechRuntime.network().ifPresent(NetworkWorld::markDirtyIfChanged);
			// Ownership read-back (BATTERY_BANKS §8.3 rule 3): what the previous save put on disk.
			NexTechRuntime.devices().ifPresent(dev.nextech.mod.device.DeviceManager::beforeSave);
			// R and F: verified and their known-good copies refreshed by the ownership read-back above
			// (one read each, on the IO pool; BATTERY_BANKS §16.4)
			DataFiles.refreshKnownGood(server, NetworkStateSavedData.NAME);
		});
		ServerChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
			NexTechRuntime.devices().ifPresent(m -> m.chunkLoaded(level, chunk));
			NexTechRuntime.fluids().ifPresent(f -> f.chunkLoaded(level, chunk));
			NexTechRuntime.network().flatMap(NetworkWorld::cables).ifPresent(c -> c.chunkLoaded(level, chunk));
		});
		ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
			NexTechRuntime.devices().ifPresent(m -> m.chunkUnloaded(level, chunk));
			NexTechRuntime.fluids().ifPresent(f -> f.chunkUnloaded(level, chunk));
			NexTechRuntime.energy().ifPresent(e -> e.cablesLoaded(level, chunk.getPos()));
		});
		// A chunk that becomes inaccessible but stays in memory gets neither CHUNK_UNLOAD nor, when it
		// becomes accessible again, CHUNK_LOAD: DeviceManager#chunkLevelTypeChanged.
		ServerChunkEvents.CHUNK_LEVEL_TYPE_CHANGE.register((level, chunk, from, to) -> {
			NexTechRuntime.devices().ifPresent(m -> m.chunkLevelTypeChanged(level, chunk, from, to));
			if (to.isOrAfter(net.minecraft.server.level.FullChunkStatus.FULL) && !from.isOrAfter(net.minecraft.server.level.FullChunkStatus.FULL)) {
				NexTechRuntime.fluids().ifPresent(f -> f.chunkLoaded(level, chunk));
				NexTechRuntime.network().flatMap(NetworkWorld::cables).ifPresent(c -> c.chunkLoaded(level, chunk));
			} else if (from.isOrAfter(net.minecraft.server.level.FullChunkStatus.FULL) && !to.isOrAfter(net.minecraft.server.level.FullChunkStatus.FULL)
					&& chunk != null) {
				NexTechRuntime.fluids().ifPresent(f -> f.chunkUnloaded(level, chunk));
				NexTechRuntime.energy().ifPresent(e -> e.cablesLoaded(level, chunk.getPos()));
			}
		});
		services.events().subscribe(dev.nextech.api.device.DeviceLifecycleEvent.Registered.class, event -> {
			if (event.cause() != dev.nextech.api.device.DeviceLifecycleEvent.RegistrationCause.REPAIRED) {
				NexTechRuntime.energy().ifPresent(e -> e.devicePlaced(event.device().id()));
			}
		});

		// Phase order and what each phase may do: ARCHITECTURE.md §11 and EnergyWorld's class comment.
		TICK.register(TickPhase.LIFECYCLE, server -> dev.nextech.mod.content.network.HeldLaptops.tick());
		TICK.register(TickPhase.LIFECYCLE, server -> NexTechRuntime.devices().ifPresent(DeviceManager::tick));
		TICK.register(TickPhase.TOPOLOGY, server -> NexTechRuntime.energy().ifPresent(EnergyWorld::tickTopology));
		TICK.register(TickPhase.TOPOLOGY, server -> NexTechRuntime.fluids().ifPresent(dev.nextech.mod.fluid.FluidWorld::tickTopology));
		TICK.register(TickPhase.POWER, server -> NexTechRuntime.energy().ifPresent(EnergyWorld::tickPower));
		TICK.register(TickPhase.POWER, server -> NexTechRuntime.fluids().ifPresent(dev.nextech.mod.fluid.FluidWorld::tick));
		TICK.register(TickPhase.NETWORK, server -> NexTechRuntime.network().ifPresent(NetworkWorld::tick));
		// Redstone automations send after the network's tick; their messages go out with the next one.
		TICK.register(TickPhase.NETWORK, server -> dev.nextech.mod.automation.Automations.get().ifPresent(
				dev.nextech.mod.automation.Automations::tick));
		TICK.register(TickPhase.SYNC, server -> NexTechRuntime.energy().ifPresent(EnergyWorld::tickSync));
		ServerTickEvents.END_SERVER_TICK.register(TICK::run);

		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> NexTechCommands.register(dispatcher));
	}

	/** Runs NexTech's own plugin first, then every other plugin in mod-id order (deterministic). */
	private static void runPlugins(NexTechServicesImpl services) {
		List<EntrypointContainer<NexTechPlugin>> plugins = new ArrayList<>(
				FabricLoader.getInstance().getEntrypointContainers(MOD_ID, NexTechPlugin.class));
		plugins.sort(Comparator.<EntrypointContainer<NexTechPlugin>, Boolean>comparing(c -> !c.getProvider().getMetadata().getId().equals(MOD_ID))
				.thenComparing(c -> c.getProvider().getMetadata().getId()));
		for (EntrypointContainer<NexTechPlugin> container : plugins) {
			String modId = container.getProvider().getMetadata().getId();
			try {
				container.getEntrypoint().register(services.registrar(modId));
			} catch (RuntimeException e) {
				throw new IllegalStateException("NexTech plugin from mod '" + modId + "' failed to register", e);
			}
			NexTechLog.MAIN.debug("Ran NexTech plugin from {}", modId);
		}
	}
}
