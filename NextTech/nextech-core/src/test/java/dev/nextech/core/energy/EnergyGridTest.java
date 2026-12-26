package dev.nextech.core.energy;

import dev.nextech.api.energy.EnergyConnector;
import dev.nextech.api.energy.EnergyUnits;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.energy.TestEndpoints.Cable;
import dev.nextech.core.energy.TestEndpoints.Consumer;
import dev.nextech.core.energy.TestEndpoints.Producer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EnergyGridTest {
	private final EnergyGrid grid = new EnergyGrid();

	private long device(Producer p) {
		return grid.addDevice(DeviceEndpoints.of(p));
	}

	private long device(Consumer c) {
		return grid.addDevice(DeviceEndpoints.of(c));
	}

	private long device(SimpleEnergyStorage s) {
		return grid.addDevice(DeviceEndpoints.of(s));
	}

	/** A cable bus: one unlimited connector every device attaches to. */
	private long bus(long... devices) {
		long bus = grid.addConnector(Cable.unlimited());
		for (long d : devices) {
			assertEquals(ConnectResult.CONNECTED, grid.connect(bus, d));
		}
		return bus;
	}

	private static SimpleEnergyStorage battery(long capacity, long rate, long stored) {
		SimpleEnergyStorage s = new SimpleEnergyStorage(capacity, rate, rate);
		s.restore(stored, 0);
		return s;
	}

	@Test
	void singleGeneratorAndConsumer() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(60);
		bus(device(gen), device(load));
		EnergyTickReport r = grid.tick();
		assertEquals(60, load.lastReceived);
		assertEquals(60, gen.lastAccepted, "unused production is not created");
		NetworkReport n = r.networks().get(0);
		assertEquals(100, n.offered());
		assertEquals(60, n.produced());
		assertEquals(0, n.unmet());
		assertTrue(n.balanced());
		assertFalse(n.routed(), "unlimited bus uses the shared pool");
	}

	@Test
	void multipleGeneratorsShareLoadProportionally() {
		Producer a = new Producer(100);
		Producer b = new Producer(300);
		Consumer load = new Consumer(200);
		bus(device(a), device(b), device(load));
		grid.tick();
		assertEquals(50, a.lastAccepted);
		assertEquals(150, b.lastAccepted);
		assertEquals(200, load.lastReceived);
	}

	@Test
	void multipleConsumersAllServedWhenEnough() {
		Producer gen = new Producer(1000);
		Consumer a = new Consumer(100);
		Consumer b = new Consumer(250);
		bus(device(gen), device(a), device(b));
		grid.tick();
		assertEquals(100, a.lastReceived);
		assertEquals(250, b.lastReceived);
		assertEquals(350, gen.lastAccepted);
	}

	@Test
	void insufficientEnergyIsSharedInProportionToRequests() {
		Producer gen = new Producer(90);
		Consumer a = new Consumer(100);
		Consumer b = new Consumer(50);
		bus(device(gen), device(a), device(b));
		NetworkReport n = grid.tick().networks().get(0);
		assertEquals(60, a.lastReceived);
		assertEquals(30, b.lastReceived);
		assertEquals(60, n.unmet());
	}

	@Test
	void equalPriorityRoundingRemainderGoesToLowestNodeIdFirst() {
		Producer gen = new Producer(10);
		Consumer a = new Consumer(10);
		Consumer b = new Consumer(10);
		Consumer c = new Consumer(10);
		bus(device(gen), device(a), device(b), device(c));
		grid.tick();
		assertEquals(4, a.lastReceived);
		assertEquals(3, b.lastReceived);
		assertEquals(3, c.lastReceived);
	}

	@Test
	void higherPriorityIsServedFirst() {
		Producer gen = new Producer(100);
		Consumer low = new Consumer(80, 0);
		Consumer high = new Consumer(80, 5);
		Consumer lowest = new Consumer(80, -3);
		bus(device(gen), device(low), device(high), device(lowest));
		grid.tick();
		assertEquals(80, high.lastReceived);
		assertEquals(20, low.lastReceived);
		assertEquals(0, lowest.lastReceived);
	}

	@Test
	void allOrNothingConsumerGetsFullRequestOrNothing() {
		Producer gen = new Producer(100);
		Consumer a = new Consumer(60);
		Consumer b = new Consumer(60);
		a.partial = false;
		b.partial = false;
		bus(device(gen), device(a), device(b));
		grid.tick();
		assertEquals(60, a.lastReceived, "lowest node id keeps its allocation");
		assertEquals(0, b.lastReceived);
		assertEquals(60, gen.lastAccepted);
	}

	@Test
	void allOrNothingFreesEnergyForPartialConsumers() {
		Producer gen = new Producer(100);
		Consumer strict = new Consumer(150);
		strict.partial = false;
		Consumer flexible = new Consumer(150);
		bus(device(gen), device(strict), device(flexible));
		grid.tick();
		assertEquals(0, strict.lastReceived);
		assertEquals(100, flexible.lastReceived);
	}

	@Test
	void disabledEndpointsTakeNoPart() {
		Producer gen = new Producer(100);
		Producer off = new Producer(100);
		off.enabled = false;
		Consumer load = new Consumer(150);
		Consumer idle = new Consumer(50);
		idle.enabled = false;
		bus(device(gen), device(off), device(load), device(idle));
		grid.tick();
		assertEquals(100, load.lastReceived);
		assertEquals(0, off.lastAccepted);
		assertEquals(0, idle.lastReceived);
	}

	@Test
	void variableProductionIsReadEveryTick() {
		Producer solar = new Producer(0);
		solar.max = 100;
		Consumer load = new Consumer(1000);
		bus(device(solar), device(load));
		long total = 0;
		for (int t = 0; t < 10; t++) {
			solar.offer = t * 10;
			grid.tick();
			assertEquals(t * 10, load.lastReceived);
			total += t * 10;
		}
		assertEquals(total, load.totalReceived);
	}

	// ------------------------------------------------------------------ storage

	@Test
	void surplusChargesBatteriesInProportionToTheirChargeLimits() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(30);
		SimpleEnergyStorage a = battery(1000, 10, 0);
		SimpleEnergyStorage b = battery(1000, 30, 0);
		bus(device(gen), device(load), device(a), device(b));
		NetworkReport n = grid.tick().networks().get(0);
		assertEquals(30, load.lastReceived);
		assertEquals(10, a.stored());
		assertEquals(30, b.stored());
		assertEquals(70, gen.lastAccepted);
		assertEquals(40, n.storageIn());
	}

	@Test
	void batteriesCoverShortfallOnlyAfterProducers() {
		Producer gen = new Producer(20);
		Consumer load = new Consumer(50);
		SimpleEnergyStorage bat = battery(1000, 100, 500);
		bus(device(gen), device(load), device(bat));
		NetworkReport n = grid.tick().networks().get(0);
		assertEquals(50, load.lastReceived);
		assertEquals(20, gen.lastAccepted, "producers are used first");
		assertEquals(470, bat.stored());
		assertEquals(30, n.storageOut());
	}

	@Test
	void multipleBatteriesDischargeProportionally() {
		Consumer load = new Consumer(40);
		SimpleEnergyStorage a = battery(1000, 10, 500);
		SimpleEnergyStorage b = battery(1000, 30, 500);
		bus(device(load), device(a), device(b));
		grid.tick();
		assertEquals(40, load.lastReceived);
		assertEquals(490, a.stored());
		assertEquals(470, b.stored());
	}

	@Test
	void emptyBatteryGivesNothingAndFullBatteryTakesNothing() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(150);
		SimpleEnergyStorage empty = battery(1000, 100, 0);
		bus(device(gen), device(load), device(empty));
		grid.tick();
		assertEquals(100, load.lastReceived);
		assertEquals(0, empty.stored());

		EnergyGrid g2 = new EnergyGrid();
		Producer gen2 = new Producer(100);
		SimpleEnergyStorage full = battery(1000, 100, 1000);
		long b = g2.addConnector(Cable.unlimited());
		g2.connect(b, g2.addDevice(DeviceEndpoints.of(gen2)));
		g2.connect(b, g2.addDevice(DeviceEndpoints.of(full)));
		g2.tick();
		assertEquals(0, gen2.lastAccepted, "nothing takes the energy, so none is produced");
		assertEquals(1000, full.stored());
	}

	@Test
	void batteriesNeverChargeEachOther() {
		SimpleEnergyStorage full = battery(1000, 100, 1000);
		SimpleEnergyStorage empty = battery(1000, 100, 0);
		bus(device(full), device(empty));
		NetworkReport n = grid.tick().networks().get(0);
		assertEquals(1000, full.stored());
		assertEquals(0, empty.stored());
		assertEquals(0, n.storageOut());
	}

	@Test
	void storageModesRestrictDirection() {
		Producer gen = new Producer(50);
		Consumer load = new Consumer(100);
		SimpleEnergyStorage inputOnly = new SimpleEnergyStorage(1000, 100, 100, EnergyUnits.PPM, EnergyUnits.PPM, StorageMode.INPUT_ONLY);
		inputOnly.restore(500, 0);
		bus(device(gen), device(load), device(inputOnly));
		grid.tick();
		assertEquals(50, load.lastReceived, "an input-only battery does not discharge");
		assertEquals(500, inputOnly.stored());
		inputOnly.setMode(StorageMode.OUTPUT_ONLY);
		grid.tick();
		assertEquals(100, load.lastReceived);
		assertEquals(450, inputOnly.stored());
	}

	@Test
	void batteryChargesAcrossTicksUntilFull() {
		Producer gen = new Producer(40);
		SimpleEnergyStorage bat = battery(100, 40, 0);
		bus(device(gen), device(bat));
		for (int t = 0; t < 5; t++) {
			grid.tick();
		}
		assertEquals(100, bat.stored());
		assertEquals(100, gen.totalAccepted, "40 + 40 + 20 + 0 + 0");
	}

	// ------------------------------------------------------------------ cables

	@Test
	void cableCapacityLimitsTransfer() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(100);
		long cable = grid.addConnector(Cable.of(40));
		grid.connect(device(gen), cable);
		grid.connect(cable, device(load));
		NetworkReport n = grid.tick().networks().get(0);
		assertEquals(40, load.lastReceived);
		assertEquals(40, gen.lastAccepted);
		assertTrue(n.routed());
	}

	@Test
	void capacityOfTheWeakestCableInARunApplies() {
		Producer gen = new Producer(1000);
		Consumer load = new Consumer(1000);
		long prev = device(gen);
		long[] caps = {500, 300, 25, 400, 900};
		for (long c : caps) {
			long cable = grid.addConnector(Cable.of(c));
			grid.connect(prev, cable);
			prev = cable;
		}
		grid.connect(prev, device(load));
		grid.tick();
		assertEquals(25, load.lastReceived);
	}

	@Test
	void parallelPathsAddUp() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(100);
		long g = device(gen);
		long l = device(load);
		long j1 = grid.addConnector(Cable.unlimited());
		long j2 = grid.addConnector(Cable.unlimited());
		grid.connect(g, j1);
		grid.connect(l, j2);
		for (int path = 0; path < 2; path++) {
			long c = grid.addConnector(Cable.of(30));
			grid.connect(j1, c);
			grid.connect(c, j2);
		}
		grid.tick();
		assertEquals(60, load.lastReceived);
	}

	@Test
	void junctionThroughputIsLimitedRegardlessOfNeighbourCount() {
		long junction = grid.addConnector(Cable.of(50));
		Producer g1 = new Producer(100);
		Producer g2 = new Producer(100);
		Consumer c1 = new Consumer(100);
		Consumer c2 = new Consumer(100);
		for (long d : new long[] {device(g1), device(g2), device(c1), device(c2)}) {
			grid.connect(junction, d);
		}
		grid.tick();
		assertEquals(50, c1.lastReceived + c2.lastReceived);
		assertEquals(25, c1.lastReceived, "equal requests share equally");
	}

	@Test
	void connectionCapacityLimitsOneOutput() {
		long panel = grid.addConnector(Cable.unlimited());
		Producer gen = new Producer(100);
		Consumer a = new Consumer(100);
		Consumer b = new Consumer(100);
		grid.connect(panel, device(gen));
		grid.connect(panel, device(a), 20);
		grid.connect(panel, device(b));
		grid.tick();
		assertEquals(20, a.lastReceived, "per-output limit");
		assertEquals(80, b.lastReceived, "the rest goes to the other output");
	}

	@Test
	void capacityLimitedHighPriorityDoesNotBlockReachableLowPriority() {
		Producer gen = new Producer(100);
		Consumer high = new Consumer(100, 10);
		Consumer low = new Consumer(100, 0);
		long bus = grid.addConnector(Cable.unlimited());
		grid.connect(bus, device(gen));
		long thin = grid.addConnector(Cable.of(30));
		grid.connect(bus, thin);
		grid.connect(thin, device(high));
		grid.connect(bus, device(low));
		grid.tick();
		assertEquals(30, high.lastReceived);
		assertEquals(70, low.lastReceived);
	}

	@Test
	void devicesDoNotPassEnergyThrough() {
		Producer gen = new Producer(100);
		Consumer middle = new Consumer(10);
		Consumer far = new Consumer(100);
		long a = grid.addConnector(Cable.unlimited());
		long b = grid.addConnector(Cable.unlimited());
		long m = device(middle);
		grid.connect(device(gen), a);
		grid.connect(a, m);
		grid.connect(m, b);
		grid.connect(b, device(far));
		NetworkReport n = grid.tick().networks().get(0);
		assertEquals(10, middle.lastReceived);
		assertEquals(0, far.lastReceived, "energy cannot cross a device");
		assertTrue(n.routed(), "not a shared pool");
	}

	@Test
	void incompatibleChannelsDoNotConnect() {
		NamespacedId hv = NamespacedId.of("test", "high_voltage");
		long a = grid.addConnector(new Cable(100, 0, hv));
		long b = grid.addConnector(Cable.of(100));
		long u = grid.addConnector(new Cable(100, 0, EnergyConnector.UNIVERSAL));
		assertEquals(ConnectResult.INCOMPATIBLE, grid.connect(a, b));
		assertEquals(ConnectResult.CONNECTED, grid.connect(a, u));
		assertEquals(ConnectResult.CONNECTED, grid.connect(u, b));
		assertEquals(ConnectResult.ALREADY_CONNECTED, grid.connect(b, u));
		assertEquals(ConnectResult.SELF, grid.connect(a, a));
		assertEquals(ConnectResult.UNKNOWN_NODE, grid.connect(a, 999));
	}

	// ------------------------------------------------------------------ topology

	@Test
	void removingACableSplitsTheNetwork() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(100);
		long g = device(gen);
		long c1 = grid.addConnector(Cable.unlimited());
		long c2 = grid.addConnector(Cable.unlimited());
		long l = device(load);
		grid.connect(g, c1);
		grid.connect(c1, c2);
		grid.connect(c2, l);
		grid.tick();
		assertEquals(100, load.lastReceived);
		assertEquals(grid.networkOf(g), grid.networkOf(l));

		grid.removeNode(c1);
		EnergyTickReport r = grid.tick();
		assertEquals(0, load.lastReceived);
		assertTrue(grid.networkOf(g) != grid.networkOf(l), "split into separate networks");
		assertTrue(r.rebuilt() >= 1);
	}

	@Test
	void connectingTwoNetworksMergesThem() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(100);
		long left = bus(device(gen));
		long right = bus(device(load));
		grid.tick();
		assertEquals(0, load.lastReceived);
		int before = grid.networkCount();
		grid.connect(left, right);
		grid.tick();
		assertEquals(100, load.lastReceived);
		assertEquals(before - 1, grid.networkCount());
	}

	@Test
	void disabledConnectionsCarryNothing() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(100);
		long g = device(gen);
		long cable = grid.addConnector(Cable.unlimited());
		long l = device(load);
		grid.connect(g, cable);
		grid.connect(cable, l);
		assertTrue(grid.setConnectionEnabled(cable, l, false));
		grid.tick();
		assertEquals(0, load.lastReceived);
		grid.setConnectionEnabled(cable, l, true);
		grid.tick();
		assertEquals(100, load.lastReceived);
		assertTrue(grid.disconnect(cable, l));
		grid.tick();
		assertEquals(0, load.lastReceived);
	}

	@Test
	void openSwitchInterruptsTheConnection() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(100);
		long sw = grid.addSwitch(Cable.unlimited(), false);
		grid.connect(device(gen), sw);
		grid.connect(sw, device(load));
		grid.tick();
		assertEquals(0, load.lastReceived, "starts open");
		grid.setSwitch(sw, true);
		grid.tick();
		assertEquals(100, load.lastReceived);
		grid.setSwitch(sw, false);
		grid.tick();
		assertEquals(0, load.lastReceived);
		assertFalse(grid.status(sw).orElseThrow().active());
	}

	@Test
	void switchInParallelPathOnlyRemovesThatPath() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(100);
		long g = device(gen);
		long l = device(load);
		long j1 = grid.addConnector(Cable.unlimited());
		long j2 = grid.addConnector(Cable.unlimited());
		grid.connect(g, j1);
		grid.connect(l, j2);
		long sw = grid.addSwitch(Cable.of(60), true);
		long other = grid.addConnector(Cable.of(30));
		grid.connect(j1, sw);
		grid.connect(sw, j2);
		grid.connect(j1, other);
		grid.connect(other, j2);
		grid.tick();
		assertEquals(90, load.lastReceived);
		grid.setSwitch(sw, false);
		grid.tick();
		assertEquals(30, load.lastReceived);
	}

	@Test
	void breakerLimitsTripsOnSustainedOverloadAndNeedsManualReset() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(100);
		long br = grid.addBreaker(Cable.of(80), new BreakerSettings(80, 3, true));
		grid.connect(device(gen), br);
		grid.connect(br, device(load));
		for (int t = 1; t <= 3; t++) {
			EnergyTickReport r = grid.tick();
			assertEquals(80, load.lastReceived, "rating is a hard limit while closed");
			assertEquals(t == 3, !r.breakers().isEmpty(), "trips on the 3rd overloaded tick");
		}
		assertEquals(80, grid.status(br).orElseThrow().load());
		grid.tick();
		assertEquals(0, load.lastReceived, "tripped breaker blocks transfer");
		grid.tick();
		assertEquals(0, load.lastReceived, "stays tripped");
		load.request = 50;
		load.max = 50;
		grid.resetBreaker(br);
		EnergyTickReport r = grid.tick();
		assertEquals(50, load.lastReceived);
		assertEquals(BreakerEvent.Kind.RESET, r.breakers().get(0).kind());
		for (int t = 0; t < 10; t++) {
			grid.tick();
		}
		assertEquals(50, load.lastReceived, "below threshold: never trips");
	}

	@Test
	void breakerOverloadCounterResetsWhenLoadDrops() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(100);
		long br = grid.addBreaker(Cable.of(100), new BreakerSettings(90, 3, true));
		grid.connect(device(gen), br);
		grid.connect(br, device(load));
		grid.tick();
		grid.tick();
		load.request = 10;
		grid.tick();
		load.request = 100;
		grid.tick();
		grid.tick();
		assertEquals(100, load.lastReceived, "overload was not consecutive");
	}

	@Test
	void breakerSettingsCanBeReplacedAndTakeEffect() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(60);
		long br = grid.addBreaker(Cable.of(1000), new BreakerSettings(500, 2, true));
		grid.connect(device(gen), br);
		grid.connect(br, device(load));
		for (int t = 0; t < 5; t++) {
			assertTrue(grid.tick().breakers().isEmpty(), "60 FE/t is below 500: no trip");
		}
		assertTrue(grid.setBreakerSettings(br, new BreakerSettings(50, 2, true)), "a breaker");
		assertTrue(grid.tick().breakers().isEmpty(), "first overloaded tick at the new threshold");
		EnergyTickReport r = grid.tick();
		assertEquals(BreakerEvent.Kind.TRIPPED, r.breakers().get(0).kind(), "trips at the lower threshold");
		assertEquals(false, grid.setBreakerSettings(device(gen), new BreakerSettings(50, 2, true)), "not a breaker");
	}

	@Test
	void manuallyTrippedBreakerBlocks() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(100);
		long br = grid.addBreaker(Cable.of(1000), new BreakerSettings(1000, 1, false));
		grid.connect(device(gen), br);
		grid.connect(br, device(load));
		grid.tick();
		assertEquals(100, load.lastReceived);
		grid.tripBreaker(br);
		EnergyTickReport r = grid.tick();
		assertEquals(0, load.lastReceived);
		assertEquals(BreakerEvent.Kind.TRIPPED_MANUALLY, r.breakers().get(0).kind());
	}

	// ------------------------------------------------------------------ losses

	@Test
	void transferLossIsChargedToTheSender() {
		Producer gen = new Producer(1000);
		Consumer load = new Consumer(90);
		long cable = grid.addConnector(Cable.lossy(EnergyUnits.UNLIMITED, 100_000)); // 10 %
		grid.connect(device(gen), cable);
		grid.connect(cable, device(load));
		NetworkReport n = grid.tick().networks().get(0);
		assertEquals(90, load.lastReceived, "the consumer gets its full request");
		assertEquals(100, gen.lastAccepted, "the producer pays for the loss");
		assertEquals(10, n.losses());
		assertTrue(n.balanced());
	}

	@Test
	void lossesAddUpAlongTheCheapestRoute() {
		Producer gen = new Producer(50);
		Consumer load = new Consumer(1000);
		long a = grid.addConnector(Cable.lossy(EnergyUnits.UNLIMITED, 50_000));
		long b = grid.addConnector(Cable.lossy(EnergyUnits.UNLIMITED, 50_000));
		grid.connect(device(gen), a);
		grid.connect(a, b);
		grid.connect(b, device(load));
		NetworkReport n = grid.tick().networks().get(0);
		assertEquals(45, load.lastReceived, "50 FE minus 10 %");
		assertEquals(5, n.losses());
	}

	@Test
	void lossesNeverCreateEnergyWithRounding() {
		Producer gen = new Producer(7);
		Consumer load = new Consumer(1000);
		long cable = grid.addConnector(Cable.lossy(EnergyUnits.UNLIMITED, 333_333));
		grid.connect(device(gen), cable);
		grid.connect(cable, device(load));
		NetworkReport n = grid.tick().networks().get(0);
		assertEquals(4, load.lastReceived, "floor(7 * 0.666667) = 4");
		assertEquals(3, n.losses());
	}

	// ------------------------------------------------------------------ validation and overflow

	@Test
	void invalidValuesAreCorrectedAndReported() {
		Producer liar = new Producer(100);
		liar.offer = 500; // above its own maximum
		Producer negative = new Producer(10);
		negative.offer = -5;
		Consumer load = new Consumer(1000);
		bus(device(liar), device(negative), device(load));
		EnergyTickReport r = grid.tick();
		assertEquals(100, load.lastReceived);
		assertEquals(2, r.faults().size());
		assertEquals(EnergyFault.Kind.ABOVE_MAXIMUM, r.faults().get(0).kind());
		assertEquals(EnergyFault.Kind.NEGATIVE, r.faults().get(1).kind());
	}

	@Test
	void throwingEndpointIsTreatedAsZero() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(100);
		Producer broken = new Producer(100) {
			@Override
			public long offer() {
				throw new IllegalStateException("boom");
			}
		};
		bus(device(gen), device(broken), device(load));
		EnergyTickReport r = grid.tick();
		assertEquals(100, load.lastReceived);
		assertEquals(100, gen.lastAccepted);
		assertEquals(EnergyFault.Kind.EXCEPTION, r.faults().get(0).kind());
	}

	@Test
	void hugeValuesDoNotOverflow() {
		Consumer load = new Consumer(Long.MAX_VALUE);
		long[] ids = new long[50];
		Producer[] gens = new Producer[50];
		for (int i = 0; i < 50; i++) {
			gens[i] = new Producer(Long.MAX_VALUE);
			ids[i] = device(gens[i]);
		}
		long bus = bus(ids);
		grid.connect(bus, device(load));
		EnergyTickReport r = grid.tick();
		assertEquals(EnergyUnits.MAX_RATE, load.lastReceived, "clamped to the engine limit");
		assertTrue(r.networks().get(0).balanced());
		assertEquals(EnergyUnits.MAX_RATE, r.networks().get(0).produced());
		assertEquals(51, r.faults().size() / 2, "max and offer of every endpoint clamped");
	}

	// ------------------------------------------------------------------ results

	@Test
	void stableRoutedNetworkReusesTheResult() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(100);
		long cable = grid.addConnector(Cable.of(40));
		grid.connect(device(gen), cable);
		grid.connect(cable, device(load));
		assertFalse(grid.tick().networks().get(0).reused());
		NetworkReport second = grid.tick().networks().get(0);
		assertTrue(second.reused());
		assertEquals(40, load.lastReceived);
		load.request = 10;
		NetworkReport third = grid.tick().networks().get(0);
		assertFalse(third.reused(), "inputs changed");
		assertEquals(10, load.lastReceived);
	}

	@Test
	void exceededWorkBudgetDegradesButRespectsLimitsAndAllOrNothing() {
		EnergyGrid g = new EnergyGrid(new EnergyGrid.Settings(2, 16, false, false, 0));
		Producer gen = new Producer(100);
		Consumer strict = new Consumer(30, 5);
		strict.partial = false;
		Consumer other = new Consumer(100);
		long junction = g.addConnector(Cable.of(50));
		g.connect(junction, g.addDevice(DeviceEndpoints.of(gen)));
		g.connect(junction, g.addDevice(DeviceEndpoints.of(strict)));
		g.connect(junction, g.addDevice(DeviceEndpoints.of(other)));
		NetworkReport n = g.tick().networks().get(0);
		assertTrue(n.degraded());
		assertTrue(n.balanced());
		assertTrue(strict.lastReceived == 0 || strict.lastReceived == 30, "all-or-nothing kept");
		assertTrue(strict.lastReceived + other.lastReceived <= 50, "junction limit kept");
	}

	@Test
	void statusReportsLastTick() {
		Producer gen = new Producer(100);
		Consumer load = new Consumer(30);
		long g = device(gen);
		long l = device(load);
		bus(g, l);
		grid.tick();
		NodeStatus s = grid.status(l).orElseThrow();
		assertEquals(30, s.received());
		assertEquals(30, s.requested());
		assertEquals(30, grid.status(g).orElseThrow().produced());
		assertTrue(grid.status(12345).isEmpty());
	}

	@Test
	void networksSolvedAtOnceGiveTheSameAsOneAfterTheOther() {
		List<List<Object>> results = new ArrayList<>();
		for (int parallelFrom : new int[] {0, Integer.MAX_VALUE}) {
			EnergyGrid g = new EnergyGrid();
			g.parallelFrom = parallelFrom;
			Random random = new Random(7);
			List<Producer> producers = new ArrayList<>();
			List<Consumer> consumers = new ArrayList<>();
			for (int n = 0; n < 24; n++) { // lines of thin cable with loads along them, so that limits bind and flows are routed
				long before = -1;
				for (int i = 0; i < 40; i++) {
					long cable = g.addConnector(new Cable(200 + random.nextInt(200), 0, Cable.unlimited().channel()));
					if (before >= 0) {
						g.connect(before, cable);
					}
					before = cable;
					if (i % 5 == 0) {
						Producer p = new Producer(random.nextInt(300));
						producers.add(p);
						g.connect(cable, g.addDevice(DeviceEndpoints.of(p)));
					} else {
						Consumer c = new Consumer(random.nextInt(120));
						consumers.add(c);
						g.connect(cable, g.addDevice(DeviceEndpoints.of(c)));
					}
				}
			}
			List<Object> seen = new ArrayList<>();
			for (int t = 0; t < 40; t++) {
				Consumer changed = consumers.get(random.nextInt(consumers.size()));
				changed.request = random.nextInt(200);
				changed.max = Math.max(changed.max, changed.request);
				seen.add(g.tick().networks());
				producers.forEach(p -> seen.add(p.lastAccepted));
				consumers.forEach(c -> seen.add(c.lastReceived));
			}
			results.add(seen);
		}
		assertEquals(results.get(1), results.get(0));
	}

	@Test
	void aHandleFollowsItsNodeUntilItLeaves() {
		Producer gen = new Producer(100);
		long id = device(gen);
		bus(id, device(new Consumer(60)));
		EnergyGrid.Handle handle = grid.handle(id);
		grid.tick();
		assertEquals(grid.status(id).orElseThrow(), handle.status());
		assertEquals(60, handle.status().produced());
		grid.removeNode(id);
		assertNull(handle.status(), "gone");
		assertNull(grid.handle(id));
	}
}
