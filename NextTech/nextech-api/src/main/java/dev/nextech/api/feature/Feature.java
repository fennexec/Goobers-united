package dev.nextech.api.feature;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * Something a device type tells, does or announces, declared once with
 * {@link dev.nextech.api.device.DeviceType.Builder#feature}. NexTech then offers it by itself: in the
 * Devices app, as an automation's trigger, condition and action, and as a control a server can expose.
 *
 * <p>Ids and values are short and lower-case ({@code [a-z][a-z0-9_]*}); players see them with spaces for
 * underscores ({@link #label(String)}). They are saved in automations and servers: never rename one.
 *
 * @param id           unique in its device type, at most {@link #MAX_ID} characters
 * @param kind         what it is
 * @param controllable STATE: whether players may set it; COMMAND: always; otherwise never
 * @param values       STATE: the values it can have; COMMAND: what it can be told; otherwise empty
 */
public record Feature(String id, Kind kind, boolean controllable, List<String> values) {
	/** Most features of one device type. */
	public static final int MAX_FEATURES = 8;
	/** Longest id. */
	public static final int MAX_ID = 20;
	/** Longest value. */
	public static final int MAX_VALUE = 12;
	/** Most values. */
	public static final int MAX_VALUES = 8;
	/** Most values of something controllable (one row of buttons). */
	public static final int MAX_CONTROL_VALUES = 4;

	/** What a feature is. */
	public enum Kind {
		/** One of a few named values, such as a lock that is open or closed. */
		STATE,
		/** A percentage, 0 to 100, such as a tank's level. */
		LEVEL,
		/** Something the device can be told to do, without a state to read, such as ringing. */
		COMMAND,
		/** Something that happens at a moment, announced with {@code NexTechServices#announce}, such as a button press. */
		EVENT
	}

	/**
	 * Checks the rules above.
	 *
	 * @throws IllegalArgumentException if one is broken
	 */
	public Feature {
		Objects.requireNonNull(kind, "kind");
		values = List.copyOf(values);
		if (!valid(id, MAX_ID)) {
			throw new IllegalArgumentException("feature id must be 1 to " + MAX_ID + " of [a-z0-9_], starting with a letter: '" + id + "'");
		}
		boolean named = kind == Kind.STATE || kind == Kind.COMMAND;
		if (controllable != (kind == Kind.COMMAND) && kind != Kind.STATE) {
			throw new IllegalArgumentException("feature " + id + ": a " + kind + " cannot have controllable = " + controllable);
		}
		int least = kind == Kind.STATE ? 2 : named ? 1 : 0;
		int most = !named ? 0 : controllable ? MAX_CONTROL_VALUES : MAX_VALUES;
		if (values.size() < least || values.size() > most || new HashSet<>(values).size() != values.size()) {
			throw new IllegalArgumentException("feature " + id + ": needs " + least + " to " + most + " different values, has " + values);
		}
		for (String v : values) {
			if (!valid(v, MAX_VALUE)) {
				throw new IllegalArgumentException("feature " + id + ": value must be 1 to " + MAX_VALUE + " of [a-z0-9_], starting with a letter: '" + v + "'");
			}
		}
	}

	/**
	 * A state that can only be read, such as {@code state("door", "open", "closed")}.
	 *
	 * @param id     its id
	 * @param values its values
	 * @return the feature
	 */
	public static Feature state(String id, String... values) {
		return new Feature(id, Kind.STATE, false, List.of(values));
	}

	/**
	 * A state that players, automations and servers may also set.
	 *
	 * @param id     its id
	 * @param values its values
	 * @return the feature
	 */
	public static Feature setting(String id, String... values) {
		return new Feature(id, Kind.STATE, true, List.of(values));
	}

	/**
	 * A percentage.
	 *
	 * @param id its id
	 * @return the feature
	 */
	public static Feature level(String id) {
		return new Feature(id, Kind.LEVEL, false, List.of());
	}

	/**
	 * Something the device can be told to do.
	 *
	 * @param id     its id
	 * @param values what it can be told, such as {@code "short", "long"}
	 * @return the feature
	 */
	public static Feature command(String id, String... values) {
		return new Feature(id, Kind.COMMAND, true, List.of(values));
	}

	/**
	 * Something that happens at a moment.
	 *
	 * @param id its id
	 * @return the feature
	 */
	public static Feature event(String id) {
		return new Feature(id, Kind.EVENT, false, List.of());
	}

	/** @return whether it can be read (a state or a level) */
	public boolean readable() {
		return kind == Kind.STATE || kind == Kind.LEVEL;
	}

	/** @return whether it can start an automation */
	public boolean observable() {
		return kind != Kind.COMMAND;
	}

	/** @return its id as players read it */
	public String label() {
		return label(id);
	}

	/**
	 * An id or value as players read it.
	 *
	 * @param text the id or value
	 * @return with spaces for underscores
	 */
	public static String label(String text) {
		return text.replace('_', ' ');
	}

	/**
	 * Whether a text has the form of an id or value.
	 *
	 * @param text the text
	 * @param max  the longest allowed
	 * @return whether it is valid
	 */
	public static boolean valid(String text, int max) {
		return text != null && !text.isEmpty() && text.length() <= max && text.charAt(0) >= 'a' && text.charAt(0) <= 'z'
				&& text.chars().allMatch(c -> c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_');
	}
}
