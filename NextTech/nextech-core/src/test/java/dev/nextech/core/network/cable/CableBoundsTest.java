package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.core.network.cable.CableObservation.Unknown;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static dev.nextech.core.network.cable.CableFace.EAST;
import static dev.nextech.core.network.cable.CableFace.NORTH;
import static dev.nextech.core.network.cable.CableFace.SOUTH;
import static dev.nextech.core.network.cable.CableFace.UP;
import static dev.nextech.core.network.cable.CableFace.WEST;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Work accounting (supplement point 4): exact unit counts and the caps. */
final class CableBoundsTest extends CableFixture {
	private int traceUnits(InterfaceRef port) {
		meter.beginOperation();
		new CableTracer(view(), links()).trace(port);
		return meter.endOperation();
	}

	@Test
	void straightRunsAndTurnsCostTwoUnitsPerCell() {
		for (int length : new int[] {1, 10, 50, 256}) {
			CableFixture f = new CableFixture() {
			};
			DeviceId a = f.endpoint(1, at(0, 0));
			f.endpoint(2, at(length + 1, 0));
			f.world.run(at(0, 0), EAST, length, true);
			f.meter.beginOperation();
			new CableTracer(f.view(), f.links()).trace(port(a));
			assertEquals(2 * length + 27, f.meter.endOperation(), "straight " + length);
		}
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(3, 65, 1));
		world.link(at(1, 0), WEST);
		world.link(at(1, 0), EAST);
		world.link(at(2, 0), SOUTH);
		world.link(at(2, 1), UP);
		world.link(at(2, 65, 1), EAST);
		assertEquals(2 * 4 + 27, traceUnits(port(a)), "turns");
		assertEquals(2 * 4 + 27, traceUnits(port(b)), "turns, other way");
	}

	@Test
	void branchHeavyRunsStopAtTheFirstProof() {
		for (int k : new int[] {1, 5, 100}) {
			CableFixture f = new CableFixture() {
			};
			DeviceId a = f.endpoint(1, at(0, 0));
			f.world.run(at(0, 0), EAST, 200, true);
			f.world.cell(at(k, 0), WEST.bit() | EAST.bit() | NORTH.bit());
			f.meter.beginOperation();
			new CableTracer(f.view(), f.links()).trace(port(a));
			assertEquals(2 * k + 12, f.meter.endOperation(), "over-linked cell at " + k);
		}
	}

	@Test
	void worstCaseTraceIncludingTheApplyReadsIs543() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(257, 0));
		DeviceId c = endpoint(3, at(0, 40));
		DeviceId d = endpoint(4, at(10, 40));
		world.run(at(0, 0), EAST, 256, true);
		engine.connect(port(a), port(c)); // both ends linked elsewhere: the apply reads both flags
		engine.connect(port(b), port(d));
		assertEquals(539, traceUnits(port(a)), "the tracer alone");
		CableReconciler reconciler = new CableReconciler(world, new EngineCableLinks(engine), meter, r -> false, r -> {
		});
		reconciler.enqueue(port(a));
		CableReconciler.TickReport tick = reconciler.tick(CableLimits.DEFAULT_BUDGET, CableLimits.DEFAULT_MUTATIONS);
		assertEquals(543, tick.maxOperation());
		assertTrue(tick.maxOperation() <= CableLimits.TRACE_CAP);
	}

	@Test
	void worstCaseProbeIs1040() {
		// two 256-cell runs leave the edited position, each ending at a device; the other four
		// neighbours are bound devices whose faces are ports
		CablePos origin = at(300, 0);
		world.run(origin, WEST, 256, true);
		endpoint(1, at(300 - 257, 0));
		world.run(origin, EAST, 256, true);
		endpoint(2, at(300 + 257, 0));
		endpoint(3, origin.offset(NORTH));
		endpoint(4, origin.offset(SOUTH));
		endpoint(5, origin.offset(UP));
		endpoint(6, origin.offset(CableFace.DOWN));
		meter.beginOperation();
		CableProbe probe = CableProbe.run(view(), origin, WEST.bit() | EAST.bit());
		int units = meter.endOperation();
		assertEquals(6, probe.ports().size());
		assertEquals(1040, units);
		assertTrue(units <= CableLimits.PROBE_CAP);
	}

	@Test
	void worstCasePlacementStaysUnderItsCap() {
		// candidate a: a 255-cell run that ends pointing into an unknown chunk (aborts at the very end);
		// candidate b: a 255-cell run that ends at a free device port; the other four neighbours are
		// bound devices whose facing face is no port
		CablePos p = at(1000, 0);
		CablePos end = world.run(p, WEST, 255, false);
		world.cell(end, world.mask(end) | WEST.bit());
		world.unload(end.offset(WEST));
		world.run(p, EAST, 255, true);
		endpoint(1, at(1000 + 256, 0));
		int none = CableWorld.NO_PORT;
		int[] noPorts = table(none, none, none, none, none, none);
		bridge(3, p.offset(NORTH), 1, noPorts);
		bridge(4, p.offset(SOUTH), 1, noPorts);
		bridge(5, p.offset(UP), 1, noPorts);
		bridge(6, p.offset(CableFace.DOWN), 1, noPorts);
		world.cells.remove(p.key());
		meter.beginOperation();
		CableEdit edit = editor().place(p, null);
		int units = meter.endOperation();
		assertTrue(edit.accepted());
		assertEquals(EAST.bit(), edit.changes().get(0).mask());
		System.out.println("worst-case placement layout: " + units + " units");
		assertTrue(units <= CableLimits.PLACEMENT_CAP, "placement used " + units);
		assertTrue(units > 1000, "this layout is meant to be near the worst case, used " + units);
	}

	@Test
	void everyViewCallChargesExactlyOneUnit() {
		DeviceId a = endpoint(1, at(0, 0));
		endpoint(2, at(30, 0));
		world.run(at(0, 0), EAST, 29, true);
		world.calls = 0;
		long before = meter.total(WorkMeter.Unit.R) + meter.total(WorkMeter.Unit.E) + meter.total(WorkMeter.Unit.M);
		trace(port(a));
		editor().place(at(5, 5), null);
		CableProbe.run(view(), at(10, 0), WEST.bit() | EAST.bit());
		long after = meter.total(WorkMeter.Unit.R) + meter.total(WorkMeter.Unit.E) + meter.total(WorkMeter.Unit.M);
		assertEquals(world.calls, after - before);
	}

	@Test
	void adversarialWorldsNeverExceedTheCapsOrHitTheTraceCap() {
		Random random = new Random(531);
		int maxTrace = 0;
		int maxProbe = 0;
		int maxPlace = 0;
		for (int seed = 0; seed < 300; seed++) {
			CableFixture f = new CableFixture() {
			};
			List<DeviceId> devices = new ArrayList<>();
			List<CablePos> runCells = new ArrayList<>();
			for (int i = 0; i < 6; i++) {
				CablePos pos = at(random.nextInt(48), 64 + random.nextInt(4), random.nextInt(48));
				if (!f.world.hosts.containsKey(pos.key())) {
					devices.add(f.endpoint(i + 1, pos));
				}
			}
			// long self-avoiding runs out of each device, many reaching the 256-cell limit
			for (DeviceId device : devices) {
				CablePos cur = f.world.live.get(device);
				CableFace heading = CableFace.values()[2 + random.nextInt(4)];
				int length = 100 + random.nextInt(200);
				for (int k = 0; k < length; k++) {
					if (random.nextInt(8) == 0) {
						heading = CableFace.values()[random.nextInt(6)];
					}
					CablePos next = null;
					for (int turn = 0; turn < 6 && next == null; turn++) {
						CableFace face = CableFace.values()[(heading.ordinal() + turn) % 6];
						CablePos candidate = cur.offset(face);
						if (candidate.y() >= 64 && candidate.y() <= 67 && !f.world.cells.containsKey(candidate.key())
								&& !f.world.hosts.containsKey(candidate.key())) {
							heading = face;
							next = candidate;
						}
					}
					if (next == null) {
						break;
					}
					if (f.world.cells.containsKey(cur.key())) {
						f.world.cell(cur, f.world.mask(cur) | heading.bit());
					}
					f.world.cell(next, heading.opposite().bit());
					runCells.add(next);
					cur = next;
				}
			}
			for (int i = 0; i < 4 && !runCells.isEmpty(); i++) { // defects
				CablePos pos = runCells.get(random.nextInt(runCells.size()));
				f.world.cell(pos, f.world.mask(pos) | 1 << random.nextInt(6));
			}
			if (random.nextBoolean()) {
				f.world.unload(at(random.nextInt(48), random.nextInt(48)));
			}
			for (DeviceId device : devices) {
				f.meter.beginOperation();
				CableObservation o = new CableTracer(f.view(), f.links()).trace(port(device));
				maxTrace = Math.max(maxTrace, f.meter.endOperation());
				assertFalse(o instanceof Unknown u && u.reason() == CableObservation.UnknownReason.INCOMPLETE);
			}
			for (int i = 0; i < 20 && !runCells.isEmpty(); i++) {
				CablePos cell = runCells.get(random.nextInt(runCells.size()));
				f.meter.beginOperation();
				CableProbe.run(f.view(), cell, Math.max(0, f.world.mask(cell)));
				maxProbe = Math.max(maxProbe, f.meter.endOperation());
				CablePos beside = cell.offset(CableFace.values()[random.nextInt(6)]);
				f.meter.beginOperation();
				f.editor().place(beside, null);
				maxPlace = Math.max(maxPlace, f.meter.endOperation());
			}
		}
		System.out.println("adversarial worlds: max trace " + maxTrace + ", probe " + maxProbe + ", placement " + maxPlace);
		assertTrue(maxTrace <= CableLimits.TRACE_CAP, "trace " + maxTrace);
		assertTrue(maxProbe <= CableLimits.PROBE_CAP, "probe " + maxProbe);
		assertTrue(maxPlace <= CableLimits.PLACEMENT_CAP, "placement " + maxPlace);
		assertTrue(maxTrace > 400 && maxProbe > 400 && maxPlace > 400, "the worlds must reach long runs");
	}

	@Test
	void budgetClampsToRange() {
		assertEquals(CableLimits.MIN_BUDGET, CableLimits.clampBudget(0));
		assertEquals(CableLimits.MAX_BUDGET, CableLimits.clampBudget(1 << 20));
		assertEquals(4096, CableLimits.clampBudget(4096));
		assertTrue(CableLimits.MIN_BUDGET >= CableLimits.PROBE_CAP, "the largest operation always fits");
	}
}
