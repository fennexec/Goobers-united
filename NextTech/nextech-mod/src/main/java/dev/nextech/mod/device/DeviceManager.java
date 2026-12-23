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
	/** Stowed devices in use in a player's hand: live, although at no position (docs/COMPUTER_SYSTEM.md §2.14). */
	private final Set<DeviceId> held = new HashSet<>();
	/** A device was stowed: the registry is written at the end of this tick. */
	private boolean saveSoon;
	/** Devices stowed in this tick, until it is known whether an item for them dropped. */
	private final Map<DeviceId, DeviceHostBlockEntity> awaitingItem = new HashMap<>();
	private final MinecraftServer server;
	private final Registry<DeviceType> types;
	private final EventBus bus;
	private final DeviceRegistry registry;
	private final DeviceRegistrySavedData registryData;
	private final DeviceStateSavedData stateData;
	private final OwnershipService ownership;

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
		this.registryData = overworld.getDataStorage().computeIfAbsent(DeviceRegistrySavedData.TYPE);
		this.stateData = overworld.getDataStorage().computeIfAbsent(DeviceStateSavedData.TYPE);
		this.ownership = new OwnershipService(() -> overworld.getGameTime(), stateData.ownership(), registryData);
		this.registry = new DeviceRegistry(UUID::randomUUID, () -> overworld.getGameTime(), this::onRegistryEvent, ownership);
		ownership.attach(registry);
		DeviceRegistry.LoadReport report = registryData.attach(registry);
		int unknown = ownership.consistencyPass();
		NexTechLog.DEVICES.info("Device registry ready: {} records ({} orphaned, {} load conflicts, {} rejected; {} ownership unknown, {} made unknown at load, {} with ownership conflicts)",
				report.loaded(), registry.count(DeviceStatus.ORPHANED), report.conflicted().size(), report.rejected().size(),
				registry.snapshot().stream().filter(r -> r.ownership() == dev.nextech.core.device.OwnershipState.OWNERSHIP_UNKNOWN).count(),
				unknown, stateData.ownership().conflictDevices().size());
		logBatteryEnergy();
	}

	/** The counts an operator starts recovery from (docs/BATTERY_BANKS.md §10.5): nothing is loaded yet, so only what is certain. */
	private void logBatteryEnergy() {
		long issued = 0;
		long issuedFe = 0;
		for (dev.nextech.mod.device.state.BatteryClaims.Claim c : stateData.claims().all()) {
			if (c.state() == dev.nextech.mod.device.state.BatteryClaims.State.ISSUED) {
				issued++;
				issuedFe += c.stored();
			}
		}
		long lost = 0;
		long lostFe = 0;
		for (DeviceId id : stateData.idsOfType(dev.nextech.mod.content.energy.EnergyDeviceTypes.BATTERY.id())) {
			long stored = stateData.get(id, dev.nextech.mod.content.energy.BatteryBlockEntity.STATE).stored();
			if (stored > 0 && registry.get(id).filter(r -> r.status() != DeviceStatus.ORPHANED).isEmpty()) {
				lost++;
				lostFe += stored;
			}
		}
		NexTechLog.ENERGY.info("Battery energy: {} issued claims ({} FE), {} quarantined claims, {} charged records orphaned or without a registry record ({} FE)",
				issued, issuedFe, stateData.claims().quarantineSize(), lost, lostFe);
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
		UUID ticket = host.stowOnRemoval();
		if (ticket != null && registry.stow(id.get(), location, ticket)) {
			untrack(id.get(), host);
			awaitingItem.put(id.get(), host); // deleted at the end of the tick if nothing dropped
			return;
		}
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
				hostUnloaded(level, host);
			}
		}
	}

	/**
	 * One host leaves the loaded world (its chunk unloads; {@link #chunkUnloaded} calls this for each): it
	 * is unbound and its record becomes dormant. {@link #queueHost} binds it again.
	 *
	 * @param level the level
	 * @param host  the host
	 */
	public void hostUnloaded(ServerLevel level, DeviceHostBlockEntity host) {
		pendingHosts.remove(host);
		host.unbind();
		host.deviceId().ifPresent(id -> {
			if (registry.markDormant(id, Ids.location(level.dimension(), host.getBlockPos()))) {
				untrack(id, host);
			}
		});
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
		if (!awaitingItem.isEmpty()) {
			awaitingItem.forEach((id, host) -> {
				if (!host.stowItemMade()) {
					registry.discardStowed(id); // removed without a drop (/setblock, no block drops): gone, as any device
				}
			});
			saveSoon |= awaitingItem.keySet().stream().anyMatch(id -> registry.get(id).isPresent());
			awaitingItem.clear();
		}
		if (saveSoon) {
			saveSoon = false;
			// The game saves a changed chunk within seconds, this registry only with the world: written now, a crash
			// finds the device carried (or its block back, which then is the device), never a hole it stood in.
			server.overworld().getDataStorage().scheduleSave();
		}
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
		dev.nextech.core.device.PlacementClaim claim = host.placementClaim().orElse(null);
		UUID owner = host.pendingOwner();
		if (owner == null && host.deviceId().isEmpty() && claim != null && claim.id() == null && claim.location().equals(location)
				&& claim.withinWindow(server.overworld().getGameTime())) {
			owner = claim.owner(); // placed by a player, unloaded before its first bind
		}
		DeviceId wanted = host.requestedDevice();
		boolean restore = wanted != null && registry.redeemable(wanted, type.id(), host.stowTicket());
		if (restore) {
			dev.nextech.mod.content.network.HeldLaptops.end(wanted);
			host.claimDevice(wanted);
		}
		HostResolution resolution = registry.reconcileHost(new HostReport(host.deviceId().orElse(null), type.id(), location, owner, claim, host.stowTicket()));
		if (wanted != null) {
			host.requestAnswered(restore);
		}
		DeviceId id = resolution.record().id();
		DeviceHostBlockEntity previous = live.put(id, host);
		boolean bound = previous != host || resolution.outcome() != HostResolution.Outcome.UNCHANGED;
		if (bound) {
			host.bind(id, resolution.idChanged(), ++bindingSerial);
			if (previous == null) {
				sweepQueue.add(id);
			}
		}
		ownership.afterReconcile(host, resolution);
		if (resolution.outcome() == HostResolution.Outcome.RESTORED) {
			host.setChanged(); // the id is new to this block
			dev.nextech.mod.NexTechRuntime.energy().ifPresent(e -> e.devicePlaced(id)); // joins the cables beside it, as any placed device
		}
		if (bound) {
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
			if (held.contains(id)) {
				continue; // queued while it was a block; in the hand it has none to check (HeldLaptops watches it)
			}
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

	/**
	 * Creates a device that is carried from the start, and saves the registry soon: its item is as good as one picked up.
	 *
	 * @param type     its type
	 * @param location where, for the record
	 * @param owner    its owner, or {@code null}
	 * @param ticket   its item's ticket
	 * @return its id
	 */
	public DeviceId createStowed(DeviceType type, DeviceLocation location, @org.jetbrains.annotations.Nullable UUID owner, UUID ticket) {
		DeviceRecord record = registry.createStowed(type.id(), location, owner, ticket);
		ownership.recordCreated(record);
		saveSoon = true;
		return record.id();
	}

	/**
	 * Makes a stowed device live through a host that is in no chunk (a laptop used in the hand). Its record
	 * stays STOWED.
	 *
	 * @param id   the stowed device
	 * @param host its host
	 */
	public void hold(DeviceId id, DeviceHostBlockEntity host) {
		if (registry.get(id).filter(r -> r.status() == DeviceStatus.STOWED).isEmpty() || live.containsKey(id)) {
			throw new IllegalStateException("not a stowed device out of use: " + id);
		}
		held.add(id);
		live.put(id, host);
		host.claimDevice(id);
		host.bind(id, false, ++bindingSerial);
		notifyLive(id);
	}

	/**
	 * Ends {@link #hold}.
	 *
	 * @param id   the device
	 * @param host the host it was held by
	 */
	public void release(DeviceId id, DeviceHostBlockEntity host) {
		host.unbind();
		held.remove(id);
		untrack(id, host);
	}

	/**
	 * Whether a device is live in a player's hand: it has a host, but no block, cables or position of its own.
	 *
	 * @param id the device
	 * @return whether it is
	 */
	public boolean isHeld(DeviceId id) {
		return held.contains(id);
	}

	private boolean usable(DeviceId id, Optional<DeviceRecord> record) {
		return record.isPresent() && (record.get().status() == DeviceStatus.ACTIVE || held.contains(id));
	}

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
		if (!usable(id, record) || host == null) {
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
		if (!usable(id, record) || host == null) {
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
				held.remove(e.device().id());
				stateData.remove(e.device().id());
				ownership.removed(e.device().id());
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
		if (!usable(id, record) || host == null) {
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
	 * Returns the ownership provenance service (commands and tests).
	 *
	 * @return the service
	 */
	public OwnershipService ownership() {
		return ownership;
	}

	/** Serializes read-back tasks on the IO pool, so two never run at once. */
	private java.util.concurrent.CompletableFuture<Void> readBackChain = java.util.concurrent.CompletableFuture.completedFuture(null);

	/**
	 * {@code BEFORE_SAVE} (docs/BATTERY_BANKS.md §16.4): builds the read-back request on the server
	 * thread (pending work only), then reads R and F once each on the IO pool (the same read that
	 * verifies them and refreshes their known-good copies), computes the result there, and hands it
	 * back to the server thread, which validates and applies it. Never blocks the server thread on
	 * I/O; never loads chunks.
	 */
	public void beforeSave() {
		dev.nextech.mod.device.state.OwnershipReadBack.Request request = ownership.prepareReadBack(liveClaims());
		java.nio.file.Path f = dev.nextech.mod.persist.DataFiles.mainPath(server, DeviceStateSavedData.NAME);
		java.nio.file.Path r = dev.nextech.mod.persist.DataFiles.mainPath(server, DeviceRegistrySavedData.NAME);
		java.util.concurrent.Executor io = net.minecraft.Util.ioPool();
		// F first, then R (a claim is confirmed from F; R only ends pending unknown states), each read once
		readBackChain = readBackChain
				.thenCompose(v -> dev.nextech.mod.persist.DataFiles.readVerifyAndRefreshAsync(f, DeviceStateSavedData.NAME, io))
				.thenCompose(fData -> dev.nextech.mod.persist.DataFiles.readVerifyAndRefreshAsync(r, DeviceRegistrySavedData.NAME, io)
						.thenApplyAsync(rData -> dev.nextech.mod.device.state.OwnershipReadBack.compute(request, fData, rData), io))
				.exceptionally(e -> {
					NexTechLog.DATA.error("Ownership read-back failed; nothing confirmed", e);
					return dev.nextech.mod.device.state.OwnershipReadBack.Result.nothing(request.generation());
				})
				.thenAccept(result -> server.execute(() -> ownership.applyReadBack(result, this::claimHost)));
	}

	/**
	 * The same read-back, done synchronously on the calling thread (tests and the crash harness).
	 */
	public void readBackNow() {
		Optional<net.minecraft.nbt.CompoundTag> f = dev.nextech.mod.persist.DataFiles.readVerifyAndRefresh(
				dev.nextech.mod.persist.DataFiles.mainPath(server, DeviceStateSavedData.NAME), DeviceStateSavedData.NAME);
		Optional<net.minecraft.nbt.CompoundTag> r = dev.nextech.mod.persist.DataFiles.readVerifyAndRefresh(
				dev.nextech.mod.persist.DataFiles.mainPath(server, DeviceRegistrySavedData.NAME), DeviceRegistrySavedData.NAME);
		ownership.readBackNow(f, r, liveClaims(), this::claimHost);
	}

	private Map<DeviceId, dev.nextech.core.device.PlacementClaim> liveClaims() {
		Map<DeviceId, dev.nextech.core.device.PlacementClaim> claims = new HashMap<>();
		live.forEach((id, host) -> host.placementClaim().ifPresent(c -> claims.put(id, c)));
		return claims;
	}

	private OwnershipService.ClaimHost claimHost(DeviceId id) {
		DeviceHostBlockEntity host = live.get(id);
		if (host == null || host.isRemoved() || !host.deviceId().equals(Optional.of(id))) {
			return null;
		}
		return new OwnershipService.ClaimHost() {
			@Override
			public Optional<dev.nextech.core.device.PlacementClaim> claim() {
				return host.placementClaim();
			}

			@Override
			public void dropClaim() {
				host.dropPlacementClaim();
			}
		};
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
