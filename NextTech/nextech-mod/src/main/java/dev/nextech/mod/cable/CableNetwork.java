package dev.nextech.mod.cable;

import dev.nextech.api.event.EventBus;
import dev.nextech.api.network.NetworkEvent;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CableCell;
import dev.nextech.core.network.cable.CableChunkData;
import dev.nextech.core.network.cable.CableFace;
import dev.nextech.core.network.cable.CableLimits;
import dev.nextech.mod.config.NexTechConfig;
import dev.nextech.mod.content.NexTechContent;
import dev.nextech.mod.device.DeviceManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The cable services of every dimension, created when first needed, plus cable visibility: players
 * holding a network cable see nearby hidden cables as particles.
 */
public final class CableNetwork {
	private static final int VISIBLE_RADIUS = 12;
	private static final DustParticleOptions CELL = new DustParticleOptions(0x22D3EE, 1.0f);
	private static final DustParticleOptions LINK = new DustParticleOptions(0x0E7490, 0.6f);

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

	/** Runs reconciliation in every dimension (NETWORK phase, before message delivery) and shows cables. */
	public void tick() {
		int budget = CableLimits.clampBudget(NexTechConfig.get(NexTechConfig.NETWORK_CABLE_BUDGET));
		for (CableService service : services.values()) {
			service.tick(budget, CableLimits.DEFAULT_MUTATIONS);
		}
		if (++ticks % 10 == 0) {
			showCables();
		}
	}

	private void showCables() {
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (!player.getMainHandItem().is(NexTechContent.NETWORK_CABLE) && !player.getOffhandItem().is(NexTechContent.NETWORK_CABLE)) {
				continue;
			}
			ServerLevel level = player.level();
			int px = player.getBlockX();
			int py = player.getBlockY();
			int pz = player.getBlockZ();
			for (int cx = (px - VISIBLE_RADIUS) >> 4; cx <= (px + VISIBLE_RADIUS) >> 4; cx++) {
				for (int cz = (pz - VISIBLE_RADIUS) >> 4; cz <= (pz + VISIBLE_RADIUS) >> 4; cz++) {
					LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
					CableAttachment attachment = chunk == null ? null : chunk.getAttached(CableAttachment.TYPE);
					if (attachment == null) {
						continue;
					}
					CableChunkData data = attachment.data(level.getHeight());
					for (int key : data.cellKeys()) {
						int x = (cx << 4) + (key & 15);
						int z = (cz << 4) + ((key >> 4) & 15);
						int y = (key >>> 8) + level.getMinY();
						if (Math.abs(x - px) > VISIBLE_RADIUS || Math.abs(y - py) > VISIBLE_RADIUS || Math.abs(z - pz) > VISIBLE_RADIUS) {
							continue;
						}
						int mask = data.lookup(key);
						BlockPos at = new BlockPos(x, y, z);
						if (!level.getBlockState(at).isAir()) {
							// inside a block: mark the face toward the player, or the cable would be hidden by the block
							double dx = player.getX() - (x + 0.5);
							double dy = player.getEyeY() - (y + 0.5);
							double dz = player.getZ() - (z + 0.5);
							double ax = Math.abs(dx);
							double ay = Math.abs(dy);
							double az = Math.abs(dz);
							double ox = ax >= ay && ax >= az ? Math.signum(dx) * 0.56 : 0;
							double oy = ay > ax && ay >= az ? Math.signum(dy) * 0.56 : 0;
							double oz = az > ax && az > ay ? Math.signum(dz) * 0.56 : 0;
							level.sendParticles(player, CELL, true, true, x + 0.5 + ox, y + 0.5 + oy, z + 0.5 + oz, 1, 0, 0, 0, 0);
							continue;
						}
						level.sendParticles(player, CELL, true, true, x + 0.5, y + 0.5, z + 0.5, 1, 0, 0, 0, 0);
						for (CableFace face : CableFace.values()) {
							if (CableCell.has(mask, face)) {
								level.sendParticles(player, LINK, true, true, x + 0.5 + face.dx() * 0.35, y + 0.5 + face.dy() * 0.35,
										z + 0.5 + face.dz() * 0.35, 1, 0, 0, 0, 0);
							}
						}
					}
				}
			}
		}
	}

	/** Stops listening to network events. */
	public void close() {
		availability.close();
		unregistered.close();
	}
}
