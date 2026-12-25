package dev.grimm.tides.contract;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Durations written as a number and a unit: {@code 30m}, {@code 12h} or {@code 7d}. */
public final class Durations {

	private static final Pattern FORMAT = Pattern.compile("(\\d{1,5})([mhd])");

	private Durations() {}

	public static long parse(String text) {
		Matcher matcher = FORMAT.matcher(text);
		if (!matcher.matches() || Long.parseLong(matcher.group(1)) == 0) {
			throw new ContractException("Write a duration like 30m, 12h or 7d.");
		}
		long minutes = switch (matcher.group(2)) {
			case "m" -> 1;
			case "h" -> 60;
			default -> 60 * 24;
		};
		return Long.parseLong(matcher.group(1)) * minutes * 60_000;
	}

	public static String format(long millis) {
		long minutes = Math.max(1, (millis + 59_999) / 60_000);
		if (minutes % (60 * 24) == 0) {
			return minutes / (60 * 24) + "d";
		}
		return minutes % 60 == 0 ? minutes / 60 + "h" : minutes + "m";
	}
}
