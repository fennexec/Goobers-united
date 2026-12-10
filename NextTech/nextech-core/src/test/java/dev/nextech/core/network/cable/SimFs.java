package dev.nextech.core.network.cable;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * A simulated directory for crash and fault tests. Each file has its current bytes and the bytes
 * last forced; the directory has its current names and the names last forced. {@link #image}
 * produces the disk a restart would see: either everything not forced lost, or everything kept.
 * A crash point stops the run after a given number of mutating operations; a torn write keeps a
 * prefix of the interrupted write.
 */
final class SimFs implements CableLogFiles {
	/** Thrown at the crash point; everything after it fails the same way. */
	static final class Crash extends RuntimeException {
		private static final long serialVersionUID = 1L;

		Crash(String op) {
			super("crash at " + op, null, false, false);
		}
	}

	static final class File {
		byte[] data = new byte[0];
		byte[] durable;

		File copy(boolean keepUnforced) {
			File f = new File();
			byte[] content = keepUnforced ? data : (durable == null ? new byte[0] : durable);
			f.data = content.clone();
			f.durable = f.data.clone();
			return f;
		}
	}

	Map<String, File> names = new HashMap<>();
	Map<String, File> durableNames = new HashMap<>();
	final List<String> log = new ArrayList<>();
	int crashAt = -1;
	int tornBytes;
	boolean crashed;
	Predicate<String> failOn = op -> false;
	int partialBytes = -1;
	String partialOn;
	boolean dirSyncUnsupported;
	final Set<String> unreadable = new HashSet<>();
	final Set<String> locked = new HashSet<>();
	int ops;

	private void step(String op) throws IOException {
		if (crashed) {
			throw new Crash(op);
		}
		if (ops == crashAt) {
			crashed = true;
			throw new Crash(op);
		}
		ops++;
		log.add(op);
		if (failOn.test(op)) {
			throw new IOException("injected failure at " + op);
		}
	}

	/** The disk after a restart. */
	SimFs image(boolean keepUnforced) {
		SimFs fs = new SimFs();
		Map<String, File> source = keepUnforced ? names : durableNames;
		for (Map.Entry<String, File> e : source.entrySet()) {
			fs.names.put(e.getKey(), e.getValue().copy(keepUnforced));
		}
		fs.durableNames = new HashMap<>(fs.names);
		return fs;
	}

	byte[] bytes(String name) {
		File f = names.get(name);
		return f == null ? null : f.data.clone();
	}

	/** Replaces a file's bytes everywhere (current and durable): outside damage. */
	void damage(String name, byte[] content) {
		File f = names.get(name);
		if (f == null) {
			f = new File();
			names.put(name, f);
		}
		f.data = content.clone();
		f.durable = content.clone();
		durableNames.put(name, f);
	}

	void remove(String name) {
		names.remove(name);
		durableNames.remove(name);
	}

	@Override
	public boolean exists(String name) {
		return names.containsKey(name);
	}

	@Override
	public byte[] read(String name) throws IOException {
		if (unreadable.contains(name)) {
			throw new IOException("unreadable " + name);
		}
		File f = names.get(name);
		if (f == null) {
			throw new IOException("no file " + name);
		}
		return f.data.clone();
	}

	@Override
	public void writeNew(String name, byte[] content) throws IOException {
		step("create:" + name);
		File f = new File();
		names.put(name, f);
		step("write:" + name);
		f.data = content.clone();
		step("force:" + name);
		f.durable = f.data.clone();
	}

	@Override
	public Handle open(String name) throws IOException {
		File f = names.get(name);
		if (f == null) {
			throw new IOException("no file " + name);
		}
		return new Handle() {
			@Override
			public long size() {
				return f.data.length;
			}

			@Override
			public int write(ByteBuffer src, long position) throws IOException {
				int length = src.remaining();
				byte[] bytes = new byte[length];
				src.get(bytes);
				String op = "write:" + name;
				if (crashed || ops == crashAt) {
					put(f, bytes, (int) position, Math.min(tornBytes, length)); // torn
					step(op);
				}
				if (partialBytes >= 0 && op.equals(partialOn)) {
					int k = Math.min(partialBytes, length);
					partialBytes = -1;
					put(f, bytes, (int) position, k);
					ops++;
					log.add(op + "(partial " + k + ")");
					throw new IOException("injected partial write of " + k + " bytes");
				}
				step(op);
				put(f, bytes, (int) position, length);
				return length;
			}

			@Override
			public void force() throws IOException {
				step("force:" + name);
				f.durable = f.data.clone();
			}

			@Override
			public void truncate(long size) throws IOException {
				step("truncate:" + name);
				if (size < f.data.length) {
					f.data = Arrays.copyOf(f.data, (int) size);
				}
			}

			@Override
			public boolean tryLock() {
				return !locked.contains(name);
			}

			@Override
			public void close() {
			}
		};
	}

	private static void put(File f, byte[] bytes, int position, int count) {
		if (count <= 0) {
			return;
		}
		if (f.data.length < position + count) {
			f.data = Arrays.copyOf(f.data, position + count);
		}
		System.arraycopy(bytes, 0, f.data, position, count);
	}

	@Override
	public void move(String from, String to) throws IOException {
		step("move:" + from + ">" + to);
		File f = names.remove(from);
		if (f == null) {
			throw new IOException("no file " + from);
		}
		names.put(to, f);
	}

	@Override
	public void delete(String name) throws IOException {
		if (!names.containsKey(name)) {
			return;
		}
		step("delete:" + name);
		names.remove(name);
	}

	@Override
	public void forceDirectory() throws IOException {
		if (dirSyncUnsupported) {
			throw new UnsupportedOperationException("no directory sync");
		}
		step("dirforce");
		durableNames = new HashMap<>(names);
	}
}
