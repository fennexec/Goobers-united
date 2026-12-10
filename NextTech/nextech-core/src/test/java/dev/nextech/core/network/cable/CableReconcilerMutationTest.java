package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.ConnectionState;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.NetworkEvent;
import dev.nextech.core.network.NetworkSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static dev.nextech.core.network.cable.CableFace.EAST;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M4 link replacement, rollback and their observable events (supplement point 5, correction 4).
 * Events are what {@code drainEvents} returns after the tick: M4 posts the difference from the
 * state it last reported, so a rolled-back replacement posts no connection events.
 */
final class CableReconcilerMutationTest extends CableFixture {
	final List<CableReport> reports = new ArrayList<>();
	FaultyLinks ops;
	CableReconciler reconciler;
	DeviceId a;
	DeviceId b;
	DeviceId c;
	DeviceId d;

	@BeforeEach
	void setUp() {
		ops = new FaultyLinks(new EngineCableLinks(engine));
		reconciler = new CableReconciler(world, ops, meter, r -> false, reports::add);
		a = endpoint(1, at(0, 0));
		b = endpoint(2, at(6, 0));
		c = endpoint(3, at(0, 20));
		d = endpoint(4, at(6, 20));
		engine.connect(port(a), port(c));
		engine.connect(port(b), port(d));
		world.run(at(0, 0), EAST, 5, true); // the cable says a-b
		engine.drainEvents(); // the starting point: everything so far is reported
		reconciler.deviceLive(a);
	}

	void tick() {
		reconciler.tick(CableLimits.DEFAULT_BUDGET, CableLimits.DEFAULT_MUTATIONS);
	}

	List<NetworkEvent.ConnectionChanged> connectionEvents() {
		List<NetworkEvent.ConnectionChanged> out = new ArrayList<>();
		for (NetworkEvent event : engine.drainEvents()) {
			if (event instanceof NetworkEvent.ConnectionChanged changed) {
				out.add(changed);
			}
		}
		return out;
	}

	Set<NetworkSnapshot.WiredEntry> wired() {
		return Set.copyOf(engine.snapshot().wired());
	}

	Optional<InterfaceRef> linkOf(DeviceId id) {
		return new EngineCableLinks(engine).linkOf(port(id));
	}

	static NetworkEvent.ConnectionChanged changed(InterfaceRef x, InterfaceRef y, ConnectionState from, ConnectionState to) {
		InterfaceRef lo = x.compareTo(y) <= 0 ? x : y;
		InterfaceRef hi = lo == x ? y : x;
		return new NetworkEvent.ConnectionChanged(lo, hi, false, from, to);
	}

	@Test
	void successfulReplacementEventsAndLinks() {
		tick();
		assertEquals(Optional.of(port(b)), linkOf(a));
		assertEquals(Optional.empty(), linkOf(c));
		assertEquals(Optional.empty(), linkOf(d));
		List<NetworkEvent.ConnectionChanged> events = connectionEvents();
		assertEquals(List.of(
				changed(port(a), port(b), ConnectionState.NONE, ConnectionState.UP),
				changed(port(a), port(c), ConnectionState.UP, ConnectionState.NONE),
				changed(port(b), port(d), ConnectionState.UP, ConnectionState.NONE)).stream()
				.sorted(java.util.Comparator.comparing(NetworkEvent.ConnectionChanged::a)
						.thenComparing(NetworkEvent.ConnectionChanged::b))
				.toList(), events);
		assertEquals(List.of("disconnect " + port(a), "disconnect " + port(b), "connect " + port(a) + " " + port(b)),
				ops.mutations);
	}

	@ParameterizedTest
	@ValueSource(ints = {0, 1, 2})
	void failAtEachStepRollsBackLinksAndPostsNoConnectionEvents(int step) {
		ops.failAt = i -> i == step;
		Set<NetworkSnapshot.WiredEntry> before = wired();
		NetworkSnapshot snapshot = engine.snapshot();
		tick();
		assertEquals(before, wired());
		assertEquals(snapshot, engine.snapshot());
		assertEquals(List.of(), connectionEvents());
		assertEquals(1, reports.stream().filter(r -> r.kind() == CableReport.Kind.REPLACEMENT_UNDONE).count());
		assertFalse(reconciler.suspended());
	}

	@Test
	void rollbackRestoresADisabledFlag() {
		engine.setConnectionEnabled(port(c), false);
		engine.drainEvents();
		ops.failAt = i -> i == 2; // the connect fails after both disconnects
		NetworkSnapshot snapshot = engine.snapshot();
		tick();
		assertEquals(snapshot, engine.snapshot());
		assertEquals(List.of(), connectionEvents());
		assertTrue(ops.mutations.contains("enable " + port(b) + " false") || ops.mutations.contains("enable " + port(a) + " false"));
	}

	@Test
	void rollbackFailureSuspendsAndEventsMatchTheFinalTopology() {
		ops.failAt = i -> i == 2 || i == 3; // connect fails, then the first undo (b-d) fails
		tick();
		assertTrue(reconciler.suspended());
		assertEquals(Optional.empty(), linkOf(a));
		assertEquals(Optional.empty(), linkOf(b));
		assertEquals(List.of(
				changed(port(a), port(c), ConnectionState.UP, ConnectionState.NONE),
				changed(port(b), port(d), ConnectionState.UP, ConnectionState.NONE)), connectionEvents());
		CableReport suspended = reports.stream().filter(r -> r.kind() == CableReport.Kind.SUSPENDED).findFirst().orElseThrow();
		assertTrue(suspended.detail().contains("still undone"), suspended.detail());

		int before = ops.count;
		reconciler.enqueue(port(a));
		for (int i = 0; i < 5; i++) {
			tick();
		}
		assertEquals(before, ops.count, "no mutations after suspension");
	}

	@Test
	void injectedThrowSuspends() {
		ops.throwAt = i -> i == 1;
		tick();
		assertTrue(reconciler.suspended());
		assertTrue(reports.stream().anyMatch(r -> r.kind() == CableReport.Kind.SUSPENDED && r.detail().contains("threw")));
	}

	@Test
	void retryNextRoundThenSucceeds() {
		ops.failAt = i -> i == 2;
		tick();
		assertEquals(Optional.of(port(c)), linkOf(a));
		for (int i = 0; i < 3; i++) {
			tick();
		}
		assertEquals(Optional.of(port(b)), linkOf(a));
		assertEquals(0, reconciler.failureCount(port(a)));
	}

	@Test
	void threeFailuresStopUntilANewTrigger() {
		ops.failAt = i -> true;
		for (int i = 0; i < 20; i++) {
			tick();
		}
		assertEquals(CableLimits.MAX_FAILURES, reconciler.failureCount(port(a)));
		assertEquals(1, reports.stream().filter(r -> r.kind() == CableReport.Kind.RETRIES_EXHAUSTED).count());
		int attempts = ops.count;
		for (int i = 0; i < 20; i++) {
			tick(); // the slow sweep does not retry an exhausted port
		}
		assertEquals(attempts, ops.count);
		ops.failAt = i -> false;
		reconciler.cellsChanged(at(3, 0), EAST.bit() | CableFace.WEST.bit()); // a new trigger
		tick();
		tick();
		assertEquals(Optional.of(port(b)), linkOf(a));
	}

	@Test
	void mutationCapReservesThreeForAReplacement() {
		CableReconciler.TickReport tick = reconciler.tick(CableLimits.DEFAULT_BUDGET, 2);
		assertEquals(0, tick.mutations());
		assertEquals(1, tick.deferred());
		assertEquals(Optional.of(port(c)), linkOf(a));
	}

	@Test
	void noMessageIsDeliveredBetweenReplacementSteps() {
		int queued = engine.queuedMessages();
		long ticks = engine.tickCount();
		tick();
		assertEquals(ticks, engine.tickCount(), "the reconciler never ticks the engine");
		assertEquals(queued, engine.queuedMessages());
	}
}
