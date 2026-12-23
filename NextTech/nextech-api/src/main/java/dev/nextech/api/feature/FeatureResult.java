package dev.nextech.api.feature;

import java.util.Objects;

/**
 * What came of setting a feature.
 *
 * @param done whether the device is now as asked (also if it was already)
 * @param text a few words for players, such as "lock opened" or "no power" (cut to {@link #MAX_TEXT} characters)
 */
public record FeatureResult(boolean done, String text) {
	/** Longest text. */
	public static final int MAX_TEXT = 48;

	/** Cuts the text. */
	public FeatureResult {
		Objects.requireNonNull(text, "text");
		text = text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text;
	}

	/**
	 * It is as asked.
	 *
	 * @param text what happened
	 * @return the result
	 */
	public static FeatureResult done(String text) {
		return new FeatureResult(true, text);
	}

	/**
	 * It could not be done.
	 *
	 * @param reason why
	 * @return the result
	 */
	public static FeatureResult refused(String reason) {
		return new FeatureResult(false, reason);
	}
}
