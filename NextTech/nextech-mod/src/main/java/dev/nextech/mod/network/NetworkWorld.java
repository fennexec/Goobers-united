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
import dev.nextech.core.network.EngineNetworkService;
import dev.nextech.core.network.HandlerInstaller;
import dev.nextech.core.network.NetworkAdmission;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.NetworkLifecycle;
import dev.nextech.core.network.RestoreReport;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.cable.CableNetwork;
import dev.nextech.mod.config.NexTechConfig;
import dev.nextech.mod.device.DeviceManager;
import net.minecraft.server.MinecraftServer;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * Connects the pure-Java {@link NetworkEngine} to the running server's persistence and device
 * lifecycle (M4.5) and admits devices to it (M5.1). One instance per server, created with the
 * {@link DeviceManager}.
 *
 * <p>This is not yet the rest of the M5 game integration: no cables, commands or player permissions. It
 * does what persistence, lifecycle, admission and message handlers need:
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
 *   <li>installs the message handlers and endpoints of admitted, online devices through a
 *       {@link HandlerInstaller} (M5.2), and removes them on every path that takes a device offline or
 *       binds it again; offers the read-only {@link dev.nextech.api.network.NetworkService};</li>
 *   <li>runs the {@code NETWORK} tick phase: removals, admission, availability (removing the
 *       handlers of every device found offline), handler installation, message delivery, then the collected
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
	private final HandlerInstaller installer;
	private final EngineNetworkService service;
	private final BooleanSupplier serverThread;
	private final Executor serverExecutor;
	private long lastInstallLog = Long.MIN_VALUE;
	private long installTicks;
	private final NetworkStateSavedData data;
	private final EventBus.Subscription subscription;
	private long savedChanges;
	private long lastFaultLog = Long.MIN_VALUE;
	private long faultCount;
	private CableNetwork cables;
	private NetworkBlocks blocks;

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
				() -> server.overworld().getGameTime(), server::isSameThread, server);
		this.cables = new CableNetwork(server, devices, engine, bus);
		this.blocks = new NetworkBlocks(devices, engine, bus);
	}

	private NetworkWorld(NetworkStateSavedData data, DeviceManager devices, EventBus bus, Map<NamespacedId, AccessPolicy> policies,
			LongSupplier gameTime, BooleanSupplier serverThread, Executor serverExecutor) {
		this.devices = devices;
		this.serverThread = serverThread;
		this.serverExecutor = serverExecutor;
		this.installer = new HandlerInstaller(engine, this::admitted, devices::binding, serverThread);
		this.service = new EngineNetworkService(engine, serverThread, installer::isClosed);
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
		}, data.settings(), installer::needsInstallation);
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
		devices.addLiveListener(this::liveChanged);
		subscription = bus.subscribe(DeviceLifecycleEvent.class, this::onLifecycle);
	}

	/**
	 * An M1 live-host notification. They all arrive on the server thread (chunk and block entity events
	 * do); one that does not is handed to the server thread and logged, never handled where it is.
	 */
	private void liveChanged(DeviceId id) {
		if (!serverThread.getAsBoolean()) {
			NexTechLog.MAIN.error("Network: live-host change of device {} reported off the server thread; handled on the server thread", id);
			serverExecutor.execute(() -> liveChanged(id));
			return;
		}
		if (installer.isClosed()) {
			return;
		}
		installer.liveChanged(id); // the old binding's handlers and endpoint end at once
		lifecycle.liveChanged(id);
		admission.enqueue(id);
	}

	private void onLifecycle(DeviceLifecycleEvent event) {
		lifecycle.accept(event);
		switch (event) {
			case DeviceLifecycleEvent.Removed e -> {
				admission.forget(e.device().id());
				installer.forget(e.device().id());
			}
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
		lifecycle.apply(this::eligible, installer::offline);
		installTicks++;
		try {
			HandlerInstaller.Report installed = installer.tick(NexTechConfig.get(NexTechConfig.NETWORK_HANDLER_INSTALL_BUDGET));
			logInstallation(installed);
		} catch (RuntimeException e) {
			NexTechLog.MAIN.error("Network: handler installation failed this tick; message delivery continues", e);
		}
		if (cables != null) {
			try {
				cables.tick();
				blocks.tick();
			} catch (RuntimeException e) {
				NexTechLog.MAIN.error("Network: cable or wireless upkeep failed this tick; message delivery continues", e);
			}
		}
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

	/**
	 * Stops listening to the lifecycle, ends every installation (endpoints throw from now on) and removes
	 * every message handler (server stopping, §17.3 S4).
	 */
	public void close() {
		subscription.close();
		if (cables != null) {
			cables.close();
			blocks.close();
		}
		installer.close();
		engine.unlistenAllDevices();
	}

	/**
	 * Returns the cable network (M5.3), absent in unit-test worlds.
	 *
	 * @return the cables
	 */
	public Optional<CableNetwork> cables() {
		return Optional.ofNullable(cables);
	}

	/**
	 * Returns the network blocks' upkeep: router defaults, wireless coverage and joining (M5.4, M5.5),
	 * absent in unit-test worlds.
	 *
	 * @return the upkeep
	 */
	public Optional<NetworkBlocks> blocks() {
		return Optional.ofNullable(blocks);
	}

	/**
	 * Returns the handler installer (diagnostics and tests).
	 *
	 * @return the installer
	 */
	public HandlerInstaller installer() {
		return installer;
	}

	/**
	 * Returns the read-only network service (M5.2).
	 *
	 * @return the service
	 */
	public EngineNetworkService service() {
		return service;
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

	private boolean admitted(DeviceId id) {
		return admission.isAdmitted(id);
	}

	/** A device may be online only while admitted and live; any failure counts as not (fail closed). */
	/**
	 * A network device's power changed (it is re-checked in the next NETWORK phase). Losing power
	 * takes it offline exactly like unloading its chunk: configuration, cables, wireless settings and
	 * address reservation stay, and it comes back when the power does. Going offline removes its
	 * message handlers (the usual offline path), so getting power back queues them again for devices
	 * that have handlers.
	 *
	 * @param id       the device
	 * @param powered  whether it has power now
	 * @param endpoint whether it is an endpoint (has message handlers to reinstall); told by the host, so
	 *                 receivers are still only read by the installer
	 */
	public void powerChanged(DeviceId id, boolean powered, boolean endpoint) {
		lifecycle.liveChanged(id);
		if (powered && endpoint && !installer.isClosed()) {
			installer.needsInstallation(id);
		}
	}

	private boolean eligible(DeviceId id) {
		try {
			return admission.isAdmitted(id) && devices.liveHost(id)
					.map(host -> !(host instanceof dev.nextech.mod.content.network.NetworkBlockEntity n) || n.hasPower()).orElse(false);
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

	private void logInstallation(HandlerInstaller.Report report) {
		for (HandlerInstaller.Problem problem : report.problems()) {
			NexTechLog.MAIN.warn("Network handlers of device {}: {}{}", problem.device(), problem.kind(),
					problem.detail().isEmpty() ? "" : " (" + problem.detail() + ")");
		}
		if (report.problemsDropped() > 0) {
			NexTechLog.MAIN.warn("Network handlers: {} more changes not listed", report.problemsDropped());
		}
		int failures = installer.failureCount();
		if (failures > 0 && installTicks - lastInstallLog >= FAULT_LOG_INTERVAL) {
			lastInstallLog = installTicks;
			NexTechLog.MAIN.warn("Network: {} devices without their handlers (failed or shared sender), {} waiting", failures, report.pending());
		}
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
