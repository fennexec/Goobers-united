package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.core.network.NetworkSnapshot;
import dev.nextech.core.network.cable.CableObservation.Connected;
import dev.nextech.core.network.cable.CableObservation.Unknown;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Randomised safety properties over 10,000 seeds each:
 * <ol>
 * <li>a positive trace (CONNECTED, EMPTY or INVALID) is unchanged by every completion of the
 * unknown positions: UNKNOWN never hides a different proof;</li>
 * <li>the reconciler makes a link change only when a positive observation justifies it;</li>
 * <li>placement and deliberate edits keep every cell at two links or fewer, every link
 * reciprocal, every component acyclic, every interface at one cable and no run between two
 * interfaces of one device.</li>
 * </ol>
 */
final class CableSafetyPropertyTest {
	static final int SEEDS = 10_000;
	static final int SIZE = 10;
	static final int Y = 64;

	static final class Fx extends CableFixture {
	}

	static boolean inBox(CablePos p) {
		return p.x() >= 0 && p.x() < SIZE && p.z() >= 0 && p.z() < SIZE && p.y() >= Y && p.y() < Y + 3;
	}

	static CablePos randomPos(Random r) {
		return new CablePos(r.nextInt(SIZE), Y + r.nextInt(3), r.nextInt(SIZE));
	}

	/** A random world: endpoints and bridges, well-formed runs out of them, then some noise. */
	static List<DeviceId> build(Fx f, Random r) {
		List<DeviceId> devices = new ArrayList<>();
		int count = 2 + r.nextInt(4);
		for (int i = 0; i < count; i++) {
			CablePos pos = randomPos(r);
			if (f.world.hosts.containsKey(pos.key())) {
				continue;
			}
			if (r.nextInt(3) == 0) {
				int[] table = new int[6];
				for (int k = 0; k < 6; k++) {
					table[k] = r.nextInt(3) - 1; // NO_PORT, 0 or 1
				}
				devices.add(f.bridge(i + 1, pos, 2, table));
			} else {
				devices.add(f.endpoint(i + 1, pos));
			}
		}
		for (DeviceId device : devices) {
			if (r.nextBoolean()) {
				randomRun(f.world, f.world.live.get(device), r);
			}
		}
		int noise = r.nextInt(4);
		for (int i = 0; i < noise; i++) {
			CablePos pos = randomPos(r);
			if (!f.world.hosts.containsKey(pos.key())) {
				f.world.cell(pos, r.nextInt(64));
			}
		}
		return devices;
	}

	/** A self-avoiding run of reciprocal links out of {@code start}, sometimes ending at a device. */
	static void randomRun(TestCableWorld w, CablePos start, Random r) {
		CablePos cur = start;
		int length = 1 + r.nextInt(14);
		for (int i = 0; i < length; i++) {
			CableFace face = CableFace.values()[r.nextInt(6)];
			CablePos next = cur.offset(face);
			if (!inBox(next) || w.cells.containsKey(next.key())) {
				return;
			}
			if (w.hosts.containsKey(next.key())) {
				if (w.cells.containsKey(cur.key()) && r.nextBoolean()) {
					w.cells.merge(cur.key(), face.bit(), (a, b) -> a | b); // end at a device face
				}
				return;
			}
			if (w.cells.containsKey(cur.key())) {
				w.cells.merge(cur.key(), face.bit(), (a, b) -> a | b);
			}
			w.cells.put(next.key(), face.opposite().bit());
			cur = next;
		}
	}

	static List<InterfaceRef> ports(Fx f, List<DeviceId> devices) {
		List<InterfaceRef> out = new ArrayList<>();
		for (DeviceId device : devices) {
			int n = f.world.faces.get(device).length == 6 && f.engine.interfaceInfo(new InterfaceRef(device, 1)).isPresent() ? 2 : 1;
			for (int i = 0; i < n; i++) {
				out.add(new InterfaceRef(device, i));
			}
		}
		return out;
	}

	// ------------------------------------------------------------------ 1. tracer monotonicity

	@Test
	void positiveTracesSurviveEveryCompletionOfTheUnknown() {
		int positive = 0;
		int unknown = 0;
		for (int seed = 0; seed < SEEDS; seed++) {
			Random r = new Random(seed);
			Fx f = new Fx();
			List<DeviceId> devices = build(f, r);
			List<Long> cellKeys = new ArrayList<>(f.world.cells.keySet());
			int hidden = r.nextInt(4);
			for (int i = 0; i < hidden; i++) {
				long key = r.nextBoolean() && !cellKeys.isEmpty()
						? cellKeys.get(r.nextInt(cellKeys.size()))
						: randomPos(r).key();
				if (!f.world.hosts.containsKey(key)) {
					f.world.unknownPositions.add(key);
				}
			}
			List<InterfaceRef> ports = ports(f, devices);
			Map<InterfaceRef, CableObservation> before = new HashMap<>();
			for (InterfaceRef port : ports) {
				before.put(port, f.trace(port));
			}
			for (int c = 0; c < 3; c++) {
				Fx g = new Fx();
				copyInto(f, g);
				for (long key : f.world.unknownPositions) {
					g.world.unknownPositions.remove(key);
					int choice = r.nextInt(3);
					if (choice == 0) {
						g.world.cells.remove(key);
					} else if (choice == 1) {
						g.world.cells.put(key, r.nextInt(64));
					} // otherwise the hidden content stays what it was
				}
				for (InterfaceRef port : ports) {
					CableObservation was = before.get(port);
					if (was instanceof Unknown) {
						continue;
					}
					CableObservation now = g.trace(port);
					if (!was.equals(now)) {
						fail("seed " + seed + " completion " + c + " port " + port + ": " + was + " became " + now);
					}
				}
			}
			for (CableObservation o : before.values()) {
				if (o instanceof Unknown) {
					unknown++;
				} else {
					positive++;
				}
			}
		}
		System.out.println("tracer monotonicity: " + SEEDS + " seeds, " + positive + " positive, " + unknown + " unknown");
		assertTrue(positive > SEEDS && unknown > SEEDS / 10, "coverage: " + positive + " positive, " + unknown + " unknown");
	}

	/** Copies the world and recreates the same devices in a fresh engine. */
	static void copyInto(Fx from, Fx to) {
		to.world.cells.putAll(from.world.cells);
		to.world.unknownPositions.addAll(from.world.unknownPositions);
		to.world.unknownChunks.addAll(from.world.unknownChunks);
		for (Map.Entry<DeviceId, CablePos> e : from.world.live.entrySet()) {
			DeviceId id = e.getKey();
			int[] table = from.world.faces.get(id);
			boolean bridge = from.engine.interfaceInfo(new InterfaceRef(id, 1)).isPresent();
			int n = (int) (id.uuid().getLeastSignificantBits());
			if (bridge) {
				to.bridge(n, e.getValue(), 2, table);
			} else {
				to.endpoint(n, e.getValue());
			}
		}
	}

	// ------------------------------------------------------------------ 2. reconciler justification

	@Test
	void reconcilerChangesOnlyWhatAPositiveObservationJustifies() {
		int added = 0;
		int removed = 0;
		int preserved = 0;
		for (int seed = 0; seed < SEEDS; seed++) {
			Random r = new Random(1_000_000L + seed);
			Fx f = new Fx();
			List<DeviceId> devices = build(f, r);
			int pairs = r.nextInt(3);
			for (int i = 0; i < pairs; i++) {
				pair(f, r, 20 + 2 * i, devices);
			}
			List<InterfaceRef> ports = ports(f, devices);
			for (int i = 0; i < 3; i++) {
				InterfaceRef a = ports.get(r.nextInt(ports.size()));
				InterfaceRef b = ports.get(r.nextInt(ports.size()));
				if (!a.device().equals(b.device())) {
					f.engine.connect(a, b);
				}
			}
			int hidden = r.nextInt(5);
			List<Long> cellKeys = new ArrayList<>(f.world.cells.keySet());
			for (int i = 0; i < hidden && !cellKeys.isEmpty(); i++) {
				f.world.unknownPositions.add(cellKeys.get(r.nextInt(cellKeys.size())));
			}
			Set<Set<InterfaceRef>> beforeLinks = links(f);
			CableReconciler reconciler = new CableReconciler(f.world, new EngineCableLinks(f.engine), f.meter, p -> false, rep -> {
			});
			for (DeviceId device : devices) {
				reconciler.deviceLive(device);
			}
			for (int t = 0; t < 40; t++) {
				reconciler.tick(CableLimits.DEFAULT_BUDGET, CableLimits.DEFAULT_MUTATIONS);
			}
			assertFalse(reconciler.suspended(), "seed " + seed);
			Set<Set<InterfaceRef>> afterLinks = links(f);
			for (Set<InterfaceRef> link : beforeLinks) {
				List<InterfaceRef> ends = new ArrayList<>(link);
				InterfaceRef x = ends.get(0);
				InterfaceRef y = ends.get(1);
				if (afterLinks.contains(link)) {
					preserved++;
					continue;
				}
				removed++;
				if (!refutes(reconciler.observation(x), y) && !refutes(reconciler.observation(y), x)) {
					fail("seed " + seed + ": link " + x + "-" + y + " removed without a positive observation: "
							+ reconciler.observation(x) + " / " + reconciler.observation(y));
				}
			}
			for (Set<InterfaceRef> link : afterLinks) {
				if (beforeLinks.contains(link)) {
					continue;
				}
				added++;
				List<InterfaceRef> ends = new ArrayList<>(link);
				InterfaceRef x = ends.get(0);
				InterfaceRef y = ends.get(1);
				boolean proven = y.equals(far(reconciler.observation(x))) || x.equals(far(reconciler.observation(y)));
				assertTrue(proven, "seed " + seed + ": link " + x + "-" + y + " added without CONNECTED");
			}
		}
		System.out.println("reconciler: " + SEEDS + " seeds, " + added + " added, " + removed + " removed, " + preserved + " preserved");
		assertTrue(added > 0 && removed > 0 && preserved > 0, "coverage " + added + "/" + removed + "/" + preserved);
	}

	/** Two new endpoints joined by a straight, complete run, if there is room. */
	static void pair(Fx f, Random r, int n, List<DeviceId> devices) {
		CablePos start = randomPos(r);
		CableFace face = CableFace.values()[2 + r.nextInt(4)];
		int length = 1 + r.nextInt(6);
		for (int i = 0; i <= length + 1; i++) {
			CablePos p = new CablePos(start.x() + face.dx() * i, start.y(), start.z() + face.dz() * i);
			if (!inBox(p) || f.world.cells.containsKey(p.key()) || f.world.hosts.containsKey(p.key())) {
				return;
			}
		}
		devices.add(f.endpoint(n, start));
		CablePos end = f.world.run(start, face, length, true);
		devices.add(f.endpoint(n + 1, end.offset(face)));
	}

	static InterfaceRef far(CableObservation o) {
		return o instanceof Connected c ? c.far() : null;
	}

	/** A positive observation of {@code port} that is not a connection to {@code other}. */
	static boolean refutes(CableObservation o, InterfaceRef other) {
		return o != null && o.positive() && !other.equals(far(o));
	}

	static Set<Set<InterfaceRef>> links(Fx f) {
		Set<Set<InterfaceRef>> out = new HashSet<>();
		for (NetworkSnapshot.WiredEntry entry : f.engine.snapshot().wired()) {
			out.add(Set.of(entry.a(), entry.b()));
		}
		return out;
	}

	// ------------------------------------------------------------------ 3. placement invariant

	@Test
	void placementAndEditsKeepTheTopologyWellFormed() {
		int linksMade = 0;
		for (int seed = 0; seed < SEEDS; seed++) {
			Random r = new Random(2_000_000L + seed);
			TestCableWorld w = new TestCableWorld();
			int devices = 1 + r.nextInt(4);
			for (int i = 0; i < devices; i++) {
				CablePos pos = randomPos(r);
				if (w.hosts.containsKey(pos.key())) {
					continue;
				}
				if (r.nextBoolean()) {
					int[] table = new int[6];
					for (int k = 0; k < 6; k++) {
						table[k] = r.nextInt(3) - 1;
					}
					w.device(TestCableWorld.id(i + 1), pos, table);
				} else {
					w.device(i + 1, pos);
				}
			}
			CableEditor editor = new CableEditor(new CableView(w, new WorkMeter()));
			CablePos last = null;
			int steps = 30 + r.nextInt(30);
			for (int s = 0; s < steps; s++) {
				CablePos pos = randomPos(r);
				if (r.nextInt(10) == 0) {
					w.unknownPositions.add(randomPos(r).key()); // positions come and go
				}
				if (r.nextInt(10) == 0) {
					w.unknownPositions.clear();
				}
				CableEdit edit;
				int op = r.nextInt(10);
				if (op < 6) {
					edit = editor.place(pos, last);
				} else if (op < 8) {
					edit = editor.addLink(pos, CableFace.values()[r.nextInt(6)]);
				} else {
					// a removal next to an unknown position may leave a one-sided bit there by design
					// (removals are always allowed; the tracer reports such bits as inconsistent)
					w.unknownPositions.clear();
					edit = op < 9 ? editor.removeLink(pos, CableFace.values()[r.nextInt(6)]) : editor.removeCell(pos);
				}
				if (!edit.accepted()) {
					continue;
				}
				w.apply(edit);
				if (op < 6) {
					last = pos;
				}
				Set<Long> known = new HashSet<>(w.unknownPositions);
				w.unknownPositions.clear(); // check the whole world, hidden parts included
				String problem = check(w);
				w.unknownPositions.addAll(known);
				if (problem != null) {
					fail("seed " + seed + " step " + s + " op " + op + " at " + pos + ": " + problem);
				}
			}
			for (int mask : w.cells.values()) {
				linksMade += CableCell.links(mask);
			}
		}
		System.out.println("placement: " + SEEDS + " seeds, " + linksMade + " link ends in final worlds");
		assertTrue(linksMade > SEEDS * 5, "coverage: " + linksMade);
	}

	/**
	 * Well-formedness, with one exception: a removal may leave a run that ends at a device on one
	 * side and nothing on the other, which is an ordinary open end.
	 */
	static String check(TestCableWorld w) {
		Map<DeviceId, Map<Integer, Integer>> cablesPerInterface = new HashMap<>();
		for (Map.Entry<Long, Integer> e : w.cells.entrySet()) {
			CablePos pos = posOf(e.getKey());
			int mask = e.getValue();
			if (CableCell.links(mask) > 2) {
				return pos + " has " + CableCell.links(mask) + " links";
			}
			for (CableFace face : CableFace.values()) {
				if (!CableCell.has(mask, face)) {
					continue;
				}
				CablePos next = pos.offset(face);
				Integer other = w.cells.get(next.key());
				if (other != null) {
					if (!CableCell.has(other, face.opposite())) {
						return pos + " " + face + " is one-sided";
					}
					continue;
				}
				HostRead host = w.hosts.get(next.key());
				if (host == null) {
					return pos + " " + face + " dangles";
				}
				int iface = w.faces.get(host.device())[face.opposite().ordinal()];
				if (iface < 0) {
					return pos + " " + face + " points at a face with no port";
				}
				int n = cablesPerInterface.computeIfAbsent(host.device(), k -> new HashMap<>()).merge(iface, 1, Integer::sum);
				if (n > 1) {
					return host.device() + "/" + iface + " has " + n + " cables";
				}
			}
		}
		Set<Long> seen = new HashSet<>();
		for (long start : w.cells.keySet()) {
			if (!seen.add(start)) {
				continue;
			}
			int cells = 0;
			int edges2 = 0;
			Set<DeviceId> ends = new HashSet<>();
			int deviceEnds = 0;
			ArrayDeque<Long> queue = new ArrayDeque<>(List.of(start));
			while (!queue.isEmpty()) {
				long key = queue.poll();
				cells++;
				CablePos pos = posOf(key);
				int mask = w.cells.get(key);
				for (CableFace face : CableFace.values()) {
					if (!CableCell.has(mask, face)) {
						continue;
					}
					long next = pos.offset(face).key();
					if (w.cells.containsKey(next)) {
						edges2++;
						if (seen.add(next)) {
							queue.add(next);
						}
					} else {
						deviceEnds++;
						ends.add(w.hosts.get(next).device());
					}
				}
			}
			if (edges2 / 2 >= cells) {
				return "cycle through " + posOf(start);
			}
			if (cells > CableLimits.MAX_RUN) {
				return "run of " + cells;
			}
			if (deviceEnds == 2 && ends.size() == 1) {
				return "run from " + posOf(start) + " has both ends on " + ends;
			}
		}
		return null;
	}

	static final Map<Long, CablePos> POSITIONS = new HashMap<>();

	static {
		for (int x = 0; x < SIZE; x++) {
			for (int z = 0; z < SIZE; z++) {
				for (int y = Y; y < Y + 3; y++) {
					CablePos p = new CablePos(x, y, z);
					POSITIONS.put(p.key(), p);
				}
			}
		}
	}

	static CablePos posOf(long key) {
		CablePos p = POSITIONS.get(key);
		assertEquals(key, p.key());
		return p;
	}
}
