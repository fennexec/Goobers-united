package dev.nextech.mod.laptop;

import java.util.Map;

/**
 * A laptop application. It runs on the server: {@link #view} describes what the player sees and
 * {@link #act} carries out a button press. Both are called on the server thread, only for a
 * laptop that is on and a player at it (checked before the call). An app must check everything
 * else itself (that a device it is asked about is one it offered, that the player may change it)
 * and must keep its work bounded: it runs about once a second while open.
 */
public interface LaptopApp {
	/** @return a stable id, such as {@code power} */
	String id();

	/** @return the short name on the laptop's desktop and taskbar (about 8 characters) */
	String title();

	/**
	 * The app's icon on the laptop's desktop, launcher, taskbar, window title and notifications.
	 *
	 * @return a GUI sprite id {@code <namespace>:app/<name>} (texture
	 *         {@code assets/<namespace>/textures/gui/sprites/app/<name>.png}, 16 × 16; NexTech's own are in
	 *         {@link AppIcons}), an item id such as {@code minecraft:compass} (its picture), or "" for a lettered tile
	 */
	default String icon() {
		return "";
	}

	/**
	 * Describes the app's screen now.
	 *
	 * @param session the player's session at this laptop (its selection and feedback)
	 * @return the view
	 */
	AppView view(AppSession session);

	/**
	 * Carries out a button press.
	 *
	 * @param session the session (set its selection or feedback)
	 * @param action  the button's action, as the app wrote it (untrusted: the client sent it)
	 * @param fields  the form's field texts by id (untrusted)
	 */
	void act(AppSession session, String action, Map<String, String> fields);
}
