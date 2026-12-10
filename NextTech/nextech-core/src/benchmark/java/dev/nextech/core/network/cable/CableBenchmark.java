package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.core.network.NetworkEngine;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * M5.3.1 cable benchmark: {@code ./gradlew :nextech-core:cableBenchmark [-Pquick]} (not part of
 * {@code build}). Measures the reconciler's per-tick cost with the real M4 engine:
 * <ul>
 * <li>cold start: every port of N (1 000 or 10 000) connected in pairs by runs of 50 or 256 cells,
 * all queued at once, ticked to convergence at the minimum (1 100) and default (4 096) budgets;</li>
 * <li>steady churn: cells removed and put back next tick, and a chunk unloaded every 5 ticks and
 * reloaded 10 ticks later, at sustainable rates and at a saturating rate;</li>
 * <li>adversarial: every port linked elsewhere in M4 so each pair needs a three-step
 * replacement, mixed with invalid 256-cell runs (one cell too long, over-linked last cell, dead
 * end) that each remove a saved link;</li>
 * <li>retained heap of the reconciler, with a full backlog and after convergence.</li>
 * </ul>
 * Times are the benchmark thread's CPU time per {@link CableReconciler#tick} call, which includes
 * the M4 connect and disconnect calls it makes. The world is an in-memory map (the mod's chunk
 * attachment lookups are not included). Results hold for this machine and JVM only. Acceptance
 * (M5.3 plan): the worst tick at the default budget is at most 2 ms.
 */
public final class CableBenchmark {
	static final com.sun.management.ThreadMXBean MX = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
	static final int Y0 = 64;
	static final double ACCEPT_MS = 2.0;
	static double worstDefaultMs;

	/** A plain in-memory world. */
	static final class World implements CableWorld {
		final Map<Long, Integer> cells = new HashMap<>();
		final Map<Long, HostRead> hosts = new HashMap<>();
		final Map<DeviceId, CablePos> live = new HashMap<>();
		final Set<Long> unknownChunks = new HashSet<>();
		static final int[] ALL_ZERO = new int[6];

		@Override
		public int cellAt(CablePos pos) {
			if (unknownChunks.contains(pos.chunkKey())) {
				return UNKNOWN;
			}
			Integer mask = cells.get(pos.key());
			return mask == null ? NO_CELL : mask;
		}

		@Override
		public HostRead hostAt(CablePos pos) {
			if (unknownChunks.contains(pos.chunkKey())) {
				return HostRead.UNKNOWN;
			}
			HostRead host = hosts.get(pos.key());
			return host == null ? HostRead.NONE : host;
		}

		@Override
		public CablePos hostOf(DeviceId device) {
			return live.get(device);
		}

		@Override
		public int wiredInterfaceAt(DeviceId device, CableFace face) {
			return live.containsKey(device) ? 0 : UNKNOWN;
		}
	}

	/** A world, its engine and its devices. */
	static final class Setup {
		final World world = new World();
		final NetworkEngine engine = new NetworkEngine();
		final List<DeviceId> devices = new ArrayList<>();
		final List<CablePos> cellsOfRuns = new ArrayList<>();
		int next;

		DeviceId device(CablePos pos) {
			DeviceId id = new DeviceId(new UUID(0xBE7CL, next++));
			check(engine.register(id, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired())) == NetworkConfigResult.OK, "register");
			check(engine.setOnline(id, true) == NetworkConfigResult.OK, "online");
			world.hosts.put(pos.key(), HostRead.bound(id));
			world.live.put(id, pos);
			devices.add(id);
			return id;
		}

		/** Pair {@code i}: a device at x=0, a run along +x and (optionally) a device after it. */
		CablePos origin(int i) {
			return new CablePos(0, Y0 + (i % 64), 2 * (i / 64));
		}

		void pair(int i, int length, boolean farDevice) {
			CablePos a = origin(i);
			device(a);
			CablePos cur = a;
			for (int k = 0; k < length; k++) {
				CablePos nextPos = cur.offset(CableFace.EAST);
				int mask = CableFace.WEST.bit();
				if (k < length - 1 || farDevice) {
					mask |= CableFace.EAST.bit();
				}
				world.cells.put(nextPos.key(), mask);
				cellsOfRuns.add(nextPos);
				cur = nextPos;
			}
			if (farDevice) {
				device(cur.offset(CableFace.EAST));
			}
		}
	}

	record Stats(int ticks, double p50, double p99, double max, int maxUnits, int maxOperation, int maxBacklog, int endBacklog,
			long units, double nsPerUnit, int mutations, int lastMutationTick) {
	}

	static Stats run(CableReconciler reconciler, int budget, int maxTicks, Runnable beforeEachTick, boolean untilIdle) {
		List<Long> cpu = new ArrayList<>();
		int maxUnits = 0;
		int maxOperation = 0;
		int maxBacklog = 0;
		long units = 0;
		long total = 0;
		int mutations = 0;
		int lastMutationTick = -1;
		for (int t = 0; t < maxTicks; t++) {
			if (beforeEachTick != null) {
				beforeEachTick.run();
			}
			long start = MX.getCurrentThreadCpuTime();
			CableReconciler.TickReport tick = reconciler.tick(budget, CableLimits.DEFAULT_MUTATIONS);
			long ns = MX.getCurrentThreadCpuTime() - start;
			cpu.add(ns);
			total += ns;
			units += tick.units();
			mutations += tick.mutations();
			if (tick.mutations() > 0) {
				lastMutationTick = t + 1;
			}
			maxUnits = Math.max(maxUnits, tick.units());
			maxOperation = Math.max(maxOperation, tick.maxOperation());
			maxBacklog = Math.max(maxBacklog, tick.backlog());
			check(tick.units() <= budget || tick.units() == tick.maxOperation(), "budget exceeded: " + tick.units());
			check(tick.maxOperation() <= CableLimits.PROBE_CAP, "operation over its cap: " + tick.maxOperation());
			if (untilIdle && reconciler.backlog() == 0) {
				break;
			}
		}
		long[] sorted = cpu.stream().mapToLong(Long::longValue).sorted().toArray();
		return new Stats(sorted.length, pct(sorted, 0.5), pct(sorted, 0.99), sorted[sorted.length - 1] / 1e6, maxUnits,
				maxOperation, maxBacklog, reconciler.backlog(), units, units == 0 ? 0 : (double) total / units, mutations,
				lastMutationTick);
	}

	static double pct(long[] sorted, double p) {
		return sorted[Math.min(sorted.length - 1, (int) Math.ceil(p * sorted.length) - 1)] / 1e6;
	}

	static void print(String label, int ports, int length, int budget, Stats s) {
		System.out.printf(Locale.ROOT, "%-36s %6d %4d %5d %6d %6d %8.3f %8.3f %8.3f %6d %5d %7d %7d %7.0f %6d%n", label, ports, length,
				budget, s.ticks, s.lastMutationTick, s.p50, s.p99, s.max, s.maxUnits, s.maxOperation, s.maxBacklog, s.endBacklog,
				s.nsPerUnit, s.mutations);
		if (budget == CableLimits.DEFAULT_BUDGET) {
			worstDefaultMs = Math.max(worstDefaultMs, s.max);
		}
	}

	static CableReconciler reconciler(Setup setup) {
		return new CableReconciler(setup.world, new EngineCableLinks(setup.engine), new WorkMeter(), r -> false, r -> {
		});
	}

	// ------------------------------------------------------------------ workloads

	static void cold(int ports, int length, int budget) {
		Setup setup = new Setup();
		for (int i = 0; i < ports / 2; i++) {
			setup.pair(i, length, true);
		}
		CableReconciler reconciler = reconciler(setup);
		setup.devices.forEach(reconciler::deviceLive);
		Stats s = run(reconciler, budget, 1_000_000, null, true);
		for (int i = 0; i < setup.devices.size(); i += 2) {
			check(setup.engine.interfaceInfo(new InterfaceRef(setup.devices.get(i), 0)).orElseThrow().links().size() == 1,
					"not connected");
		}
		print("cold start", ports, length, budget, s);
	}

	static void churn(int ports, int length, int budget, int ticks, int cells, int every) {
		Setup setup = new Setup();
		for (int i = 0; i < ports / 2; i++) {
			setup.pair(i, length, true);
		}
		CableReconciler reconciler = reconciler(setup);
		setup.devices.forEach(reconciler::deviceLive);
		run(reconciler, budget, 1_000_000, null, true);
		Random random = new Random(531);
		List<long[]> removed = new ArrayList<>(); // key, mask, x, y, z
		List<Long> unloaded = new ArrayList<>();
		int[] tick = {0};
		Runnable edits = () -> {
			// put back what was removed last time, then remove new cells
			for (long[] r : removed) {
				setup.world.cells.put(r[0], (int) r[1]);
				reconciler.cellsChanged(new CablePos((int) r[2], (int) r[3], (int) r[4]), (int) r[1]);
			}
			removed.clear();
			for (int k = 0; k < (tick[0] % every == 0 ? cells : 0); k++) {
				CablePos pos = setup.cellsOfRuns.get(random.nextInt(setup.cellsOfRuns.size()));
				Integer mask = setup.world.cells.remove(pos.key());
				if (mask != null) {
					removed.add(new long[] {pos.key(), mask, pos.x(), pos.y(), pos.z()});
					reconciler.cellsChanged(pos, mask);
				}
			}
			// every 5 ticks a chunk unloads; it reloads 10 ticks later
			if (tick[0] % 5 == 0) {
				CablePos pos = setup.cellsOfRuns.get(random.nextInt(setup.cellsOfRuns.size()));
				setup.world.unknownChunks.add(pos.chunkKey());
				unloaded.add(pos.chunkKey());
			}
			if (unloaded.size() > 2) {
				long chunk = unloaded.remove(0);
				setup.world.unknownChunks.remove(chunk);
				reconciler.chunkAccessible(CablePos.chunkX(chunk), CablePos.chunkZ(chunk));
			}
			tick[0]++;
		};
		Stats s = run(reconciler, budget, ticks, edits, false);
		String rate = every == 1 ? cells + " cell/tick" : cells + " cell/" + every + " ticks";
		print("churn " + rate + " + chunk/5 ticks", ports, length, budget, s);
	}

	static void adversarial(int ports, int budget) {
		Setup setup = new Setup();
		int pairs = ports / 2;
		for (int i = 0; i < pairs; i++) {
			switch (i % 4) {
				case 0 -> setup.pair(i, 256, true); // connected, full length, far end has free faces to check
				case 1 -> setup.pair(i, 257, true); // one cell too long
				case 2 -> {
					setup.pair(i, 256, true);
					CablePos last = setup.origin(i).offset(CableFace.EAST);
					for (int k = 1; k < 256; k++) {
						last = last.offset(CableFace.EAST);
					}
					setup.world.cells.put(last.key(), setup.world.cells.get(last.key()) | CableFace.UP.bit()); // over-linked
				}
				default -> setup.pair(i, 256, false); // dead end
			}
		}
		// every port is linked elsewhere in M4: pair i's ports to pair (i+1)'s, crosswise
		List<DeviceId> starts = new ArrayList<>();
		for (DeviceId d : setup.devices) {
			if (setup.world.live.get(d).x() == 0) {
				starts.add(d);
			}
		}
		for (int i = 0; i + 1 < starts.size(); i += 2) {
			setup.engine.connect(new InterfaceRef(starts.get(i), 0), new InterfaceRef(starts.get(i + 1), 0));
		}
		CableReconciler reconciler = reconciler(setup);
		setup.devices.forEach(reconciler::deviceLive);
		Stats s = run(reconciler, budget, 1_000_000, null, true);
		print("adversarial (replace + invalid)", ports, 256, budget, s);
	}

	static void memory(int ports, int length) {
		Setup setup = new Setup();
		for (int i = 0; i < ports / 2; i++) {
			setup.pair(i, length, true);
		}
		gc();
		long base = usedHeap();
		CableReconciler reconciler = reconciler(setup);
		setup.devices.forEach(reconciler::deviceLive);
		for (int i = 0; i < setup.devices.size(); i += 2) {
			reconciler.enqueue(new InterfaceRef(setup.devices.get(i), 0));
		}
		gc();
		long queued = usedHeap();
		run(reconciler, CableLimits.DEFAULT_BUDGET, 1_000_000, null, true);
		gc();
		long settled = usedHeap();
		System.out.printf(Locale.ROOT, "retained heap, %6d ports: reconciler with full backlog %.2f MiB; after convergence %.2f MiB "
				+ "(observations kept per port); includes M4 link growth%n", ports, (queued - base) / 1048576.0,
				(settled - base) / 1048576.0);
		java.lang.ref.Reference.reachabilityFence(reconciler);
		java.lang.ref.Reference.reachabilityFence(setup);
	}

	static void check(boolean condition, String message) {
		if (!condition) {
			throw new IllegalStateException(message);
		}
	}

	static void gc() {
		for (int i = 0; i < 4; i++) {
			System.gc();
			try {
				Thread.sleep(50);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return;
			}
		}
	}

	static long usedHeap() {
		Runtime rt = Runtime.getRuntime();
		return rt.totalMemory() - rt.freeMemory();
	}

	public static void main(String[] args) {
		boolean quick = Arrays.asList(args).contains("quick");
		System.out.printf(Locale.ROOT, "NexTech M5.3.1 cable benchmark — Java %s (%s), %s %s, %d cores, max heap %d MiB%n",
				System.getProperty("java.version"), System.getProperty("java.vm.name"), System.getProperty("os.name"),
				System.getProperty("os.arch"), Runtime.getRuntime().availableProcessors(), Runtime.getRuntime().maxMemory() >> 20);
		// warm-up (not reported)
		PrintGuard.silence(() -> {
			cold(1000, 50, CableLimits.DEFAULT_BUDGET);
			adversarial(1000, CableLimits.DEFAULT_BUDGET);
			churn(1000, 50, CableLimits.DEFAULT_BUDGET, 200, 1, 1);
		});
		worstDefaultMs = 0;
		System.out.println("ticks: ticks run (cold: until the backlog is empty); conv: tick of the last link change; units, maxop: "
				+ "largest units in a tick and in one operation; backlog: largest and final queued work");
		System.out.printf(Locale.ROOT, "%-36s %6s %4s %5s %6s %6s %8s %8s %8s %6s %5s %7s %7s %7s %6s%n", "workload", "ports", "run", "B",
				"ticks", "conv", "p50 ms", "p99 ms", "max ms", "units", "maxop", "backlog", "final", "ns/unit", "muts");
		int[] sizes = quick ? new int[] {1000} : new int[] {1000, 10_000};
		for (int ports : sizes) {
			for (int length : new int[] {50, 256}) {
				for (int budget : new int[] {CableLimits.MIN_BUDGET, CableLimits.DEFAULT_BUDGET}) {
					cold(ports, length, budget);
				}
			}
			int ticks = quick ? 200 : 600;
			// a removed cell is put back next tick: two probes and two to four port traces per cell
			churn(ports, 50, CableLimits.DEFAULT_BUDGET, ticks, 1, 1);
			for (int every : new int[] {1, 2, 3}) {
				churn(ports, 256, CableLimits.DEFAULT_BUDGET, ticks, 1, every);
			}
			for (int every : new int[] {2, 4, 6}) {
				churn(ports, 256, CableLimits.MIN_BUDGET, ticks, 1, every);
			}
			churn(ports, 256, CableLimits.DEFAULT_BUDGET, ticks, 4, 1); // saturating overload
			for (int budget : new int[] {CableLimits.MIN_BUDGET, CableLimits.DEFAULT_BUDGET}) {
				adversarial(ports, budget);
			}
		}
		for (int ports : sizes) {
			memory(ports, 256);
		}
		System.out.printf(Locale.ROOT, "worst tick at the default budget: %.3f ms (acceptance: at most %.1f ms) — %s%n", worstDefaultMs,
				ACCEPT_MS, worstDefaultMs <= ACCEPT_MS ? "MET" : "MISSED");
	}

	/** Runs warm-up code without its output. */
	static final class PrintGuard {
		static void silence(Runnable r) {
			java.io.PrintStream out = System.out;
			System.setOut(new java.io.PrintStream(java.io.OutputStream.nullOutputStream()));
			try {
				r.run();
			} finally {
				System.setOut(out);
			}
		}
	}
}
