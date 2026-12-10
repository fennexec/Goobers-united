package dev.nextech.mod.device;

import dev.nextech.api.capability.CapabilityKey;
import dev.nextech.api.device.DeviceDirectory;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceLifecycleEvent;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.device.OrphanReason;
import dev.nextech.api.event.EventBus;
import dev.nextech.api.registry.Registry;
import dev.nextech.api.device.DeviceType;
import dev.nextech.core.device.ChunkKey;
import dev.nextech.core.device.DeviceRecord;
import dev.nextech.core.device.DeviceRegistry;
import dev.nextech.core.device.HostReport;
import dev.nextech.core.device.HostResolution;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.config.NexTechConfig;
import dev.nextech.mod.device.persist.DeviceRegistrySavedData;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import dev.nextech.mod.platform.Ids;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Connects the pure {@link DeviceRegistry} to the running Minecraft server: one instance per
 * server, created when the overworld loads and discarded when the server stops.
 *
 * <p>Responsibilities:
 * <ul>
 *   <li>queue hosts that entered a level or received data, and reconcile them at the end of the tick;</li>
 *   <li>mark devices dormant when their chunk unloads, and validate chunks with records when they load;</li>
 *   <li>delete records of removed hosts;</li>
 *   <li>run the liveness sweep that catches hosts removed without notification;</li>
 *   <li>persist the registry and per-device state, and post lifecycle events.</li>
 * </ul>
 * Never loads chunks: every world access goes through {@code getChunkNow}.
 */
public final class DeviceManager implements DeviceDirectory {
	private final MinecraftServer server;
	private final Registry<DeviceType> types;
	private final EventBus bus;
	private final DeviceRegistry registry;
	private final DeviceRegistrySavedData registryData;
	private final DeviceStateSavedData stateData;

	private final Map<DeviceId, DeviceHostBlockEntity> live = new HashMap<>();
	private final Set<DeviceHostBlockEntity> pendingHosts = new LinkedHashSet<>();
	private final Set<PendingChunk> pendingChunks = new LinkedHashSet<>(); // a chunk is validated once per tick
	private final ArrayDeque<DeviceId> sweepQueue = new ArrayDeque<>();
	private final List<Consumer<DeviceId>> liveListeners = new ArrayList<>();
	private long bindingSerial;

	private record PendingChunk(ResourceKey<Level> dimension, ChunkPos pos) {
	}

	/**
	 * Creates the manager and loads persisted data.
	 *
	 * @param server    the server (the overworld must exist)
	 * @param types     the frozen device type registry
	 * @param bus       the event bus to post lifecycle events to
	 */
	public DeviceManager(MinecraftServer server, Registry<DeviceType> types, EventBus bus) {
		this.server = server;
		this.types = types;
		this.bus = bus;
		ServerLevel overworld = server.overworld();
		this.registry = new DeviceRegistry(UUID::randomUUID, () -> overworld.getGameTime(), this::onRegistryEvent);
		this.registryData = overworld.getDataStorage().computeIfAbsent(DeviceRegistrySavedData.TYPE);
		this.stateData = overworld.getDataStorage().computeIfAbsent(DeviceStateSavedData.TYPE);
		DeviceRegistry.LoadReport report = registryData.attach(registry);
		NexTechLog.DEVICES.info("Device registry ready: {} records ({} orphaned, {} load conflicts, {} rejected)",
				report.loaded(), registry.count(DeviceStatus.ORPHANED), report.conflicted().size(), report.rejected().size());
	}

	// ------------------------------------------------------------------ inputs from the world

	/**
	 * Queues a host for reconciliation at the end of the tick.
	 *
	 * @param host the host
	 */
	public void queueHost(DeviceHostBlockEntity host) {
		pendingHosts.add(host);
	}

	/**
	 * Handles removal of a host's block (broken, exploded, replaced).
	 *
	 * @param host the host being removed
	 */
	public void hostRemoved(DeviceHostBlockEntity host) {
		pendingHosts.remove(host);
		host.unbind();
		Optional<DeviceId> id = host.deviceId();
		if (id.isEmpty() || !(host.getLevel() instanceof ServerLevel level)) {
			return;
		}
		DeviceLocation location = Ids.location(level.dimension(), host.getBlockPos());
		if (registry.remove(id.get(), location)) {
			untrack(id.get(), host);
		}
	}

	/**
	 * Handles a chunk load: schedules validation if the registry has records in the chunk.
	 *
	 * @param level the level
	 * @param chunk the chunk
	 */
	public void chunkLoaded(ServerLevel level, LevelChunk chunk) {
		ChunkKey key = new ChunkKey(Ids.fromMc(level.dimension().location()), chunk.getPos().x, chunk.getPos().z);
		if (registry.hasRecordsIn(key)) {
			pendingChunks.add(new PendingChunk(level.dimension(), chunk.getPos()));
		}
	}

	/**
	 * Handles a chunk unload: every bound host in it becomes dormant.
	 *
	 * @param level the level
	 * @param chunk the chunk
	 */
	public void chunkUnloaded(ServerLevel level, LevelChunk chunk) {
		for (BlockEntity be : chunk.getBlockEntities().values()) {
			if (be instanceof DeviceHostBlockEntity host) {
				pendingHosts.remove(host);
				host.unbind();
				host.deviceId().ifPresent(id -> {
					if (registry.markDormant(id, Ids.location(level.dimension(), host.getBlockPos()))) {
						untrack(id, host);
					}
				});
			}
		}
	}

	/**
	 * Handles a change of a chunk's full status ({@code ServerChunkEvents.CHUNK_LEVEL_TYPE_CHANGE}).
	 *
	 * <p>Vanilla keeps a chunk in memory after it stops being accessible: when its ticket level rises
	 * above 33 it becomes {@link FullChunkStatus#INACCESSIBLE} ({@code getChunkNow} returns null), and it
	 * is only dropped, which fires {@code CHUNK_UNLOAD}, once the level rises above
	 * {@code ChunkLevel.MAX_LEVEL}. If its level falls back to 33 or lower first, the same chunk and the
	 * same block entities become accessible again and {@code CHUNK_LOAD} does not fire. So crossing the
	 * FULL boundary is the actual unload and load for devices: leaving it makes every bound host dormant
	 * (as {@link #chunkUnloaded}) and entering it schedules the chunk's validation (as
	 * {@link #chunkLoaded}), which binds its hosts again. A later {@code CHUNK_UNLOAD}, or a
	 * {@code CHUNK_LOAD} that comes with the promotion, finds nothing left to do: records already
	 * dormant stay as they are, and a chunk is validated once per tick.
	 *
	 * @param level the level
	 * @param chunk the chunk (may be null if Fabric has no full chunk to report)
	 * @param from  the previous full status
	 * @param to    the new full status
	 */
	public void chunkLevelTypeChanged(ServerLevel level, LevelChunk chunk, FullChunkStatus from, FullChunkStatus to) {
		if (chunk == null) {
			return;
		}
		boolean wasAccessible = from.isOrAfter(FullChunkStatus.FULL);
		boolean accessible = to.isOrAfter(FullChunkStatus.FULL);
		if (wasAccessible && !accessible) {
			chunkUnloaded(level, chunk);
		} else if (!wasAccessible && accessible) {
			chunkLoaded(level, chunk);
		}
	}

	// ------------------------------------------------------------------ tick

	/** Runs the lifecycle phase: pending hosts, pending chunk validations, liveness sweep. */
	public void tick() {
		int budget = NexTechConfig.get(NexTechConfig.RECONCILE_BUDGET);
		Iterator<DeviceHostBlockEntity> it = pendingHosts.iterator();
		while (it.hasNext() && budget-- > 0) {
			DeviceHostBlockEntity host = it.next();
			it.remove();
			reconcile(host);
		}
		if (!pendingChunks.isEmpty()) {
			List<PendingChunk> chunks = List.copyOf(pendingChunks);
			pendingChunks.clear();
			chunks.forEach(this::validateChunk);
		}
		sweep(NexTechConfig.get(NexTechConfig.LIVENESS_CHECKS));
	}

	private Optional<DeviceId> reconcile(DeviceHostBlockEntity host) {
		if (host.isRemoved() || !(host.getLevel() instanceof ServerLevel level)) {
			return Optional.empty();
		}
		BlockPos pos = host.getBlockPos();
		LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
		if (chunk == null || chunk.getBlockEntities().get(pos) != host) {
			return Optional.empty(); // unloaded or replaced in the meantime
		}
		DeviceType type = host.deviceType();
		if (!types.contains(type.id())) {
			NexTechLog.DEVICES.error("Host at {} uses unregistered device type {}; not binding it", pos, type.id());
			return Optional.empty();
		}
		DeviceLocation location = Ids.location(level.dimension(), pos);
		HostResolution resolution = registry.reconcileHost(
				new HostReport(host.deviceId().orElse(null), type.id(), location, host.pendingOwner()));
		DeviceId id = resolution.record().id();
		DeviceHostBlockEntity previous = live.put(id, host);
		if (previous != host || resolution.outcome() != HostResolution.Outcome.UNCHANGED) {
			host.bind(id, resolution.idChanged(), ++bindingSerial);
			if (previous == null) {
				sweepQueue.add(id);
			}
			notifyLive(id); // new host, or the same host bound again (fresh capability objects)
		}
		return Optional.of(id);
	}

	private void validateChunk(PendingChunk pending) {
		ServerLevel level = server.getLevel(pending.dimension());
		if (level == null) {
			return;
		}
		LevelChunk chunk = level.getChunkSource().getChunkNow(pending.pos().x, pending.pos().z);
		if (chunk == null) {
			return; // unloaded again before validation; records stay as they are
		}
		Set<DeviceId> present = new HashSet<>();
		for (BlockEntity be : List.copyOf(chunk.getBlockEntities().values())) {
			if (be instanceof DeviceHostBlockEntity host) {
				pendingHosts.remove(host);
				reconcile(host).ifPresent(present::add);
			}
		}
		ChunkKey key = new ChunkKey(Ids.fromMc(pending.dimension().location()), pending.pos().x, pending.pos().z);
		registry.reconcileChunk(key, present);
	}

	private void sweep(int checks) {
		for (int i = 0; i < checks && !sweepQueue.isEmpty(); i++) {
			DeviceId id = sweepQueue.poll();
			DeviceHostBlockEntity host = live.get(id);
			Optional<DeviceRecord> record = registry.get(id);
			if (host == null || record.isEmpty() || record.get().status() != DeviceStatus.ACTIVE) {
				untrack(id);
				continue;
			}
			if (!(host.getLevel() instanceof ServerLevel level)) {
				untrack(id);
				continue;
			}
			BlockPos pos = host.getBlockPos();
			LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
			if (chunk == null) {
				// Missed unload notification: never load the chunk, just mark dormant.
				registry.markDormant(id, record.get().location());
				untrack(id);
				continue;
			}
			if (host.isRemoved() || chunk.getBlockEntities().get(pos) != host) {
				untrack(id);
				host.unbind();
				registry.markOrphaned(id, OrphanReason.HOST_LOST);
				continue;
			}
			sweepQueue.add(id); // still alive: check again later
		}
	}

	// ------------------------------------------------------------------ live hosts

	private void untrack(DeviceId id) {
		if (live.remove(id) != null) {
			notifyLive(id);
		}
	}

	private void untrack(DeviceId id, DeviceHostBlockEntity host) {
		if (live.remove(id, host)) {
			notifyLive(id);
		}
	}

	private void notifyLive(DeviceId id) {
		for (Consumer<DeviceId> listener : liveListeners) {
			try {
				listener.accept(id);
			} catch (RuntimeException e) {
				NexTechLog.DEVICES.error("Live-host listener failed for device {}", id, e);
			}
		}
	}

	/**
	 * Registers a listener told, synchronously, whenever the live host of a device changes: it
	 * was bound (or bound again with fresh capabilities), or it stopped being live (removed,
	 * unloaded, orphaned, lost). The listener must only record the id; it runs inside registry
	 * and chunk callbacks and must not change the world or the registry.
	 *
	 * @param listener the listener
	 */
	public void addLiveListener(Consumer<DeviceId> listener) {
		liveListeners.add(listener);
	}

	/**
	 * Returns the current binding of an ACTIVE device's live host (M5.2). Never loads a chunk.
	 *
	 * @param id the device
	 * @return the binding, or null if the device is not active and loaded
	 */
	public HostBinding binding(DeviceId id) {
		Optional<DeviceRecord> record = registry.get(id);
		DeviceHostBlockEntity host = live.get(id);
		if (record.isEmpty() || record.get().status() != DeviceStatus.ACTIVE || host == null) {
			return null;
		}
		return host.binding();
	}

	/**
	 * Returns the live host of an ACTIVE device.
	 *
	 * @param id the device
	 * @return the host, or empty if the device is not active and loaded
	 */
	public Optional<DeviceHostBlockEntity> liveHost(DeviceId id) {
		Optional<DeviceRecord> record = registry.get(id);
		DeviceHostBlockEntity host = live.get(id);
		if (record.isEmpty() || record.get().status() != DeviceStatus.ACTIVE || host == null) {
			return Optional.empty();
		}
		return Optional.of(host);
	}

	// ------------------------------------------------------------------ events

	private void onRegistryEvent(DeviceLifecycleEvent event) {
		registryData.setDirty();
		switch (event) {
			case DeviceLifecycleEvent.Registered e -> {
				switch (e.cause()) {
					case NEW -> NexTechLog.DEVICES.debug("Device {} created at {}", e.device().id(), e.device().location());
					case REPAIRED -> NexTechLog.DEVICES.warn("Device {} at {} had no registry record; repaired from its host",
							e.device().id(), e.device().location());
					case DUPLICATE_REASSIGNED -> NexTechLog.DEVICES.warn("Host at {} claimed id {} which belongs to a device elsewhere; assigned new id {}",
							e.device().location(), e.claimedId().map(Object::toString).orElse("?"), e.device().id());
					case TYPE_MISMATCH_REASSIGNED -> NexTechLog.DEVICES.warn("Host at {} claimed id {} of another device type; assigned new id {}",
							e.device().location(), e.claimedId().map(Object::toString).orElse("?"), e.device().id());
				}
			}
			case DeviceLifecycleEvent.Orphaned e -> {
				untrack(e.device().id());
				NexTechLog.DEVICES.warn("Device {} ({}) at {} is now ORPHANED: {}", e.device().id(), e.device().typeId(), e.device().location(), e.reason());
			}
			case DeviceLifecycleEvent.Removed e -> {
				untrack(e.device().id());
				stateData.remove(e.device().id());
				registryData.forget(e.device().id());
				logLifecycle("Device {} removed from {}", e.device().id(), e.device().location());
			}
			case DeviceLifecycleEvent.Relocated e -> NexTechLog.DEVICES.info("Device {} relocated from {} to {}",
					e.device().id(), e.previous(), e.device().location());
			case DeviceLifecycleEvent.Activated e -> logLifecycle("Device {} active at {}", e.device().id(), e.device().location());
			case DeviceLifecycleEvent.Deactivated e -> logLifecycle("Device {} dormant at {}", e.device().id(), e.device().location());
		}
		bus.post(event);
	}

	private static void logLifecycle(String message, Object a, Object b) {
		if (NexTechConfig.get(NexTechConfig.LOG_LIFECYCLE)) {
			NexTechLog.DEVICES.info(message, a, b);
		} else {
			NexTechLog.DEVICES.debug(message, a, b);
		}
	}

	// ------------------------------------------------------------------ DeviceDirectory

	@Override
	public Optional<DeviceInfo> find(DeviceId id) {
		return registry.get(id).map(r -> r);
	}

	@Override
	public Optional<DeviceInfo> findAt(DeviceLocation location) {
		return registry.getAt(location).map(r -> r);
	}

	@Override
	public <T> Optional<T> capability(DeviceId id, CapabilityKey<T> key) {
		Optional<DeviceRecord> record = registry.get(id);
		DeviceHostBlockEntity host = live.get(id);
		if (record.isEmpty() || record.get().status() != DeviceStatus.ACTIVE || host == null) {
			return Optional.empty();
		}
		return host.capabilities().get(key);
	}

	@Override
	public Collection<DeviceInfo> all() {
		return List.copyOf(registry.snapshot());
	}

	// ------------------------------------------------------------------ accessors

	/**
	 * Returns the registry status of a host's device, if the host is bound.
	 *
	 * @param host the host
	 * @return the status
	 */
	public Optional<DeviceStatus> status(DeviceHostBlockEntity host) {
		return host.deviceId().flatMap(registry::get).map(DeviceRecord::status);
	}

	/**
	 * Returns the underlying registry (commands and tests).
	 *
	 * @return the registry
	 */
	public DeviceRegistry registry() {
		return registry;
	}

	/**
	 * Returns the device state store.
	 *
	 * @return the store
	 */
	public DeviceStateSavedData states() {
		return stateData;
	}

	/**
	 * Returns the registry's saved data (commands and tests).
	 *
	 * @return the saved data
	 */
	public DeviceRegistrySavedData registryData() {
		return registryData;
	}

	/**
	 * Returns the number of hosts waiting for reconciliation.
	 *
	 * @return the count
	 */
	public int pendingHostCount() {
		return pendingHosts.size();
	}

	/**
	 * Returns the number of bound, loaded hosts.
	 *
	 * @return the count
	 */
	public int liveHostCount() {
		return live.size();
	}

	/**
	 * Returns the ids of all orphaned records.
	 *
	 * @return ids ordered by id
	 */
	public List<DeviceRecord> orphans() {
		List<DeviceRecord> result = new ArrayList<>();
		for (DeviceRecord r : registry.snapshot()) {
			if (r.status() == DeviceStatus.ORPHANED) {
				result.add(r);
			}
		}
		return result;
	}
}
