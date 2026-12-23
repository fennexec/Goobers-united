package dev.nextech.api.laptop;

import dev.nextech.api.id.NamespacedId;

import java.util.Map;

/**
 * An application on NexTech's laptop (API 0.6). It runs on the server and describes its page; NexTech draws it, gives it a
 * window, an icon and a place in the launcher, and carries the button presses. Register it with
 * {@link dev.nextech.api.plugin.NexTechRegistrar#laptopApp}.
 *
 * <p>One object serves every laptop and player, so it keeps nothing about them in its own fields: what a window remembers
 * is {@link AppContext#state()}. Everything is called on the server thread, for a laptop that is on with the player at
 * it. While its window is in front, {@link #page} is called about once a second and must be cheap; it must not load chunks.
 */
public interface LaptopApp {
	/** Longest id, characters. */
	int MAX_ID = 64;
	/** Longest title, characters. */
	int MAX_TITLE = 12;

	/**
	 * The app's permanent id. Laptops remember open windows and players' settings by it. The namespace is your mod's id.
	 *
	 * @return the id, at most {@link #MAX_ID} characters
	 */
	NamespacedId id();

	/**
	 * The name under its icon.
	 *
	 * @return 1 to {@link #MAX_TITLE} characters; about 8 fit on the desktop
	 */
	String title();

	/**
	 * The icon.
	 *
	 * @return a picture {@code <mod>:app/<name>} (your {@code assets/<mod>/textures/gui/sprites/app/<name>.png}, 16 × 16),
	 *         an item such as {@code minecraft:compass}, or "" for a lettered tile
	 */
	default String icon() {
		return "";
	}

	/**
	 * What the app notifies about, such as {@code "door alarms"}. An app that names something gets an on/off line in the
	 * laptop's Settings and may call {@link dev.nextech.api.NexTechServices#notifyLaptop}.
	 *
	 * @return the words, or "" if it never notifies
	 */
	default String notifications() {
		return "";
	}

	/**
	 * Describes the page now.
	 *
	 * @param context who looks, and at which laptop
	 * @return the page
	 */
	AppPage page(AppContext context);

	/**
	 * Carries out a button press. NexTech has built the page again and found the button on it, enabled; so a button
	 * the player may not use only has to be shown disabled, or left out.
	 *
	 * @param context who pressed it, and at which laptop
	 * @param action  the button's action
	 * @param fields  the texts of the page's fields by id, each at most as long as its field allows; written by the
	 *                player, so check them
	 */
	void press(AppContext context, String action, Map<String, String> fields);
}
