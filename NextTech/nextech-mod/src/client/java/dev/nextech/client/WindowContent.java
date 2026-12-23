package dev.nextech.client;

import net.minecraft.client.gui.GuiGraphics;

/**
 * What a laptop window shows: a built-in application drawn from the screen snapshot, or a server
 * application's {@link dev.nextech.mod.laptop.AppView}. The screen calls {@link #init} for every
 * window it shows; only the focused one's widgets take input. Its state (typed text, scroll position)
 * lives in the content object and survives refocusing, minimizing and screen resizes, until
 * {@link #dispose} when its window closes.
 */
interface WindowContent {
	/**
	 * The screen rebuilt its widgets: add this content's.
	 *
	 * @param area the window's content area
	 */
	void init(Rect area);

	/** The screen dropped every widget: forget them. */
	default void detach() {
	}

	/** A newer snapshot arrived: update widgets (only called while shown). */
	void refresh();

	/** Draws text and shapes (widgets draw themselves). */
	void render(GuiGraphics g, Rect area);

	/**
	 * The mouse wheel over the focused window.
	 *
	 * @return whether it scrolled
	 */
	default boolean scroll(double amount) {
		return false;
	}

	/** The window closed: drop transient state. */
	default void dispose() {
	}

	/** @return the title for the window's title bar, or null for the application's name */
	default String title() {
		return null;
	}
}
