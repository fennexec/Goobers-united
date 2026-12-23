package dev.nextech.core.storage;

import java.util.Locale;
import java.util.Optional;

/**
 * The formats a laptop file can have (M10). Deliberately few: nothing is executable or decoded by
 * reflection, and there is no binary format.
 */
public enum FileFormat {
	/** Plain UTF-8 text with line breaks; viewed and edited as text. */
	TEXT("txt", "Text"),
	/** A flat list of key/value text fields (no nesting) written by the laptop, such as a report; view only. */
	RECORD("rec", "Record");

	private final String extension;
	private final String title;

	FileFormat(String extension, String title) {
		this.extension = extension;
		this.title = title;
	}

	/** @return its short tag, used on the wire and on screen */
	public String extension() {
		return extension;
	}

	/** @return its name for people */
	public String title() {
		return title;
	}

	/**
	 * Finds a format by its tag.
	 *
	 * @param tag a tag (untrusted)
	 * @return the format, if known
	 */
	public static Optional<FileFormat> of(String tag) {
		for (FileFormat f : values()) {
			if (f.extension.equals(tag == null ? "" : tag.toLowerCase(Locale.ROOT))) {
				return Optional.of(f);
			}
		}
		return Optional.empty();
	}
}
