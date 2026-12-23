package dev.nextech.mod.laptop.notify;

import java.util.Set;
import java.util.TreeSet;

/**
 * One player's laptop preferences (every laptop they use). Pure data; saved by
 * {@code LaptopPrefsSavedData}. Preferences decide only whether a notification pops up as a toast:
 * every notification still goes to the notification center, unread.
 *
 * <p>Precedence, first match wins ({@link #toast}):
 * <ol>
 * <li>the source application is muted: no toast;</li>
 * <li>its type is switched off (normal or important toasts): no toast;</li>
 * <li>Do Not Disturb is on: only important notifications pop up, and only if
 * {@link #importantInDnd};</li>
 * <li>otherwise: a toast.</li>
 * </ol>
 *
 * @param normalToasts   ordinary notifications pop up
 * @param importantToasts important notifications pop up
 * @param dnd            Do Not Disturb
 * @param importantInDnd important notifications still pop up during Do Not Disturb
 * @param muted          applications whose notifications never pop up (at most {@link #MAX_MUTED} ids)
 */
public record LaptopPrefs(boolean normalToasts, boolean importantToasts, boolean dnd, boolean importantInDnd, Set<String> muted) {
	/** Most muted applications kept. */
	public static final int MAX_MUTED = 16;
	/** Longest application id kept. */
	public static final int MAX_ID = 64;
	/** Everything on, nothing muted, no Do Not Disturb. */
	public static final LaptopPrefs DEFAULTS = new LaptopPrefs(true, true, false, true, Set.of());

	public LaptopPrefs {
		TreeSet<String> kept = new TreeSet<>();
		if (muted != null) {
			for (String id : muted) {
				if (id != null && !id.isEmpty() && id.length() <= MAX_ID && kept.size() < MAX_MUTED) {
					kept.add(id);
				}
			}
		}
		muted = Set.copyOf(kept);
	}

	/**
	 * Whether a notification pops up as a toast for this player.
	 *
	 * @param app       its source application
	 * @param important whether it is important
	 * @return whether to toast it
	 */
	public boolean toast(String app, boolean important) {
		if (muted.contains(app)) {
			return false;
		}
		if (important ? !importantToasts : !normalToasts) {
			return false;
		}
		if (dnd) {
			return important && importantInDnd;
		}
		return true;
	}

	/** @return whether the application is allowed to pop up */
	public boolean allows(String app) {
		return !muted.contains(app);
	}

	/** @return whether these are the defaults (nothing worth saving) */
	public boolean isDefault() {
		return equals(DEFAULTS);
	}

	public LaptopPrefs withNormalToasts(boolean on) {
		return new LaptopPrefs(on, importantToasts, dnd, importantInDnd, muted);
	}

	public LaptopPrefs withImportantToasts(boolean on) {
		return new LaptopPrefs(normalToasts, on, dnd, importantInDnd, muted);
	}

	public LaptopPrefs withDnd(boolean on) {
		return new LaptopPrefs(normalToasts, importantToasts, on, importantInDnd, muted);
	}

	public LaptopPrefs withImportantInDnd(boolean on) {
		return new LaptopPrefs(normalToasts, importantToasts, dnd, on, muted);
	}

	/**
	 * @param app   an application
	 * @param allow whether it may pop up
	 * @return the preferences with it allowed or muted
	 */
	public LaptopPrefs withApp(String app, boolean allow) {
		TreeSet<String> next = new TreeSet<>(muted);
		if (allow) {
			next.remove(app);
		} else {
			next.add(app);
		}
		return new LaptopPrefs(normalToasts, importantToasts, dnd, importantInDnd, next);
	}
}
