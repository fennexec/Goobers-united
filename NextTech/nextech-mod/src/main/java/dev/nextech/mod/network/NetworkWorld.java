package dev.nextech.mod.network;

import dev.nextech.api.device.DeviceLifecycleEvent;
import dev.nextech.api.event.EventBus;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.AccessPolicy;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.MessageTickReport;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.NetworkLifecycle;
import dev.nextech.core.network.RestoreReport;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.device.DeviceManager;
import net.minecraft.server.MinecraftServer;

import java.util.List;
import java.util.Map;

/**
 * Connects the pure-Java {@link NetworkEngine} to the running server's persistence and device
 * lifecycle (M4.5). One instance per server, created with the {@link DeviceManager}.
 *
 * <p>This is deliberately <b>not</b> the M5 game integration: no blocks, cables, commands, player
 * permissions or {@code NetworkService} yet, and no device registers itself with the network. It
 * only does what persistence and lifecycle need:
 * <ul>
 *   <li>loads {@code nextech_network.dat} into the engine at start (every device offline) and saves
 *       the engine's configuration with the world;</li>
 *   <li>installs the access policies plugins registered through {@code NexTechRegistrar};</li>
 *   <li>feeds M1 lifecycle events and live-host changes to a {@link NetworkLifecycle}, so devices go
 *       offline when their chunk unloads, come back when it loads, and are removed when their record
 *       is deleted. It never loads a chunk: whether a device is live is asked of
 *       {@link DeviceManager#liveHost}, which only looks at loaded chunks;</li>
 *   <li>runs the {@code NETWORK} tick phase: lifecycle changes, then message delivery, then the
 *       collected {@link dev.nextech.api.network.NetworkEvent}s are posted on the NexTech event bus.</li>
 * </ul>
 */
public final class NetworkWorld {
	private static final int FAULT_LOG_INTERVAL = 200;

	private final DeviceManager devices;
	private final EventBus bus;
	private final NetworkEngine engine = new NetworkEngine();
	private final NetworkLifecycle lifecycle = new NetworkLifecycle(engine);
	private final NetworkStateSavedData data;
	private final EventBus.Subscription subscription;
	private long savedChanges;
	private long lastFaultLog = Long.MIN_VALUE;
	private long faultCount;

	/**
	 * Creates the network world and restores the saved configuration.
	 *
	 * @param server   the server (the overworld must exist)
	 * @param devices  the device manager
	 * @param bus      the NexTech event bus
	 * @param policies the access policies registered by plugins
	 */
	public NetworkWorld(MinecraftServer server, DeviceManager devices, EventBus bus, Map<NamespacedId, AccessPolicy> policies) {
		this(server.overworld().getDataStorage().computeIfAbsent(NetworkStateSavedData.TYPE), devices, bus, policies);
	}

	private NetworkWorld(NetworkStateSavedData data, DeviceManager devices, EventBus bus, Map<NamespacedId, AccessPolicy> policies) {
		this.devices = devices;
		this.bus = bus;
		this.data = data;
		RestoreReport report = data.attach(engine);
		NexTechLog.DATA.info("Network ready: {} devices, {} cables, {} associations ({} rejected, {} repaired)", report.devices(),
				report.wired(), report.associations(), report.issues(RestoreReport.Action.REJECTED).size(),
				report.issues(RestoreReport.Action.REPAIRED).size());
		for (RestoreReport.Issue issue : report.issues()) {
			NexTechLog.DATA.warn("Network restore {}: {}{}", issue.action(), issue.reason(),
					issue.device().map(id -> " (device " + id + ")").orElse(""));
		}
		for (Map.Entry<NamespacedId, AccessPolicy> policy : policies.entrySet()) {
			NetworkConfigResult result = engine.addAccessPolicy(policy.getKey(), policy.getValue());
			if (result != NetworkConfigResult.OK) {
				NexTechLog.MAIN.error("Could not install network access policy {}: {}", policy.getKey(), result);
			}
		}
		savedChanges = engine.changeCount();
		lifecycle.recheckAll();
		devices.addLiveListener(lifecycle::liveChanged);
		subscription = bus.subscribe(DeviceLifecycleEvent.class, lifecycle::accept);
	}

	/**
	 * Registers a device with the network (the hook M5 will call from the device's capability) and
	 * has its availability checked in the next {@code NETWORK} phase, so a device whose host is
	 * already live comes online.
	 *
	 * @param id         the M1 device id
	 * @param role       the role
	 * @param interfaces the interfaces
	 * @return the engine's result
	 */
	public NetworkConfigResult register(DeviceId id, NetworkRole role, List<InterfaceSpec> interfaces) {
		NetworkConfigResult result = engine.register(id, role, interfaces);
		if (result == NetworkConfigResult.OK) {
			lifecycle.liveChanged(id);
		}
		return result;
	}

	/** Runs the {@code NETWORK} tick phase. */
	public void tick() {
		lifecycle.apply(id -> devices.liveHost(id).isPresent());
		MessageTickReport report = engine.tick();
		logFaults(report);
		engine.publishEvents(bus);
		markDirtyIfChanged();
	}

	/** Marks the saved data dirty if the configuration may have changed (also called before saving). */
	public void markDirtyIfChanged() {
		long changes = engine.changeCount();
		if (changes != savedChanges) {
			savedChanges = changes;
			data.setDirty();
		}
	}

	/** Stops listening to the lifecycle (server stopping). */
	public void close() {
		subscription.close();
	}

	/**
	 * Returns the engine (M5 integration, commands and tests).
	 *
	 * @return the engine
	 */
	public NetworkEngine engine() {
		return engine;
	}

	/**
	 * Returns the saved data (tests).
	 *
	 * @return the saved data
	 */
	public NetworkStateSavedData data() {
		return data;
	}

	private void logFaults(MessageTickReport report) {
		int faults = report.faults().size();
		if (faults == 0 && report.faultsDropped() == 0) {
			return;
		}
		faultCount += faults + report.faultsDropped();
		if (report.tick() - lastFaultLog >= FAULT_LOG_INTERVAL) {
			lastFaultLog = report.tick();
			NexTechLog.MAIN.warn("Network: {} handler, callback or policy failures so far; latest: {}", faultCount,
					faults > 0 ? report.faults().getFirst() : "(not listed)");
		}
	}
}
