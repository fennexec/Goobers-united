package dev.nextech.mod.cable;

import dev.nextech.api.event.EventBus;
import dev.nextech.api.network.NetworkEvent;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CableLimits;
import dev.nextech.mod.config.NexTechConfig;
import dev.nextech.mod.content.network.CableRoutes;
import dev.nextech.mod.device.DeviceManager;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The cable services of every dimension, created when first needed. Clients get each chunk's
 * cells with the chunk ({@link CableAttachment}) and draw them.
 */
public final class CableNetwork {

	private final MinecraftServer server;
	private final DeviceManager devices;
	private final NetworkEngine engine;
	private final Map<ResourceKey<Level>, CableService> services = new LinkedHashMap<>();
	private final EventBus.Subscription availability;
	private final EventBus.Subscription unregistered;
	private long ticks;

	/**
	 * Creates the cable network.
	 *
	 * @param server  the server
	 * @param devices the device manager
	 * @param engine  the network engine
	 * @param bus     the event bus (network events start reconciliation)
	 */
	public CableNetwork(MinecraftServer server, DeviceManager devices, NetworkEngine engine, EventBus bus) {
		this.server = server;
		this.devices = devices;
		this.engine = engine;
		availability = bus.subscribe(NetworkEvent.AvailabilityChanged.class, e -> {
			if (e.online()) {
				services.values().forEach(s -> s.deviceOnline(e.device()));
			}
		});
		unregistered = bus.subscribe(NetworkEvent.DeviceUnregistered.class,
				e -> services.values().forEach(s -> s.reconciler().deviceGone(e.device())));
	}

	/**
	 * Returns (creating if needed) a dimension's service.
	 *
	 * @param level the dimension
	 * @return the service
	 */
	public CableService service(ServerLevel level) {
		return services.computeIfAbsent(level.dimension(), k -> new CableService(level, devices, engine));
	}

	/**
	 * Returns a dimension's service if it exists.
	 *
	 * @param level the dimension
	 * @return the service
	 */
	public Optional<CableService> existing(ServerLevel level) {
		return Optional.ofNullable(services.get(level.dimension()));
	}

	/**
	 * A chunk became accessible.
	 *
	 * @param level the dimension
	 * @param chunk the chunk
	 */
	public void chunkLoaded(ServerLevel level, LevelChunk chunk) {
		CableService service = chunk.hasAttached(CableAttachment.TYPE) ? service(level) : services.get(level.dimension());
		if (service != null) {
			service.chunkLoaded(chunk);
		}
	}

	/** Runs reconciliation in every dimension (NETWORK phase, before message delivery) and marks picked route starts. */
	public void tick() {
		int budget = CableLimits.clampBudget(NexTechConfig.get(NexTechConfig.NETWORK_CABLE_BUDGET));
		for (CableService service : services.values()) {
			service.tick(budget, CableLimits.DEFAULT_MUTATIONS);
		}
		if (++ticks % 10 == 0) {
			CableRoutes.showStarts(server);
		}
	}

	/** Stops listening to network events. */
	public void close() {
		availability.close();
		unregistered.close();
		CableRoutes.clear();
	}
}
