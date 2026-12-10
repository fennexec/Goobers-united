package dev.nextech.core.network.cable;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Objects;

/** {@link CableLogFiles} over {@link FileChannel}s in one directory. */
public final class NioCableLogFiles implements CableLogFiles {
	private final Path dir;

	/**
	 * Creates the files view.
	 *
	 * @param dir the directory (created if missing)
	 * @throws IOException if it cannot be created
	 */
	public NioCableLogFiles(Path dir) throws IOException {
		this.dir = Objects.requireNonNull(dir, "dir");
		Files.createDirectories(dir);
	}

	@Override
	public boolean exists(String name) {
		return Files.exists(dir.resolve(name));
	}

	@Override
	public byte[] read(String name) throws IOException {
		return Files.readAllBytes(dir.resolve(name));
	}

	@Override
	public void writeNew(String name, byte[] content) throws IOException {
		try (FileChannel channel = FileChannel.open(dir.resolve(name), StandardOpenOption.CREATE, StandardOpenOption.WRITE,
				StandardOpenOption.TRUNCATE_EXISTING)) {
			ByteBuffer buffer = ByteBuffer.wrap(content);
			long position = 0;
			while (buffer.hasRemaining()) {
				position += channel.write(buffer, position);
			}
			channel.force(true);
		}
	}

	@Override
	public Handle open(String name) throws IOException {
		FileChannel channel = FileChannel.open(dir.resolve(name), StandardOpenOption.READ, StandardOpenOption.WRITE);
		return new Handle() {
			private FileLock lock;

			@Override
			public long size() throws IOException {
				return channel.size();
			}

			@Override
			public int write(ByteBuffer src, long position) throws IOException {
				return channel.write(src, position);
			}

			@Override
			public void force() throws IOException {
				channel.force(true);
			}

			@Override
			public void truncate(long size) throws IOException {
				channel.truncate(size);
			}

			@Override
			public boolean tryLock() throws IOException {
				try {
					lock = channel.tryLock();
				} catch (OverlappingFileLockException e) {
					return false;
				}
				return lock != null;
			}

			@Override
			public void close() throws IOException {
				channel.close();
			}
		};
	}

	@Override
	public void move(String from, String to) throws IOException {
		Files.move(dir.resolve(from), dir.resolve(to), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
	}

	@Override
	public void delete(String name) throws IOException {
		Files.deleteIfExists(dir.resolve(name));
	}

	@Override
	public void forceDirectory() throws IOException {
		FileChannel channel;
		try {
			channel = FileChannel.open(dir, StandardOpenOption.READ);
		} catch (IOException e) {
			if (System.getProperty("os.name", "").startsWith("Windows")) {
				throw new UnsupportedOperationException("directory sync is not available on this platform", e);
			}
			throw e;
		}
		try (channel) {
			channel.force(true);
		}
	}
}
