package dev.nextech.mod.energy;

import dev.nextech.api.device.DeviceId;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Derived battery groups without Minecraft (docs/BATTERY_BANKS.md §2, §5.1, §7.3). */
class BatteryBanksTest {
	static final BatteryBanks.Key A = new BatteryBanks.Key(UUID.randomUUID());
	static final BatteryBanks.Key B = new BatteryBanks.Key(UUID.randomUUID());

	/** Cells on integer positions; a null key is an OWNERSHIP_UNKNOWN cell. */
	static final class World implements BatteryBanks.Cells {
		final Map<DeviceId, long[]> pos = new HashMap<>();
		final Map<String, DeviceId> at = new HashMap<>();
		final Map<DeviceId, BatteryBanks.Key> keys = new HashMap<>();
		final BatteryBanks banks = new BatteryBanks();
		int next;

		DeviceId add(int x, int y, int z, BatteryBanks.Key key) {
			DeviceId id = new DeviceId(new UUID(0, ++next));
			pos.put(id, new long[] {x, y, z});
			at.put(x + "," + y + "," + z, id);
			keys.put(id, key);
			banks.changed(id, key, neighbours(id));
			return id;
		}

		void remove(DeviceId id) {
			Collection<DeviceId> n = neighbours(id);
			long[] p = pos.remove(id);
			at.remove(p[0] + "," + p[1] + "," + p[2]);
			keys.remove(id);
			banks.changed(id, null, n);
		}

		void rekey(DeviceId id, BatteryBanks.Key key) {
			keys.put(id, key);
			banks.changed(id, key, neighbours(id));
		}

		void settle() {
			for (int i = 0; i < 1_000 && banks.pendingCount() > 0; i++) {
				banks.update(this, BatteryBanks.WORK_BUDGET);
			}
			assertEquals(0, banks.pendingCount());
			assertEquals(List.of(), banks.verify(this));
			// the kept OVERSIZED mark (displays) always equals a fresh walk once nothing is pending
			keys.forEach((id, key) -> assertEquals(key != null && BatteryBanks.walk(id, key, this, BatteryBanks.MAX_CELLS + 1).size() > BatteryBanks.MAX_CELLS,
					banks.oversized(id), "oversized mark of " + id));
		}

		@Override
		public BatteryBanks.Key key(DeviceId id) {
			return keys.get(id);
		}

		@Override
		public Collection<DeviceId> neighbours(DeviceId id) {
			long[] p = pos.get(id);
			List<DeviceId> out = new ArrayList<>();
			if (p == null) {
				return out;
			}
			int[][] d = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
			for (int[] v : d) {
				DeviceId n = at.get((p[0] + v[0]) + "," + (p[1] + v[1]) + "," + (p[2] + v[2]));
				if (n != null) {
					out.add(n);
				}
			}
			return out;
		}

		int size(DeviceId id) {
			BatteryBanks.Bank b = banks.bankOf(id);
			return b == null ? 1 : b.members().size();
		}
	}

	@Test
	void adjacentSameKeyCellsFormOneBankAndOthersDoNot() {
		World w = new World();
		DeviceId a1 = w.add(0, 0, 0, A);
		DeviceId a2 = w.add(1, 0, 0, A);
		DeviceId b1 = w.add(2, 0, 0, B);
		DeviceId b2 = w.add(3, 0, 0, B);
		DeviceId u1 = w.add(4, 0, 0, null);
		DeviceId u2 = w.add(5, 0, 0, null);
		DeviceId o1 = w.add(6, 0, 0, BatteryBanks.Key.UNOWNED);
		DeviceId o2 = w.add(6, 1, 0, BatteryBanks.Key.UNOWNED);
		w.settle();
		assertEquals(new TreeSet<>(List.of(a1, a2)), w.banks.bankOf(a1).members());
		assertEquals(new TreeSet<>(List.of(b1, b2)), w.banks.bankOf(b1).members());
		assertNull(w.banks.bankOf(u1), "unknown ownership never groups");
		assertNull(w.banks.bankOf(u2), "not even with another unknown cell");
		assertEquals(new TreeSet<>(List.of(o1, o2)), w.banks.bankOf(o1).members(), "known-unowned groups with known-unowned");
		assertEquals(3, w.banks.banks().size());
	}

	@Test
	void bridgesMergeRemovalsSplitAndKeyChangesRegroup() {
		World w = new World();
		DeviceId l1 = w.add(0, 0, 0, A);
		DeviceId l2 = w.add(1, 0, 0, A);
		DeviceId r1 = w.add(3, 0, 0, A);
		DeviceId r2 = w.add(4, 0, 0, A);
		w.settle();
		assertEquals(2, w.banks.banks().size());
		DeviceId bridge = w.add(2, 0, 0, A);
		w.settle();
		assertEquals(5, w.size(l1));
		assertEquals(w.banks.bankOf(l1), w.banks.bankOf(r2));
		w.remove(bridge);
		w.settle();
		assertEquals(2, w.size(l1));
		assertEquals(2, w.size(r1));
		w.rekey(l2, B);
		w.settle();
		assertNull(w.banks.bankOf(l1));
		assertNull(w.banks.bankOf(l2));
		w.rekey(l2, null);
		w.settle();
		assertNull(w.banks.bankOf(l2));
		assertEquals(2, w.size(r1));
	}

	@Test
	void sixtyFourCellsBankAndSixtyFiveDoNot() {
		World w = new World();
		List<DeviceId> cube = new ArrayList<>();
		for (int x = 0; x < 4; x++) {
			for (int y = 0; y < 4; y++) {
				for (int z = 0; z < 4; z++) {
					cube.add(w.add(x, y, z, A));
				}
			}
		}
		w.settle();
		assertEquals(64, w.size(cube.get(0)));
		DeviceId extra = w.add(4, 0, 0, A);
		w.settle();
		for (DeviceId c : cube) {
			assertNull(w.banks.bankOf(c), "a group of 65 works singly");
		}
		assertNull(w.banks.bankOf(extra));
		assertEquals(0, w.banks.banks().size());
		w.remove(extra);
		w.settle();
		assertEquals(64, w.size(cube.get(63)));
	}

	@Test
	void largeGroupsSplitUnderTheBudgetAndNeverExceedSixtyFour() {
		World w = new World();
		List<DeviceId> slab = new ArrayList<>();
		for (int x = 0; x < 40; x++) {
			for (int z = 0; z < 25; z++) {
				slab.add(w.add(x, 0, z, A)); // 1,000 cells
			}
		}
		int rounds = 0;
		while (w.banks.pendingCount() > 0) {
			w.banks.update(w, 200);
			rounds++;
			for (BatteryBanks.Bank b : w.banks.banks()) {
				assertTrue(b.members().size() <= 64);
			}
		}
		assertTrue(rounds > 1, "the budget spread the walks over several ticks");
		assertEquals(0, w.banks.banks().size(), "1,000 connected cells: OVERSIZED, all single");
		// cut a 5 × 5 piece off by removing a ring around it: that piece becomes a bank
		for (int x = 0; x <= 5; x++) {
			w.remove(w.at.get(x + ",0,5"));
		}
		for (int z = 0; z < 5; z++) {
			w.remove(w.at.get("5,0," + z));
		}
		w.settle();
		assertEquals(25, w.size(w.at.get("0,0,0")));
	}

	/** Random growth, cuts and key changes around the limit: settle() compares every mark with a fresh walk. */
	@Test
	void theOversizedMarkFollowsRandomChanges() {
		Random random = new Random(11);
		World w = new World();
		int marked = 0;
		int banked = 0;
		for (int step = 0; step < 1_500; step++) {
			String at = random.nextInt(9) + "," + random.nextInt(2) + "," + random.nextInt(9);
			DeviceId there = w.at.get(at);
			int roll = random.nextInt(10);
			if (there == null) {
				String[] c = at.split(",");
				w.add(Integer.parseInt(c[0]), Integer.parseInt(c[1]), Integer.parseInt(c[2]), A);
			} else if (roll < 3) {
				w.remove(there);
			} else if (roll < 5) {
				w.rekey(there, roll == 3 ? B : null);
			}
			if (step % 3 == 0) {
				w.settle();
				marked += w.keys.keySet().stream().anyMatch(w.banks::oversized) ? 1 : 0;
				banked += w.banks.banks().isEmpty() ? 0 : 1;
			}
		}
		assertTrue(marked > 20 && banked > 20, "both sides of the limit were seen: " + marked + " oversized, " + banked + " with banks");
	}

	@Test
	void theResultDoesNotDependOnTheOrderCellsArrive() {
		List<int[]> cells = new ArrayList<>();
		Random random = new Random(5);
		Set<String> taken = new HashSet<>();
		for (int i = 0; i < 300; i++) {
			int[] c = {random.nextInt(12), random.nextInt(4), random.nextInt(12), random.nextInt(3)};
			if (taken.add(c[0] + "," + c[1] + "," + c[2])) {
				cells.add(c); // one cell, one key per position: every order builds the same world
			}
		}
		Set<Set<String>> first = null;
		for (int round = 0; round < 10; round++) {
			List<int[]> order = new ArrayList<>(cells);
			Collections.shuffle(order, random);
			World w = new World();
			for (int[] c : order) {
				if (!w.at.containsKey(c[0] + "," + c[1] + "," + c[2])) {
					w.add(c[0], c[1], c[2], c[3] == 0 ? A : c[3] == 1 ? B : null);
				}
			}
			w.settle();
			Set<Set<String>> groups = new HashSet<>();
			for (BatteryBanks.Bank b : w.banks.banks()) {
				Set<String> g = new HashSet<>();
				for (DeviceId m : b.members()) {
					long[] p = w.pos.get(m);
					g.add(p[0] + "," + p[1] + "," + p[2]);
				}
				groups.add(g);
			}
			if (first == null) {
				first = groups;
				assertNotNull(first);
			} else {
				assertEquals(first, groups, "round " + round);
			}
		}
	}

	@Test
	void pendingBanksKeepTheirMembershipAndNeverGrowBeforeTheirWalk() {
		World w = new World();
		List<DeviceId> row = new ArrayList<>();
		for (int x = 0; x < 5; x++) {
			row.add(w.add(x, 0, 0, A));
		}
		w.settle();
		BatteryBanks.Bank five = w.banks.bankOf(row.get(0));
		assertEquals(5, five.members().size());
		// removal: the cell leaves at once; the two pieces share the shrunk bank until their split check
		w.remove(row.get(2));
		BatteryBanks.Bank shrunk = w.banks.bankOf(row.get(0));
		assertEquals(new TreeSet<>(List.of(row.get(0), row.get(1), row.get(3), row.get(4))), shrunk.members());
		assertEquals(shrunk, w.banks.bankOf(row.get(4)));
		w.settle();
		assertEquals(2, w.size(row.get(0)));
		assertEquals(2, w.size(row.get(4)));
		assertTrue(w.banks.bankOf(row.get(0)) != w.banks.bankOf(row.get(4)));
		// addition: the bridge stays single and both banks keep their members while the walk is pending
		BatteryBanks.Bank left = w.banks.bankOf(row.get(0));
		BatteryBanks.Bank right = w.banks.bankOf(row.get(4));
		DeviceId bridge = w.add(2, 0, 0, A);
		assertNull(w.banks.bankOf(bridge));
		assertEquals(left, w.banks.bankOf(row.get(1)));
		assertEquals(right, w.banks.bankOf(row.get(3)));
		// a tiny budget: one walk per update; no bank ever holds more cells than the group it was walked as
		int updates = 0;
		while (w.banks.pendingCount() > 0) {
			w.banks.update(w, 1);
			updates++;
			for (BatteryBanks.Bank b : w.banks.banks()) {
				assertTrue(b.members().size() <= 5);
			}
		}
		assertEquals(5, w.size(bridge));
		assertTrue(updates >= 1);
		assertEquals(List.of(), w.banks.verify(w));
		// a key change leaves at once: never two keys in one bank, even while walks are pending
		w.rekey(row.get(4), B);
		assertNull(w.banks.bankOf(row.get(4)));
		assertEquals(4, w.size(row.get(0)));
		w.settle();
		assertEquals(4, w.size(row.get(0)));
	}
}
