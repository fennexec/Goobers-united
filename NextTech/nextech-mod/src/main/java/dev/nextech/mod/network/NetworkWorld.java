package dev.nextech.mod.network;

import dev.nextech.api.device.DeviceLifecycleEvent;
import dev.nextech.api.event.EventBus;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.AccessPolicy;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.network.MessageTickReport;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.NetworkDevice;
import dev.nextech.core.network.NetworkAdmission;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.NetworkLifecycle;
import dev.nextech.core.network.RestoreReport;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.config.NexTechConfig;
import dev.nextech.mod.device.DeviceManager;
import net.minecraft.server.MinecraftServer;

import java.util.Map;
import java.util.Optional;
import java.util.function.LongSupplier;

/**
 * Connects the pure-Java {@link NetworkEngine} to the running server's persistence and device
 * lifecycle (M4.5) and admits devices to it (M5.1). One instance per server, created with the
 * {@link DeviceManager}.
 *
 * <p>This is not yet the rest of the M5 game integration: no cables, commands, player permissions or
 * {@code NetworkService}. It does what persistence, lifecycle and admission need:
 * <ul>
 *   <li>loads {@code nextech_network.dat} into the engine at start (every device offline) and saves
 *       the engine's configuration with the world;</li>
 *   <li>installs the access policies plugins registered through {@code NexTechRegistrar};</li>
 *   <li>feeds M1 lifecycle events and live-host changes to a {@link NetworkLifecycle}, so devices go
 *       offline when their chunk unloads, come back when it loads, and are removed when their record
 *       is deleted. It never loads a chunk: whether a device is live is asked of
 *       {@link DeviceManager#liveHost}, which only looks at loaded chunks;</li>
 *   <li>admits devices through {@link NetworkAdmission} (M5.1): a live host exposing
 *       {@link NexTechCapabilities#NETWORK_DEVICE} is registered, checked or reconfigured from its
 *       declaration; settings a reconfiguration sets aside are kept in the network file. A device is
 *       online only while it is admitted and its host is live; any failure keeps it offline;</li>
 *   <li>runs the {@code NETWORK} tick phase: removals, admission, availability (removing the
 *       handlers of every device found offline), then message delivery, then the collected
 *       {@link dev.nextech.api.network.NetworkEvent}s are posted on the NexTech event bus;</li>
 *   <li>marks {@code nextech_network.dat} dirty before a save only if its content would change, and
 *       removes every handler when the server stops.</li>
 * </ul>
 */
public final class NetworkWorld {
	private static final int FAULT_LOG_INTERVAL = 200;

	private final DeviceManager devices;
	private final EventBus bus;
	private final NetworkEngine engine = new NetworkEngine();
	private final NetworkLifecycle lifecycle = new NetworkLifecycle(engine);
	private final NetworkAdmission admission;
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
		this(server.overworld().getDataStorage().computeIfAbsent(NetworkStateSavedData.TYPE), devices, bus, policies,
				() -> server.overworld().getGameTime());
	}

	private NetworkWorld(NetworkStateSavedData data, DeviceManager devices, EventBus bus, Map<NamespacedId, AccessPolicy> policies,
			LongSupplier gameTime) {
		this.devices = devices;
		this.bus = bus;
		this.data = data;
		data.clock(gameTime);
		this.admission = new NetworkAdmission(engine, lifecycle, new NetworkAdmission.Hosts() {
			@Override
			public boolean isLive(DeviceId id) {
				return devices.liveHost(id).isPresent();
			}

			@Override
			public Optional<NetworkDevice> capability(DeviceId id) {
				return devices.capability(id, NexTechCapabilities.NETWORK_DEVICE);
			}
		}, data.settings());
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
		int withoutRecord = 0;
		for (DeviceId id : engine.deviceIds()) {
			admission.enqueue(id); // restored devices stay offline until admitted again
			if (devices.find(id).isEmpty()) {
				withoutRecord++;
			}
		}
		if (withoutRecord > 0) {
			NexTechLog.DATA.warn("Network: {} saved network devices have no device registry record; their configuration is kept, offline",
					withoutRecord);
		}
		lifecycle.recheckAll();
		devices.addLiveListener(id -> {
			lifecycle.liveChanged(id);
			admission.enqueue(id);
		});
		subscription = bus.subscribe(DeviceLifecycleEvent.class, this::onLifecycle);
	}

	private void onLifecycle(DeviceLifecycleEvent event) {
		lifecycle.accept(event);
		switch (event) {
			case DeviceLifecycleEvent.Removed e -> admission.forget(e.device().id());
			case DeviceLifecycleEvent.Registered e -> admission.enqueue(e.device().id());
			case DeviceLifecycleEvent.Activated e -> admission.enqueue(e.device().id());
			default -> {
			}
		}
	}

	/**
	 * Runs the {@code NETWORK} tick phase: removals, admission, availability (only admitted, live
	 * devices are online; every device found offline loses its handlers), message delivery, events.
	 */
	public void tick() {
		lifecycle.applyRemovals();
		NetworkAdmission.Report admitted = admission.run(NetworkAdmission.clampBudget(NexTechConfig.get(NexTechConfig.NETWORK_ADMISSION_BUDGET)));
		for (NetworkAdmission.Problem problem : admitted.problems()) {
			NexTechLog.MAIN.warn("Network admission of device {}: {} ({})", problem.device(), problem.outcome(), problem.detail());
		}
		lifecycle.apply(this::eligible, engine::unlistenAll);
		MessageTickReport report = engine.tick();
		logFaults(report);
		engine.publishEvents(bus);
	}

	/**
	 * Marks the saved data dirty if the configuration changed (called before every save: Fabric's
	 * {@code BEFORE_SAVE} runs for autosaves, {@code save-all} and the save on server stop). The engine's
	 * change counter only says that something <em>may</em> have changed, so the configuration is then
	 * compared with what the file holds, and the file is rewritten only if it differs (M5.1).
	 */
	public void markDirtyIfChanged() {
		long changes = engine.changeCount();
		if (changes != savedChanges) {
			savedChanges = changes;
			data.markDirtyIfContentChanged();
		}
	}

	/** Stops listening to the lifecycle and removes every message handler (server stopping, §17.3 S4). */
	public void close() {
		subscription.close();
		engine.unlistenAllDevices();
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
	 * Returns the admission queue (diagnostics and tests).
	 *
	 * @return the admission
	 */
	public NetworkAdmission admission() {
		return admission;
	}

	/** A device may be online only while admitted and live; any failure counts as not (fail closed). */
	private boolean eligible(DeviceId id) {
		try {
			return admission.isAdmitted(id) && devices.liveHost(id).isPresent();
		} catch (RuntimeException e) {
			return false;
		}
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
