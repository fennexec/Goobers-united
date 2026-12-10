package dev.nextech.core.network;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.NetworkSender;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.ToIntFunction;

/**
 * Which live bindings expose which {@link NetworkSender} object (M5.2, docs/NETWORK_SYSTEM.md §17.8.4).
 * Every live binding that exposes a sender has a <em>claim</em>, whether or not its device is admitted
 * or its receiver is valid. Claims of the same object (compared by identity, never {@code equals})
 * share one <em>entry</em>; an entry with two or more claimants is a conflict and none of them may
 * use an endpoint.
 *
 * <p><b>Structure.</b> Entries live in buckets keyed by {@code identityHashCode}, each a doubly linked
 * list. Only the placement at the head of a bucket's FIFO runs, and only it appends, so two placements
 * of one object can never both append. A node is unlinked only when its entry has no claimants, is
 * never linked again, and keeps its {@code next} pointer, so a placement cursor resting on it still
 * reaches every later linked node. There are no tombstones and no compaction.
 *
 * <p><b>Work.</b> Discovery steps, placement node visits, resolution items and validation checks are
 * each limited per call by the caller; every unfinished piece of work resumes where it stopped. Nothing
 * here iterates a claimant set, a bucket or a queue without counting it.
 *
 * <p><b>Gate.</b> {@link #gateOpen()} is true only when no discovery that may find a sender binding is
 * queued and no placement is outstanding. Endpoints are usable only while it is open.
 *
 * <p>Nothing depends on garbage collection: stale claims are recognised by comparing their binding with
 * the live binding, which gives the same answer whether a weak reference was cleared or not.
 * Server thread only. Package-private: {@link HandlerInstaller} is the public face.
 */
final class SenderIndex {
	/** Looks up a device's live binding. */
	interface Bindings {
		/**
		 * Returns the live binding.
		 *
		 * @param id the device
		 * @return the binding, or null if the host is not live; may throw
		 */
		BindingToken binding(DeviceId id);
	}

	/** What the index tells the installer. */
	interface Events {
		/** A sender entry went from one claimant to two: the earlier claimant must lose its endpoint. */
		void conflictStarted(DeviceId earlierClaimant);

		/** A claim was found stale (its binding is no longer live) and removed. */
		void staleClaim(DeviceId id);

		/** A conflict ended and the remaining claim is still the entry's only claimant. */
		void resolved(DeviceId id, Claim claim);
	}

	/** Creates weak references (tests replace it to count dereferences). */
	interface WeakFactory {
		<T> WeakReference<T> create(T value);
	}

	static final WeakFactory DEFAULT_WEAK = new WeakFactory() {
		@Override
		public <T> WeakReference<T> create(T value) {
			return new WeakReference<>(value);
		}
	};

	/** The state of a device's claim, as the installer needs it. */
	enum ClaimState {
		/** No claim for this binding and sender (none yet, or one for another binding). */
		NONE,
		/** Claimed, placement not finished. */
		UNRESOLVED,
		/** The entry's only claimant. */
		SOLE,
		/** The entry has two or more claimants. */
		CONFLICT
	}

	/** One live binding's claim of a sender object. */
	static final class Claim {
		final DeviceId id;
		final WeakReference<BindingToken> binding;
		final WeakReference<NetworkSender> sender;
		Entry entry;
		Placement placement;
		ResolutionItem resolution;

		Claim(DeviceId id, WeakReference<BindingToken> binding, WeakReference<NetworkSender> sender) {
			this.id = id;
			this.binding = binding;
			this.sender = sender;
		}
	}

	static final class Entry {
		final WeakReference<NetworkSender> ref;
		final TreeSet<DeviceId> claimants = new TreeSet<>();
		Node node;

		Entry(WeakReference<NetworkSender> ref) {
			this.ref = ref;
		}
	}

	static final class Node {
		final Bucket bucket;
		final Entry entry;
		Node prev;
		Node next;
		boolean unlinked;

		Node(Bucket bucket, Entry entry) {
			this.bucket = bucket;
			this.entry = entry;
		}
	}

	static final class Bucket {
		final int hash;
		Node head;
		Node tail;
		final ArrayDeque<Placement> fifo = new ArrayDeque<>();
		boolean ready;

		Bucket(int hash) {
			this.hash = hash;
		}
	}

	static final class Placement {
		final Claim claim;
		/** Last node visited; may be unlinked since. Null: not started. */
		Node cursor;
		boolean cancelled;

		Placement(Claim claim) {
			this.claim = claim;
		}
	}

	/** Work created when an entry went from two claimants to one; applies to exactly this claim and entry. */
	record ResolutionItem(long seq, Claim claim, Entry entry) {
	}

	private final Bindings bindings;
	private final Events events;
	private final ToIntFunction<Object> hasher;
	private final WeakFactory weak;

	private final TreeMap<DeviceId, Claim> claims = new TreeMap<>();
	private final HashMap<Integer, Bucket> buckets = new HashMap<>();
	private final ArrayDeque<Bucket> readyBuckets = new ArrayDeque<>();
	private long placementsOutstanding;

	private TreeSet<DeviceId> discoveryCurrent = new TreeSet<>();
	private TreeSet<DeviceId> discoveryNext = new TreeSet<>();
	/** Queued ids and whether each may have a binding (lookup found one or threw): those hold the gate. */
	private final HashMap<DeviceId, Boolean> discoveryFlag = new HashMap<>();
	private int gatingEntries;

	private final ArrayDeque<ResolutionItem> resolutions = new ArrayDeque<>();
	private long nextSeq = 1;
	private DeviceId validationCursor;

	// Counters (cumulative; diagnostics and tests).
	long nodeVisits;
	long conflictsStarted;
	long staleResolutionItems;
	long lookupFailures;
	long staleClaimsRemoved;

	SenderIndex(Bindings bindings, Events events) {
		this(bindings, events, System::identityHashCode, DEFAULT_WEAK);
	}

	SenderIndex(Bindings bindings, Events events, ToIntFunction<Object> hasher, WeakFactory weak) {
		this.bindings = Objects.requireNonNull(bindings, "bindings");
		this.events = Objects.requireNonNull(events, "events");
		this.hasher = Objects.requireNonNull(hasher, "hasher");
		this.weak = Objects.requireNonNull(weak, "weak");
	}

	// ---------------------------------------------------------------- gate and queries

	/** True when no discovery that may find a sender binding is queued and no placement is outstanding. */
	boolean gateOpen() {
		return gatingEntries == 0 && placementsOutstanding == 0;
	}

	int discoveryBacklog() {
		return discoveryFlag.size();
	}

	int gatingEntries() {
		return gatingEntries;
	}

	long placementsOutstanding() {
		return placementsOutstanding;
	}

	int claimCount() {
		return claims.size();
	}

	int resolutionBacklog() {
		return resolutions.size();
	}

	Claim claim(DeviceId id) {
		return claims.get(id);
	}

	/** The state of the claim of {@code id} for exactly this binding and sender. */
	ClaimState claimState(DeviceId id, BindingToken binding, NetworkSender sender) {
		Claim c = claims.get(id);
		if (c == null || c.binding.get() != binding || c.sender.get() != sender) {
			return ClaimState.NONE;
		}
		if (c.entry == null) {
			return ClaimState.UNRESOLVED;
		}
		return c.entry.claimants.size() == 1 ? ClaimState.SOLE : ClaimState.CONFLICT;
	}

	/** Number of claimants sharing {@code id}'s sender, 0 if it has no resolved claim. */
	int claimants(DeviceId id) {
		Claim c = claims.get(id);
		return c == null || c.entry == null ? 0 : c.entry.claimants.size();
	}

	// ---------------------------------------------------------------- discovery

	/**
	 * Queues a device for discovery. Never drops it; an id already queued only gains the flag.
	 *
	 * @param mayHaveBinding whether the lookup found a binding or failed (such entries hold the gate)
	 */
	void enqueueDiscovery(DeviceId id, boolean mayHaveBinding) {
		Boolean old = discoveryFlag.get(id);
		if (old == null) {
			discoveryFlag.put(id, mayHaveBinding);
			if (mayHaveBinding) {
				gatingEntries++;
			}
			discoveryNext.add(id);
		} else if (mayHaveBinding && !old) {
			discoveryFlag.put(id, true);
			gatingEntries++;
		}
	}

	/** Removes a device from the discovery queue (its record was deleted). */
	void cancelDiscovery(DeviceId id) {
		Boolean old = discoveryFlag.remove(id);
		if (old != null) {
			if (old) {
				gatingEntries--;
			}
			discoveryCurrent.remove(id);
			discoveryNext.remove(id);
		}
	}

	/**
	 * Runs up to {@code budget} discovery steps in {@link DeviceId} order (two rounds; at most one round
	 * swap per call, so an id re-queued after a failed lookup costs at most two steps per call).
	 *
	 * @return steps used
	 */
	int runDiscovery(int budget) {
		int used = 0;
		boolean swapped = false;
		while (used < budget) {
			if (discoveryCurrent.isEmpty()) {
				if (swapped || discoveryNext.isEmpty()) {
					break;
				}
				TreeSet<DeviceId> t = discoveryCurrent;
				discoveryCurrent = discoveryNext;
				discoveryNext = t;
				swapped = true;
			}
			DeviceId id = discoveryCurrent.pollFirst();
			used++;
			discoverOne(id);
		}
		return used;
	}

	private void discoverOne(DeviceId id) {
		Boolean flag = discoveryFlag.remove(id);
		if (Boolean.TRUE.equals(flag)) {
			gatingEntries--;
		}
		BindingToken token;
		NetworkSender sender;
		try {
			token = bindings.binding(id);
			sender = token == null ? null : token.capabilities().get(NexTechCapabilities.NETWORK_SENDER).orElse(null);
		} catch (RuntimeException e) {
			lookupFailures++;
			enqueueDiscovery(id, true); // fail closed: keep the gate shut until the lookup works
			return;
		}
		if (token == null) {
			unclaim(id);
			return;
		}
		Claim existing = claims.get(id);
		if (existing != null && sender != null && existing.binding.get() == token && existing.sender.get() == sender) {
			return;
		}
		unclaim(id);
		if (sender == null) {
			return;
		}
		Claim c = new Claim(id, weak.create(token), weak.create(sender));
		claims.put(id, c);
		submit(c, sender);
	}

	private void submit(Claim c, NetworkSender sender) {
		int hash = hasher.applyAsInt(sender);
		Bucket b = buckets.computeIfAbsent(hash, Bucket::new);
		Placement p = new Placement(c);
		c.placement = p;
		b.fifo.addLast(p);
		placementsOutstanding++;
		if (!b.ready) {
			b.ready = true;
			readyBuckets.addLast(b);
		}
	}

	// ---------------------------------------------------------------- placement

	/**
	 * Runs placements within {@code budget} units: a node visit, or a placement retired (resolved,
	 * appended, cancelled, superseded or stale), costs one unit. Buckets are served in the order their
	 * work arrived; an unfinished placement keeps its cursor and its bucket stays first.
	 *
	 * @return units used
	 */
	int runPlacements(int budget) {
		int used = 0;
		while (used < budget && !readyBuckets.isEmpty()) {
			Bucket b = readyBuckets.peekFirst();
			Placement p = b.fifo.peekFirst();
			if (p == null) {
				readyBuckets.pollFirst();
				b.ready = false;
				maybeRemoveBucket(b);
				continue;
			}
			used += step(b, p, budget - used);
			if (b.fifo.peekFirst() == p) {
				break; // out of budget: resumes here
			}
		}
		return used;
	}

	private int step(Bucket b, Placement p, int available) {
		Claim c = p.claim;
		if (p.cancelled || claims.get(c.id) != c) {
			retire(b, p);
			return 1;
		}
		BindingToken live;
		boolean lookupFailed = false;
		try {
			live = bindings.binding(c.id);
		} catch (RuntimeException e) {
			live = null;
			lookupFailed = true;
			lookupFailures++;
		}
		if (live == null || live != c.binding.get()) {
			retireStale(b, p, c, lookupFailed);
			return 1;
		}
		NetworkSender s = c.sender.get(); // one strong reference for the whole step
		if (s == null) {
			retireStale(b, p, c, false); // unreachable while the binding is live; defensive
			return 1;
		}
		Node n = p.cursor == null ? b.head : p.cursor.next;
		int used = 0;
		while (used < available) {
			if (n == null) {
				Entry e = append(b, s);
				retire(b, p);
				resolve(c, e);
				return used + 1;
			}
			used++;
			nodeVisits++;
			if (!n.unlinked && n.entry.ref.get() == s) {
				retire(b, p);
				resolve(c, n.entry);
				return used;
			}
			p.cursor = n;
			n = n.next;
		}
		return used;
	}

	private void retireStale(Bucket b, Placement p, Claim c, boolean lookupFailed) {
		retire(b, p);
		c.placement = null;
		claims.remove(c.id);
		staleClaimsRemoved++;
		if (lookupFailed) {
			enqueueDiscovery(c.id, true);
		}
		events.staleClaim(c.id);
	}

	private void retire(Bucket b, Placement p) {
		Placement head = b.fifo.pollFirst();
		if (head != p) {
			throw new IllegalStateException("placement is not at the head of its bucket");
		}
		placementsOutstanding--;
		if (p.claim.placement == p) {
			p.claim.placement = null;
		}
	}

	private Entry append(Bucket b, NetworkSender s) {
		Entry e = new Entry(weak.create(s));
		Node n = new Node(b, e);
		e.node = n;
		n.prev = b.tail;
		if (b.tail != null) {
			b.tail.next = n;
		} else {
			b.head = n;
		}
		b.tail = n;
		return e;
	}

	private void resolve(Claim c, Entry e) {
		c.entry = e;
		e.claimants.add(c.id);
		if (e.claimants.size() == 2) {
			conflictsStarted++;
			DeviceId other = e.claimants.first().equals(c.id) ? e.claimants.last() : e.claimants.first();
			events.conflictStarted(other);
		}
	}

	// ---------------------------------------------------------------- removal

	/** Removes a device's claim (its binding ended or changed). Idempotent. */
	void unclaim(DeviceId id) {
		Claim c = claims.remove(id);
		if (c == null) {
			return;
		}
		if (c.placement != null) {
			c.placement.cancelled = true; // retired when it reaches its bucket's head
			c.placement = null;
			return;
		}
		Entry e = c.entry;
		c.entry = null;
		if (e == null) {
			return;
		}
		e.claimants.remove(id);
		if (e.claimants.isEmpty()) {
			unlink(e.node);
		} else if (e.claimants.size() == 1) {
			Claim remaining = claims.get(e.claimants.first());
			if (remaining != null && remaining.resolution == null) {
				remaining.resolution = new ResolutionItem(nextSeq++, remaining, e);
				resolutions.addLast(remaining.resolution);
			}
		}
	}

	private void unlink(Node n) {
		n.unlinked = true;
		Bucket b = n.bucket;
		if (n.prev != null) {
			n.prev.next = n.next;
		} else {
			b.head = n.next;
		}
		if (n.next != null) {
			n.next.prev = n.prev;
		} else {
			b.tail = n.prev;
		}
		// n.next is deliberately kept: a placement cursor resting on n continues from it.
		maybeRemoveBucket(b);
	}

	private void maybeRemoveBucket(Bucket b) {
		if (b.head == null && b.fifo.isEmpty() && !b.ready) {
			buckets.remove(b.hash, b);
		}
	}

	// ---------------------------------------------------------------- resolution and validation

	/**
	 * Processes up to {@code max} resolution items in creation order. An item applies only if its claim
	 * is still the device's current claim, still in the item's entry, and that entry's only claimant;
	 * otherwise it is dropped with no effect.
	 *
	 * @return items processed (valid and stale)
	 */
	int runResolution(int max) {
		int used = 0;
		while (used < max && !resolutions.isEmpty()) {
			ResolutionItem item = resolutions.pollFirst();
			used++;
			Claim c = item.claim();
			if (c.resolution == item) {
				c.resolution = null;
			}
			Entry e = item.entry();
			boolean valid = claims.get(c.id) == c && c.entry == e && !e.node.unlinked && e.claimants.size() == 1
					&& e.claimants.first().equals(c.id);
			if (valid) {
				events.resolved(c.id, c);
			} else {
				staleResolutionItems++;
			}
		}
		return used;
	}

	/**
	 * Checks up to {@code max} resolved claims, round-robin in {@link DeviceId} order, and removes those
	 * whose binding is no longer the live binding (silent unbinds).
	 *
	 * @return claims checked
	 */
	int runValidation(int max) {
		int limit = Math.min(max, claims.size());
		int used = 0;
		for (int i = 0; i < limit; i++) {
			Map.Entry<DeviceId, Claim> next = validationCursor == null ? null : claims.higherEntry(validationCursor);
			if (next == null) {
				next = claims.firstEntry();
				if (next == null) {
					break;
				}
			}
			validationCursor = next.getKey();
			used++;
			Claim c = next.getValue();
			if (c.placement != null) {
				continue; // its placement checks it
			}
			BindingToken live;
			boolean failed = false;
			try {
				live = bindings.binding(c.id);
			} catch (RuntimeException e) {
				live = null;
				failed = true;
				lookupFailures++;
			}
			if (live == null || live != c.binding.get() || c.sender.get() == null) {
				unclaim(c.id);
				staleClaimsRemoved++;
				if (failed) {
					enqueueDiscovery(c.id, true);
				}
				events.staleClaim(c.id);
			}
		}
		return used;
	}

	/** Drops everything (server stop). */
	void clear() {
		claims.clear();
		buckets.clear();
		readyBuckets.clear();
		placementsOutstanding = 0;
		discoveryCurrent.clear();
		discoveryNext.clear();
		discoveryFlag.clear();
		gatingEntries = 0;
		resolutions.clear();
		validationCursor = null;
	}

	// ---------------------------------------------------------------- invariants (tests)

	/** Checks invariants I1–I6 and I8 of docs/NETWORK_SYSTEM.md §17.8.4. */
	void verify() {
		long fifoTotal = 0;
		for (Bucket b : buckets.values()) {
			fifoTotal += b.fifo.size();
			java.util.IdentityHashMap<Object, Boolean> referents = new java.util.IdentityHashMap<>();
			Node prev = null;
			for (Node n = b.head; n != null; n = n.next) {
				check(!n.unlinked, "linked chain contains an unlinked node");
				check(n.bucket == b, "node in a foreign bucket");
				check(n.prev == prev, "broken prev pointer");
				check(n.entry.node == n, "entry/node mismatch");
				check(!n.entry.claimants.isEmpty(), "linked entry without claimants (I2)");
				Object referent = n.entry.ref.get();
				if (referent != null) {
					check(referents.put(referent, Boolean.TRUE) == null, "two linked entries for one sender (I3)");
					check(hasher.applyAsInt(referent) == b.hash, "entry in the wrong bucket");
				}
				for (DeviceId id : n.entry.claimants) {
					Claim c = claims.get(id);
					check(c != null && c.entry == n.entry, "claimant without a matching claim (I1)");
				}
				prev = n;
			}
			check(b.tail == prev, "broken tail");
			for (Placement p : b.fifo) {
				check(p.cancelled || p.claim.placement == p || claims.get(p.claim.id) != p.claim, "placement/claim mismatch");
			}
		}
		check(fifoTotal == placementsOutstanding, "placement counter (I5)");
		for (Claim c : claims.values()) {
			if (c.entry != null) {
				check(c.placement == null, "resolved claim with a placement");
				check(!c.entry.node.unlinked, "claim points to an unlinked entry (I1)");
				check(c.entry.claimants.contains(c.id), "claim not in its entry (I1)");
			} else {
				check(c.placement != null && !c.placement.cancelled, "unresolved claim without a live placement");
			}
		}
		int gating = 0;
		for (Map.Entry<DeviceId, Boolean> e : discoveryFlag.entrySet()) {
			check(discoveryCurrent.contains(e.getKey()) != discoveryNext.contains(e.getKey()), "discovery id in neither or both rounds");
			if (e.getValue()) {
				gating++;
			}
		}
		check(discoveryCurrent.size() + discoveryNext.size() == discoveryFlag.size(), "discovery rounds and flags (I8)");
		check(gating == gatingEntries, "gating counter (I8)");
		for (ResolutionItem item : resolutions) {
			if (item.claim().resolution != null) {
				check(resolutions.contains(item.claim().resolution), "queued resolution marker without an item (I6)");
			}
		}
		for (Claim c : claims.values()) {
			if (c.resolution != null) {
				check(resolutions.contains(c.resolution), "resolution marker not queued (I6)");
			}
		}
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new IllegalStateException("Sender index invariant broken: " + what);
		}
	}
}
