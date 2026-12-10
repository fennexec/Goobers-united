package dev.nextech.core.network;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.MessageHandler;
import dev.nextech.api.network.NetworkSender;
import dev.nextech.core.network.HandlerInstaller.InstallState;
import dev.nextech.core.network.HandlerInstallerTest.Recv;
import dev.nextech.core.network.HandlerInstallerTest.Snd;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M5.2 work budgets and workloads (docs/NETWORK_SYSTEM.md §17.8.5): registration, steady state, churn
 * and collision-heavy placement at 1,000 and 10,000 devices, with install budgets B = 64, 256 and 4096.
 * Every tick's report is checked against the per-tick limits, the invariants are checked periodically,
 * and after the churn settles every device's state is compared with a brute-force model.
 */
class HandlerInstallerWorkloadTest extends NetworkFixture {
	static final NamespacedId[] CHANNELS = new NamespacedId[64];

	static {
		for (int c = 0; c < CHANNELS.length; c++) {
			CHANNELS[c] = NamespacedId.of("test", "c" + c);
		}
	}

	final Map<DeviceId, BindingToken> live = new HashMap<>();
	final Set<DeviceId> admitted = new HashSet<>();
	final List<DeviceId> ids = new ArrayList<>();
	final List<Snd> sharedPool = new ArrayList<>();
	HandlerInstaller installer;
	int budget;
	Random random;
	// per-run statistics
	int ticks;
	int ticksGateClosed;
	int ticksInstallBudgetFull;
	int ticksIndexBudgetFull;
	int ticksDiscoveryBudgetFull;
	int maxInstallUnits;
	int maxIndexUnits;
	int maxDiscovery;
	int maxCheap;

	/** A random declaration: receiver with 1–64 handlers, sender only, both, a shared sender, or nothing. */
	BindingToken declaration(int i) {
		int kind = random.nextInt(10);
		Recv receiver = null;
		NetworkSender sender = null;
		if (kind <= 3 || kind == 7) {
			int handlers = random.nextInt(20) == 0 ? 64 : 1 + random.nextInt(4);
			Map<NamespacedId, MessageHandler> map = new TreeMap<>();
			for (int c = 0; c < handlers; c++) {
				map.put(CHANNELS[c], m -> {
				});
			}
			receiver = new Recv(map);
		}
		if (kind >= 4 && kind <= 7) {
			sender = new Snd();
		} else if (kind == 8) {
			sender = sharedPool.get(random.nextInt(sharedPool.size())); // shared with other devices: conflicts
		}
		return HandlerInstallerTest.token(receiver, sender);
	}

	void bindNotify(DeviceId id, BindingToken token) {
		live.put(id, token);
		installer.liveChanged(id);
		admitted.add(id);
		installer.needsInstallation(id);
	}

	void tick() {
		HandlerInstaller.Report r = installer.tick(budget);
		int b = HandlerInstaller.clampBudget(budget);
		int work = b * HandlerInstaller.WORK_PER_UNIT;
		assertTrue(r.installUnits() <= b, "install units " + r.installUnits() + " > " + b);
		assertTrue(r.discoverySteps() <= work, "discovery " + r.discoverySteps());
		assertTrue(r.indexUnits() <= work, "index " + r.indexUnits());
		assertTrue(r.cheapChecks() <= work, "cheap " + r.cheapChecks());
		assertTrue(r.resolutions() <= HandlerInstaller.RESOLUTIONS_PER_TICK, "resolutions " + r.resolutions());
		assertTrue(r.validations() <= HandlerInstaller.VALIDATIONS_PER_TICK, "validations " + r.validations());
		ticks++;
		ticksGateClosed += r.gateOpen() ? 0 : 1;
		ticksInstallBudgetFull += r.installUnits() > b - HandlerInstaller.MIN_BUDGET ? 1 : 0; // the next device might not fit
		ticksIndexBudgetFull += r.indexUnits() == work ? 1 : 0;
		ticksDiscoveryBudgetFull += r.discoverySteps() == work ? 1 : 0;
		maxInstallUnits = Math.max(maxInstallUnits, r.installUnits());
		maxIndexUnits = Math.max(maxIndexUnits, r.indexUnits());
		maxDiscovery = Math.max(maxDiscovery, r.discoverySteps());
		maxCheap = Math.max(maxCheap, r.cheapChecks());
	}

	/** A late M1 notification, then (for a fresh binding of an admitted device) M5.1's admission hook, as NetworkWorld runs them. */
	void notifyLate(DeviceId id) {
		installer.liveChanged(id);
		if (live.containsKey(id) && admitted.contains(id)) {
			installer.needsInstallation(id);
		}
	}

	int settle() {
		int t = 0;
		while (installer.pendingCount() > 0 || !installer.gateOpen() || installer.index.discoveryBacklog() > 0
				|| installer.index.resolutionBacklog() > 0) {
			tick();
			if (++t > 200_000) {
				throw new AssertionError("did not settle");
			}
		}
		return t;
	}

	/**
	 * @param devices devices
	 * @param b       install budget
	 * @param buckets sender hash buckets (small = collision-heavy)
	 */
	@ParameterizedTest(name = "{0} devices, B={1}, {2} hash buckets")
	@CsvSource({
			"1000, 64, 0",
			"1000, 256, 0",
			"1000, 4096, 0",
			"1000, 64, 8",
			"1000, 256, 8",
			"1000, 4096, 8",
			"10000, 64, 0",
			"10000, 256, 0",
			"10000, 4096, 0",
			"10000, 256, 64"
	})
	void budgetsHoldAndTheResultMatchesTheModel(int devices, int b, int buckets) {
		budget = b;
		random = new Random(devices * 31L + b + buckets);
		installer = buckets == 0
				? new HandlerInstaller(engine, admitted::contains, live::get, () -> true)
				: new HandlerInstaller(engine, admitted::contains, live::get, () -> true, o -> System.identityHashCode(o) % buckets,
						SenderIndex.DEFAULT_WEAK);
		for (int i = 0; i < Math.max(4, devices / 100); i++) {
			sharedPool.add(new Snd());
		}
		long start = System.nanoTime();
		// registration: every device binds and is admitted in one network phase
		for (int i = 0; i < devices; i++) {
			DeviceId d = endpoint(1 + i);
			ids.add(d);
			bindNotify(d, declaration(i));
		}
		int registrationTicks = settle();
		installer.verify();
		checkModel("registration");
		// steady state: nothing changes, so a tick does (almost) nothing
		for (int t = 0; t < 50; t++) {
			HandlerInstaller.Report r = installer.tick(budget);
			assertEquals(0, r.installUnits());
			assertEquals(0, r.discoverySteps());
			assertEquals(0, r.indexUnits());
			assertTrue(r.gateOpen());
		}
		// churn: ~1% of devices change per tick for 200 ticks
		int churnOps = Math.max(1, devices / 100);
		Set<DeviceId> silent = new HashSet<>();
		for (int t = 0; t < 200; t++) {
			for (DeviceId s : silent) {
				notifyLate(s); // the notification of last tick's silent change arrives
			}
			silent.clear();
			for (int k = 0; k < churnOps; k++) {
				DeviceId d = ids.get(random.nextInt(ids.size()));
				switch (random.nextInt(6)) {
					case 0 -> { // unload
						live.remove(d);
						admitted.remove(d);
						installer.liveChanged(d);
						engine.setOnline(d, false);
						installer.offline(d);
					}
					case 1 -> { // (re)load with a new declaration
						engine.setOnline(d, true);
						bindNotify(d, declaration(k));
					}
					case 2 -> installer.needsInstallation(d); // reconfiguration or re-admission
					case 3 -> { // silent unbind or rebind, notified next tick
						if (random.nextBoolean()) {
							live.remove(d);
						} else if (live.containsKey(d)) {
							live.put(d, declaration(k));
						}
						silent.add(d);
					}
					case 4 -> { // offline only
						engine.setOnline(d, false);
						installer.offline(d);
					}
					default -> { // back online
						if (!engine.info(d).orElseThrow().online()) {
							engine.setOnline(d, true);
							installer.needsInstallation(d);
						}
					}
				}
			}
			tick();
			if (t % 50 == 49) {
				installer.verify();
			}
		}
		for (DeviceId s : silent) {
			notifyLate(s);
		}
		int churnSettle = settle();
		installer.verify();
		checkModel("after churn");
		System.out.printf("[M5.2 workload] N=%d B=%d buckets=%s: registration %d ticks, churn settle %d ticks, %d ticks total, "
						+ "gate closed %d, install budget full %d, index budget full %d, discovery budget full %d, "
						+ "max per tick: install %d, index %d, discovery %d, cheap %d; counters %s; %.0f ms%n",
				devices, b, buckets == 0 ? "identity" : String.valueOf(buckets), registrationTicks, churnSettle, ticks, ticksGateClosed,
				ticksInstallBudgetFull, ticksIndexBudgetFull, ticksDiscoveryBudgetFull, maxInstallUnits, maxIndexUnits, maxDiscovery, maxCheap,
				installer.counters(), (System.nanoTime() - start) / 1e6);
	}

	/** Every device's state equals what its live binding, admission and the sharing of its sender say. */
	private void checkModel(String phase) {
		IdentityHashMap<NetworkSender, Integer> holders = new IdentityHashMap<>();
		for (BindingToken t : live.values()) {
			t.capabilities().get(NexTechCapabilities.NETWORK_SENDER).ifPresent(s -> holders.merge(s, 1, Integer::sum));
		}
		for (DeviceId d : ids) {
			BindingToken t = live.get(d);
			boolean online = engine.info(d).orElseThrow().online();
			InstallState state = installer.status(d).state();
			if (!online) {
				assertEquals(InstallState.OFFLINE, state, phase + " " + d);
				continue;
			}
			if (t == null || !admitted.contains(d)) {
				assertEquals(0, engine.handlerCount(d), phase + ": unbound or unadmitted devices have no handlers");
				continue;
			}
			NetworkSender s = t.capabilities().get(NexTechCapabilities.NETWORK_SENDER).orElse(null);
			int handlers = t.capabilities().get(NexTechCapabilities.MESSAGE_RECEIVER).map(r -> r.handlers().size()).orElse(0);
			if (s != null && holders.get(s) > 1) {
				assertEquals(InstallState.SHARED_SENDER_CONFLICT, state, phase + " " + d);
				assertEquals(0, engine.handlerCount(d));
			} else {
				assertEquals(handlers == 0 ? InstallState.INSTALLED_NO_HANDLERS : InstallState.INSTALLED, state, phase + " " + d);
				assertEquals(handlers, engine.handlerCount(d));
				if (s != null) {
					assertEquals(HandlerInstaller.EndpointState.USABLE, installer.status(d).endpoint(), phase + " " + d);
					assertTrue(((Snd) s).endpoint().isValid());
				}
			}
		}
	}
}
