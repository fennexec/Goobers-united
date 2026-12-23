package dev.nextech.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * The desktop's own buttons, drawn flat in the laptop's colours: desktop shortcuts, the launcher's
 * entries, the taskbar's start button and application icons, and the window controls. The message
 * is the label (shortcuts and icons carry the application's name, so narration reads it).
 */
final class ShellButton extends Button {
	/** How the button looks. */
	enum Style {
		/** A desktop shortcut: icon over its name. */
		DESKTOP,
		/** An application on the taskbar: icon with a running marker. */
		TASKBAR,
		/** A launcher entry: icon and name in a row. */
		LAUNCHER,
		/** The taskbar's launcher button. */
		START,
		/** A window's minimize button. */
		CONTROL,
		/** A window's close button. */
		CLOSE,
		/** A plain text button (launcher footer). */
		FLAT
	}

	/** An application's state, for its taskbar and launcher marker. */
	enum Mark {
		NONE, RUNNING, MINIMIZED, FOCUSED
	}

	private final Style style;
	private final @Nullable DesktopEntry entry;
	private final Supplier<Mark> mark;

	ShellButton(int x, int y, int w, int h, String label, OnPress press, Style style, @Nullable DesktopEntry entry, Supplier<Mark> mark) {
		super(x, y, w, h, Component.literal(label), press, DEFAULT_NARRATION);
		this.style = style;
		this.entry = entry;
		this.mark = mark;
	}

	/** @return the application this button stands for, or null */
	@Nullable DesktopEntry entry() {
		return entry;
	}

	/** @return its look */
	Style style() {
		return style;
	}

	@Override
	protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
		Font font = Minecraft.getInstance().font;
		int x = getX();
		int y = getY();
		int x1 = x + getWidth();
		int y1 = y + getHeight();
		boolean hot = isHoveredOrFocused() && active;
		String label = getMessage().getString();
		switch (style) {
			case DESKTOP -> {
				if (hot) {
					g.fill(x, y, x1, y1, 0x4055F07A);
					outline(g, x, y, getWidth(), getHeight(), 0x8055F07A);
				}
				if (entry != null) {
					entry.drawIcon(g, font, x + getWidth() / 2 - 8, y + 3);
				}
				String text = font.plainSubstrByWidth(label, getWidth() - 2);
				g.drawCenteredString(font, text, x + getWidth() / 2, y + 23, LaptopScreen.TEXT);
			}
			case TASKBAR -> {
				Mark m = mark.get();
				if (m == Mark.FOCUSED) {
					g.fill(x, y, x1, y1, 0xFF2C5A45);
				} else if (hot) {
					g.fill(x, y, x1, y1, 0xFF22382D);
				}
				if (entry != null) {
					entry.drawIcon(g, font, x + getWidth() / 2 - 8, y);
				}
				int cx = x + getWidth() / 2;
				switch (m) {
					case FOCUSED -> g.fill(x + 2, y1 - 1, x1 - 2, y1, LaptopScreen.GREEN);
					case RUNNING -> g.fill(cx - 4, y1 - 1, cx + 4, y1, LaptopScreen.CYAN);
					case MINIMIZED -> g.fill(cx - 2, y1 - 1, cx + 2, y1, LaptopScreen.DIM);
					case NONE -> {
					}
				}
			}
			case LAUNCHER -> {
				if (hot) {
					g.fill(x, y, x1, y1, 0xFF24402F);
				}
				if (entry != null) {
					entry.drawIcon(g, font, x + 3, y);
				}
				g.drawString(font, font.plainSubstrByWidth(label, getWidth() - 34), x + 24, y + 4, LaptopScreen.TEXT, false);
				Mark m = mark.get();
				if (m != Mark.NONE) {
					g.drawString(font, "●", x1 - 9, y + 4, m == Mark.MINIMIZED ? LaptopScreen.DIM : LaptopScreen.GREEN, false);
				}
			}
			case START -> {
				boolean open = mark.get() == Mark.FOCUSED;
				g.fill(x, y, x1, y1, open ? 0xFF3B7A5C : hot ? 0xFF2C5A45 : 0xFF1E4D36);
				boolean glyphOnly = getWidth() < 30;
				int gx = glyphOnly ? x + (getWidth() - 7) / 2 : x + 4;
				int gy = y + (getHeight() - 7) / 2;
				for (int i = 0; i < 2; i++) {
					for (int j = 0; j < 2; j++) {
						g.fill(gx + i * 4, gy + j * 4, gx + 3 + i * 4, gy + 3 + j * 4, LaptopScreen.GREEN);
					}
				}
				if (!glyphOnly) {
					g.drawString(font, label, x + 15, y + (getHeight() - 8) / 2, LaptopScreen.TEXT, false);
				}
			}
			case CONTROL, CLOSE -> {
				if (hot) {
					g.fill(x, y, x1, y1, style == Style.CLOSE ? 0xFFB03A32 : 0xFF3B7A5C);
				}
				g.drawCenteredString(font, label, x + getWidth() / 2, y + (getHeight() - 8) / 2 + 1, LaptopScreen.TEXT);
			}
			case FLAT -> {
				g.fill(x, y, x1, y1, hot ? 0xFF2C5A45 : 0xFF1A2A22);
				outline(g, x, y, getWidth(), getHeight(), hot ? LaptopScreen.GREEN : 0xFF33463B);
				g.drawCenteredString(font, label, x + getWidth() / 2, y + (getHeight() - 8) / 2, active ? LaptopScreen.TEXT : LaptopScreen.DIM);
			}
		}
	}

	/** A one-pixel frame (drawn now, unlike vanilla's deferred outlines that end up above popups). */
	static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
		g.fill(x, y, x + w, y + 1, color);
		g.fill(x, y + h - 1, x + w, y + h, color);
		g.fill(x, y + 1, x + 1, y + h - 1, color);
		g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
	}
}
