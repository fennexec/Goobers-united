package dev.nextech.core.energy;

import dev.nextech.api.energy.EnergyStorage;
import dev.nextech.core.energy.TestEndpoints.Cable;
import dev.nextech.core.energy.TestEndpoints.Consumer;
import dev.nextech.core.energy.TestEndpoints.Producer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Battery banks phase 0 (docs/BATTERY_BANKS.md §7.2, §11): what storage netting (POWER_SYSTEM.md §5
 * rule 7) guarantees today for one storage endpoint. Pins current behaviour; it does not change it.
 */
class StorageNettingTest {
	private final EnergyGrid grid = new EnergyGrid();

	/** Counts the engine's calls; delegates everything to a lossless battery. */
	static final class CountingStorage implements EnergyStorage {
		final SimpleEnergyStorage inner;
		int charges;
		int discharges;
		int callsThisTick;
		int maxCallsInATick;

		CountingStorage(long capacity, long rate, long stored) {
			inner = new SimpleEnergyStorage(capacity, rate, rate);
			inner.restore(stored, 0);
		}

		void newTick() {
			maxCallsInATick = Math.max(maxCallsInATick, callsThisTick);
			callsThisTick = 0;
		}

		@Override
		public long stored() {
			return inner.stored();
		}

		@Override
		public long capacity() {
			return inner.capacity();
		}

		@Override
		public long chargeLimit() {
			return inner.chargeLimit();
		}

		@Override
		public long dischargeLimit() {
			return inner.dischargeLimit();
		}

		@Override
		public void charge(long amount) {
			charges++;
			callsThisTick++;
			inner.charge(amount);
		}

		@Override
		public void discharge(long amount) {
			discharges++;
			callsThisTick++;
			inner.discharge(amount);
		}
	}

	private long cable() {
		return grid.addConnector(Cable.unlimited());
	}

	private void link(long a, long b) {
		assertEquals(ConnectResult.CONNECTED, grid.connect(a, b));
	}

	/**
	 * A storage that touches two cable groups which meet only at the storage: a producer on one side,
	 * a consumer on the other. The storage's input and output are separate flow vertices, so the
	 * solver may route into it from one side and out of it to the other in the same tick; only the net
	 * reaches the storage.
	 */
	@Test
	void storageBetweenTwoCableGroupsIsNettedToOneCallButCarriesEnergyAcrossInTheSameTick() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(60);
		CountingStorage bat = new CountingStorage(1000, 100, 500);
		long dev = grid.addDevice(DeviceEndpoints.of(bat));
		long left = cable();
		long right = cable();
		link(left, grid.addDevice(DeviceEndpoints.of(gen)));
		link(left, dev);
		link(right, dev);
		link(right, grid.addDevice(DeviceEndpoints.of(load)));

		EnergyTickReport r = grid.tick();
		bat.newTick();
		NetworkReport n = r.networks().get(0);
		assertEquals(1, r.networks().size(), "the two cable groups are one flow problem");
		assertEquals(60, load.lastReceived, "the consumer is served from the storage's output");
		assertEquals(100, gen.lastAccepted, "the producer charges the storage's input");
		assertEquals(540, bat.stored(), "only the net +40 is applied");
		assertEquals(1, bat.charges);
		assertEquals(0, bat.discharges);
		assertEquals(40, n.storageIn());
		assertEquals(0, n.storageOut());
		assertTrue(n.balanced());
	}

	@Test
	void emptyStorageCarriesNothingAcross() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(60);
		CountingStorage bat = new CountingStorage(1000, 100, 0);
		long dev = grid.addDevice(DeviceEndpoints.of(bat));
		long left = cable();
		long right = cable();
		link(left, grid.addDevice(DeviceEndpoints.of(gen)));
		link(left, dev);
		link(right, dev);
		link(right, grid.addDevice(DeviceEndpoints.of(load)));
		grid.tick();
		assertEquals(0, load.lastReceived, "no stored energy: nothing reaches the far side this tick");
		assertEquals(100, bat.stored());
	}

	@Test
	void fullStorageOnlyDischarges() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(60);
		CountingStorage bat = new CountingStorage(1000, 100, 1000);
		long dev = grid.addDevice(DeviceEndpoints.of(bat));
		long left = cable();
		long right = cable();
		link(left, grid.addDevice(DeviceEndpoints.of(gen)));
		link(left, dev);
		link(right, dev);
		link(right, grid.addDevice(DeviceEndpoints.of(load)));
		grid.tick();
		assertEquals(60, load.lastReceived);
		assertEquals(0, gen.lastAccepted, "no room: the producer cannot reach the consumer through it");
		assertEquals(940, bat.stored());
	}

	/** Many links to one storage node never mean more than one storage call per tick. */
	@Test
	void manyLinksStillAtMostOneCallPerTick() {
		CountingStorage bat = new CountingStorage(100_000, 512, 50_000);
		long dev = grid.addDevice(DeviceEndpoints.of(bat));
		Producer[] gens = new Producer[3];
		Consumer[] loads = new Consumer[3];
		long first = -1;
		for (int i = 0; i < 3; i++) {
			long c = cable();
			first = first < 0 ? c : first;
			link(c, dev);
			gens[i] = new Producer(400);
			loads[i] = new Consumer(70 * (i + 1));
			link(c, grid.addDevice(DeviceEndpoints.of(gens[i])));
			link(c, grid.addDevice(DeviceEndpoints.of(loads[i])));
		}
		assertEquals(ConnectResult.ALREADY_CONNECTED, grid.connect(dev, first), "a second connection between the same pair is not created");
		for (int t = 0; t < 50; t++) {
			gens[t % 3].offer = t % 2 == 0 ? 0 : 50 * (t % 3 + 1);
			grid.tick();
			bat.newTick();
		}
		assertTrue(bat.charges > 0 && bat.discharges > 0, "the storage was exercised both ways: " + bat.charges + " / " + bat.discharges);
		assertTrue(bat.maxCallsInATick <= 1, "calls in one tick: " + bat.maxCallsInATick);
	}
}
