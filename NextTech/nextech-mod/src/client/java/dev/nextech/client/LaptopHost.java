package dev.nextech.client;

import dev.nextech.mod.sync.LaptopActionPayload;
import dev.nextech.mod.sync.LaptopScreenPayload;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;

import java.util.List;
import java.util.Map;

/** What a window's content may use of the laptop screen that hosts it. */
interface LaptopHost {
	/** @return the font */
	Font font();

	/** @return the server's latest snapshot */
	LaptopScreenPayload data();

	/** Sends a built-in laptop request (the server checks and applies it). */
	void act(LaptopActionPayload payload);

	/** Sends a request for a server app (lifecycle or a button's action). */
	void sendApp(String app, String action, Map<String, String> fields);

	/** @return whether the window has the focus */
	boolean focused();

	/** Adds a widget to the window; it takes input only while the window has the focus. */
	<T extends AbstractWidget> T add(T widget);

	/** Removes a widget. */
	void remove(AbstractWidget widget);

	/** Draws the newest lines of the laptop's activity log. */
	static void drawLog(GuiGraphics g, Font font, List<String> log, int x, int y, int lines, int width) {
		int from = Math.max(0, log.size() - lines);
		for (int i = from; i < log.size(); i++) {
			g.drawString(font, font.plainSubstrByWidth(log.get(i), width), x, y + (i - from) * 10, LaptopScreen.DIM, false);
		}
	}

	/** Draws a "label  value" row. */
	static void label(GuiGraphics g, Font font, int x, int y, String label, String value, int color) {
		g.drawString(font, label, x, y, LaptopScreen.DIM, false);
		g.drawString(font, value, x + 70, y, color, false);
	}
}
