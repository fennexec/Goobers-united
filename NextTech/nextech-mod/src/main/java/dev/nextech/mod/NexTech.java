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
		PayloadTypeRegistry.playS2C().register(DeviceSnapshotPayload.TYPE, DeviceSnapshotPayload.CODEC);

		ServerWorldEvents.LOAD.register((server, level) -> {
			if (level.dimension() == Level.OVERWORLD) {
				DeviceManager devices = new DeviceManager(server, services.deviceTypes(), services.events());
				NexTechRuntime.start(devices, new EnergyWorld(server, devices),
						new NetworkWorld(server, devices, services.events(), services.accessPolicies()));
			}
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> NexTechRuntime.stop());
		ServerLifecycleEvents.BEFORE_SAVE.register((server, flush, force) -> {
			// Live storage charge goes into the device state store before vanilla writes it.
			NexTechRuntime.energy().ifPresent(EnergyWorld::flushAll);
			NexTechRuntime.network().ifPresent(NetworkWorld::markDirtyIfChanged);
			DataFiles.refreshKnownGood(server, DeviceRegistrySavedData.NAME);
			DataFiles.refreshKnownGood(server, DeviceStateSavedData.NAME);
			DataFiles.refreshKnownGood(server, NetworkStateSavedData.NAME);
		});
		ServerChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
			NexTechRuntime.devices().ifPresent(m -> m.chunkLoaded(level, chunk));
			NexTechRuntime.network().flatMap(NetworkWorld::cables).ifPresent(c -> c.chunkLoaded(level, chunk));
		});
		ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> NexTechRuntime.devices().ifPresent(m -> m.chunkUnloaded(level, chunk)));
		// A chunk that becomes inaccessible but stays in memory gets neither CHUNK_UNLOAD nor, when it
		// becomes accessible again, CHUNK_LOAD: DeviceManager#chunkLevelTypeChanged.
		ServerChunkEvents.CHUNK_LEVEL_TYPE_CHANGE.register((level, chunk, from, to) -> {
			NexTechRuntime.devices().ifPresent(m -> m.chunkLevelTypeChanged(level, chunk, from, to));
			if (to.isOrAfter(net.minecraft.server.level.FullChunkStatus.FULL) && !from.isOrAfter(net.minecraft.server.level.FullChunkStatus.FULL)) {
				NexTechRuntime.network().flatMap(NetworkWorld::cables).ifPresent(c -> c.chunkLoaded(level, chunk));
			}
		});

		// Phase order and what each phase may do: ARCHITECTURE.md §11 and EnergyWorld's class comment.
		TICK.register(TickPhase.LIFECYCLE, server -> NexTechRuntime.devices().ifPresent(DeviceManager::tick));
		TICK.register(TickPhase.TOPOLOGY, server -> NexTechRuntime.energy().ifPresent(EnergyWorld::tickTopology));
		TICK.register(TickPhase.POWER, server -> NexTechRuntime.energy().ifPresent(EnergyWorld::tickPower));
		TICK.register(TickPhase.NETWORK, server -> NexTechRuntime.network().ifPresent(NetworkWorld::tick));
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
