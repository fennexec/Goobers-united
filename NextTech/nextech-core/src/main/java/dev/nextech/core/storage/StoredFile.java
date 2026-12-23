package dev.nextech.core.storage;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * A file stored on a laptop (M10). Its identity is {@link #id}, never its name: renaming keeps the
 * id, and nothing is authorised by name. A file holds either text ({@link FileFormat#TEXT}) or
 * fields ({@link FileFormat#RECORD}), never both. Every instance is valid: the constructor checks
 * the name, the content and the size.
 *
 * @param id       stable identity (random, made by the server)
 * @param name     its name: trimmed, 1 to {@link #MAX_NAME} characters, see {@link #nameProblem}
 * @param format   its format
 * @param text     the text of a TEXT file ("" for a RECORD)
 * @param fields   the fields of a RECORD file (empty for TEXT)
 * @param created  game time it was created (or received)
 * @param modified game time of its last change (rename or edit)
 * @param revision 1, +1 on every change of content (a sent copy is tied to a revision)
 */
public record StoredFile(UUID id, String name, FileFormat format, String text, List<Field> fields, long created, long modified, long revision) {
	/** Longest file name, characters. */
	public static final int MAX_NAME = 32;
	/** Largest file, bytes of content (UTF-8): fits one network message with its header. */
	public static final int MAX_BYTES = 2048;
	/** Most lines in a text file. */
	public static final int MAX_LINES = 64;
	/** Most fields in a record. */
	public static final int MAX_FIELDS = 32;
	/** Longest field key, characters. */
	public static final int MAX_KEY = 24;
	/** Longest field value, characters. */
	public static final int MAX_VALUE = 96;
	private static final String FORBIDDEN = "/\\:*?\"<>|";

	/**
	 * One field of a record.
	 *
	 * @param key   1 to {@link #MAX_KEY} characters, no control characters
	 * @param value up to {@link #MAX_VALUE} characters, no control characters
	 */
	public record Field(String key, String value) {
		public Field {
			Objects.requireNonNull(key, "key");
			Objects.requireNonNull(value, "value");
			if (key.isEmpty() || key.length() > MAX_KEY || value.length() > MAX_VALUE || hasControl(key, false) || hasControl(value, false)) {
				throw new IllegalArgumentException("bad record field");
			}
		}
	}

	public StoredFile {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(format, "format");
		Objects.requireNonNull(text, "text");
		fields = List.copyOf(fields);
		if (nameProblem(name).isPresent()) {
			throw new IllegalArgumentException("bad file name: " + nameProblem(name).get());
		}
		if (format == FileFormat.TEXT ? !fields.isEmpty() || textProblem(text).isPresent() : !text.isEmpty() || fields.size() > MAX_FIELDS) {
			throw new IllegalArgumentException("content does not match the format");
		}
		if (revision < 1 || modified < created) {
			throw new IllegalArgumentException("bad revision or times");
		}
		if (size(format, text, fields) > MAX_BYTES) {
			throw new IllegalArgumentException("file larger than " + MAX_BYTES + " bytes");
		}
	}

	/** @return its size in bytes: what it takes of the laptop's storage */
	public int size() {
		return size(format, text, fields);
	}

	/**
	 * The size content would have.
	 *
	 * @return bytes: UTF-8 text, or each field's key and value plus 2
	 */
	public static int size(FileFormat format, String text, List<Field> fields) {
		if (format == FileFormat.TEXT) {
			return text.getBytes(StandardCharsets.UTF_8).length;
		}
		int n = 0;
		for (Field f : fields) {
			n += f.key().getBytes(StandardCharsets.UTF_8).length + f.value().getBytes(StandardCharsets.UTF_8).length + 2;
		}
		return n;
	}

	/**
	 * Cleans a typed name: surrounding spaces removed (nothing else changed).
	 *
	 * @param raw a name (untrusted, may be null)
	 * @return the trimmed name
	 */
	public static String trim(String raw) {
		return raw == null ? "" : raw.strip();
	}

	/**
	 * Why a (trimmed) name is not allowed.
	 *
	 * @param name a name
	 * @return the problem, empty if it is fine
	 */
	public static Optional<String> nameProblem(String name) {
		if (name == null || name.isBlank()) {
			return Optional.of("the name is empty");
		}
		if (!name.equals(name.strip())) {
			return Optional.of("the name starts or ends with a space");
		}
		if (name.length() > MAX_NAME) {
			return Optional.of("the name is longer than " + MAX_NAME + " characters");
		}
		if (name.startsWith(".")) {
			return Optional.of("the name starts with a dot");
		}
		for (int i = 0; i < name.length(); i++) {
			char c = name.charAt(i);
			if (FORBIDDEN.indexOf(c) >= 0) {
				return Optional.of("the name contains \"" + c + "\" (not allowed: " + FORBIDDEN + ")");
			}
		}
		if (hasControl(name, false)) {
			return Optional.of("the name contains a control character");
		}
		return Optional.empty();
	}

	/**
	 * Why text cannot be a text file's content.
	 *
	 * @param text text (line breaks are {@code \n})
	 * @return the problem, empty if it is fine
	 */
	public static Optional<String> textProblem(String text) {
		if (text == null) {
			return Optional.of("no text");
		}
		if (hasControl(text, true)) {
			return Optional.of("the text contains a control character");
		}
		if (text.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
			return Optional.of("the text is larger than " + MAX_BYTES + " bytes");
		}
		if (text.chars().filter(c -> c == '\n').count() >= MAX_LINES) {
			return Optional.of("the text has more than " + MAX_LINES + " lines");
		}
		return Optional.empty();
	}

	/**
	 * Normalises typed text: {@code \r\n} and {@code \r} become {@code \n}, tabs become spaces, other
	 * control characters are removed. Nothing is cut: an over-long result is refused, not shortened.
	 *
	 * @param raw text (untrusted)
	 * @return the normalised text
	 */
	public static String normalise(String raw) {
		if (raw == null) {
			return "";
		}
		String s = raw.replace("\r\n", "\n").replace('\r', '\n').replace('\t', ' ');
		StringBuilder out = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '\n' || !Character.isISOControl(c)) {
				out.append(c);
			}
		}
		return out.toString();
	}

	private static boolean hasControl(String s, boolean newlines) {
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (Character.isISOControl(c) && !(newlines && c == '\n')) {
				return true;
			}
		}
		return false;
	}

	/** @return its name for case-insensitive comparison (names are unique per laptop, ignoring case) */
	public static String key(String name) {
		return name.toLowerCase(Locale.ROOT);
	}

	/** @return this file renamed (same id, same revision: the content did not change) */
	public StoredFile withName(String next, long time) {
		return new StoredFile(id, next, format, text, fields, created, Math.max(modified, time), revision);
	}

	/** @return this text file with new text (same id, next revision) */
	public StoredFile withText(String next, long time) {
		return new StoredFile(id, name, format, next, fields, created, Math.max(modified, time), revision + 1);
	}
}
