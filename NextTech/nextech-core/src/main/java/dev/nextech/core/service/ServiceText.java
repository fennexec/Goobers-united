package dev.nextech.core.service;

import java.nio.charset.StandardCharsets;

/** Text rules of the service messages and records (M11): one line, no control characters, bounded in bytes. */
public final class ServiceText {
	/** Largest text field of a service message, bytes (UTF-8). */
	public static final int MAX_FIELD_BYTES = 64;

	private ServiceText() {
	}

	/**
	 * Makes untrusted text safe for one field: control characters (tab and newline included) and the
	 * formatting sign removed, trimmed, then cut to {@code maxChars} characters and
	 * {@link #MAX_FIELD_BYTES} bytes on a character boundary.
	 *
	 * @param raw      the text (null reads as "")
	 * @param maxChars most characters
	 * @return the safe text
	 */
	public static String clean(String raw, int maxChars) {
		if (raw == null) {
			return "";
		}
		StringBuilder out = new StringBuilder();
		raw.codePoints().filter(c -> !Character.isISOControl(c) && c != '§').forEach(out::appendCodePoint);
		String s = out.toString().strip();
		if (s.codePointCount(0, s.length()) > maxChars) {
			s = s.substring(0, s.offsetByCodePoints(0, maxChars)).strip();
		}
		return cutBytes(s, MAX_FIELD_BYTES);
	}

	/**
	 * Cuts text to at most {@code max} UTF-8 bytes, never inside a character.
	 *
	 * @param s   the text
	 * @param max most bytes
	 * @return the text, or its longest prefix that fits
	 */
	public static String cutBytes(String s, int max) {
		if (bytes(s) <= max) {
			return s;
		}
		int used = 0;
		int i = 0;
		while (i < s.length()) {
			int cp = s.codePointAt(i);
			int n = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8).length;
			if (used + n > max) {
				break;
			}
			used += n;
			i += Character.charCount(cp);
		}
		return s.substring(0, i);
	}

	/** @return the UTF-8 size of the text */
	static int bytes(String s) {
		return s.getBytes(StandardCharsets.UTF_8).length;
	}

	/**
	 * Whether received text is a valid field: at most {@link #MAX_FIELD_BYTES} bytes and no control
	 * characters (it is rejected, not repaired: a sender that breaks the rules is not trusted).
	 *
	 * @param s the text
	 * @return whether it is valid
	 */
	static boolean valid(String s) {
		return bytes(s) <= MAX_FIELD_BYTES && s.codePoints().noneMatch(Character::isISOControl);
	}
}
