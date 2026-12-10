package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.core.network.NetworkSnapshot;
import dev.nextech.core.network.cable.CableObservation.Connected;
import dev.nextech.core.network.cable.CableObservation.Unknown;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static dev.nextech.core.network.cable.CableFace.EAST;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Three-state reconciliation, queues, budgets and triggers (D and E of §17.9). */
final class CableReconcilerTest extends CableFixture {
	final List<CableReport> reports = new ArrayList<>();
	final Set<InterfaceRef> quarantined = new HashSet<>();
	final EngineCableLinks ops = new EngineCableLinks(engine);
	CableReconciler reconciler = new CableReconciler(world, ops, meter, quarantined::contains, reports::add);

	Optional<InterfaceRef> linkOf(InterfaceRef ref) {
		return ops.linkOf(ref);
	}

	void settle() {
		for (int i = 0; i < 50 && (reconciler.backlog() > 0 || i == 0); i++) {
			reconciler.tick(CableLimits.DEFAULT_BUDGET, CableLimits.DEFAULT_MUTATIONS);
		}
	}

	long count(CableReport.Kind kind) {
		return reports.stream().filter(r -> r.kind() == kind).count();
	}

	boolean enabled(InterfaceRef ref) {
		for (NetworkSnapshot.WiredEntry entry : engine.snapshot().wired()) {
			if (entry.a().equals(ref) || entry.b().equals(ref)) {
				return entry.enabled();
			}
		}
		throw new AssertionError("no cable on " + ref);
	}

	@Test
	void connectedRunCreatesTheLinkOnceAndDeduplicatesTheFarEnd() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(6, 0));
		world.run(at(0, 0), EAST, 5, true);
		reconciler.deviceLive(a);
		reconciler.deviceLive(b);
		CableReconciler.TickReport tick = reconciler.tick(CableLimits.DEFAULT_BUDGET, CableLimits.DEFAULT_MUTATIONS);
		assertEquals(Optional.of(port(b)), linkOf(port(a)));
		assertEquals(1, tick.traces(), "the far end is covered by the same observation");
		assertEquals(1, count(CableReport.Kind.CONNECTED));
		assertEquals(0, reconciler.backlog());
	}

	@Test
	void positivelyEmptyPortRemovesALinkMadeWithoutACable() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(6, 0));
		assertEquals(NetworkConfigResult.OK, engine.connect(port(a), port(b)));
		reconciler.deviceLive(a);
		settle();
		assertEquals(Optional.empty(), linkOf(port(a)));
		assertEquals(1, count(CableReport.Kind.DISCONNECTED));
	}

	@Test
	void observedEmptyNearEndRemovesTheLinkEvenWithTheFarEndUnloaded() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(40, 0));
		assertEquals(NetworkConfigResult.OK, engine.connect(port(a), port(b)));
		world.unload(at(40, 0));
		world.live.remove(b);
		reconciler.deviceLive(a);
		settle();
		assertEquals(Optional.empty(), linkOf(port(a)));
	}

	@Test
	void invalidRunRemovesTheLink() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(6, 0));
		assertEquals(NetworkConfigResult.OK, engine.connect(port(a), port(b)));
		world.run(at(0, 0), EAST, 3, false); // dead end
		reconciler.deviceLive(a);
		settle();
		assertEquals(Optional.empty(), linkOf(port(a)));
	}

	@Test
	void unknownPreservesTheLinkAndRetriesWhenTheChunkLoads() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(40, 0));
		world.run(at(0, 0), EAST, 39, true);
		assertEquals(NetworkConfigResult.OK, engine.connect(port(a), port(b)));
		world.unload(at(20, 0));
		reconciler.deviceLive(a);
		settle();
		assertEquals(Optional.of(port(b)), linkOf(port(a)));
		assertInstanceOf(Unknown.class, reconciler.observation(port(a)));
		assertEquals(1, reconciler.waitingForChunks());

		world.cells.remove(at(30, 0).key()); // changed while unloaded: now a dead end at x=29
		world.load(at(20, 0));
		reconciler.chunkAccessible(1, 0);
		settle();
		assertEquals(Optional.empty(), linkOf(port(a)));
		assertEquals(0, reconciler.waitingForChunks());
	}

	@Test
	void unchangedLinkKeepsItsEnabledFlag() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(6, 0));
		world.run(at(0, 0), EAST, 5, true);
		engine.connect(port(a), port(b));
		engine.setConnectionEnabled(port(a), false);
		reconciler.deviceLive(a);
		reconciler.deviceLive(b);
		settle();
		assertEquals(Optional.of(port(b)), linkOf(port(a)));
		assertFalse(enabled(port(a)));
		assertEquals(0, count(CableReport.Kind.CONNECTED) + count(CableReport.Kind.DISCONNECTED));
	}

	@Test
	void replacementRemovesBothOldLinks() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(6, 0));
		DeviceId c = endpoint(3, at(0, 20));
		DeviceId d = endpoint(4, at(6, 20));
		engine.connect(port(a), port(c));
		engine.connect(port(b), port(d));
		world.run(at(0, 0), EAST, 5, true);
		reconciler.deviceLive(a);
		settle();
		assertEquals(Optional.of(port(b)), linkOf(port(a)));
		assertEquals(Optional.empty(), linkOf(port(c)));
		assertEquals(Optional.empty(), linkOf(port(d)));
	}

	@Test
	void staleAndGoneDevicesAreDropped() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(6, 0));
		engine.connect(port(a), port(b));
		reconciler.deviceLive(a);
		world.live.remove(a); // not live any more before its turn
		settle();
		assertEquals(Optional.of(port(b)), linkOf(port(a)), "a stale port decides nothing");
		reconciler.deviceLive(b);
		reconciler.enqueue(port(b));
		reconciler.deviceGone(b);
		assertFalse(reconciler.isQueued(port(b)));
	}

	@Test
	void quarantinedLinksAreReportedAndQuarantineIsNotTouched() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(6, 0));
		world.run(at(0, 0), EAST, 5, true);
		quarantined.add(port(a));
		Set<InterfaceRef> before = Set.copyOf(quarantined);
		reconciler.deviceLive(a);
		settle();
		assertTrue(count(CableReport.Kind.QUARANTINED_LINK) >= 1);
		assertEquals(before, quarantined);
		assertEquals(Optional.of(port(b)), linkOf(port(a)));
	}

	@Test
	void mutationCapDefersAndProcessingResumes() {
		List<DeviceId> left = new ArrayList<>();
		List<DeviceId> right = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			left.add(endpoint(10 + i, at(0, i * 3)));
			right.add(endpoint(30 + i, at(6, i * 3)));
			world.run(at(0, i * 3), EAST, 5, true);
			reconciler.deviceLive(left.get(i));
		}
		int deferred = 0;
		for (int t = 0; t < 40; t++) {
			CableReconciler.TickReport tick = reconciler.tick(CableLimits.DEFAULT_BUDGET, 3);
			assertTrue(tick.mutations() <= 3);
			deferred += tick.deferred();
		}
		assertTrue(deferred > 0, "the cap must have deferred work");
		for (int i = 0; i < 6; i++) {
			assertEquals(Optional.of(port(right.get(i))), linkOf(port(left.get(i))));
		}
	}

	@Test
	void budgetIsRespectedAndWorkResumesOverTicks() {
		List<DeviceId> devices = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			DeviceId a = endpoint(100 + i, at(0, i * 3));
			endpoint(200 + i, at(101, i * 3));
			world.run(at(0, i * 3), EAST, 100, true);
			devices.add(a);
			reconciler.deviceLive(a);
		}
		int ticks = 0;
		do {
			CableReconciler.TickReport tick = reconciler.tick(CableLimits.MIN_BUDGET, CableLimits.DEFAULT_MUTATIONS);
			assertTrue(tick.units() <= CableLimits.MIN_BUDGET, "used " + tick.units());
			ticks++;
		} while (reconciler.backlog() > 0 && ticks < 200);
		assertTrue(ticks > 1);
		for (DeviceId a : devices) {
			assertInstanceOf(Connected.class, reconciler.observation(port(a)));
		}
	}

	@Test
	void probeAfterARemovedCellRetracesBothEnds() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(6, 0));
		world.run(at(0, 0), EAST, 5, true);
		reconciler.deviceLive(a);
		reconciler.deviceLive(b);
		settle();
		int old = world.mask(at(3, 0));
		world.apply(editor().removeCell(at(3, 0)));
		reconciler.cellsChanged(at(3, 0), old);
		reconciler.tick(CableLimits.DEFAULT_BUDGET, CableLimits.DEFAULT_MUTATIONS);
		assertEquals(Optional.empty(), linkOf(port(a)));
		assertInstanceOf(CableObservation.Invalid.class, reconciler.observation(port(b)));
	}

	@Test
	void probeBlockedByAnUnknownChunkRunsAgainWhenItLoads() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(30, 0));
		world.run(at(0, 0), EAST, 29, true);
		engine.connect(port(a), port(b));
		world.unload(at(5, 0)); // chunk 0 holds a
		world.live.remove(a);
		int old = world.mask(at(20, 0));
		world.apply(editor().removeCell(at(20, 0)));
		reconciler.cellsChanged(at(20, 0), old);
		settle();
		assertEquals(1, reconciler.probesWaitingForChunks());
		// b's side is fully observed: its run now dangles at x=21, so the saved link goes (decision 5)
		assertEquals(Optional.empty(), linkOf(port(b)));
		assertInstanceOf(CableObservation.Invalid.class, reconciler.observation(port(b)));
		world.load(at(5, 0));
		world.live.put(a, at(0, 0));
		reconciler.chunkAccessible(0, 0);
		settle();
		assertEquals(0, reconciler.probesWaitingForChunks());
		assertInstanceOf(CableObservation.Invalid.class, reconciler.observation(port(a)));
	}

	@Test
	void orderDoesNotDependOnTriggerOrder() {
		List<String> first = runOrdered(false);
		List<String> second = runOrdered(true);
		assertEquals(first, second);
	}

	private List<String> runOrdered(boolean reversed) {
		CableReconcilerTest fresh = new CableReconcilerTest();
		List<DeviceId> ids = new ArrayList<>();
		for (int i = 0; i < 8; i++) {
			ids.add(fresh.endpoint(40 + i, at(0, i * 3)));
			fresh.endpoint(60 + i, at(6, i * 3));
			fresh.world.run(at(0, i * 3), EAST, 5, true);
		}
		if (reversed) {
			java.util.Collections.reverse(ids);
		}
		ids.forEach(fresh.reconciler::deviceLive);
		fresh.settle();
		List<String> out = new ArrayList<>();
		for (CableReport report : fresh.reports) {
			out.add(report.kind() + " " + report.port() + " " + report.other());
		}
		return out;
	}
}
