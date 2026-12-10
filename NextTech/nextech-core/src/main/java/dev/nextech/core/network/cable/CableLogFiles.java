package dev.nextech.core.network.cable;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * The file operations the cable chunk log needs, in one directory. {@link NioCableLogFiles} is the
 * real implementation; tests use a simulated disk that can crash between any two operations and
 * inject faults.
 */
public interface CableLogFiles {
	/**
	 * @param name a file name
	 * @return whether it exists
	 * @throws IOException on failure
	 */
	boolean exists(String name) throws IOException;

	/**
	 * @param name a file name
	 * @return its whole content
	 * @throws IOException on failure
	 */
	byte[] read(String name) throws IOException;

	/**
	 * Creates (or replaces) a file, writes it, forces it and closes it.
	 *
	 * @param name    the file name
	 * @param content the content
	 * @throws IOException on failure
	 */
	void writeNew(String name, byte[] content) throws IOException;

	/**
	 * Opens an existing file for reading and writing, without truncating it.
	 *
	 * @param name the file name
	 * @return the handle
	 * @throws IOException on failure
	 */
	Handle open(String name) throws IOException;

	/**
	 * Renames atomically, replacing the target.
	 *
	 * @param from the old name
	 * @param to   the new name
	 * @throws IOException on failure
	 */
	void move(String from, String to) throws IOException;

	/**
	 * Deletes a file if it exists.
	 *
	 * @param name the file name
	 * @throws IOException on failure
	 */
	void delete(String name) throws IOException;

	/**
	 * Forces the directory's entries (creations, renames) to disk.
	 *
	 * @throws IOException                   on failure
	 * @throws UnsupportedOperationException where the platform cannot (Java cannot open a directory channel on Windows)
	 */
	void forceDirectory() throws IOException;

	/** An open file. */
	interface Handle extends Closeable {
		/**
		 * @return the size
		 * @throws IOException on failure
		 */
		long size() throws IOException;

		/**
		 * Writes at a position (may write fewer bytes than remain).
		 *
		 * @param src      the bytes
		 * @param position where
		 * @return bytes written
		 * @throws IOException on failure
		 */
		int write(ByteBuffer src, long position) throws IOException;

		/**
		 * Forces data and metadata to disk.
		 *
		 * @throws IOException on failure
		 */
		void force() throws IOException;

		/**
		 * Truncates.
		 *
		 * @param size the new size
		 * @throws IOException on failure
		 */
		void truncate(long size) throws IOException;

		/**
		 * Takes an exclusive lock for the life of the handle.
		 *
		 * @return whether the lock was obtained
		 * @throws IOException on failure
		 */
		boolean tryLock() throws IOException;
	}
}
