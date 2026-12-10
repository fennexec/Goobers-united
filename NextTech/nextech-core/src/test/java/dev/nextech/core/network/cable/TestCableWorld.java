package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** An in-memory {@link CableWorld} for tests: cells, device hosts, face tables and unknown chunks. */
final class TestCableWorld implements CableWorld {
	final Map<Long, Integer> cells = new HashMap<>();
	final Map<Long, HostRead> hosts = new HashMap<>();
	final Map<DeviceId, CablePos> live = new HashMap<>();
	final Map<DeviceId, int[]> faces = new HashMap<>();
	final Set<Long> unknownChunks = new HashSet<>();
	final Set<Long> unknownPositions = new HashSet<>();
	int calls;

	static DeviceId id(int n) {
		return new DeviceId(new UUID(0xCAB1EL, n));
	}

	private boolean unknown(CablePos pos) {
		return unknownChunks.contains(pos.chunkKey()) || unknownPositions.contains(pos.key());
	}

	@Override
	public int cellAt(CablePos pos) {
		calls++;
		if (unknown(pos)) {
			return UNKNOWN;
		}
		return cells.getOrDefault(pos.key(), NO_CELL);
	}

	@Override
	public HostRead hostAt(CablePos pos) {
		calls++;
		if (unknown(pos)) {
			return HostRead.UNKNOWN;
		}
		return hosts.getOrDefault(pos.key(), HostRead.NONE);
	}

	@Override
	public CablePos hostOf(DeviceId device) {
		calls++;
		return live.get(device);
	}

	@Override
	public int wiredInterfaceAt(DeviceId device, CableFace face) {
		calls++;
		int[] table = faces.get(device);
		return table == null ? UNKNOWN : table[face.ordinal()];
	}

	// ------------------------------------------------------------------ building

	/** A live device whose every face is wired interface 0. */
	DeviceId device(int n, CablePos pos) {
		return device(n, pos, 0);
	}

	DeviceId device(int n, CablePos pos, int iface) {
		DeviceId id = id(n);
		int[] table = new int[6];
		Arrays.fill(table, iface);
		return device(id, pos, table);
	}

	DeviceId device(DeviceId id, CablePos pos, int[] table) {
		hosts.put(pos.key(), HostRead.bound(id));
		live.put(id, pos);
		faces.put(id, table.clone());
		return id;
	}

	void removeDevice(DeviceId id) {
		CablePos pos = live.remove(id);
		if (pos != null) {
			hosts.remove(pos.key());
		}
		faces.remove(id);
	}

	void cell(CablePos pos, int mask) {
		cells.put(pos.key(), mask);
	}

	int mask(CablePos pos) {
		return cells.getOrDefault(pos.key(), NO_CELL);
	}

	/** Sets the bits of a link between two neighbouring cells, or a cell and a device face. */
	void link(CablePos a, CableFace face) {
		CablePos b = a.offset(face);
		cells.merge(a.key(), face.bit(), (x, y) -> x | y);
		if (cells.containsKey(b.key()) || !hosts.containsKey(b.key())) {
			cells.merge(b.key(), face.opposite().bit(), (x, y) -> x | y);
		}
	}

	/**
	 * Lays a straight run of {@code length} cells starting next to {@code from} in direction
	 * {@code face}, linked to {@code from} and to each other (the last cell links onward only if
	 * {@code linkEnd}).
	 *
	 * @return the last cell
	 */
	CablePos run(CablePos from, CableFace face, int length, boolean linkEnd) {
		CablePos cur = from;
		for (int i = 0; i < length; i++) {
			CablePos next = cur.offset(face);
			int mask = face.opposite().bit();
			if (i < length - 1 || linkEnd) {
				mask |= face.bit();
			}
			cells.put(next.key(), mask);
			cur = next;
		}
		return cur;
	}

	/** Applies an edit's changes. */
	void apply(CableEdit edit) {
		if (!edit.accepted()) {
			throw new IllegalStateException("refused: " + edit.refusal());
		}
		for (CableEdit.Change change : edit.changes()) {
			if (change.mask() == CableEdit.Change.REMOVE) {
				cells.remove(change.pos().key());
			} else {
				cells.put(change.pos().key(), change.mask());
			}
		}
	}

	void unload(CablePos pos) {
		unknownChunks.add(pos.chunkKey());
	}

	void load(CablePos pos) {
		unknownChunks.remove(pos.chunkKey());
	}

	TestCableWorld copy() {
		TestCableWorld copy = new TestCableWorld();
		copy.cells.putAll(cells);
		copy.hosts.putAll(hosts);
		copy.live.putAll(live);
		faces.forEach((k, v) -> copy.faces.put(k, v.clone()));
		copy.unknownChunks.addAll(unknownChunks);
		copy.unknownPositions.addAll(unknownPositions);
		return copy;
	}
}
