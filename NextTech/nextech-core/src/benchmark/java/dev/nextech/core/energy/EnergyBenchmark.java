package dev.nextech.core.energy;

import dev.nextech.api.energy.EnergyConnector;
import dev.nextech.api.energy.EnergyConsumer;
import dev.nextech.api.energy.EnergyProducer;
import dev.nextech.api.energy.EnergyUnits;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Reproducible energy-engine benchmark ({@code ./gradlew :nextech-core:energyBenchmark}).
 *
 * <p>Every workload is built from a fixed seed. Node counts include cables and devices. Each
 * workload runs a warm-up, then measures wall time per {@link EnergyGrid#tick()} (including all
 * topology processing) and bytes allocated per tick on the benchmark thread.
 */
public final class EnergyBenchmark {
	private EnergyBenchmark() {
	}

	record Cable(long transferCapacity) implements EnergyConnector {
	}

	static final class Gen implements EnergyProducer {
		long offer;
		final long max;

		Gen(long offer) {
			this.offer = offer;
			this.max = offer * 2;
		}

		@Override
		public long maxProduction() {
			return max;
		}

		@Override
		public long offer() {
			return offer;
		}

		@Override
		public void onProduced(long accepted) {
		}
	}

	static final class Load implements EnergyConsumer {
		long request;
		final int priority;

		Load(long request, int priority) {
			this.request = request;
			this.priority = priority;
		}

		@Override
		public long maxConsumption() {
			return 1_000_000;
		}

		@Override
		public long request() {
			return request;
		}

		@Override
		public int priority() {
			return priority;
		}

		@Override
		public void onReceived(long received, long requested) {
		}
	}

	/** A square lattice of cables with devices attached; loops everywhere. */
	static class Lattice {
		final EnergyGrid grid = new EnergyGrid();
		final Random rnd;
		final long[] cables;
		final int side;
		final List<Gen> gens = new ArrayList<>();
		final List<Load> loads = new ArrayList<>();
		final List<long[]> cableLinks = new ArrayList<>();
		long splitSwitch = -1;

		Lattice(long seed) {
			rnd = new Random(seed);
			cables = new long[0];
			side = 0;
		}

		Lattice(int nodes, long seed, boolean limited, boolean twoHalves) {
			rnd = new Random(seed);
			int cableCount = (int) (nodes * 0.8);
			side = Math.max(2, (int) Math.sqrt(cableCount));
			cables = new long[side * side];
			for (int i = 0; i < cables.length; i++) {
				long cap = limited ? 200 + rnd.nextInt(800) : EnergyUnits.UNLIMITED;
				cables[i] = grid.addConnector(new Cable(cap));
			}
			for (int y = 0; y < side; y++) {
				for (int x = 0; x < side; x++) {
					int i = y * side + x;
					if (x + 1 < side && !(twoHalves && x + 1 == side / 2)) {
						link(cables[i], cables[i + 1]);
					}
					if (y + 1 < side) {
						link(cables[i], cables[i + side]);
					}
				}
			}
			if (twoHalves) {
				splitSwitch = grid.addSwitch(new Cable(EnergyUnits.UNLIMITED), true);
				grid.connect(cables[side / 2 - 1], splitSwitch);
				grid.connect(splitSwitch, cables[side / 2]);
			}
			attachDevices(cables, nodes - cables.length - (twoHalves ? 1 : 0));
		}

		void attachDevices(long[] at, int devices) {
			for (int d = 0; d < devices; d++) {
				long node = at[rnd.nextInt(at.length)];
				int role = rnd.nextInt(10);
				long id;
				if (role < 3) {
					Gen g = new Gen(100 + rnd.nextInt(400));
					gens.add(g);
					id = grid.addDevice(DeviceEndpoints.of(g));
				} else if (role < 7) {
					Load l = new Load(50 + rnd.nextInt(450), rnd.nextInt(3));
					loads.add(l);
					id = grid.addDevice(DeviceEndpoints.of(l));
				} else {
					SimpleEnergyStorage st = new SimpleEnergyStorage(1_000_000_000L, 200, 200);
					st.restore(500_000_000L, 0);
					id = grid.addDevice(DeviceEndpoints.of(st));
				}
				grid.connect(node, id);
			}
		}

		void link(long a, long b) {
			grid.connect(a, b);
			cableLinks.add(new long[] {a, b});
		}

		void varyInputs() {
			for (int i = 0; i < 20 && !gens.isEmpty(); i++) {
				Gen g = gens.get(rnd.nextInt(gens.size()));
				g.offer = rnd.nextInt((int) g.max);
			}
			for (int i = 0; i < 20 && !loads.isEmpty(); i++) {
				Load l = loads.get(rnd.nextInt(loads.size()));
				l.request = 50 + rnd.nextInt(450);
			}
		}

		/** Disable or re-enable one random cable connection. */
		void churn() {
			long[] l = cableLinks.get(rnd.nextInt(cableLinks.size()));
			grid.setConnectionEnabled(l[0], l[1], rnd.nextBoolean());
		}
	}

	/**
	 * "Base wiring": a backbone cable with branches (like a real base), a few cross links forming
	 * loops, 80 % cables and 20 % devices. Capacities are high (normal) or low (overloaded).
	 */
	static final class Wiring extends Lattice {
		final long[] wire;

		Wiring(int nodes, long seed, boolean overloaded) {
			super(seed);
			int cableCount = (int) (nodes * 0.8);
			wire = new long[cableCount];
			for (int i = 0; i < cableCount; i++) {
				long cap = overloaded ? 150 + rnd.nextInt(350) : 20_000 + rnd.nextInt(20_000);
				wire[i] = grid.addConnector(new Cable(cap));
				if (i > 0) {
					// mostly extend the previous run, sometimes branch off an earlier cable
					int parent = rnd.nextInt(8) == 0 ? rnd.nextInt(i) : i - 1;
					link(wire[parent], wire[i]);
				}
			}
			for (int i = 0; i < cableCount / 50; i++) {
				link(wire[rnd.nextInt(cableCount)], wire[rnd.nextInt(cableCount)]); // loops
			}
			attachDevices(wire, nodes - cableCount);
		}
	}

	interface Workload {
		Lattice build(int nodes);

		void beforeTick(Lattice l, int tick);
	}

	public static void main(String[] args) {
		int[] sizes = {100, 1_000, 10_000};
		System.out.printf("NexTech energy benchmark — Java %s, %s, %d cores%n", System.getProperty("java.version"),
				System.getProperty("os.arch"), Runtime.getRuntime().availableProcessors());
		System.out.printf("%-36s %6s %9s %9s %9s %9s %10s  %s%n", "workload", "nodes", "mean µs", "p50 µs", "p95 µs", "max µs", "bytes/tick", "solver path (share of network-ticks)");
		run("mesh: stable, unlimited", sizes, n -> new Lattice(n, 1, false, false), (l, t) -> { });
		run("mesh: stable, limited", sizes, n -> new Lattice(n, 2, true, false), (l, t) -> { });
		run("mesh: varying, unlimited", sizes, n -> new Lattice(n, 3, false, false), (l, t) -> l.varyInputs());
		run("mesh: varying, limited, overloaded", sizes, n -> new Lattice(n, 4, true, false), (l, t) -> l.varyInputs());
		run("wiring: varying, normal capacity", sizes, n -> new Wiring(n, 7, false), (l, t) -> l.varyInputs());
		run("wiring: varying, overloaded", sizes, n -> new Wiring(n, 8, true), (l, t) -> l.varyInputs());
		run("mesh: switch toggled every tick", sizes, n -> new Lattice(n, 5, false, true),
				(l, t) -> l.grid.setSwitch(l.splitSwitch, t % 2 == 0));
		run("wiring: connection churn every tick", sizes, n -> new Wiring(n, 6, false), (l, t) -> {
			l.churn();
			l.varyInputs();
		});
	}

	private static void run(String name, int[] sizes, java.util.function.IntFunction<Lattice> build,
							java.util.function.ObjIntConsumer<Lattice> before) {
		com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
		long thread = Thread.currentThread().threadId();
		for (int n : sizes) {
			Lattice l = build.apply(n);
			int warm = n >= 10_000 ? 200 : 500;
			int measure = n >= 10_000 ? 500 : 2000;
			for (int t = 0; t < warm; t++) {
				before.accept(l, t);
				l.grid.tick();
			}
			long[] times = new long[measure];
			long[] modes = new long[5]; // pool, routed-fits, constrained, degraded, reused
			long bytes0 = mx.getThreadAllocatedBytes(thread);
			for (int t = 0; t < measure; t++) {
				before.accept(l, warm + t);
				long t0 = System.nanoTime();
				EnergyTickReport r = l.grid.tick();
				times[t] = System.nanoTime() - t0;
				for (NetworkReport nr : r.networks()) {
					if (nr.reused()) {
						modes[4]++;
					} else if (!nr.routed()) {
						modes[0]++;
					} else if (nr.degraded()) {
						modes[3]++;
					} else if (nr.constrained()) {
						modes[2]++;
					} else {
						modes[1]++;
					}
				}
			}
			long bytes = (mx.getThreadAllocatedBytes(thread) - bytes0) / measure;
			Arrays.sort(times);
			double mean = Arrays.stream(times).average().orElse(0) / 1000.0;
			long total = Arrays.stream(modes).sum();
			String[] names = {"pool", "fits", "constrained", "degraded", "reused"};
			StringBuilder mode = new StringBuilder();
			for (int i = 0; i < 5; i++) {
				if (modes[i] > 0) {
					mode.append(names[i]).append(' ').append(Math.round(100.0 * modes[i] / total)).append("% ");
				}
			}
			System.out.printf("%-36s %6d %9.1f %9.1f %9.1f %9.1f %10d  %s%n", name, l.grid.nodeCount(), mean,
					times[measure / 2] / 1000.0, times[(int) (measure * 0.95)] / 1000.0, times[measure - 1] / 1000.0,
					bytes, mode.toString().trim());
		}
	}
}
