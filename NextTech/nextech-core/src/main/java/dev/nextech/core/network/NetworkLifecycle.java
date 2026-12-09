package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLifecycleEvent;

import java.util.Objects;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Connects the M1 device lifecycle to a {@link NetworkEngine} (docs/NETWORK_SYSTEM.md §9.1). It
 * reuses M1's events and live-host notifications and keeps no device list of its own: the engine is
 * keyed by the same {@link DeviceId}s, and whether a device is live is always asked of M1.
 *
 * <p>Inputs only <em>record</em> the device id (they arrive inside registry and chunk callbacks).
 * {@link #apply} runs in the {@code NETWORK} tick phase and turns them into engine calls, in device
 * id order:
 * <ol>
 *   <li>{@link DeviceLifecycleEvent.Removed}: {@link NetworkEngine#unregister}. The device's
 *       configuration, cables, associations, reservation and access rules go; other devices keep theirs.</li>
 *   <li>Any other event or live-host change: {@link NetworkEngine#setOnline} with whether the device
 *       is live now. Unloading a chunk (dormant) or losing the host (orphaned) only takes the device
 *       offline: its configuration, cables and address reservation stay, so it comes back with the
 *       same address in any load order.</li>
 *   <li>{@link DeviceLifecycleEvent.Relocated}: identity and configuration are kept;
 *       {@link NetworkEngine#coverageChanged} re-checks its wireless range.</li>
 * </ol>
 * All calls of one {@code apply} run in one {@link NetworkEngine#batch} and settle once, with the
 * same result as one by one (tested), so loading many devices of a large network costs one rebuild.
 * Devices the engine does not know are ignored: a device becomes a network device only when its
 * owner registers it (M5, from its capability). Whoever registers a device must then call
 * {@link #liveChanged} for it, so a device registered while its host is already live comes online. A host that claimed another device's id gets a new
 * id from M1 ({@code DUPLICATE_REASSIGNED}); that new id is a new, unregistered network device, so
 * the original's address and connections are never duplicated.
 *
 * <p>Nothing here reads the world, so nothing can load a chunk.
 */
public final class NetworkLifecycle {
	private final NetworkEngine engine;
	private final TreeSet<DeviceId> availability = new TreeSet<>();
	private final TreeSet<DeviceId> removed = new TreeSet<>();
	private final TreeSet<DeviceId> moved = new TreeSet<>();

	/**
	 * Creates the bridge.
	 *
	 * @param engine the engine
	 */
	public NetworkLifecycle(NetworkEngine engine) {
		this.engine = Objects.requireNonNull(engine, "engine");
	}

	/**
	 * Records an M1 lifecycle event. Safe to call from inside registry callbacks.
	 *
	 * @param event the event
	 */
	public void accept(DeviceLifecycleEvent event) {
		DeviceId id = event.device().id();
		switch (event) {
			case DeviceLifecycleEvent.Removed r -> removed.add(id);
			case DeviceLifecycleEvent.Relocated r -> {
				moved.add(id);
				availability.add(id);
			}
			case DeviceLifecycleEvent.Registered r -> availability.add(id);
			case DeviceLifecycleEvent.Activated a -> availability.add(id);
			case DeviceLifecycleEvent.Deactivated d -> availability.add(id);
			case DeviceLifecycleEvent.Orphaned o -> availability.add(id);
		}
	}

	/**
	 * Records that a device's live host changed (M1's live-host listener).
	 *
	 * @param id the device
	 */
	public void liveChanged(DeviceId id) {
		availability.add(Objects.requireNonNull(id, "id"));
	}

	/**
	 * Re-checks every registered device on the next {@link #apply} (after a restore, so devices whose
	 * hosts were already live come online).
	 */
	public void recheckAll() {
		availability.addAll(engine.deviceIds());
	}

	/**
	 * Applies what was recorded. Call once per tick in the {@code NETWORK} phase, before
	 * {@link NetworkEngine#tick()}.
	 *
	 * @param live whether a device's host is loaded and active now (must not load chunks)
	 * @return the number of engine calls made
	 */
	public int apply(Predicate<DeviceId> live) {
		return apply(live, id -> {
		});
	}

	/**
	 * Applies only the recorded removals ({@link DeviceLifecycleEvent.Removed}: {@link NetworkEngine#unregister}),
	 * in one batch (M5.1, additive). The M5 integration calls it before admitting devices, so a host
	 * that claims a deleted device's id in the same tick ({@code REPAIRED}) starts from a clean
	 * slate instead of finding the deleted device's configuration.
	 *
	 * @return the number of devices unregistered
	 */
	public int applyRemovals() {
		if (removed.isEmpty()) {
			return 0;
		}
		int[] calls = new int[1];
		engine.batch(() -> {
			for (DeviceId id : removed) {
				availability.remove(id);
				moved.remove(id);
				if (engine.isRegistered(id)) {
					engine.unregister(id);
					calls[0]++;
				}
			}
		});
		removed.clear();
		return calls[0];
	}

	/**
	 * {@link #apply(Predicate)}, also telling {@code offline} about every registered device found not
	 * live (M5.1, additive). It is called for each such device each time it is checked, whether or not
	 * it was online before, so cleanup that must happen on every offline path (handlers,
	 * docs/NETWORK_SYSTEM.md §17.3 S4) runs on all of them; it must therefore be idempotent.
	 *
	 * @param live    whether a device may be online now (must not load chunks)
	 * @param offline told the id of each registered device found not live
	 * @return the number of engine calls made
	 */
	public int apply(Predicate<DeviceId> live, Consumer<DeviceId> offline) {
		Objects.requireNonNull(offline, "offline");
		if (removed.isEmpty() && availability.isEmpty() && moved.isEmpty()) {
			return 0;
		}
		int[] calls = new int[1];
		// One settle for the whole tick: many devices of one large network loading together cost one
		// rebuild of it (M4.6 benchmark), with the same result as applying them one by one.
		engine.batch(() -> {
			for (DeviceId id : removed) {
				availability.remove(id);
				moved.remove(id);
				if (engine.isRegistered(id)) {
					engine.unregister(id);
					calls[0]++;
				}
			}
			for (DeviceId id : availability) {
				if (engine.isRegistered(id)) {
					boolean on = live.test(id);
					engine.setOnline(id, on);
					if (!on) {
						offline.accept(id);
					}
					calls[0]++;
				}
			}
			for (DeviceId id : moved) {
				if (engine.isRegistered(id)) {
					engine.coverageChanged(id);
					calls[0]++;
				}
			}
		});
		removed.clear();
		availability.clear();
		moved.clear();
		return calls[0];
	}

	/**
	 * Returns the number of devices waiting for {@link #apply}.
	 *
	 * @return the count
	 */
	public int pending() {
		return removed.size() + availability.size() + moved.size();
	}
}
