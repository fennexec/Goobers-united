package dev.nextech.mod.laptop.notify;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * One laptop's notifications, in memory only: the newest {@link #CAPACITY}, and for each player
 * who acted on them which ones they read or dismissed (so players at the same laptop never share
 * read state). Bounded everywhere: the oldest notification and the least recently active player
 * drop out first, and a player's sets only hold ids still in the log. Not thread safe (server
 * thread only). The laptop's inbox, not this log, is where messages are stored.
 */
public final class NotificationLog {
	/** Most notifications kept. */
	public static final int CAPACITY = 16;
	/** Most players whose read state is kept. */
	public static final int VIEWERS = 16;

	/**
	 * A notification as one player sees it.
	 *
	 * @param notification the notification
	 * @param read         whether this player read it
	 */
	public record Entry(Notification notification, boolean read) {
	}

	private static final class Viewer {
		final Set<Integer> read = new HashSet<>();
		final Set<Integer> dismissed = new HashSet<>();
	}

	/** Oldest first. */
	private final Deque<Notification> log = new ArrayDeque<>();
	private final Map<UUID, Viewer> viewers = new LinkedHashMap<>(16, 0.75f, true);
	private int next = 1;

	/**
	 * Adds a notification.
	 *
	 * @param app      source application id
	 * @param title    title
	 * @param body     text
	 * @param severity severity
	 * @param time     game time
	 * @return the notification
	 */
	public Notification add(String app, String title, String body, Notification.Severity severity, long time) {
		return add(app, title, body, severity, time, "");
	}

	/**
	 * Adds a notification that opens something in its application.
	 *
	 * @param target what to open (for Messages a conversation key)
	 * @return the notification
	 */
	public Notification add(String app, String title, String body, Notification.Severity severity, long time, String target) {
		Notification n = new Notification(next++, app, title, body, severity, time, target);
		log.addLast(n);
		while (log.size() > CAPACITY) {
			Notification dropped = log.removeFirst();
			viewers.values().forEach(v -> {
				v.read.remove(dropped.id());
				v.dismissed.remove(dropped.id());
			});
		}
		return n;
	}

	/**
	 * What one player sees: every notification they did not dismiss, newest first.
	 *
	 * @param player the player
	 * @return the entries
	 */
	public List<Entry> view(UUID player) {
		Viewer v = viewers.get(player);
		List<Entry> out = new ArrayList<>();
		for (var it = log.descendingIterator(); it.hasNext(); ) {
			Notification n = it.next();
			if (v == null || !v.dismissed.contains(n.id())) {
				out.add(new Entry(n, v != null && v.read.contains(n.id())));
			}
		}
		return out;
	}

	/** @return how many of the player's notifications are unread */
	public int unread(UUID player) {
		return (int) view(player).stream().filter(e -> !e.read()).count();
	}

	/**
	 * Marks one notification read for one player.
	 *
	 * @return whether it exists
	 */
	public boolean markRead(UUID player, int id) {
		if (!exists(id)) {
			return false;
		}
		viewer(player).read.add(id);
		return true;
	}

	/**
	 * Marks every notification read for one player, or those of one application.
	 *
	 * @param app the application, or null for all
	 * @return how many changed
	 */
	public int markAllRead(UUID player, String app) {
		int changed = 0;
		for (Notification n : log) {
			if (app == null || n.app().equals(app)) {
				if (viewer(player).read.add(n.id())) {
					changed++;
				}
			}
		}
		return changed;
	}

	/**
	 * Removes one notification from one player's view (others still see it).
	 *
	 * @return whether it exists
	 */
	public boolean dismiss(UUID player, int id) {
		if (!exists(id)) {
			return false;
		}
		Viewer v = viewer(player);
		v.dismissed.add(id);
		v.read.add(id);
		return true;
	}

	/** Dismisses every current notification for one player. */
	public void clear(UUID player) {
		Viewer v = viewer(player);
		for (Notification n : log) {
			v.dismissed.add(n.id());
			v.read.add(n.id());
		}
	}

	/** Drops every notification and every player's state (the laptop switched off). Ids keep increasing. */
	public void reset() {
		log.clear();
		viewers.clear();
	}

	/** @return how many notifications are kept */
	public int size() {
		return log.size();
	}

	/** @return how many players have read state */
	public int viewers() {
		return viewers.size();
	}

	private boolean exists(int id) {
		return log.stream().anyMatch(n -> n.id() == id);
	}

	private Viewer viewer(UUID player) {
		Viewer v = viewers.computeIfAbsent(player, p -> new Viewer());
		while (viewers.size() > VIEWERS) {
			UUID eldest = viewers.keySet().iterator().next();
			viewers.remove(eldest);
		}
		return v;
	}
}
