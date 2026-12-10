package dev.nextech.core.network;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.NetworkEndpoint;
import dev.nextech.api.network.NetworkSender;
import dev.nextech.core.network.SenderIndex.ClaimState;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The sender index (docs/NETWORK_SYSTEM.md §17.8.4): identity grouping under hash collisions, bounded
 * resumable placement, cursors on unlinked nodes, identified resolution items, fail-closed discovery
 * and the gate. Invariants are checked after every step.
 */
class SenderIndexTest {
	static final class Snd implements NetworkSender {
		@Override
		public void attached(NetworkEndpoint endpoint) {
		}
	}

	final Map<DeviceId, BindingToken> live = new HashMap<>();
	final Set<DeviceId> failing = new HashSet<>();
	final List<String> events = new ArrayList<>();
	SenderIndex index;

	SenderIndex index(ToIntFunction<Object> hasher) {
		index = new SenderIndex(id -> {
			if (failing.contains(id)) {
				throw new IllegalStateException("lookup");
			}
			return live.get(id);
		}, new SenderIndex.Events() {
			@Override
			public void conflictStarted(DeviceId earlierClaimant) {
				events.add("conflict " + n(earlierClaimant));
			}

			@Override
			public void staleClaim(DeviceId id) {
				events.add("stale " + n(id));
			}

			@Override
			public void resolved(DeviceId id, SenderIndex.Claim claim) {
				events.add("resolved " + n(id));
			}
		}, hasher, SenderIndex.DEFAULT_WEAK);
		return index;
	}

	static DeviceId id(int n) {
		return new DeviceId(new UUID(0x5E4DL, n));
	}

	static long n(DeviceId id) {
		return id.uuid().getLeastSignificantBits();
	}

	BindingToken bind(int n, NetworkSender sender) {
		HandlerInstallerTest.Token t = HandlerInstallerTest.token(null, sender);
		live.put(id(n), t);
		index.enqueueDiscovery(id(n), true);
		return t;
	}

	void unbind(int n) {
		live.remove(id(n));
		index.enqueueDiscovery(id(n), false);
	}

	/** Runs everything to completion within the given per-call budget, checking invariants and bounds. */
	void settle(int budget) {
		for (int guard = 0; guard < 100_000; guard++) {
			int d = index.runDiscovery(budget);
			index.verify();
			int p = index.runPlacements(budget);
			assertTrue(p <= budget, "placement work is bounded: " + p);
			index.verify();
			int r = index.runResolution(HandlerInstaller.RESOLUTIONS_PER_TICK);
			index.verify();
			if (d == 0 && p == 0 && r == 0 && index.gateOpen()) {
				return;
			}
		}
		throw new AssertionError("did not settle");
	}

	ClaimState state(int n) {
		BindingToken t = live.get(id(n));
		NetworkSender s = t.capabilities().get(NexTechCapabilities.NETWORK_SENDER).orElseThrow();
		return index.claimState(id(n), t, s);
	}

	@Test
	void identityNotEqualityAndCollisionsDoNotMerge() {
		index(o -> 0); // every sender in one bucket
		List<Snd> senders = new ArrayList<>();
		for (int i = 0; i < 100; i++) {
			Snd s = new Snd();
			senders.add(s);
			bind(i, s);
		}
		bind(500, senders.get(42));
		bind(501, senders.get(42));
		assertFalse(index.gateOpen());
		settle(16);
		for (int i = 0; i < 100; i++) {
			assertEquals(i == 42 ? ClaimState.CONFLICT : ClaimState.SOLE, state(i), "device " + i);
		}
		assertEquals(ClaimState.CONFLICT, state(500));
		assertEquals(3, index.claimants(id(501)));
		assertTrue(events.contains("conflict 42"), events.toString());
	}

	@Test
	void placementWorkIsBoundedAndResumes() {
		index(o -> 7);
		for (int i = 0; i < 300; i++) {
			bind(i, new Snd());
		}
		index.runDiscovery(10_000);
		long before = index.nodeVisits;
		int calls = 0;
		while (index.placementsOutstanding() > 0) {
			assertTrue(index.runPlacements(32) <= 32);
			index.verify();
			calls++;
		}
		// 300 placements in one bucket walk 0 + 1 + ... + 299 nodes: each call stays within its budget.
		assertEquals(300L * 299 / 2, index.nodeVisits - before);
		assertTrue(calls >= (300L * 299 / 2) / 32);
		assertTrue(index.gateOpen());
	}

	@Test
	void aCursorOnAnUnlinkedNodeStillReachesLaterNodes() {
		index(o -> 0);
		Snd sa = new Snd();
		Snd sb = new Snd();
		Snd sc = new Snd();
		bind(1, sa);
		bind(2, sb);
		bind(3, sc);
		settle(100); // chain: a, b, c
		bind(4, sc);
		index.runDiscovery(100);
		assertEquals(1, index.runPlacements(1), "visits a; the cursor rests on it");
		live.remove(id(1));
		index.unclaim(id(1)); // a unlinked under the cursor
		live.remove(id(2));
		index.unclaim(id(2)); // and b after it
		index.verify();
		index.runPlacements(100);
		index.verify();
		assertEquals(ClaimState.CONFLICT, state(4), "found c's entry past two unlinked nodes");
		assertEquals(ClaimState.CONFLICT, state(3));
		assertTrue(events.contains("conflict 3"));
	}

	@Test
	void aPlacementCancelledByUnclaimRetiresAndAppendsNothing() {
		index(o -> 0);
		Snd s = new Snd();
		bind(1, s);
		index.runDiscovery(10);
		unbind(1);
		index.unclaim(id(1));
		assertFalse(index.gateOpen(), "the cancelled placement still holds the gate until retired");
		settle(10);
		assertEquals(0, index.claimCount());
		assertTrue(index.gateOpen());
	}

	@Test
	void aStaleResolutionItemIsDroppedWithoutEffect() {
		index(o -> 0);
		Snd s = new Snd();
		bind(1, s);
		bind(2, s);
		settle(100);
		assertEquals(ClaimState.CONFLICT, state(1));
		events.clear();
		live.remove(id(2));
		index.unclaim(id(2)); // queues a resolution item for 1's claim
		assertEquals(1, index.resolutionBacklog());
		bind(1, s); // 1 is bound again before the item runs: its claim is replaced
		index.runDiscovery(100);
		index.runResolution(64);
		index.verify();
		assertEquals(1, index.staleResolutionItems);
		assertFalse(events.contains("resolved 1"), "the item applied to the old claim only");
		settle(100);
		assertEquals(ClaimState.SOLE, state(1));
	}

	@Test
	void aValidResolutionItemReportsTheRemainingClaim() {
		index(o -> 0);
		Snd s = new Snd();
		bind(1, s);
		bind(2, s);
		bind(3, s);
		settle(100);
		unbind(2);
		settle(100);
		assertFalse(events.contains("resolved 1"), "two claimants remain");
		unbind(3);
		settle(100);
		assertTrue(events.contains("resolved 1"));
		assertEquals(ClaimState.SOLE, state(1));
	}

	@Test
	void discoveryFailsClosedAndNeverDropsANotification() {
		index(System::identityHashCode);
		failing.add(id(1));
		live.put(id(1), HandlerInstallerTest.token(null, new Snd()));
		index.enqueueDiscovery(id(1), true);
		for (int i = 0; i < 5; i++) {
			assertEquals(1, index.runDiscovery(100), "one step per call: re-queued for the next round");
			index.verify();
			assertFalse(index.gateOpen());
		}
		failing.remove(id(1));
		settle(100);
		assertEquals(ClaimState.SOLE, state(1));
		index.enqueueDiscovery(id(2), false);
		assertTrue(index.gateOpen(), "an id without a binding does not hold the gate");
		index.enqueueDiscovery(id(2), true);
		assertFalse(index.gateOpen(), "the flag only goes up while queued");
		index.enqueueDiscovery(id(2), false);
		assertFalse(index.gateOpen());
		assertEquals(1, index.gatingEntries());
		settle(100);
		assertTrue(index.gateOpen());
	}

	@Test
	void validationRemovesSilentlyUnboundClaims() {
		index(System::identityHashCode);
		Snd s = new Snd();
		bind(1, s);
		bind(2, new Snd());
		settle(100);
		live.put(id(1), HandlerInstallerTest.token(null, s)); // a new binding without a notification
		for (int i = 0; i < 2; i++) {
			index.runValidation(1);
		}
		index.verify();
		assertTrue(events.contains("stale 1"));
		assertEquals(1, index.claimCount());
	}

	// ------------------------------------------------------------------ resolution queue (rev 6 R6-1)

	/** A conflict ends, then a new claimant joins before the item runs: dropped; a later end gives one valid item. */
	@Test
	void aResolutionItemIsDroppedWhenANewClaimantJoins() {
		index(o -> 0);
		Snd s = new Snd();
		bind(1, s);
		bind(2, s);
		settle(100);
		events.clear();
		unbind(2);
		index.unclaim(id(2));
		assertEquals(1, index.resolutionBacklog());
		bind(3, s);
		index.runDiscovery(100);
		index.runPlacements(100); // 3 joins: 1 → 2 claimants again
		assertEquals(ClaimState.CONFLICT, state(1));
		index.runResolution(64);
		index.verify();
		assertEquals(1, index.staleResolutionItems);
		assertFalse(events.contains("resolved 1"));
		unbind(3);
		settle(100);
		assertEquals(1, events.stream().filter("resolved 1"::equals).count(), "exactly one valid item applies");
		assertEquals(ClaimState.SOLE, state(1));
	}

	/** The remaining claimant is removed before the item runs: dropped, no events, the entry unlinked. */
	@Test
	void aResolutionItemIsDroppedWhenItsClaimIsRemoved() {
		index(o -> 0);
		Snd s = new Snd();
		bind(1, s);
		bind(2, s);
		settle(100);
		events.clear();
		unbind(2);
		index.unclaim(id(2));
		unbind(1);
		index.unclaim(id(1));
		index.runResolution(64);
		index.verify();
		assertEquals(1, index.staleResolutionItems);
		assertTrue(events.isEmpty(), events.toString());
		assertEquals(0, index.claimCount());
		settle(100);
	}

	/** More than 64 items, valid and stale mixed: exactly 64 per call, in creation order, each valid one once. */
	@Test
	void resolutionItemsRunInOrderSixtyFourPerTick() {
		index(System::identityHashCode);
		int pairs = 150;
		for (int i = 0; i < pairs; i++) {
			Snd s = new Snd();
			bind(2 * i, s);
			bind(2 * i + 1, s);
		}
		settle(10_000);
		events.clear();
		for (int i = 0; i < pairs; i++) {
			unbind(2 * i + 1);
			index.unclaim(id(2 * i + 1)); // item for claim 2i, created in order of i
		}
		for (int i = 0; i < pairs; i += 3) {
			unbind(2 * i);
			index.unclaim(id(2 * i)); // every third becomes stale
		}
		assertEquals(pairs, index.resolutionBacklog());
		List<Integer> processed = new ArrayList<>();
		while (index.resolutionBacklog() > 0) {
			int before = index.resolutionBacklog();
			int used = index.runResolution(HandlerInstaller.RESOLUTIONS_PER_TICK);
			processed.add(used);
			assertEquals(Math.min(64, before), used);
			index.verify();
		}
		assertEquals(List.of(64, 64, 22), processed);
		List<String> expected = new ArrayList<>();
		for (int i = 0; i < pairs; i++) {
			if (i % 3 != 0) {
				expected.add("resolved " + (2 * i));
			}
		}
		assertEquals(expected, events, "valid items applied once, FIFO by creation");
		assertEquals(pairs / 3, index.staleResolutionItems);
	}

	/** Repeated 2 → 1 → 2 → 1 for the same claim never queues more than one item for it. */
	@Test
	void aClaimNeverHasTwoQueuedItems() {
		index(o -> 0);
		Snd s = new Snd();
		bind(1, s);
		settle(100);
		for (int round = 0; round < 5; round++) {
			bind(2, s);
			index.runDiscovery(100);
			index.runPlacements(100);
			assertEquals(ClaimState.CONFLICT, state(1));
			unbind(2);
			index.unclaim(id(2));
			assertEquals(1, index.resolutionBacklog(), "round " + round);
			index.verify();
		}
		settle(100);
		assertEquals(ClaimState.SOLE, state(1));
	}

	// ------------------------------------------------------------------ discovery (rev 6 R6-2)

	/** A genuinely absent binding is queued without the flag: the gate stays open, and processing removes the claim. */
	@Test
	void anAbsentBindingDoesNotHoldTheGateAndIsStillProcessed() {
		index(System::identityHashCode);
		bind(1, new Snd());
		settle(100);
		live.remove(id(1));
		index.enqueueDiscovery(id(1), false);
		assertTrue(index.gateOpen());
		assertEquals(1, index.discoveryBacklog());
		assertEquals(1, index.runDiscovery(100));
		assertEquals(0, index.claimCount(), "unclaimed");
		index.verify();
	}

	/** Absent at notification, then a real bind: the bind's own notification raises the flag and holds the gate. */
	@Test
	void aLaterBindRaisesTheFlagOfAQueuedId() {
		index(System::identityHashCode);
		index.enqueueDiscovery(id(1), false);
		assertTrue(index.gateOpen());
		bind(1, new Snd());
		assertFalse(index.gateOpen());
		assertEquals(1, index.discoveryBacklog(), "deduplicated");
		index.runDiscovery(100);
		assertFalse(index.gateOpen(), "held until the placement is done");
		index.runPlacements(100);
		assertTrue(index.gateOpen());
		assertEquals(ClaimState.SOLE, state(1));
	}

	/** A lookup that keeps failing never starves other ids (round order) and keeps the gate shut. */
	@Test
	void aFailingLookupDoesNotStarveOthers() {
		index(System::identityHashCode);
		failing.add(id(1));
		live.put(id(1), HandlerInstallerTest.token(null, new Snd()));
		index.enqueueDiscovery(id(1), true);
		for (int i = 2; i <= 50; i++) {
			bind(i, new Snd());
		}
		for (int t = 0; t < 10; t++) {
			assertTrue(index.runDiscovery(8) <= 8);
			index.runPlacements(1000);
			index.verify();
		}
		for (int i = 2; i <= 50; i++) {
			assertEquals(ClaimState.SOLE, state(i), "device " + i);
		}
		assertFalse(index.gateOpen(), "fail closed while id 1's lookup fails");
		assertTrue(index.lookupFailures >= 4, "retried once per round: " + index.lookupFailures);
	}

	/**
	 * Randomised bind/unbind/silent changes with lookups failing at random, against a brute-force
	 * reference: I8 holds after every unit, and whenever the gate is open every live sender binding has a
	 * resolved claim of exactly its binding and sender.
	 */
	@Test
	void theGateNeverOpensOverAnUndiscoveredSenderBinding() {
		for (int seed = 0; seed < 30; seed++) {
			Random random = new Random(seed);
			live.clear();
			failing.clear();
			index(o -> System.identityHashCode(o) % 4);
			List<Snd> senders = new ArrayList<>();
			for (int i = 0; i < 6; i++) {
				senders.add(new Snd());
			}
			for (int step = 0; step < 600; step++) {
				int n = random.nextInt(20);
				switch (random.nextInt(6)) {
					case 0, 1 -> {
						live.put(id(n), HandlerInstallerTest.token(null, senders.get(random.nextInt(senders.size()))));
						notifyLive(n);
					}
					case 2 -> {
						live.remove(id(n));
						notifyLive(n);
					}
					case 3 -> {
						if (!failing.remove(id(n))) {
							failing.add(id(n));
						}
					}
					default -> {
						int units = 1 + random.nextInt(4);
						index.runDiscovery(units);
						index.verify();
						index.runPlacements(units);
						index.verify();
						index.runResolution(1 + random.nextInt(2));
						index.runValidation(1 + random.nextInt(2));
						index.verify();
					}
				}
				if (index.gateOpen()) {
					for (Map.Entry<DeviceId, BindingToken> e : live.entrySet()) {
						NetworkSender s = e.getValue().capabilities().get(NexTechCapabilities.NETWORK_SENDER).orElse(null);
						if (s != null) {
							ClaimState st = index.claimState(e.getKey(), e.getValue(), s);
							assertTrue(st == ClaimState.SOLE || st == ClaimState.CONFLICT,
									"seed " + seed + " step " + step + ": gate open over undiscovered " + n(e.getKey()) + " (" + st + ")");
						}
					}
				}
			}
			failing.clear();
			settle(8);
			for (int k = 0; k < 40; k++) {
				index.runValidation(16);
			}
			settle(8);
			checkModel(seed);
		}
	}

	/** What HandlerInstaller.liveChanged does: always queue, flag set if present or the lookup throws. */
	private void notifyLive(int n) {
		boolean may;
		try {
			may = !failing.contains(id(n)) ? live.get(id(n)) != null : true;
		} catch (RuntimeException e) {
			may = true;
		}
		index.unclaim(id(n));
		index.enqueueDiscovery(id(n), may);
	}

	// ------------------------------------------------------------------ placement cursor (rev 6 R6-5)

	/** Bucket a → b → c → d → e. The cursor rests on a; a then b are unlinked; the placement resumes through them. */
	@Test
	void aCursorSurvivesTwoUnlinkedNodesInARow() {
		for (String variant : List.of("no match", "matches d", "e unlinked last")) {
			live.clear();
			events.clear();
			index(o -> 0);
			Snd[] s = new Snd[5];
			for (int i = 0; i < 5; i++) {
				s[i] = new Snd();
				bind(i + 1, s[i]);
			}
			settle(100);
			Snd target = variant.equals("matches d") ? s[3] : new Snd();
			bind(10, target);
			index.runDiscovery(10);
			long visits = index.nodeVisits;
			assertEquals(1, index.runPlacements(1), "visits a; the cursor rests on it");
			for (int dev : variant.equals("e unlinked last") ? new int[] {1, 2, 5} : new int[] {1, 2}) {
				live.remove(id(dev));
				index.unclaim(id(dev));
				index.verify();
			}
			while (index.placementsOutstanding() > 0) {
				index.runPlacements(1);
				index.verify();
			}
			long walked = index.nodeVisits - visits;
			switch (variant) {
				case "no match" -> {
					assertEquals(5, walked, "a, then b (unlinked: one unit, skipped), c, d, e");
					assertEquals(ClaimState.SOLE, state(10), "one new entry appended");
				}
				case "matches d" -> {
					assertEquals(4, walked, "a, b (skipped), c, d");
					assertEquals(ClaimState.CONFLICT, state(10), "resolved to d's entry, no duplicate");
					assertEquals(ClaimState.CONFLICT, state(4));
				}
				default -> {
					assertEquals(4, walked, "a, b (skipped), c, d: the end is found after e was unlinked");
					assertEquals(ClaimState.SOLE, state(10));
				}
			}
		}
	}

	// ------------------------------------------------------------------ GC independence

	/** Weak references that are never cleared (as if the GC never ran) give the same stale-claim answers as cleared ones. */
	@Test
	void staleClaimsAreFoundWithoutTheGarbageCollector() {
		for (boolean cleared : new boolean[] {false, true}) {
			live.clear();
			events.clear();
			List<WeakReference<?>> made = new ArrayList<>();
			index = new SenderIndex(live::get, new SenderIndex.Events() {
				@Override
				public void conflictStarted(DeviceId earlierClaimant) {
					events.add("conflict " + n(earlierClaimant));
				}

				@Override
				public void staleClaim(DeviceId id) {
					events.add("stale " + n(id));
				}

				@Override
				public void resolved(DeviceId id, SenderIndex.Claim claim) {
					events.add("resolved " + n(id));
				}
			}, o -> 0, new SenderIndex.WeakFactory() {
				@Override
				public <T> WeakReference<T> create(T value) {
					WeakReference<T> ref = new WeakReference<>(value) {
						final T strong = value; // never cleared: the collector "did not run"

						@Override
						public T get() {
							return strong;
						}
					};
					made.add(ref);
					return ref;
				}
			});
			Snd s = new Snd();
			bind(1, s);
			bind(2, new Snd());
			settle(100);
			live.put(id(1), HandlerInstallerTest.token(null, s)); // silent rebind: same sender, new binding
			live.remove(id(2)); // silent unbind
			if (cleared) {
				System.gc(); // whatever the collector does, the answer is the same
			}
			for (int i = 0; i < 4; i++) {
				index.runValidation(1);
				index.verify();
			}
			assertTrue(events.contains("stale 1") && events.contains("stale 2"), cleared + ": " + events);
			assertEquals(0, index.claimCount());
			assertFalse(made.isEmpty());
		}
	}

	/** Random churn against a model: after settling, every live sender binding's state matches the truth. */
	@Test
	void randomChurnMatchesTheModel() {
		for (int seed = 0; seed < 20; seed++) {
			Random random = new Random(seed);
			live.clear();
			events.clear();
			index(o -> System.identityHashCode(o) % 3);
			List<Snd> senders = new ArrayList<>();
			for (int i = 0; i < 8; i++) {
				senders.add(new Snd());
			}
			for (int step = 0; step < 400; step++) {
				int n = random.nextInt(30);
				switch (random.nextInt(4)) {
					case 0, 1 -> bind(n, senders.get(random.nextInt(senders.size())));
					case 2 -> unbind(n);
					default -> {
						live.put(id(n), HandlerInstallerTest.token(null, null));
						index.enqueueDiscovery(id(n), true);
					}
				}
				int budget = 1 + random.nextInt(6);
				index.runDiscovery(budget);
				index.runPlacements(budget);
				index.runResolution(1 + random.nextInt(3));
				index.verify();
				if (step % 50 == 49) {
					settle(4);
					checkModel(seed);
				}
			}
			settle(4);
			checkModel(seed);
		}
	}

	private void checkModel(int seed) {
		IdentityHashMap<NetworkSender, Integer> holders = new IdentityHashMap<>();
		for (BindingToken t : live.values()) {
			t.capabilities().get(NexTechCapabilities.NETWORK_SENDER).ifPresent(s -> holders.merge(s, 1, Integer::sum));
		}
		int claims = 0;
		for (Map.Entry<DeviceId, BindingToken> e : live.entrySet()) {
			NetworkSender s = e.getValue().capabilities().get(NexTechCapabilities.NETWORK_SENDER).orElse(null);
			if (s == null) {
				continue;
			}
			claims++;
			ClaimState expected = holders.get(s) == 1 ? ClaimState.SOLE : ClaimState.CONFLICT;
			assertEquals(expected, index.claimState(e.getKey(), e.getValue(), s), "seed " + seed + ", device " + n(e.getKey()));
		}
		assertEquals(claims, index.claimCount(), "seed " + seed);
	}
}
