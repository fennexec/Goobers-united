package dev.nextech.core.storage;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A laptop's files (M10): a flat, bounded collection. Every operation checks everything before it
 * changes anything, so a refused operation leaves the files exactly as they were; nothing is ever
 * evicted to make room. Names are unique per laptop, ignoring case.
 */
public final class FileStore {
	/** Most files on one laptop. */
	public static final int MAX_FILES = 24;
	/** Storage of one laptop, bytes of content. */
	public static final int CAPACITY = 16_384;

	/**
	 * What an operation did.
	 *
	 * @param file    the file it created or changed, if it succeeded
	 * @param refusal why it did not, if it did not
	 */
	public record Result(Optional<StoredFile> file, String refusal) {
		static Result ok(StoredFile f) {
			return new Result(Optional.of(f), "");
		}

		static Result no(String why) {
			return new Result(Optional.empty(), why);
		}

		/** @return whether it succeeded */
		public boolean done() {
			return file.isPresent();
		}
	}

	private final LinkedHashMap<UUID, StoredFile> files = new LinkedHashMap<>();

	private FileStore() {
	}

	/** @return an empty store */
	public static FileStore empty() {
		return new FileStore();
	}

	/**
	 * A store from saved files, with the limits enforced: the first file of a repeated id or name is
	 * kept, then files are kept in order while they fit the count and the capacity.
	 *
	 * @param saved saved files, in order
	 * @return the store
	 */
	public static FileStore load(List<StoredFile> saved) {
		FileStore s = new FileStore();
		Set<String> names = new HashSet<>();
		int used = 0;
		for (StoredFile f : saved) {
			if (s.files.containsKey(f.id()) || !names.add(StoredFile.key(f.name())) || s.files.size() >= MAX_FILES || used + f.size() > CAPACITY) {
				continue;
			}
			s.files.put(f.id(), f);
			used += f.size();
		}
		return s;
	}

	/** @return how many saved files {@link #load} would leave out */
	public static int dropped(List<StoredFile> saved) {
		return saved.size() - load(saved).count();
	}

	/** @return the files, in the order created */
	public List<StoredFile> list() {
		return List.copyOf(files.values());
	}

	/** @return how many files there are */
	public int count() {
		return files.size();
	}

	/** @return bytes used */
	public int used() {
		return files.values().stream().mapToInt(StoredFile::size).sum();
	}

	/** @return bytes free */
	public int free() {
		return CAPACITY - used();
	}

	/** @return the file with this id */
	public Optional<StoredFile> get(UUID id) {
		return Optional.ofNullable(files.get(id));
	}

	/** @return the file with this name, ignoring case */
	public Optional<StoredFile> byName(String name) {
		String k = StoredFile.key(StoredFile.trim(name));
		return files.values().stream().filter(f -> StoredFile.key(f.name()).equals(k)).findFirst();
	}

	/**
	 * Why a new file could not be stored here (the checks of {@link #create}, without storing).
	 *
	 * @param name   its trimmed name
	 * @param size   its size, bytes
	 * @return the reason, empty if it can be stored
	 */
	public Optional<String> refusal(String name, int size) {
		Optional<String> bad = StoredFile.nameProblem(name);
		if (bad.isPresent()) {
			return bad;
		}
		if (byName(name).isPresent()) {
			return Optional.of("a file named \"" + name + "\" already exists");
		}
		if (files.size() >= MAX_FILES) {
			return Optional.of("storage is full (" + MAX_FILES + " files)");
		}
		if (size > StoredFile.MAX_BYTES) {
			return Optional.of("the file is larger than " + StoredFile.MAX_BYTES + " bytes");
		}
		if (size > free()) {
			return Optional.of("not enough storage (" + free() + " of " + CAPACITY + " bytes free, " + size + " needed)");
		}
		return Optional.empty();
	}

	/**
	 * Creates a text file.
	 *
	 * @param id   a new id (refused if already used)
	 * @param name its name (untrusted: trimmed, checked)
	 * @param text its text (untrusted: normalised, checked)
	 * @param time game time
	 * @return the file, or why not
	 */
	public Result createText(UUID id, String name, String text, long time) {
		String clean = StoredFile.normalise(text);
		Optional<String> bad = StoredFile.textProblem(clean);
		return bad.isPresent() ? Result.no(bad.get()) : add(id, StoredFile.trim(name), FileFormat.TEXT, clean, List.of(), time);
	}

	/**
	 * Creates a record file.
	 *
	 * @param id     a new id
	 * @param name   its name (untrusted)
	 * @param fields its fields (each already valid; at most {@link StoredFile#MAX_FIELDS})
	 * @param time   game time
	 * @return the file, or why not
	 */
	public Result createRecord(UUID id, String name, List<StoredFile.Field> fields, long time) {
		if (fields.size() > StoredFile.MAX_FIELDS) {
			return Result.no("a record has at most " + StoredFile.MAX_FIELDS + " fields");
		}
		return add(id, StoredFile.trim(name), FileFormat.RECORD, "", fields, time);
	}

	private Result add(UUID id, String name, FileFormat format, String text, List<StoredFile.Field> fields, long time) {
		if (files.containsKey(id)) {
			return Result.no("that file id is already used");
		}
		Optional<String> no = refusal(name, StoredFile.size(format, text, fields));
		if (no.isPresent()) {
			return Result.no(no.get());
		}
		StoredFile f = new StoredFile(id, name, format, text, fields, time, time, 1);
		files.put(id, f);
		return Result.ok(f);
	}

	/**
	 * Renames a file (its id and content stay).
	 *
	 * @param id   the file
	 * @param name the new name (untrusted)
	 * @param time game time
	 * @return the renamed file, or why not
	 */
	public Result rename(UUID id, String name, long time) {
		StoredFile f = files.get(id);
		if (f == null) {
			return Result.no("no such file");
		}
		String clean = StoredFile.trim(name);
		Optional<String> bad = StoredFile.nameProblem(clean);
		if (bad.isPresent()) {
			return Result.no(bad.get());
		}
		Optional<StoredFile> other = byName(clean);
		if (other.isPresent() && !other.get().id().equals(id)) {
			return Result.no("a file named \"" + clean + "\" already exists");
		}
		if (f.name().equals(clean)) {
			return Result.no("the name did not change");
		}
		StoredFile next = f.withName(clean, time);
		files.put(id, next);
		return Result.ok(next);
	}

	/**
	 * Replaces a text file's text: all or nothing (a refused edit leaves the old text).
	 *
	 * @param id   the file
	 * @param text the new text (untrusted)
	 * @param time game time
	 * @return the changed file, or why not
	 */
	public Result write(UUID id, String text, long time) {
		StoredFile f = files.get(id);
		if (f == null) {
			return Result.no("no such file");
		}
		if (f.format() != FileFormat.TEXT) {
			return Result.no("only text files can be edited");
		}
		String clean = StoredFile.normalise(text);
		Optional<String> bad = StoredFile.textProblem(clean);
		if (bad.isPresent()) {
			return Result.no(bad.get());
		}
		int grow = StoredFile.size(FileFormat.TEXT, clean, List.of()) - f.size();
		if (grow > free()) {
			return Result.no("not enough storage (" + free() + " bytes free, " + grow + " more needed)");
		}
		if (clean.equals(f.text())) {
			return Result.no("nothing changed");
		}
		StoredFile next = f.withText(clean, time);
		files.put(id, next);
		return Result.ok(next);
	}

	/**
	 * Deletes a file.
	 *
	 * @param id the file
	 * @return whether it existed
	 */
	public boolean delete(UUID id) {
		return files.remove(id) != null;
	}

	/**
	 * A free name like {@code base}: {@code base}, then {@code base-2}, {@code base-3}... (for files the
	 * laptop names itself).
	 *
	 * @param base a valid name
	 * @return a free name
	 */
	public String freeName(String base) {
		String name = base;
		for (int i = 2; byName(name).isPresent(); i++) {
			String suffix = "-" + i;
			name = base.substring(0, Math.min(base.length(), StoredFile.MAX_NAME - suffix.length())) + suffix;
		}
		return name;
	}

	/** @return a copy of the files, for saving */
	public List<StoredFile> export() {
		return new ArrayList<>(files.values());
	}
}
