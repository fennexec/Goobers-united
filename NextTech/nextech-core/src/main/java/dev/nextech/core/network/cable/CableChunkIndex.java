package dev.nextech.core.network.cable;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.zip.CRC32;

/**
 * The list of chunks of one dimension that may hold cable cells (docs/NETWORK_SYSTEM.md §17.9 F,
 * simplified for the first playable version).
 *
 * <p>One small versioned file, {@value #FILE}: magic, version, index id, dimension hash, count, the
 * packed chunk keys in order, and a CRC32 over everything before it. Adding a chunk rewrites the
 * whole file atomically: write and force a temporary file, rename it over the old one, force the
 * directory. Only after that is the chunk listed, and only then may cells be committed in it, so a
 * chunk whose cable data is later lost is still listed and reads UNKNOWN, never EMPTY.
 *
 * <p>Recovery is simple and fails closed: a leftover temporary file is a write that was never
 * acknowledged and is deleted; a missing file at first use creates a fresh index; a file that does
 * not parse, has a bad CRC, an unknown version or another dimension's hash makes the index
 * DEGRADED (no additions; chunks without data are unknown) until an operator resets it. A failed
 * write makes it FAILED (no additions; the records stay trusted).
 *
 * <p>A second copy, {@value #COPY}, is written after every change of the first. A missing or corrupt
 * first file is replaced by a valid copy at the next start (a corrupt one is kept as {@value #DAMAGED}).
 * The copy may lack the last chunk if the server died between the two writes; that chunk is re-listed
 * from its own data. A copy that cannot be written never stops cables: it is deleted, or tried again at the next change.
 *
 * <p>Known limitation (documented): if both files are lost while cable data exists, a fresh index
 * is created; chunks whose data carries the old index id are re-listed from their own data when
 * they load (see {@link #relist}). A chunk that lost both its data and its index entry reads empty.
 *
 * <p>Not thread-safe for writes: the mod uses it on the server thread only.
 */
public final class CableChunkIndex implements CableLogView {
	/** File name. */
	public static final String FILE = "nextech_cable_chunks.idx";
	/** Temporary file name. */
	public static final String TMP = FILE + ".tmp";
	/** The second copy. */
	public static final String COPY = FILE + ".copy";
	/** Where a corrupt first file is kept once the copy replaced it. */
	public static final String DAMAGED = FILE + ".damaged";
	private static final String COPY_TMP = COPY + ".tmp";
	static final int MAGIC = 0x4E584349; // "NXCI"
	static final int VERSION = 1;
	static final int HEADER = 4 + 4 + 16 + 4 + 4;

	/** Why the index is not READY, or how it got there. */
	public enum Problem {
		/** Opened and consistent. */
		NONE,
		/** Created fresh. */
		CREATED,
		/** Restored from the second copy: the file was missing or corrupt. */
		RESTORED,
		/** The file could not be read. */
		UNREADABLE,
		/** Bad magic, length or CRC. */
		CORRUPT,
		/** Written by a newer version. */
		UNKNOWN_VERSION,
		/** Belongs to another dimension. */
		DIMENSION_MISMATCH,
		/** A write failed. */
		WRITE_FAILED
	}

	private final CableLogFiles files;
	private final int dimensionHash;
	private volatile State state = State.UNAVAILABLE;
	private volatile Problem problem = Problem.NONE;
	private volatile UUID id;
	private volatile List<Long> chunks = List.of();
	private volatile Map<Long, Integer> seqByChunk = Map.of();
	private boolean directorySyncUnsupported;
	private volatile boolean copyCurrent;

	private CableChunkIndex(CableLogFiles files, String dimension) {
		this.files = Objects.requireNonNull(files, "files");
		this.dimensionHash = dimensionHash(Objects.requireNonNull(dimension, "dimension"));
	}

	/**
	 * Opens or creates a dimension's index.
	 *
	 * @param files     the directory
	 * @param dimension the dimension id
	 * @return the index, in any state
	 */
	public static CableChunkIndex open(CableLogFiles files, String dimension) {
		CableChunkIndex index = new CableChunkIndex(files, dimension);
		index.load();
		return index;
	}

	private void load() {
		boolean reading = false;
		try {
			files.delete(TMP); // never acknowledged
			if (!files.exists(FILE)) {
				if (restore(false)) {
					return;
				}
				write(UUID.randomUUID(), List.of());
				problem = Problem.CREATED;
				state = State.READY;
				return;
			}
			reading = true;
			byte[] bytes = files.read(FILE);
			parse(bytes);
			reading = false;
			if (state == State.READY) {
				if (!files.exists(COPY) || !java.util.Arrays.equals(readCopy(), bytes)) {
					writeCopy(bytes);
				} else {
					copyCurrent = true;
				}
			} else if (problem == Problem.CORRUPT) {
				restore(true);
			}
		} catch (IOException | RuntimeException e) {
			if (state == State.UNAVAILABLE) {
				if (reading) {
					degrade(Problem.UNREADABLE);
				} else {
					fail(Problem.WRITE_FAILED);
				}
			}
		}
	}

	/** Puts a valid second copy in the first file's place. The records are trusted even if writing them back fails. */
	private boolean restore(boolean keepDamaged) throws IOException {
		byte[] bytes = files.exists(COPY) ? readCopy() : null;
		if (bytes == null) {
			return false;
		}
		Problem was = problem;
		parse(bytes);
		if (state != State.READY) {
			problem = was;
			state = keepDamaged ? State.DEGRADED : State.UNAVAILABLE;
			return false;
		}
		problem = Problem.RESTORED;
		copyCurrent = true;
		try {
			if (keepDamaged) {
				files.move(FILE, DAMAGED);
			}
			replace(TMP, FILE, bytes);
		} catch (IOException | RuntimeException e) {
			fail(Problem.WRITE_FAILED);
		}
		return true;
	}

	/** @return the copy's bytes, or null if it cannot be read */
	private byte[] readCopy() {
		try {
			return files.read(COPY);
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/** Writes the second copy. A failure only means there is no current copy; a stale one is deleted if possible. */
	private void writeCopy(byte[] bytes) {
		try {
			replace(COPY_TMP, COPY, bytes);
			copyCurrent = true;
		} catch (IOException | RuntimeException e) {
			copyCurrent = false;
			try {
				files.delete(COPY);
			} catch (IOException | RuntimeException again) {
				// stale until the next change; chunks it lacks are re-listed from their own data
			}
		}
	}

	private void replace(String tmp, String name, byte[] bytes) throws IOException {
		files.writeNew(tmp, bytes); // written and forced
		files.move(tmp, name);
		try {
			files.forceDirectory();
		} catch (UnsupportedOperationException e) {
			directorySyncUnsupported = true;
		}
	}

	/** @return whether the second copy matches the index */
	public boolean copyCurrent() {
		return copyCurrent;
	}

	private void parse(byte[] bytes) {
		if (bytes.length < HEADER + 4) {
			degrade(Problem.CORRUPT);
			return;
		}
		ByteBuffer b = ByteBuffer.wrap(bytes);
		if (b.getInt() != MAGIC) {
			degrade(Problem.CORRUPT);
			return;
		}
		int version = b.getInt();
		UUID fileId = new UUID(b.getLong(), b.getLong());
		int dim = b.getInt();
		int count = b.getInt();
		if (count < 0 || bytes.length != HEADER + 8L * count + 4 || crc(bytes, bytes.length - 4) != ByteBuffer.wrap(bytes,
				bytes.length - 4, 4).getInt()) {
			degrade(Problem.CORRUPT);
			return;
		}
		if (version != VERSION) {
			degrade(Problem.UNKNOWN_VERSION);
			return;
		}
		if (dim != dimensionHash) {
			degrade(Problem.DIMENSION_MISMATCH);
			return;
		}
		List<Long> list = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			list.add(b.getLong());
		}
		commit(fileId, list);
		problem = Problem.NONE;
		state = State.READY;
	}

	/**
	 * Lists a chunk, writing the index durably first. Returns at once if already listed.
	 *
	 * @param chunkX chunk x
	 * @param chunkZ chunk z
	 * @return the chunk's index
	 * @throws IOException if additions are not allowed or the write failed (the index is then FAILED)
	 */
	public long add(int chunkX, int chunkZ) throws IOException {
		long key = CablePos.chunkKey(chunkX, chunkZ);
		Integer existing = seqByChunk.get(key);
		if (existing != null) {
			return existing;
		}
		if (state != State.READY) {
			throw new IOException("cable chunk index is " + state + " (" + problem + ")");
		}
		List<Long> next = new ArrayList<>(chunks);
		next.add(key);
		try {
			write(id, next);
		} catch (IOException | RuntimeException e) {
			fail(Problem.WRITE_FAILED);
			throw e instanceof IOException io ? io : new IOException(e);
		}
		return next.size() - 1;
	}

	/**
	 * Re-lists a chunk whose own (CRC-valid) data names another index or record: safe, because it
	 * only adds. Used after the index was recreated.
	 *
	 * @param chunkX chunk x
	 * @param chunkZ chunk z
	 * @return the chunk's index
	 * @throws IOException as for {@link #add}
	 */
	public long relist(int chunkX, int chunkZ) throws IOException {
		return add(chunkX, chunkZ);
	}

	/**
	 * Operator recovery: replaces the index with an empty one (fresh id) and makes it READY.
	 * Chunks with cable data re-list themselves when they load.
	 *
	 * @throws IOException if the write failed
	 */
	public void reset() throws IOException {
		try {
			write(UUID.randomUUID(), List.of());
		} catch (IOException | RuntimeException e) {
			fail(Problem.WRITE_FAILED);
			throw e instanceof IOException io ? io : new IOException(e);
		}
		problem = Problem.CREATED;
		state = State.READY;
	}

	private void write(UUID newId, List<Long> list) throws IOException {
		ByteBuffer b = ByteBuffer.allocate(HEADER + 8 * list.size() + 4);
		b.putInt(MAGIC).putInt(VERSION).putLong(newId.getMostSignificantBits()).putLong(newId.getLeastSignificantBits())
				.putInt(dimensionHash).putInt(list.size());
		for (long key : list) {
			b.putLong(key);
		}
		b.putInt(crc(b.array(), b.position()));
		replace(TMP, FILE, b.array());
		commit(newId, list);
		writeCopy(b.array());
	}

	private void commit(UUID newId, List<Long> list) {
		Map<Long, Integer> map = new HashMap<>();
		for (int i = 0; i < list.size(); i++) {
			map.putIfAbsent(list.get(i), i);
		}
		id = newId;
		seqByChunk = Map.copyOf(map);
		chunks = List.copyOf(list);
	}

	private void degrade(Problem why) {
		state = State.DEGRADED;
		problem = why;
	}

	private void fail(Problem why) {
		if (state != State.DEGRADED) {
			state = State.FAILED;
			problem = why;
		}
	}

	/** The world showed the index incomplete in a way that cannot be re-listed: degrade it. */
	public void worldMismatch() {
		degrade(Problem.CORRUPT);
	}

	static int crc(byte[] bytes, int length) {
		CRC32 crc = new CRC32();
		crc.update(bytes, 0, length);
		return (int) crc.getValue();
	}

	/**
	 * Hashes a dimension id.
	 *
	 * @param dimension the dimension id
	 * @return the hash
	 */
	public static int dimensionHash(String dimension) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(dimension.getBytes(StandardCharsets.UTF_8));
			return ByteBuffer.wrap(digest).getInt();
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is required by every Java platform", e);
		}
	}

	// ------------------------------------------------------------------ view

	@Override
	public State state() {
		return state;
	}

	/** @return why the index is in its state */
	public Problem problem() {
		return problem;
	}

	/** @return whether the platform could not force directory entries */
	public boolean directorySyncUnsupported() {
		return directorySyncUnsupported;
	}

	@Override
	public UUID logId() {
		return id;
	}

	@Override
	public long anchoredCount() {
		return chunks.size();
	}

	@Override
	public long chunkAt(long seq) {
		List<Long> list = chunks;
		return seq < 0 || seq >= list.size() ? Long.MIN_VALUE : list.get((int) seq);
	}

	@Override
	public boolean contains(int chunkX, int chunkZ) {
		return seqByChunk.containsKey(CablePos.chunkKey(chunkX, chunkZ));
	}

	/**
	 * Returns a listed chunk's index.
	 *
	 * @param chunkX chunk x
	 * @param chunkZ chunk z
	 * @return the index, or {@link CableChunkData#NO_SEQ}
	 */
	public long seqOf(int chunkX, int chunkZ) {
		Integer seq = seqByChunk.get(CablePos.chunkKey(chunkX, chunkZ));
		return seq == null ? CableChunkData.NO_SEQ : seq;
	}
}
