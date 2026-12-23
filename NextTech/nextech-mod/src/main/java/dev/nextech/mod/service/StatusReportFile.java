package dev.nextech.mod.service;

import dev.nextech.core.service.StatusReport;
import dev.nextech.core.storage.StoredFile;
import dev.nextech.mod.content.network.LaptopServices;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;
import java.util.UUID;

/**
 * Turns the status pages a laptop received from a server into an M10 record file (M11.2): plain
 * flat fields, within {@link StoredFile}'s limits (32 fields, keys 24 and values 96 characters, 2,048
 * bytes). Only what the laptop actually received is written, each field cleaned; devices are added
 * while they fit and the rest are counted.
 */
public final class StatusReportFile {
	private StatusReportFile() {
	}

	/**
	 * A default file name for a server's report: its name made safe for a file name, then " status".
	 *
	 * @param server the server's name
	 * @return the name (valid by M10's rules, or "server status")
	 */
	public static String defaultName(String server) {
		StringBuilder b = new StringBuilder();
		for (char c : server.toCharArray()) {
			b.append("/\\:*?\"<>|".indexOf(c) >= 0 || Character.isISOControl(c) ? '-' : c);
		}
		String base = b.toString().strip();
		while (base.startsWith(".")) {
			base = base.substring(1).strip();
		}
		String name = (base.isEmpty() ? "server" : base) + " status";
		if (name.length() > StoredFile.MAX_NAME) {
			name = name.substring(name.length() - StoredFile.MAX_NAME).strip();
		}
		return StoredFile.nameProblem(name).isEmpty() ? name : "server status";
	}

	/**
	 * Builds the record.
	 *
	 * @param server   the server's name as received
	 * @param serverId its device id
	 * @param now      game time of saving
	 * @param pages    the pages received (page 0 required)
	 * @return the fields, or empty if there is no summary page to report
	 */
	public static Optional<List<StoredFile.Field>> fields(String server, UUID serverId, long now, SortedMap<Integer, LaptopServices.CachedPage> pages) {
		LaptopServices.CachedPage summary = pages.get(0);
		if (summary == null) {
			return Optional.empty();
		}
		List<StoredFile.Field> out = new ArrayList<>();
		add(out, "report", "NexTech server status");
		add(out, "server", server);
		add(out, "server id", serverId.toString());
		add(out, "received", "day " + (summary.received() / 24000 + 1) + ", " + Math.max(0, now - summary.received()) / 20 + " s before saving");
		for (StatusReport.Field f : summary.page().summary()) {
			if (!f.key().equalsIgnoreCase("Server")) {
				add(out, f.key(), f.value());
			}
		}
		List<String> problems = summary.page().problems();
		add(out, "problems", problems.isEmpty() ? "none" : Integer.toString(problems.size() + summary.page().moreProblems()));
		for (int i = 0; i < problems.size(); i++) {
			add(out, "problem " + (i + 1), problems.get(i));
		}
		int total = summary.page().deviceTotal();
		List<StatusReport.DeviceLine> devices = new ArrayList<>();
		for (LaptopServices.CachedPage p : pages.values()) {
			devices.addAll(p.page().devices());
		}
		int reserve = StoredFile.MAX_FIELDS - out.size() - 1; // one field says how many are listed
		int listed = 0;
		List<StoredFile.Field> deviceFields = new ArrayList<>();
		for (StatusReport.DeviceLine d : devices) {
			if (listed >= reserve) {
				break;
			}
			StoredFile.Field f = field("device " + (listed + 1), d.name() + " " + d.where() + ": " + d.state());
			List<StoredFile.Field> trial = new ArrayList<>(out);
			trial.addAll(deviceFields);
			trial.add(f);
			trial.add(field("devices listed", "99 of 99"));
			if (StoredFile.size(dev.nextech.core.storage.FileFormat.RECORD, "", trial) > StoredFile.MAX_BYTES) {
				break;
			}
			deviceFields.add(f);
			listed++;
		}
		add(out, "devices listed", listed + " of " + total);
		out.addAll(deviceFields);
		while (StoredFile.size(dev.nextech.core.storage.FileFormat.RECORD, "", out) > StoredFile.MAX_BYTES || out.size() > StoredFile.MAX_FIELDS) {
			out.removeLast(); // never in practice: the summary alone is far below the limits
		}
		return Optional.of(List.copyOf(out));
	}

	private static void add(List<StoredFile.Field> out, String key, String value) {
		if (out.size() < StoredFile.MAX_FIELDS) {
			out.add(field(key, value));
		}
	}

	/** A field with both parts cleaned and cut to the record's limits. */
	static StoredFile.Field field(String key, String value) {
		String k = clean(key, StoredFile.MAX_KEY);
		return new StoredFile.Field(k.isEmpty() ? "field" : k, clean(value, StoredFile.MAX_VALUE));
	}

	private static String clean(String s, int max) {
		StringBuilder b = new StringBuilder();
		s.codePoints().filter(c -> !Character.isISOControl(c)).forEach(b::appendCodePoint);
		String t = b.toString().strip();
		return t.length() > max ? t.substring(0, max).strip() : t;
	}
}
