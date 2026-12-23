package dev.nextech.mod.laptop;

import dev.nextech.mod.content.network.LaptopBlockEntity;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * One player's running app windows on one laptop: a session per window, and which of them is
 * <em>active</em> (focused on the player's desktop, so its view is the one the server sends). At
 * most one session per app, so it stays bounded by the number of registered apps. Kept in memory
 * only; {@link dev.nextech.mod.sync.LaptopActions} owns these and drops them when the window
 * closes, the laptop switches off or unloads, or the player walks away or leaves. Closing the screen
 * only takes the focus, so a player who opens it again finds their windows as they were.
 */
public final class AppSessions {
	private final ServerPlayer player;
	private final LaptopBlockEntity laptop;
	private final Map<String, AppSession> sessions = new LinkedHashMap<>();
	private @Nullable String active;

	/**
	 * @param player the player
	 * @param laptop the laptop their screen shows
	 */
	public AppSessions(ServerPlayer player, LaptopBlockEntity laptop) {
		this.player = player;
		this.laptop = laptop;
	}

	/** @return the player */
	public ServerPlayer player() {
		return player;
	}

	/** @return the laptop */
	public LaptopBlockEntity laptop() {
		return laptop;
	}

	/**
	 * A new window: a fresh session (replacing any left from an earlier window), made active.
	 *
	 * @param app the app's id
	 * @return the session
	 */
	public AppSession open(String app) {
		AppSession session = new AppSession(player, laptop, app);
		sessions.put(app, session);
		active = app;
		return session;
	}

	/**
	 * A window got the focus: its session (kept, or a fresh one if the server has none) is made
	 * active.
	 *
	 * @param app the app's id
	 * @return the session
	 */
	public AppSession focus(String app) {
		AppSession session = sessions.computeIfAbsent(app, a -> new AppSession(player, laptop, a));
		active = app;
		return session;
	}

	/** No app window has the focus (the desktop or a built-in window has it). */
	public void blur() {
		active = null;
	}

	/**
	 * A window closed: its session ends.
	 *
	 * @param app the app's id
	 * @return whether there was one
	 */
	public boolean close(String app) {
		if (app.equals(active)) {
			active = null;
		}
		return sessions.remove(app) != null;
	}

	/** @return the active session, if an app window has the focus */
	public Optional<AppSession> active() {
		return Optional.ofNullable(active).map(sessions::get);
	}

	/**
	 * @param app the app's id
	 * @return its session, if its window runs
	 */
	public Optional<AppSession> session(String app) {
		return Optional.ofNullable(sessions.get(app));
	}

	/** @return the running sessions, in the order they opened */
	public Collection<AppSession> all() {
		return List.copyOf(sessions.values());
	}

	/** @return whether no session runs */
	public boolean isEmpty() {
		return sessions.isEmpty();
	}
}
