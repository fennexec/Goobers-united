package dev.nextech.core.service;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * What a server's Status service publishes (M11): a summary, the current problems and one line per
 * device, all plain text built on the server from what it can see. A report is split into pages that
 * each fit one network message: page 0 holds the summary and problems, the next pages
 * {@link #PER_PAGE} devices each. Everything is bounded: a report holds at most
 * {@link #MAX_SUMMARY} summary fields, {@link #MAX_PROBLEMS} problems (the rest counted) and
 * {@link #MAX_DEVICES} devices (the rest counted).
 *
 * @param tick         game time it was taken
 * @param summary      summary fields, in order
 * @param problems     problems, most important first
 * @param moreProblems problems not listed
 * @param devices      devices, nearest first
 * @param unlisted     devices not listed
 */
public record StatusReport(long tick, List<Field> summary, List<String> problems, int moreProblems, List<DeviceLine> devices, int unlisted) {
	/** Devices per page. */
	public static final int PER_PAGE = 12;
	/** Most pages (the summary page and the device pages). */
	public static final int MAX_PAGES = 8;
	/** Most devices listed. */
	public static final int MAX_DEVICES = (MAX_PAGES - 1) * PER_PAGE;
	/** Most summary fields. */
	public static final int MAX_SUMMARY = 14;
	/** Most problems listed. */
	public static final int MAX_PROBLEMS = 6;
	/** Longest summary key, characters. */
	public static final int MAX_KEY = 16;
	/** Longest other text, characters (also cut to {@link ServiceText#MAX_FIELD_BYTES} bytes). */
	public static final int MAX_TEXT = 64;

	/** How a value should look (the laptop's colours). */
	public enum Tone {
		TEXT('t'), DIM('d'), GOOD('g'), WARN('w'), BAD('b'), ACCENT('a');

		private final char code;

		Tone(char code) {
			this.code = code;
		}

		/** @return its one-letter wire code */
		public char code() {
			return code;
		}

		/** @return the tone of a wire code */
		static Optional<Tone> of(String code) {
			for (Tone t : values()) {
				if (code.length() == 1 && code.charAt(0) == t.code) {
					return Optional.of(t);
				}
			}
			return Optional.empty();
		}
	}

	/**
	 * A summary field.
	 *
	 * @param key   its label
	 * @param value its value
	 * @param tone  how the value looks
	 */
	public record Field(String key, String value, Tone tone) {
		public Field {
			key = ServiceText.clean(key, MAX_KEY);
			value = ServiceText.clean(value, MAX_TEXT);
			Objects.requireNonNull(tone, "tone");
		}
	}

	/**
	 * One device.
	 *
	 * @param name  what it is
	 * @param where where it is ("x y z")
	 * @param state what it does now
	 * @param tone  how its state looks
	 */
	public record DeviceLine(String name, String where, String state, Tone tone) {
		public DeviceLine {
			name = ServiceText.clean(name, MAX_TEXT);
			where = ServiceText.clean(where, MAX_TEXT);
			state = ServiceText.clean(state, MAX_TEXT);
			Objects.requireNonNull(tone, "tone");
		}
	}

	/**
	 * One page of a report, as sent.
	 *
	 * @param page         its number, 0 = summary
	 * @param pages        how many pages the report has
	 * @param tick         game time the report was taken
	 * @param deviceTotal  devices in the report (listed and not)
	 * @param moreProblems problems not listed
	 * @param summary      summary fields (page 0)
	 * @param problems     problems (page 0)
	 * @param devices      devices (pages 1 and up)
	 */
	public record Page(int page, int pages, long tick, int deviceTotal, int moreProblems, List<Field> summary, List<String> problems,
			List<DeviceLine> devices) {
		public Page {
			summary = List.copyOf(summary);
			problems = List.copyOf(problems);
			devices = List.copyOf(devices);
		}
	}

	public StatusReport {
		summary = List.copyOf(summary.subList(0, Math.min(MAX_SUMMARY, summary.size())));
		int extraProblems = Math.max(0, problems.size() - MAX_PROBLEMS);
		problems = problems.subList(0, Math.min(MAX_PROBLEMS, problems.size())).stream().map(p -> ServiceText.clean(p, MAX_TEXT)).toList();
		moreProblems = Math.max(0, moreProblems) + extraProblems;
		int extraDevices = Math.max(0, devices.size() - MAX_DEVICES);
		devices = List.copyOf(devices.subList(0, Math.min(MAX_DEVICES, devices.size())));
		unlisted = Math.max(0, unlisted) + extraDevices;
	}

	/**
	 * A report from everything the server found: the limits are applied (the first entries kept, the
	 * rest counted).
	 *
	 * @param tick     game time
	 * @param summary  summary fields
	 * @param problems problems
	 * @param devices  devices
	 * @return the report
	 */
	public static StatusReport of(long tick, List<Field> summary, List<String> problems, List<DeviceLine> devices) {
		return new StatusReport(tick, summary, problems, 0, devices, 0);
	}

	/** @return how many pages it has: the summary page and one page per {@link #PER_PAGE} listed devices */
	public int pages() {
		return 1 + (devices.size() + PER_PAGE - 1) / PER_PAGE;
	}

	/**
	 * One page.
	 *
	 * @param page 0 to {@link #pages()} - 1
	 * @return the page, or empty if there is no such page
	 */
	public Optional<Page> page(int page) {
		if (page < 0 || page >= pages()) {
			return Optional.empty();
		}
		int total = devices.size() + unlisted;
		if (page == 0) {
			return Optional.of(new Page(0, pages(), tick, total, moreProblems, summary, problems, List.of()));
		}
		int from = (page - 1) * PER_PAGE;
		return Optional.of(new Page(page, pages(), tick, total, moreProblems, List.of(), List.of(),
				devices.subList(from, Math.min(devices.size(), from + PER_PAGE))));
	}
}
