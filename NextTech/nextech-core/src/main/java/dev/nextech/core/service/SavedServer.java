package dev.nextech.core.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A server a laptop has saved (M11.2): a bookmark by the server's stable device id, with the name it
 * had when saved, so it can be shown while it is offline. It grants nothing: every request is still
 * authorised by the server. A replacement server has a new id, so a saved entry never follows it.
 *
 * @param server its device id
 * @param name   its name when saved (display only)
 * @param saved  game time it was saved
 */
public record SavedServer(UUID server, String name, long saved) {
	/** Most saved servers per laptop. */
	public static final int MAX_SAVED = 8;
	/** Longest saved name, characters. */
	public static final int MAX_NAME = 24;

	public SavedServer {
		Objects.requireNonNull(server, "server");
		name = ServiceText.clean(name, MAX_NAME);
	}

	/**
	 * Saved entries as loaded: one per server (the first kept), at most {@link #MAX_SAVED}.
	 *
	 * @param saved the entries
	 * @return the entries kept
	 */
	public static List<SavedServer> load(List<SavedServer> saved) {
		Set<UUID> seen = new HashSet<>();
		List<SavedServer> out = new ArrayList<>();
		for (SavedServer s : saved) {
			if (out.size() < MAX_SAVED && seen.add(s.server())) {
				out.add(s);
			}
		}
		return List.copyOf(out);
	}

	/**
	 * How many entries {@link #load} drops.
	 *
	 * @param saved the entries
	 * @return the number dropped
	 */
	public static int dropped(List<SavedServer> saved) {
		return saved.size() - load(saved).size();
	}

	/**
	 * Adds an entry.
	 *
	 * @param saved  the current entries (valid)
	 * @param server the server to save
	 * @return the new entries, or empty if it is saved already or {@link #MAX_SAVED} are saved
	 */
	public static Optional<List<SavedServer>> add(List<SavedServer> saved, SavedServer server) {
		if (saved.size() >= MAX_SAVED || saved.stream().anyMatch(s -> s.server().equals(server.server()))) {
			return Optional.empty();
		}
		List<SavedServer> out = new ArrayList<>(saved);
		out.add(server);
		return Optional.of(List.copyOf(out));
	}

	/**
	 * Removes an entry.
	 *
	 * @param saved  the current entries
	 * @param server the server to forget
	 * @return the new entries, or empty if it was not saved
	 */
	public static Optional<List<SavedServer>> remove(List<SavedServer> saved, UUID server) {
		if (saved.stream().noneMatch(s -> s.server().equals(server))) {
			return Optional.empty();
		}
		return Optional.of(saved.stream().filter(s -> !s.server().equals(server)).toList());
	}
}
