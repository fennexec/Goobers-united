package dev.nextech.core.network.cable;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.zip.CRC32;

/**
 * The cable cells of one chunk, as stored in the chunk attachment (docs/NETWORK_SYSTEM.md §17.9 B,
 * F and §17.12). Immutable. The mod converts between the stored tag and {@link Fields}; anything it
 * cannot even shape into fields (an unknown version, wrong tag types) it keeps whole with
 * {@link #opaque}.
 *
 * <p>Nothing read is ever thrown away: entries that cannot be trusted are kept verbatim as
 * <em>damaged</em> and written back unchanged. A damaged entry whose position can be read makes
 * that position unknown for every layer; one whose position cannot be read, a CRC mismatch, an
 * opaque value or an opaque damaged entry makes the whole chunk unknown. Only explicit repairs
 * remove damaged data, and they never touch valid cells.
 *
 * <p>Entry layout (int): local x (bits 0–3), local z (4–7), y offset from the world bottom (8–19),
 * link mask (20–25), {@link CableLayer} id (26–28, version 2 only), bits 29–31 zero. A cell is
 * identified by its position and layer; a second entry for the same pair makes both damaged.
 *
 * <ul>
 * <li><b>Version 1</b> holds network cells only: bits 26–31 must be zero, and an entry with any of
 * them set is damage without a position (the chunk reads unknown), exactly as before layers.</li>
 * <li><b>Version 2</b> is written only when the data needs it: a cell of another layer, or damage
 * that only version 2 can place. Bits 29–31 are damage without a position. Builds before layers read
 * version 2 as opaque and keep it whole. Builds before addon cables keep entries with ids 3–7 as damage; an entry they
 * moved to the damaged list is a cell again here.</li>
 * </ul>
 *
 * <p>The CRC32 covers the stored version, generation, log id, {@code logSeq} and the stored cell
 * entries in order. Each layer may hold at most {@link #CAP} cells when cells are added; data over
 * the cap is read, kept and used, never cut ({@link #overCap()}).
 */
public final class CableChunkData {
	/** Format version 1: network cells only (the format before layers). */
	public static final int V1 = 1;
	/** Format version 2: typed cells. */
	public static final int V2 = 2;
	/** {@link #logSeq()} of data whose chunk has no cable chunk log record yet. */
	public static final long NO_SEQ = -1;
	/** {@link #lookup} result: no cell at the position. */
	public static final int NO_CELL = -1;
	/** {@link #lookup} result: damaged data at the position. */
	public static final int DAMAGED = -3;
	/** Most cells a layer may hold in one chunk when a cell is added (a storage limit only). */
	public static final int CAP = 4096;

	/** Bits a version 1 entry must not use. */
	private static final int RESERVED_V1 = 0xFC00_0000;
	/** Bits a version 2 entry must not use. */
	private static final int RESERVED_V2 = 0xE000_0000;
	private static final int LAYER_BITS = 0x1C00_0000;
	private static final int LAYER_SHIFT = 26;
	private static final int KEY_MASK = 0xF_FFFF;
	private static final int MASK_SHIFT = 20;

	/**
	 * The stored form, independent of NBT.
	 *
	 * @param version       format version
	 * @param gen           edit generation
	 * @param logIdMsb      cable chunk log id, high bits
	 * @param logIdLsb      cable chunk log id, low bits
	 * @param logSeq        index of this chunk's log record, or {@link #NO_SEQ}
	 * @param crc           stored CRC32
	 * @param cells         cell entries as stored
	 * @param damaged       damaged int entries kept from earlier loads
	 * @param opaqueDamaged damaged entries that were not even ints, kept as the mod read them
	 */
	public record Fields(int version, long gen, long logIdMsb, long logIdLsb, long logSeq, int crc, int[] cells,
			int[] damaged, List<Object> opaqueDamaged) {
		/** Copies the arrays. */
		public Fields {
			cells = cells.clone();
			damaged = damaged.clone();
			opaqueDamaged = List.copyOf(opaqueDamaged);
		}

		@Override
		public int[] cells() {
			return cells.clone();
		}

		@Override
		public int[] damaged() {
			return damaged.clone();
		}

		@Override
		public boolean equals(Object o) {
			return o instanceof Fields f && version == f.version && gen == f.gen && logIdMsb == f.logIdMsb
					&& logIdLsb == f.logIdLsb && logSeq == f.logSeq && crc == f.crc && Arrays.equals(cells, f.cells)
					&& Arrays.equals(damaged, f.damaged) && opaqueDamaged.equals(f.opaqueDamaged);
		}

		@Override
		public int hashCode() {
			return Objects.hash(version, gen, logIdMsb, logIdLsb, logSeq, crc, Arrays.hashCode(cells),
					Arrays.hashCode(damaged), opaqueDamaged);
		}

		@Override
		public String toString() {
			return "Fields[v=" + version + ", gen=" + gen + ", logSeq=" + logSeq + ", cells=" + cells.length
					+ ", damaged=" + damaged.length + ", opaque=" + opaqueDamaged.size() + "]";
		}
	}

	private final int version;
	private final long gen;
	private final long logIdMsb;
	private final long logIdLsb;
	private final long logSeq;
	/** Cell ids ({@code key | layer << 20}), sorted: network cells first, by position. */
	private final int[] keys;
	private final int[] masks;
	private final int[] damaged;
	private final int[] damagedKeys;
	private final boolean unpositioned;
	private final List<Object> opaqueDamaged;
	private final boolean crcMismatch;
	private final int storedCrc;
	private final int[] storedCells;
	private final Object opaque;

	private CableChunkData(int version, long gen, long logIdMsb, long logIdLsb, long logSeq, int[] keys, int[] masks,
			int[] damaged, List<Object> opaqueDamaged, boolean crcMismatch, int storedCrc, int[] storedCells, Object opaque) {
		this.version = version;
		this.gen = gen;
		this.logIdMsb = logIdMsb;
		this.logIdLsb = logIdLsb;
		this.logSeq = logSeq;
		this.keys = keys;
		this.masks = masks;
		this.damaged = damaged;
		this.opaqueDamaged = List.copyOf(opaqueDamaged);
		this.crcMismatch = crcMismatch;
		this.storedCrc = storedCrc;
		this.storedCells = storedCells;
		this.opaque = opaque;
		boolean anyUnpositioned = false;
		int[] positions = new int[damaged.length];
		int n = 0;
		for (int entry : damaged) {
			if (positioned(entry, version)) {
				positions[n++] = entry & KEY_MASK;
			} else {
				anyUnpositioned = true;
			}
		}
		this.unpositioned = anyUnpositioned;
		this.damagedKeys = Arrays.stream(positions, 0, n).sorted().distinct().toArray();
	}

	/** Whether a damaged entry names a position, read with the rules of the version it came from. */
	private static boolean positioned(int entry, int version) {
		return (entry & (version == V1 ? RESERVED_V1 : RESERVED_V2)) == 0;
	}

	private static int id(int key, CableLayer layer) {
		return key | (layer.id() << MASK_SHIFT);
	}

	// ------------------------------------------------------------------ construction

	/**
	 * Explicit data with no cells: a recorded fact that the chunk holds no cable.
	 *
	 * @param logId the cable chunk log id
	 * @return the data
	 */
	public static CableChunkData explicitEmpty(UUID logId) {
		return new CableChunkData(V1, 0, logId.getMostSignificantBits(), logId.getLeastSignificantBits(), NO_SEQ, new int[0],
				new int[0], new int[0], List.of(), false, 0, null, null);
	}

	/**
	 * Keeps a stored value the mod could not shape into fields (unknown version, wrong types),
	 * whole and verbatim. The chunk is unknown until it is explicitly acknowledged.
	 *
	 * @param raw the stored value
	 * @return the data
	 */
	public static CableChunkData opaque(Object raw) {
		return new CableChunkData(V1, 0, 0, 0, NO_SEQ, new int[0], new int[0], new int[0], List.of(), false, 0, null,
				Objects.requireNonNull(raw, "raw"));
	}

	/**
	 * Whether this build reads a format version (others are kept {@link #opaque}).
	 *
	 * @param version the stored version
	 * @return whether it is {@link #V1} or {@link #V2}
	 */
	public static boolean readable(int version) {
		return version == V1 || version == V2;
	}

	/**
	 * Decodes stored fields. Never fails: what cannot be trusted is kept as damaged.
	 *
	 * @param fields the fields ({@link #readable} version; other versions go through {@link #opaque})
	 * @param height the world height (y offsets at or above it are damaged)
	 * @return the data
	 */
	public static CableChunkData decode(Fields fields, int height) {
		int version = fields.version();
		if (!readable(version)) {
			throw new IllegalArgumentException("version " + version + ": keep it with opaque()");
		}
		int[] stored = fields.cells();
		boolean crcOk = crc(version, fields.gen(), fields.logIdMsb(), fields.logIdLsb(), fields.logSeq(), stored) == fields.crc();
		List<Integer> bad = new ArrayList<>();
		TreeMap<Integer, List<Integer>> byId = new TreeMap<>();
		for (int entry : fields.damaged()) {
			CableLayer layer = CableLayer.byId((entry & LAYER_BITS) >>> LAYER_SHIFT);
			if (crcOk && version == V2 && positioned(entry, V2) && layer.addon() && ((entry & KEY_MASK) >>> 8) < height) {
				// a good cell that an older build did not know and set aside; a true duplicate is damage again below
				byId.computeIfAbsent(id(entry & KEY_MASK, layer), k -> new ArrayList<>()).add(entry);
			} else {
				bad.add(entry);
			}
		}
		for (int entry : stored) {
			CableLayer layer = version == V1 ? CableLayer.NETWORK : CableLayer.byId((entry & LAYER_BITS) >>> LAYER_SHIFT);
			if (!positioned(entry, version) || ((entry & KEY_MASK) >>> 8) >= height) {
				bad.add(entry);
			} else {
				byId.computeIfAbsent(id(entry & KEY_MASK, layer), k -> new ArrayList<>()).add(entry);
			}
		}
		int[] keys = new int[byId.size()];
		int[] masks = new int[byId.size()];
		int n = 0;
		for (var entry : byId.entrySet()) {
			if (entry.getValue().size() > 1) {
				bad.addAll(entry.getValue()); // the same position and layer twice: both untrusted
				continue;
			}
			keys[n] = entry.getKey();
			masks[n] = (entry.getValue().get(0) >>> MASK_SHIFT) & CableCell.ALL;
			n++;
		}
		int[] damaged = bad.stream().mapToInt(Integer::intValue).toArray();
		return new CableChunkData(version, fields.gen(), fields.logIdMsb(), fields.logIdLsb(), fields.logSeq(),
				Arrays.copyOf(keys, n), Arrays.copyOf(masks, n), damaged, fields.opaqueDamaged(), !crcOk, fields.crc(),
				crcOk ? null : stored, null);
	}

	/**
	 * Encodes for storage. Damaged data is written back verbatim; a CRC mismatch is written back with
	 * its stored version, entries and CRC, so a save never turns damaged data into clean data.
	 * Otherwise the lowest version that holds the data is written: {@link #V1} unless a cell of
	 * another layer, or damage only version 2 can place, needs {@link #V2}.
	 *
	 * @return the fields
	 * @throws IllegalStateException for opaque data (write {@link #opaqueValue()} back instead)
	 */
	public Fields encode() {
		if (opaque != null) {
			throw new IllegalStateException("opaque data is written back as it was read");
		}
		if (crcMismatch) {
			return new Fields(version, gen, logIdMsb, logIdLsb, logSeq, storedCrc, storedCells, damaged, opaqueDamaged);
		}
		int write = writeVersion();
		int[] cells = new int[keys.length];
		for (int i = 0; i < keys.length; i++) {
			int layer = keys[i] >>> MASK_SHIFT;
			cells[i] = (keys[i] & KEY_MASK) | (masks[i] << MASK_SHIFT) | (layer << LAYER_SHIFT);
		}
		return new Fields(write, gen, logIdMsb, logIdLsb, logSeq, crc(write, gen, logIdMsb, logIdLsb, logSeq, cells), cells,
				damaged, opaqueDamaged);
	}

	/** @return the version {@link #encode} writes */
	public int writeVersion() {
		if (keys.length > 0 && keys[keys.length - 1] >>> MASK_SHIFT != CableLayer.NETWORK.id()) {
			return V2; // keys are sorted by layer: the last one is network only if all are
		}
		if (version == V2) {
			for (int entry : damaged) {
				if (positioned(entry, V2) && !positioned(entry, V1)) {
					return V2; // version 1 would read it as damage without a position
				}
			}
		}
		return V1;
	}

	static int crc(int version, long gen, long msb, long lsb, long logSeq, int[] cells) {
		ByteBuffer buffer = ByteBuffer.allocate(4 + 8 * 4 + 4 + 4 * cells.length);
		buffer.putInt(version).putLong(gen).putLong(msb).putLong(lsb).putLong(logSeq).putInt(cells.length);
		for (int cell : cells) {
			buffer.putInt(cell);
		}
		CRC32 crc = new CRC32();
		crc.update(buffer.array());
		return (int) crc.getValue();
	}

	/**
	 * Packs a local position.
	 *
	 * @param localX  0 to 15
	 * @param localZ  0 to 15
	 * @param yOffset y minus the world bottom, 0 to 4095
	 * @return the key
	 */
	public static int localKey(int localX, int localZ, int yOffset) {
		if ((localX & ~15) != 0 || (localZ & ~15) != 0 || (yOffset & ~0xFFF) != 0) {
			throw new IllegalArgumentException("local position out of range");
		}
		return localX | (localZ << 4) | (yOffset << 8);
	}

	// ------------------------------------------------------------------ queries

	/**
	 * Looks up the network cell at a position (binary search, at most 17 comparisons).
	 *
	 * @param key the local key
	 * @return the mask, {@link #NO_CELL} or {@link #DAMAGED}
	 */
	public int lookup(int key) {
		return lookup(key, CableLayer.NETWORK);
	}

	/**
	 * Looks up a layer's cell at a position. Damage at the position answers {@link #DAMAGED} for
	 * every layer.
	 *
	 * @param key   the local key
	 * @param layer the layer
	 * @return the mask, {@link #NO_CELL} or {@link #DAMAGED}
	 */
	public int lookup(int key, CableLayer layer) {
		if (Arrays.binarySearch(damagedKeys, key) >= 0) {
			return DAMAGED;
		}
		int i = Arrays.binarySearch(keys, id(key, layer));
		return i >= 0 ? masks[i] : NO_CELL;
	}

	/** @return whether the whole chunk must be treated as unknown */
	public boolean chunkDamaged() {
		return opaque != null || crcMismatch || unpositioned || !opaqueDamaged.isEmpty();
	}

	/** @return whether any damaged data is kept */
	public boolean hasDamage() {
		return chunkDamaged() || damaged.length > 0;
	}

	/** @return whether the stored CRC did not match */
	public boolean crcMismatch() {
		return crcMismatch;
	}

	/** @return the opaque value, or {@code null} */
	public Object opaqueValue() {
		return opaque;
	}

	/** @return the version the data was read as ({@link #V1} for new data) */
	public int version() {
		return version;
	}

	/** @return the number of clean network cells */
	public int cellCount() {
		return cellCount(CableLayer.NETWORK);
	}

	/**
	 * Counts a layer's clean cells.
	 *
	 * @param layer the layer
	 * @return the number of cells
	 */
	public int cellCount(CableLayer layer) {
		return lowerBound(id(0, layer) + KEY_MASK + 1) - lowerBound(id(0, layer));
	}

	/** The index of the first cell id at or above {@code id}. */
	private int lowerBound(int id) {
		int lo = 0;
		int hi = keys.length;
		while (lo < hi) {
			int mid = (lo + hi) >>> 1;
			if (keys[mid] < id) {
				lo = mid + 1;
			} else {
				hi = mid;
			}
		}
		return lo;
	}

	/** @return the clean network cells' keys, sorted */
	public int[] cellKeys() {
		return cellKeys(CableLayer.NETWORK);
	}

	/**
	 * Returns a layer's clean cells' keys.
	 *
	 * @param layer the layer
	 * @return the keys, sorted
	 */
	public int[] cellKeys(CableLayer layer) {
		return Arrays.stream(keys).filter(k -> k >>> MASK_SHIFT == layer.id()).map(k -> k & KEY_MASK).toArray();
	}

	/**
	 * Whether a layer holds more cells than {@link #CAP} (data read that way is kept and used; only
	 * additions to that layer are refused).
	 *
	 * @param layer the layer
	 * @return whether it is over the cap
	 */
	public boolean overCap(CableLayer layer) {
		return cellCount(layer) > CAP;
	}

	/** @return whether any layer is over {@link #CAP} */
	public boolean overCap() {
		for (CableLayer layer : CableLayer.values()) {
			if (overCap(layer)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether {@code added} new cells fit in a layer under {@link #CAP}.
	 *
	 * @param layer the layer
	 * @param added new cells (not replacements of existing ones)
	 * @return whether they fit
	 */
	public boolean fits(CableLayer layer, int added) {
		return added <= 0 || cellCount(layer) + added <= CAP;
	}

	/** @return the damaged int entries, verbatim */
	public int[] damagedEntries() {
		return damaged.clone();
	}

	/** @return the edit generation */
	public long gen() {
		return gen;
	}

	/** @return the log record index, or {@link #NO_SEQ} */
	public long logSeq() {
		return logSeq;
	}

	/** @return the cable chunk log id, or {@code null} for opaque data */
	public UUID logId() {
		return opaque != null ? null : new UUID(logIdMsb, logIdLsb);
	}

	/** @return whether the data depends on the cable chunk log (it has cells or a record) */
	public boolean dependsOnLog() {
		return keys.length > 0 || logSeq != NO_SEQ || damaged.length > 0;
	}

	// ------------------------------------------------------------------ edits

	/**
	 * Sets a clean network cell.
	 *
	 * @param key  the local key
	 * @param mask the mask
	 * @return the new data
	 * @throws IllegalStateException if the chunk or the position is damaged (repair first), or a new
	 *                               cell would put the layer over {@link #CAP}
	 */
	public CableChunkData withCell(int key, int mask) {
		return withCell(key, CableLayer.NETWORK, mask);
	}

	/**
	 * Sets a clean cell of a layer.
	 *
	 * @param key   the local key
	 * @param layer the layer
	 * @param mask  the mask
	 * @return the new data
	 * @throws IllegalStateException if the chunk or the position is damaged (repair first), or a new
	 *                               cell would put the layer over {@link #CAP}
	 */
	public CableChunkData withCell(int key, CableLayer layer, int mask) {
		requireClean(key);
		if (!CableCell.isMask(mask)) {
			throw new IllegalArgumentException("bad mask " + mask);
		}
		if (Arrays.binarySearch(keys, id(key, layer)) < 0 && !fits(layer, 1)) {
			throw new IllegalStateException(layer.label() + " cells are at the cap of " + CAP + " in this chunk");
		}
		return withCells(put(id(key, layer), mask), damaged, opaqueDamaged, logSeq);
	}

	/**
	 * Removes a clean network cell.
	 *
	 * @param key the local key
	 * @return the new data
	 */
	public CableChunkData withoutCell(int key) {
		return withoutCell(key, CableLayer.NETWORK);
	}

	/**
	 * Removes a clean cell of a layer.
	 *
	 * @param key   the local key
	 * @param layer the layer
	 * @return the new data
	 */
	public CableChunkData withoutCell(int key, CableLayer layer) {
		requireClean(key);
		return withCells(remove(id(key, layer)), damaged, opaqueDamaged, logSeq);
	}

	/**
	 * Records the chunk's cable chunk log record.
	 *
	 * @param seq the record index
	 * @param logId the log id
	 * @return the new data
	 */
	public CableChunkData withLog(long seq, UUID logId) {
		if (chunkDamaged()) {
			throw new IllegalStateException("chunk-level damage: repair first");
		}
		return new CableChunkData(version, gen + 1, logId.getMostSignificantBits(), logId.getLeastSignificantBits(), seq, keys,
				masks, damaged, opaqueDamaged, false, 0, null, null);
	}

	/**
	 * Position repair: removes the damaged entries at one position and sets or clears the network
	 * cell there. Other cells (other positions, and other layers at this position) and other damaged
	 * positions are untouched.
	 *
	 * @param key  the local key
	 * @param mask the new mask, or {@link #NO_CELL} to leave no cell
	 * @return the new data
	 * @throws IllegalStateException for a CRC mismatch or opaque data (chunk repair first)
	 */
	public CableChunkData repairPosition(int key, int mask) {
		if (opaque != null || crcMismatch) {
			throw new IllegalStateException("chunk-level damage: repair the chunk first");
		}
		int[] kept = Arrays.stream(damaged).filter(e -> !positioned(e, version) || (e & KEY_MASK) != key).toArray();
		int id = id(key, CableLayer.NETWORK);
		int[][] cells = mask == NO_CELL ? remove(id) : put(id, mask);
		return withCells(cells, kept, opaqueDamaged, logSeq);
	}

	/**
	 * Chunk repair: drops damaged entries that have no position and opaque damaged entries, and
	 * accepts a CRC mismatch, keeping every clean cell and every positioned damaged entry.
	 *
	 * @return the new data
	 * @throws IllegalStateException for opaque data (acknowledge it instead)
	 */
	public CableChunkData repairChunk() {
		if (opaque != null) {
			throw new IllegalStateException("opaque data is acknowledged, not repaired");
		}
		int[] kept = Arrays.stream(damaged).filter(e -> positioned(e, version)).toArray();
		return withCells(new int[][] {keys, masks}, kept, List.of(), logSeq);
	}

	private void requireClean(int key) {
		if (chunkDamaged()) {
			throw new IllegalStateException("chunk-level damage: repair first");
		}
		if (Arrays.binarySearch(damagedKeys, key) >= 0) {
			throw new IllegalStateException("damaged position: use repairPosition");
		}
	}

	private CableChunkData withCells(int[][] cells, int[] damaged, List<Object> opaqueDamaged, long seq) {
		return new CableChunkData(version, gen + 1, logIdMsb, logIdLsb, seq, cells[0], cells[1], damaged, opaqueDamaged, false,
				0, null, null);
	}

	private int[][] put(int key, int mask) {
		int i = Arrays.binarySearch(keys, key);
		if (i >= 0) {
			int[] m = masks.clone();
			m[i] = mask;
			return new int[][] {keys, m};
		}
		int at = -i - 1;
		int[] k = new int[keys.length + 1];
		int[] m = new int[keys.length + 1];
		System.arraycopy(keys, 0, k, 0, at);
		System.arraycopy(masks, 0, m, 0, at);
		k[at] = key;
		m[at] = mask;
		System.arraycopy(keys, at, k, at + 1, keys.length - at);
		System.arraycopy(masks, at, m, at + 1, keys.length - at);
		return new int[][] {k, m};
	}

	private int[][] remove(int key) {
		int i = Arrays.binarySearch(keys, key);
		if (i < 0) {
			return new int[][] {keys, masks};
		}
		int[] k = new int[keys.length - 1];
		int[] m = new int[keys.length - 1];
		System.arraycopy(keys, 0, k, 0, i);
		System.arraycopy(masks, 0, m, 0, i);
		System.arraycopy(keys, i + 1, k, i, keys.length - i - 1);
		System.arraycopy(masks, i + 1, m, i, keys.length - i - 1);
		return new int[][] {k, m};
	}
}
