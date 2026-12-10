package dev.nextech.core.network;

import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.capability.CapabilityKey;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.MessageHandler;
import dev.nextech.api.network.MessageReceiver;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.NetworkEndpoint;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.NetworkSender;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.ToIntFunction;

/**
 * M5.2 installer and sender index benchmark: {@code ./gradlew :nextech-core:installerBenchmark [-Pquick]}
 * (not part of {@code build}). Measures, at 1 000 and 10 000 devices, the per-tick cost of cold
 * installation with install budgets 64, 256 and 4096, steady state (idle and with 1 % of the devices
 * rebound per tick), collision-heavy sender placement, and retained heap.
 *
 * <p>Each device is an online endpoint with a receiver of 4 handlers and its own sender. Bindings,
 * admission and the server thread are simulated as in the unit tests. Times are the benchmark thread's
 * CPU time per {@link HandlerInstaller#tick} call (the M4 delivery tick is not included). Peak heap is
 * the largest used heap seen after a tick without forcing a collection, so it includes garbage;
 * retained heap is measured after forced collections. Results hold for this machine and JVM only.
 */
public final class InstallerBenchmark {
	static final int HANDLERS = 4;
	static final com.sun.management.ThreadMXBean MX = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
	static final List<NamespacedId> CHANNELS = List.of(NamespacedId.of("bench", "a"), NamespacedId.of("bench", "b"), NamespacedId.of("bench", "c"),
			NamespacedId.of("bench", "d"));

	static final class Token implements BindingToken {
		final Map<CapabilityKey<?>, Object> caps = new HashMap<>();
		private final CapabilityContainer container = new CapabilityContainer() {
			@Override
			@SuppressWarnings("unchecked")
			public <T> Optional<T> get(CapabilityKey<T> key) {
				return Optional.ofNullable((T) caps.get(key));
			}

			@Override
			public Set<CapabilityKey<?>> keys() {
				return caps.keySet();
			}
		};

		@Override
		public CapabilityContainer capabilities() {
			return container;
		}
	}

	static final class Sender implements NetworkSender {
		NetworkEndpoint endpoint;

		@Override
		public void attached(NetworkEndpoint endpoint) {
			this.endpoint = endpoint;
		}
	}

	static final MessageHandler HANDLER = m -> {
	};

	static Token token() {
		Token t = new Token();
		Map<NamespacedId, MessageHandler> handlers = new TreeMap<>();
		for (NamespacedId c : CHANNELS) {
			handlers.put(c, HANDLER);
		}
		MessageReceiver receiver = () -> handlers;
		t.caps.put(NexTechCapabilities.NETWORK_DEVICE, Boolean.TRUE);
		t.caps.put(NexTechCapabilities.MESSAGE_RECEIVER, receiver);
		t.caps.put(NexTechCapabilities.NETWORK_SENDER, new Sender());
		return t;
	}

	static DeviceId id(int n) {
		return new DeviceId(new UUID(0x1A57L, n));
	}

	/** N online endpoints, bound and admitted, nothing installed yet. */
	static final class World {
		final NetworkEngine engine = new NetworkEngine();
		final Map<DeviceId, BindingToken> live = new HashMap<>();
		final List<DeviceId> ids = new ArrayList<>();
		final HandlerInstaller installer;

		World(int n, ToIntFunction<Object> hasher) {
			for (int i = 0; i < n; i++) {
				DeviceId d = id(i);
				check(engine.register(d, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired())) == NetworkConfigResult.OK, "register");
				check(engine.setOnline(d, true) == NetworkConfigResult.OK, "online");
				ids.add(d);
			}
			installer = new HandlerInstaller(engine, live::containsKey, live::get, () -> true, hasher, SenderIndex.DEFAULT_WEAK);
		}

		void bind(DeviceId d) {
			live.put(d, token());
			installer.liveChanged(d);
			installer.needsInstallation(d);
		}
	}

	/** Per-tick statistics of one run. */
	static final class Run {
		final List<Long> cpu = new ArrayList<>();
		int gateClosedAtEnd;
		int indexExhausted;
		int installExhausted;
		long peakHeap;

		void add(long nanos, HandlerInstaller.Report r, int budget) {
			cpu.add(nanos);
			if (!r.gateOpen()) {
				gateClosedAtEnd++;
			}
			if (r.indexUnits() >= budget * HandlerInstaller.WORK_PER_UNIT) {
				indexExhausted++;
			}
			if (r.installUnits() > budget - HANDLERS) {
				installExhausted++;
			}
			peakHeap = Math.max(peakHeap, usedHeap());
		}

		double pct(double p) {
			long[] sorted = cpu.stream().mapToLong(Long::longValue).sorted().toArray();
			if (sorted.length == 0) {
				return 0;
			}
			int index = Math.max(0, Math.min(sorted.length - 1, (int) Math.ceil(p * sorted.length) - 1));
			return sorted[index] / 1e6;
		}

		double totalMs() {
			return cpu.stream().mapToLong(Long::longValue).sum() / 1e6;
		}
	}

	static Run tickUntilInstalled(World w, int budget, int maxTicks) {
		Run run = new Run();
		for (int t = 0; t < maxTicks && (w.installer.installedCount() < w.ids.size() || w.installer.pendingCount() > 0 || !w.installer.gateOpen()); t++) {
			long start = MX.getCurrentThreadCpuTime();
			HandlerInstaller.Report r = w.installer.tick(budget);
			run.add(MX.getCurrentThreadCpuTime() - start, r, budget);
		}
		check(w.installer.installedCount() == w.ids.size(), "all installed: " + w.installer.installedCount());
		return run;
	}

	static void cold(int n, int budget, ToIntFunction<Object> hasher, String label, int rounds, int maxTicks) {
		Run best = null;
		List<Double> totals = new ArrayList<>();
		for (int round = 0; round < rounds + 1; round++) {
			World w = new World(n, hasher);
			gc();
			for (DeviceId d : w.ids) {
				w.bind(d);
			}
			Run run = tickUntilInstalled(w, budget, maxTicks);
			w.installer.verify();
			if (round == 0) {
				continue; // warm-up
			}
			totals.add(run.totalMs());
			if (best == null || run.totalMs() < best.totalMs()) {
				best = run;
			}
		}
		totals.sort(null);
		System.out.printf(Locale.ROOT, "%-30s %6d %5d %7d %9.3f %9.3f %9.3f %10.1f %8d %8d %8d %9d%n", label, n, budget, best.cpu.size(), best.pct(0.5),
				best.pct(0.99), best.pct(1.0), totals.get(totals.size() / 2), best.gateClosedAtEnd, best.indexExhausted, best.installExhausted,
				best.peakHeap >> 20);
	}

	static void steady(int n, int budget) {
		World w = new World(n, System::identityHashCode);
		for (DeviceId d : w.ids) {
			w.bind(d);
		}
		tickUntilInstalled(w, budget, 100_000);
		Run idle = new Run();
		for (int t = 0; t < 400; t++) {
			long start = MX.getCurrentThreadCpuTime();
			HandlerInstaller.Report r = w.installer.tick(budget);
			if (t >= 100) {
				idle.add(MX.getCurrentThreadCpuTime() - start, r, budget);
			}
		}
		Random rnd = new Random(42);
		int churn = Math.max(1, n / 100);
		Run busy = new Run();
		int suspendedAtNotification = 0;
		for (int t = 0; t < 400; t++) {
			for (int k = 0; k < churn; k++) {
				w.bind(w.ids.get(rnd.nextInt(n)));
			}
			if (!w.installer.gateOpen()) {
				suspendedAtNotification++;
			}
			long start = MX.getCurrentThreadCpuTime();
			HandlerInstaller.Report r = w.installer.tick(budget);
			if (t >= 100) {
				busy.add(MX.getCurrentThreadCpuTime() - start, r, budget);
			}
		}
		w.installer.verify();
		System.out.printf(Locale.ROOT, "%-30s %6d %5d %7d %9.3f %9.3f %9.3f %10s %8d %8d %8d %9d%n", "steady, idle", n, budget, idle.cpu.size(), idle.pct(0.5),
				idle.pct(0.99), idle.pct(1.0), "-", idle.gateClosedAtEnd, idle.indexExhausted, idle.installExhausted, idle.peakHeap >> 20);
		System.out.printf(Locale.ROOT, "%-30s %6d %5d %7d %9.3f %9.3f %9.3f %10s %8d %8d %8d %9d%n", "steady, 1% rebound per tick", n, budget,
				busy.cpu.size(), busy.pct(0.5), busy.pct(0.99), busy.pct(1.0), "-", busy.gateClosedAtEnd, busy.indexExhausted, busy.installExhausted,
				busy.peakHeap >> 20);
		System.out.printf(Locale.ROOT, "    churn %d devices/tick: endpoints suspended between the notifications and the tick in %d of 400 ticks; "
				+ "still suspended after the tick in %d of 300 measured ticks; %d devices waiting at the end (install capacity %d devices/tick)%n", churn,
				suspendedAtNotification, busy.gateClosedAtEnd, w.installer.pendingCount(), HandlerInstaller.clampBudget(budget) / HANDLERS);
	}

	static void memory(int n) {
		gc();
		long base = usedHeap();
		World w = new World(n, System::identityHashCode);
		gc();
		long registered = usedHeap();
		for (DeviceId d : w.ids) {
			w.live.put(d, token());
		}
		gc();
		long bound = usedHeap();
		for (DeviceId d : w.ids) {
			w.installer.liveChanged(d);
			w.installer.needsInstallation(d);
		}
		tickUntilInstalled(w, HandlerInstaller.MAX_BUDGET, 100_000);
		gc();
		long installed = usedHeap();
		System.out.printf(Locale.ROOT, "retained heap, %6d devices: engine %.1f MiB; bindings (test tokens) %.1f MiB; installations + claims + engine handlers "
				+ "%.1f MiB (%d bytes per device with 4 handlers and a sender)%n", n, (registered - base) / 1048576.0, (bound - registered) / 1048576.0,
				(installed - bound) / 1048576.0, (installed - bound) / n);
		java.lang.ref.Reference.reachabilityFence(w); // keep the world alive until measured
	}

	static void check(boolean condition, String message) {
		if (!condition) {
			throw new IllegalStateException(message);
		}
	}

	static void gc() {
		for (int i = 0; i < 3; i++) {
			System.gc();
			try {
				Thread.sleep(50);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}

	static long usedHeap() {
		Runtime rt = Runtime.getRuntime();
		return rt.totalMemory() - rt.freeMemory();
	}

	public static void main(String[] args) {
		boolean quick = args.length > 0 && args[0].equals("quick");
		int[] scales = quick ? new int[] {1_000} : new int[] {1_000, 10_000};
		int[] budgets = quick ? new int[] {256} : new int[] {64, 256, 4096};
		System.out.printf(Locale.ROOT, "NexTech M5.2 installer benchmark — Java %s (%s), %s %s, %d cores, max heap %d MiB%n", System.getProperty("java.version"),
				System.getProperty("java.vm.name"), System.getProperty("os.name"), System.getProperty("os.arch"),
				Runtime.getRuntime().availableProcessors(), Runtime.getRuntime().maxMemory() >> 20);
		System.out.println("CPU ms per installer tick (benchmark thread). gate: ticks ending with endpoints suspended; idx/inst: ticks that used all "
				+ "of the index / install budget; peak: largest used heap after a tick (MiB, garbage included)");
		System.out.printf(Locale.ROOT, "%-30s %6s %5s %7s %9s %9s %9s %10s %8s %8s %8s %9s%n", "workload", "N", "B", "ticks", "p50 ms", "p99 ms", "max ms",
				"total ms", "gate", "idx", "inst", "peak MiB");
		for (int n : scales) {
			for (int b : budgets) {
				cold(n, b, System::identityHashCode, "cold install", 3, 100_000);
			}
			for (int b : budgets) {
				steady(n, b);
			}
			int b = quick ? 256 : 4096;
			cold(n, b, o -> System.identityHashCode(o) & 63, "collisions: 64 buckets", 1, 1_000_000);
			cold(n, b, o -> 0, "collisions: one bucket (worst)", 1, 1_000_000);
			if (!quick && n == 10_000) {
				cold(n, 256, o -> 0, "collisions: one bucket (worst)", 1, 1_000_000);
			}
		}
		for (int n : scales) {
			memory(n);
		}
		System.out.println("done");
	}

	private InstallerBenchmark() {
	}
}
