package dev.nextech.core.energy;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.energy.EnergyUnits;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.energy.TestEndpoints.Cable;
import dev.nextech.core.energy.TestEndpoints.Consumer;
import dev.nextech.core.energy.TestEndpoints.Producer;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The lossless storage bank (docs/BATTERY_BANKS.md §6, §12 A). */
class StorageBankTest {
	static final StorageBankFamily BATTERY = StorageBankFamily.BATTERY;

	static DeviceId id(long n) {
		return new DeviceId(new UUID(1, n));
	}

	static SimpleEnergyStorage cell(long stored) {
		return cell(stored, StorageMode.BOTH);
	}

	static SimpleEnergyStorage cell(long stored, StorageMode mode) {
		SimpleEnergyStorage s = new SimpleEnergyStorage(100_000, 512, 512, EnergyUnits.PPM, EnergyUnits.PPM, mode);
		s.restore(stored, 0);
		return s;
	}

	static StorageBank bank(SimpleEnergyStorage... cells) {
		List<StorageBank.Member> members = new ArrayList<>();
		for (int i = 0; i < cells.length; i++) {
			members.add(new StorageBank.Member(id(i + 1), cells[i]));
		}
		return new StorageBank(BATTERY, members);
	}

	// ------------------------------------------------------------------ constants (§12 A 4a)

	@Test
	void batteryFamilyConstants() {
		assertEquals(512, BATTERY.cellRate());
		assertEquals(100_000, BATTERY.maxCellCapacity());
		assertEquals(64, BATTERY.maxCells());
		assertEquals(32_768, BATTERY.bankMaxRate());
		assertTrue(BATTERY.bankMaxRate() <= EnergyUnits.MAX_RATE);
		assertEquals(6_400_000, BATTERY.bankMaxCapacity());
		assertTrue(BATTERY.bankMaxCapacity() <= EnergyUnits.MAX_ENERGY);
		NamespacedId x = NamespacedId.of("test", "x");
		assertThrows(IllegalArgumentException.class, () -> new StorageBankFamily(x, EnergyUnits.MAX_ENERGY, 1, 2), "capacity overflow");
		assertThrows(IllegalArgumentException.class, () -> new StorageBankFamily(x, 1, EnergyUnits.MAX_RATE, 2), "rate overflow");
		assertThrows(IllegalArgumentException.class, () -> new StorageBankFamily(x, 0, 1, 1));
	}

	// ------------------------------------------------------------------ empty, full, limits

	@Test
	void emptyAndFullBanks() {
		StorageBank empty = bank(cell(0), cell(0), cell(0));
		assertEquals(0, empty.stored());
		assertEquals(300_000, empty.capacity());
		assertEquals(1_536, empty.chargeLimit());
		assertEquals(0, empty.dischargeLimit(), "no energy: nothing out");
		assertThrows(IllegalArgumentException.class, () -> empty.discharge(1));
		StorageBank full = bank(cell(100_000), cell(100_000));
		assertEquals(0, full.chargeLimit(), "no room: nothing in");
		assertEquals(1_024, full.dischargeLimit());
		assertThrows(IllegalArgumentException.class, () -> full.charge(1));
		StorageBank allOff = bank(cell(50_000, StorageMode.DISABLED), cell(50_000, StorageMode.DISABLED));
		assertEquals(0, allOff.chargeLimit());
		assertEquals(0, allOff.dischargeLimit());
	}

	@Test
	void invalidRequestsAreRefusedAndChangeNothing() {
		StorageBank b = bank(cell(10), cell(20));
		for (long bad : new long[] {0, -1, b.chargeLimit() + 1}) {
			assertThrows(IllegalArgumentException.class, () -> b.charge(bad));
		}
		assertThrows(IllegalArgumentException.class, () -> b.discharge(b.dischargeLimit() + 1));
		assertEquals(30, b.stored());
	}

	@Test
	void chargeAndDischargeLimitsAreIndependentAndCapped() {
		SimpleEnergyStorage[] cells = new SimpleEnergyStorage[64];
		for (int i = 0; i < 64; i++) {
			cells[i] = cell(0);
		}
		StorageBank empty64 = bank(cells);
		assertEquals(32_768, empty64.chargeLimit(), "64 full-rate cells: exactly BANK_MAX_RATE");
		assertEquals(0, empty64.dischargeLimit());
		for (int i = 0; i < 64; i++) {
			cells[i] = cell(50_000);
		}
		StorageBank half64 = bank(cells);
		assertEquals(32_768, half64.chargeLimit());
		assertEquals(32_768, half64.dischargeLimit());
		// per-cell limits: a cell with 100 FE gives at most 100, a cell with 99,900 takes at most 100
		StorageBank edges = bank(cell(100), cell(99_900));
		assertEquals(512 + 100, edges.chargeLimit());
		assertEquals(100 + 512, edges.dischargeLimit());
		// modes
		StorageBank modes = bank(cell(50_000), cell(20_000, StorageMode.INPUT_ONLY), cell(80_000, StorageMode.DISABLED));
		assertEquals(150_000, modes.stored());
		assertEquals(1_024, modes.chargeLimit(), "normal + charge-only");
		assertEquals(512, modes.dischargeLimit(), "normal only");
	}

	@Test
	void membersAreValidated() {
		SimpleEnergyStorage lossy = new SimpleEnergyStorage(100_000, 512, 512, 900_000, EnergyUnits.PPM, StorageMode.BOTH);
		assertThrows(IllegalArgumentException.class, () -> bank(cell(0), lossy), "lossy cells are refused");
		assertThrows(IllegalArgumentException.class, () -> new StorageBank(BATTERY, List.of()));
		SimpleEnergyStorage s = cell(0);
		assertThrows(IllegalArgumentException.class,
				() -> new StorageBank(BATTERY, List.of(new StorageBank.Member(id(1), s), new StorageBank.Member(id(1), cell(0)))), "duplicate id");
		assertThrows(IllegalArgumentException.class,
				() -> new StorageBank(BATTERY, List.of(new StorageBank.Member(id(1), s), new StorageBank.Member(id(2), s))), "same storage twice");
		assertThrows(IllegalArgumentException.class, () -> bank(new SimpleEnergyStorage(200_000, 512, 512)), "too large for the family");
		assertThrows(IllegalArgumentException.class, () -> bank(new SimpleEnergyStorage(100_000, 1_024, 512)), "too fast for the family");
		SimpleEnergyStorage[] cells = new SimpleEnergyStorage[65];
		for (int i = 0; i < 65; i++) {
			cells[i] = cell(0);
		}
		assertThrows(IllegalArgumentException.class, () -> bank(cells), "more than 64 cells");
	}

	// ------------------------------------------------------------------ accounting

	@Test
	void chargeAndDischargeMoveExactlyTheAmount() {
		StorageBank b = bank(cell(10_000), cell(90_000), cell(0));
		long before = b.stored();
		b.charge(777);
		assertEquals(before + 777, b.stored());
		b.discharge(1_001);
		assertEquals(before + 777 - 1_001, b.stored());
	}

	@Test
	void documentedExamples() {
		// §6.4: charge 1,200 into rooms 90,000 / 9,000 / 1,000 with limits 512: multi-round capping
		assertArrayEquals(new long[] {512, 512, 176}, StorageBank.allocate(1_200, new long[] {512, 512, 512}, new long[] {90_000, 9_000, 1_000}));
		// §6.4: discharge 1,001 from 30,000 / 90,000: largest remainder to B
		assertArrayEquals(new long[] {250, 751}, StorageBank.allocate(1_001, new long[] {1_000, 1_000}, new long[] {30_000, 90_000}));
		// equal remainders: the earlier member
		assertArrayEquals(new long[] {2, 1, 1}, StorageBank.allocate(4, new long[] {10, 10, 10}, new long[] {1, 1, 1}));
		// limit 0 takes no part, even with weight
		assertArrayEquals(new long[] {0, 5}, StorageBank.allocate(5, new long[] {0, 10}, new long[] {1_000, 1}));
		// no weight at all: equal shares
		assertArrayEquals(new long[] {2, 2, 1}, StorageBank.allocate(5, new long[] {10, 10, 10}, new long[] {0, 0, 0}));
		assertThrows(IllegalArgumentException.class, () -> StorageBank.allocate(31, new long[] {10, 10, 10}, new long[] {1, 1, 1}));
	}

	@Test
	void chargingFillsCellsEvenlyByRoom() {
		StorageBank b = bank(cell(0), cell(50_000));
		long[] plan = b.plan(300, true);
		assertArrayEquals(new long[] {200, 100}, plan, "room 100,000 vs 50,000");
	}

	// ------------------------------------------------------------------ properties

	@Test
	void randomBanksSplitExactlyWithinLimitsWhateverTheMemberOrder() {
		Random random = new Random(7);
		StorageMode[] modes = StorageMode.values();
		for (int round = 0; round < 500; round++) {
			int n = 1 + random.nextInt(64);
			List<StorageBank.Member> members = new ArrayList<>();
			for (int i = 0; i < n; i++) {
				long rate = 1 + random.nextInt(512);
				SimpleEnergyStorage s = new SimpleEnergyStorage(1 + random.nextInt(100_000), rate, 1 + random.nextInt(512), EnergyUnits.PPM,
						EnergyUnits.PPM, modes[random.nextInt(modes.length)]);
				s.restore(random.nextLong(s.capacity() + 1), 0);
				members.add(new StorageBank.Member(new DeviceId(new UUID(random.nextLong(), random.nextLong())), s));
			}
			StorageBank b = new StorageBank(BATTERY, members);
			for (boolean charge : new boolean[] {true, false}) {
				long limit = charge ? b.chargeLimit() : b.dischargeLimit();
				if (limit == 0) {
					continue;
				}
				long x = 1 + random.nextLong(limit);
				long[] plan = b.plan(x, charge);
				long sum = 0;
				for (int i = 0; i < plan.length; i++) {
					SimpleEnergyStorage s = b.members().get(i).storage();
					long li = charge ? s.chargeLimit() : s.dischargeLimit();
					assertTrue(plan[i] >= 0 && plan[i] <= li, "share within the member limit");
					sum += plan[i];
				}
				assertEquals(x, sum, "the shares sum to the amount");
				Map<DeviceId, Long> byId = new HashMap<>();
				for (int i = 0; i < plan.length; i++) {
					byId.put(b.members().get(i).id(), plan[i]);
				}
				for (int shuffle = 0; shuffle < 20; shuffle++) {
					List<StorageBank.Member> copy = new ArrayList<>(members);
					Collections.shuffle(copy, random);
					StorageBank other = new StorageBank(BATTERY, copy);
					long[] again = other.plan(x, charge);
					for (int i = 0; i < again.length; i++) {
						assertEquals(byId.get(other.members().get(i).id()), again[i], "independent of insertion order");
					}
				}
			}
		}
	}

	@Test
	void repeatedOperationsConserveEnergyExactly() {
		Random random = new Random(11);
		SimpleEnergyStorage[] cells = new SimpleEnergyStorage[17];
		for (int i = 0; i < cells.length; i++) {
			cells[i] = cell(random.nextInt(100_001));
		}
		StorageBank b = bank(cells);
		long expected = b.stored();
		for (int op = 0; op < 20_000; op++) {
			boolean charge = random.nextBoolean();
			long limit = charge ? b.chargeLimit() : b.dischargeLimit();
			if (limit == 0) {
				continue;
			}
			long x = 1 + random.nextLong(limit);
			if (charge) {
				b.charge(x);
				expected += x;
			} else {
				b.discharge(x);
				expected -= x;
			}
			assertEquals(expected, b.stored(), "op " + op);
			long sum = 0;
			for (SimpleEnergyStorage c : cells) {
				assertTrue(c.stored() >= 0 && c.stored() <= c.capacity());
				assertEquals(0, c.chargeRemainder(), "lossless: no fractional remainder");
				sum += c.stored();
			}
			assertEquals(expected, sum, "the bank holds nothing of its own");
		}
	}

	/** The §6.2 algorithm computed with BigInteger: the reference for overflow cases. */
	static long[] reference(long amount, long[] limits, long[] weights) {
		int n = limits.length;
		long[] shares = new long[n];
		boolean[] active = new boolean[n];
		for (int i = 0; i < n; i++) {
			active[i] = limits[i] > 0;
		}
		BigInteger rem = BigInteger.valueOf(amount);
		while (rem.signum() > 0) {
			BigInteger w = BigInteger.ZERO;
			int count = 0;
			for (int i = 0; i < n; i++) {
				if (active[i]) {
					w = w.add(BigInteger.valueOf(weights[i]));
					count++;
				}
			}
			boolean equal = w.signum() == 0;
			BigInteger div = equal ? BigInteger.valueOf(count) : w;
			BigInteger[][] qr = new BigInteger[n][];
			boolean capped = false;
			for (int i = 0; i < n; i++) {
				if (active[i]) {
					qr[i] = rem.multiply(BigInteger.valueOf(equal ? 1 : weights[i])).divideAndRemainder(div);
					capped |= qr[i][0].compareTo(BigInteger.valueOf(limits[i])) >= 0;
				}
			}
			if (capped) {
				for (int i = 0; i < n; i++) {
					if (active[i] && qr[i][0].compareTo(BigInteger.valueOf(limits[i])) >= 0) {
						shares[i] = limits[i];
						rem = rem.subtract(BigInteger.valueOf(limits[i]));
						active[i] = false;
					}
				}
				continue;
			}
			BigInteger sum = BigInteger.ZERO;
			for (int i = 0; i < n; i++) {
				if (active[i]) {
					shares[i] = qr[i][0].longValueExact();
					sum = sum.add(qr[i][0]);
				}
			}
			long left = rem.subtract(sum).longValueExact();
			for (; left > 0; left--) {
				int best = -1;
				for (int i = 0; i < n; i++) {
					if (active[i] && (best < 0 || qr[i][1].compareTo(qr[best][1]) > 0)) {
						best = i;
					}
				}
				shares[best]++;
				active[best] = false;
			}
			rem = BigInteger.ZERO;
		}
		return shares;
	}

	@Test
	void overflowSizedValuesMatchTheBigIntegerReference() {
		Random random = new Random(3);
		for (int round = 0; round < 2_000; round++) {
			int n = 1 + random.nextInt(64);
			long[] limits = new long[n];
			long[] weights = new long[n];
			long room = EnergyUnits.MAX_ENERGY;
			long total = 0;
			for (int i = 0; i < n; i++) {
				limits[i] = random.nextLong(EnergyUnits.MAX_RATE / 64 + 1);
				weights[i] = random.nextLong(room / n + 1); // the weights together stay within MAX_ENERGY, near it
				total += limits[i];
			}
			if (total == 0) {
				continue;
			}
			long amount = round % 3 == 0 ? total : 1 + random.nextLong(total);
			assertArrayEquals(reference(amount, limits, weights), StorageBank.allocate(amount, limits, weights), "round " + round);
		}
		// the extreme: amount near MAX_RATE, weights near MAX_ENERGY
		long[] limits = {EnergyUnits.MAX_RATE / 2, EnergyUnits.MAX_RATE / 2};
		long[] weights = {EnergyUnits.MAX_ENERGY / 2, EnergyUnits.MAX_ENERGY / 2 - 1};
		long amount = EnergyUnits.MAX_RATE - 1;
		long[] shares = StorageBank.allocate(amount, limits, weights);
		assertArrayEquals(reference(amount, limits, weights), shares);
		assertEquals(amount, shares[0] + shares[1]);
	}

	// ------------------------------------------------------------------ the energy engine sees one storage

	@Test
	void theGridSeesOneStorageAndKeepsTheBalance() {
		EnergyGrid grid = new EnergyGrid();
		SimpleEnergyStorage a = cell(0);
		SimpleEnergyStorage b = cell(50_000);
		StorageBank bank = bank(a, b);
		Producer gen = new Producer(800);
		Consumer load = new Consumer(300);
		long cable = grid.addConnector(Cable.unlimited());
		grid.connect(cable, grid.addDevice(DeviceEndpoints.of(gen)));
		grid.connect(cable, grid.addDevice(DeviceEndpoints.of(load)));
		grid.connect(cable, grid.addDevice(DeviceEndpoints.of(bank)));
		long before = bank.stored();
		EnergyTickReport r = grid.tick();
		assertTrue(r.networks().get(0).balanced());
		assertEquals(300, load.lastReceived);
		assertEquals(before + (gen.lastAccepted - 300), bank.stored(), "the bank took exactly the producer's surplus");
		assertEquals(a.stored() + b.stored(), bank.stored());
		// no producer: the bank discharges to the consumer, exactly
		gen.offer = 0;
		long mid = bank.stored();
		grid.tick();
		assertEquals(300, load.lastReceived);
		assertEquals(mid - 300, bank.stored());
	}
}
