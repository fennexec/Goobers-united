package dev.nextech.core.energy;

import dev.nextech.api.energy.EnergyUnits;
import dev.nextech.core.energy.TestEndpoints.Cable;
import dev.nextech.core.energy.TestEndpoints.Consumer;
import dev.nextech.core.energy.TestEndpoints.Producer;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Randomised checks against independent calculations: an energy audit from the endpoints' own
 * records, an independent max-flow on the uncompressed graph, run-to-run determinism, and
 * equivalence of the shared-pool fast path with the max-flow router.
 */
class EnergyGridPropertyTest {

	/** A random scenario, built identically from a seed. */
	static final class Scenario {
		final EnergyGrid grid;
		final Random rnd;
		final List<Long> conductors = new ArrayList<>();
		final List<Long> switches = new ArrayList<>();
		final List<Long> breakers = new ArrayList<>();
		final List<Long> devices = new ArrayList<>();
		final List<Producer> producers = new ArrayList<>();
		final List<Consumer> consumers = new ArrayList<>();
		final List<SimpleEnergyStorage> storages = new ArrayList<>();
		final List<long[]> links = new ArrayList<>();
		final StringBuilder log = new StringBuilder();
		final boolean lossy;

		Scenario(long seed, int nodes, boolean lossy, boolean unlimitedCablesOnly, EnergyGrid.Settings settings) {
			this.grid = new EnergyGrid(settings);
			this.rnd = new Random(seed);
			this.lossy = lossy;
			for (int i = 0; i < nodes; i++) {
				int kind = unlimitedCablesOnly ? 0 : rnd.nextInt(10);
				long cap = unlimitedCablesOnly ? EnergyUnits.UNLIMITED : (rnd.nextInt(4) == 0 ? EnergyUnits.UNLIMITED : 20 + rnd.nextInt(400));
				int loss = lossy ? rnd.nextInt(30_000) : 0;
				Cable cable = new Cable(cap, loss, Cable.STANDARD);
				long id;
				if (kind == 8) {
					id = grid.addSwitch(cable, rnd.nextBoolean());
					switches.add(id);
				} else if (kind == 9) {
					long rating = 50 + rnd.nextInt(300);
					id = grid.addBreaker(new Cable(rating, loss, Cable.STANDARD), new BreakerSettings(rating, 1 + rnd.nextInt(5), rnd.nextBoolean()));
					breakers.add(id);
				} else {
					id = grid.addConnector(cable);
				}
				if (!conductors.isEmpty()) {
					link(conductors.get(rnd.nextInt(conductors.size())), id);
					if (!unlimitedCablesOnly && rnd.nextInt(4) == 0) {
						link(conductors.get(rnd.nextInt(conductors.size())), id); // loops and parallel paths
					}
				}
				conductors.add(id);
			}
			int deviceCount = Math.max(3, nodes / 3);
			for (int i = 0; i < deviceCount; i++) {
				addRandomDevice(unlimitedCablesOnly);
			}
		}

		void link(long a, long b) {
			if (grid.connect(a, b) == ConnectResult.CONNECTED) {
				links.add(new long[] {a, b});
			}
		}

		void addRandomDevice(boolean poolable) {
			int role = rnd.nextInt(3);
			long id;
			if (role == 0) {
				Producer p = new Producer(rnd.nextInt(300));
				producers.add(p);
				id = grid.addDevice(DeviceEndpoints.of(p));
			} else if (role == 1) {
				Consumer c = new Consumer(rnd.nextInt(300), rnd.nextInt(3));
				c.partial = rnd.nextInt(5) != 0;
				consumers.add(c);
				id = grid.addDevice(DeviceEndpoints.of(c));
			} else {
				SimpleEnergyStorage s = new SimpleEnergyStorage(2000, 1 + rnd.nextInt(150), 1 + rnd.nextInt(150));
				s.restore(rnd.nextInt(2001), 0);
				storages.add(s);
				id = grid.addDevice(DeviceEndpoints.of(s));
			}
			devices.add(id);
			grid.connect(conductors.get(rnd.nextInt(conductors.size())), id);
			if (!poolable && rnd.nextInt(6) == 0) {
				grid.connect(conductors.get(rnd.nextInt(conductors.size())), id);
			}
		}

		/** Random inputs and topology changes, then one tick. */
		EnergyTickReport step(boolean topologyChanges) {
			for (Producer p : producers) {
				if (rnd.nextInt(4) == 0) {
					p.offer = rnd.nextInt(300);
					p.max = Math.max(p.max, p.offer);
				}
			}
			for (Consumer c : consumers) {
				if (rnd.nextInt(4) == 0) {
					c.request = rnd.nextInt(300);
					c.max = Math.max(c.max, c.request);
				}
			}
			if (topologyChanges) {
				switch (rnd.nextInt(6)) {
					case 0 -> {
						if (!switches.isEmpty()) {
							grid.setSwitch(switches.get(rnd.nextInt(switches.size())), rnd.nextBoolean());
						}
					}
					case 1 -> {
						if (!breakers.isEmpty()) {
							grid.resetBreaker(breakers.get(rnd.nextInt(breakers.size())));
						}
					}
					case 2 -> {
						if (!links.isEmpty()) {
							long[] l = links.get(rnd.nextInt(links.size()));
							grid.setConnectionEnabled(l[0], l[1], rnd.nextBoolean());
						}
					}
					case 3 -> link(conductors.get(rnd.nextInt(conductors.size())), conductors.get(rnd.nextInt(conductors.size())));
					case 4 -> {
						if (conductors.size() > 3) {
							long victim = conductors.remove(rnd.nextInt(conductors.size()));
							grid.removeNode(victim);
							switches.remove(victim);
							breakers.remove(victim);
						}
					}
					default -> addRandomDevice(false);
				}
			}
			long storedBefore = storages.stream().mapToLong(SimpleEnergyStorage::stored).sum();
			long acceptedBefore = producers.stream().mapToLong(p -> p.totalAccepted).sum();
			long receivedBefore = consumers.stream().mapToLong(c -> c.totalReceived).sum();
			EnergyTickReport r = grid.tick();
			long storedAfter = storages.stream().mapToLong(SimpleEnergyStorage::stored).sum();
			long produced = producers.stream().mapToLong(p -> p.totalAccepted).sum() - acceptedBefore;
			long received = consumers.stream().mapToLong(c -> c.totalReceived).sum() - receivedBefore;
			long losses = r.total(NetworkReport::losses);
			// Independent audit from the endpoints' own records (storages are lossless here).
			assertEquals(produced + storedBefore, received + storedAfter + losses,
					"energy created or destroyed at tick " + r.tick());
			assertTrue(losses >= 0);
			if (!lossy) {
				assertEquals(0, losses);
			}
			for (NetworkReport n : r.networks()) {
				assertTrue(n.balanced(), n.toString());
				assertTrue(n.consumed() <= n.requested());
				assertTrue(n.produced() <= n.offered());
			}
			for (Producer p : producers) {
				log.append(p.lastAccepted).append(',');
			}
			for (Consumer c : consumers) {
				log.append(c.lastReceived).append(',');
			}
			for (SimpleEnergyStorage s : storages) {
				log.append(s.stored()).append(',');
			}
			log.append('|');
			return r;
		}
	}

	@Test
	void energyIsConservedUnderRandomTopologyChanges() {
		for (long seed = 1; seed <= 40; seed++) {
			Scenario s = new Scenario(seed, 30 + (int) (seed * 3), false, false, EnergyGrid.Settings.DEFAULT);
			for (int t = 0; t < 60; t++) {
				s.step(true);
			}
		}
	}

	@Test
	void lossesAreAccountedExactlyUnderRandomTopologyChanges() {
		for (long seed = 100; seed < 130; seed++) {
			Scenario s = new Scenario(seed, 40, true, false, EnergyGrid.Settings.DEFAULT);
			for (int t = 0; t < 60; t++) {
				s.step(true);
			}
		}
	}

	@Test
	void degradedModeStillConservesEnergy() {
		EnergyGrid.Settings tiny = new EnergyGrid.Settings(2, 16, false, false, 1);
		boolean sawDegraded = false;
		for (long seed = 600; seed < 630; seed++) {
			Scenario s = new Scenario(seed, 40, seed % 2 == 0, false, tiny);
			for (int t = 0; t < 40; t++) {
				EnergyTickReport r = s.step(true);
				sawDegraded |= r.networks().stream().anyMatch(NetworkReport::degraded);
			}
		}
		assertTrue(sawDegraded, "the tiny budget must force degraded mode somewhere");
	}

	@Test
	void resultsAreDeterministic() {
		for (long seed = 7; seed < 17; seed++) {
			Scenario a = new Scenario(seed, 80, true, false, EnergyGrid.Settings.DEFAULT);
			Scenario b = new Scenario(seed, 80, true, false, EnergyGrid.Settings.DEFAULT);
			for (int t = 0; t < 50; t++) {
				a.step(true);
				b.step(true);
			}
			assertEquals(a.log.toString(), b.log.toString(), "seed " + seed);
		}
	}

	@Test
	void sharedPoolFastPathMatchesTheRouter() {
		EnergyGrid.Settings routed = new EnergyGrid.Settings(EnergyGrid.Settings.DEFAULT.proportionalRounds(), 16, true, true);
		for (long seed = 200; seed < 230; seed++) {
			Scenario pool = new Scenario(seed, 25, false, true, EnergyGrid.Settings.DEFAULT);
			Scenario router = new Scenario(seed, 25, false, true, routed);
			for (int t = 0; t < 30; t++) {
				EnergyTickReport rp = pool.step(false);
				EnergyTickReport rr = router.step(false);
				assertTrue(rp.networks().stream().noneMatch(NetworkReport::routed), "unlimited tree uses the pool");
				assertTrue(rr.networks().stream().allMatch(NetworkReport::routed));
			}
			assertEquals(pool.log.toString(), router.log.toString(), "seed " + seed);
		}
	}

	@Test
	void stableAndRecomputedResultsAgree() {
		EnergyGrid.Settings d = EnergyGrid.Settings.DEFAULT;
		EnergyGrid.Settings noReuse = new EnergyGrid.Settings(d.proportionalRounds(), d.maxPartialPasses(), false, true, d.workBudget());
		for (long seed = 300; seed < 310; seed++) {
			Scenario reuse = new Scenario(seed, 60, false, false, EnergyGrid.Settings.DEFAULT);
			Scenario fresh = new Scenario(seed, 60, false, false, noReuse);
			for (int t = 0; t < 40; t++) {
				reuse.step(t % 10 == 0);
				fresh.step(t % 10 == 0);
			}
			assertEquals(reuse.log.toString(), fresh.log.toString(), "seed " + seed);
		}
	}

	/**
	 * Total delivery with unlimited supply and demand must equal an independently computed max-flow
	 * (Edmonds-Karp on the uncompressed graph, every connector split into in/out vertices).
	 */
	@Test
	void deliveredTotalMatchesIndependentMaxFlow() {
		checkAgainstMaxFlow(EnergyGrid.Settings.DEFAULT, true);
	}

	@Test
	void degradedModeNeverExceedsTheIndependentMaxFlow() {
		checkAgainstMaxFlow(new EnergyGrid.Settings(2, 16, false, false, 1), false);
	}

	private static void checkAgainstMaxFlow(EnergyGrid.Settings settings, boolean exact) {
		for (long seed = 500; seed < 560; seed++) {
			Random rnd = new Random(seed);
			EnergyGrid grid = new EnergyGrid(settings);
			int n = 10 + rnd.nextInt(40);
			long[] caps = new long[n];
			long[] ids = new long[n];
			List<int[]> edges = new ArrayList<>();
			for (int i = 0; i < n; i++) {
				caps[i] = 1 + rnd.nextInt(100);
				ids[i] = grid.addConnector(Cable.of(caps[i]));
				if (i > 0) {
					int j = rnd.nextInt(i);
					grid.connect(ids[j], ids[i]);
					edges.add(new int[] {j, i});
				}
				if (i > 1 && rnd.nextInt(3) == 0) {
					int j = rnd.nextInt(i);
					if (grid.connect(ids[j], ids[i]) == ConnectResult.CONNECTED) {
						edges.add(new int[] {j, i});
					}
				}
			}
			int producers = 1 + rnd.nextInt(3);
			int consumers = 1 + rnd.nextInt(3);
			int[] prodAt = new int[producers];
			int[] consAt = new int[consumers];
			List<Consumer> cs = new ArrayList<>();
			for (int i = 0; i < producers; i++) {
				prodAt[i] = rnd.nextInt(n);
				grid.connect(ids[prodAt[i]], grid.addDevice(DeviceEndpoints.of(new Producer(100_000))));
			}
			for (int i = 0; i < consumers; i++) {
				consAt[i] = rnd.nextInt(n);
				Consumer c = new Consumer(100_000);
				cs.add(c);
				grid.connect(ids[consAt[i]], grid.addDevice(DeviceEndpoints.of(c)));
			}
			grid.tick();
			long delivered = cs.stream().mapToLong(c -> c.lastReceived).sum();
			long max = edmondsKarp(n, caps, edges, prodAt, consAt);
			if (exact) {
				assertEquals(max, delivered, "seed " + seed);
			} else {
				assertTrue(delivered <= max, "seed " + seed + ": " + delivered + " > max-flow " + max);
			}
		}
	}

	/** Vertices: 2i = connector i in, 2i+1 = out, then producer devices, consumer devices, S, T. */
	private static long edmondsKarp(int n, long[] caps, List<int[]> edges, int[] prodAt, int[] consAt) {
		int v = 2 * n + prodAt.length + consAt.length + 2;
		int s = v - 2;
		int t = v - 1;
		long[][] cap = new long[v][v];
		long inf = Long.MAX_VALUE / 4;
		for (int i = 0; i < n; i++) {
			cap[2 * i][2 * i + 1] = caps[i];
		}
		for (int[] e : edges) {
			cap[2 * e[0] + 1][2 * e[1]] = inf;
			cap[2 * e[1] + 1][2 * e[0]] = inf;
		}
		for (int i = 0; i < prodAt.length; i++) {
			int d = 2 * n + i;
			cap[s][d] = 100_000;
			cap[d][2 * prodAt[i]] = inf;
		}
		for (int i = 0; i < consAt.length; i++) {
			int d = 2 * n + prodAt.length + i;
			cap[2 * consAt[i] + 1][d] = inf;
			cap[d][t] = 100_000;
		}
		long total = 0;
		while (true) {
			int[] parent = new int[v];
			Arrays.fill(parent, -1);
			parent[s] = s;
			ArrayDeque<Integer> q = new ArrayDeque<>();
			q.add(s);
			while (!q.isEmpty() && parent[t] < 0) {
				int x = q.poll();
				for (int y = 0; y < v; y++) {
					if (parent[y] < 0 && cap[x][y] > 0) {
						parent[y] = x;
						q.add(y);
					}
				}
			}
			if (parent[t] < 0) {
				return total;
			}
			long b = inf;
			for (int y = t; y != s; y = parent[y]) {
				b = Math.min(b, cap[parent[y]][y]);
			}
			for (int y = t; y != s; y = parent[y]) {
				cap[parent[y]][y] -= b;
				cap[y][parent[y]] += b;
			}
			total += b;
		}
	}
}
