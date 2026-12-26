package dev.nextech.client;

import dev.nextech.api.laptop.AppPage;
import dev.nextech.mod.laptop.AppView;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Draws any laptop app's {@link AppView}: lines of coloured text with buttons on the right (scrolled
 * with the mouse wheel), the app's text fields at the bottom and the feedback line. It knows nothing
 * about any app: a button press is sent as the button's action plus every field's text, and the
 * server decides. What the player typed survives refreshes until the server's value for that field
 * changes under an unedited box.
 */
final class AppPanel {
	private static final int LINE = 12;
	private static final int FIELD_ROW = 19;

	private final Font font;
	private final Consumer<AbstractWidget> add;
	private final Consumer<AbstractWidget> remove;
	private final BiConsumer<String, Map<String, String>> send;
	private final List<AbstractWidget> lineWidgets = new ArrayList<>();
	private final List<AbstractWidget> formWidgets = new ArrayList<>();
	private final Map<String, EditBox> boxes = new LinkedHashMap<>();
	private final Map<String, String> serverValues = new LinkedHashMap<>();
	private AppView view;
	private int x0;
	private int y0;
	private int x1;
	private int y1;
	private int scroll;

	AppPanel(Font font, Consumer<AbstractWidget> add, Consumer<AbstractWidget> remove, BiConsumer<String, Map<String, String>> send) {
		this.font = font;
		this.add = add;
		this.remove = remove;
		this.send = send;
	}

	/** @return the view shown, or null before the first one arrives */
	AppView view() {
		return view;
	}

	/** Places the panel (after a resize). */
	void bounds(int x0, int y0, int x1, int y1) {
		this.x0 = x0;
		this.y0 = y0;
		this.x1 = x1;
		this.y1 = y1;
		if (view != null) {
			rebuildForm(true);
			layoutLines();
		}
	}

	/** Shows a newer view. */
	void show(AppView next) {
		boolean sameForm = view != null && view.fields().stream().map(AppView.Field::id).toList()
				.equals(next.fields().stream().map(AppView.Field::id).toList()) && view.formButtons().equals(next.formButtons());
		this.view = next;
		if (!sameForm) {
			rebuildForm(false);
		} else {
			for (AppView.Field f : next.fields()) {
				EditBox box = boxes.get(f.id());
				if (box != null && !box.isFocused() && box.getValue().equals(serverValues.get(f.id()))) {
					box.setValue(f.value()); // not edited: follow the server
				}
				serverValues.put(f.id(), f.value());
			}
		}
		scroll = Math.max(0, Math.min(scroll, maxScroll()));
		layoutLines();
	}

	/** Removes every widget (app closed). */
	void clear() {
		lineWidgets.forEach(remove);
		formWidgets.forEach(remove);
		lineWidgets.clear();
		formWidgets.clear();
		boxes.clear();
		serverValues.clear();
		view = null;
		scroll = 0;
	}

	/** Mouse wheel. */
	void scroll(double amount) {
		int next = Math.max(0, Math.min(maxScroll(), scroll - (int) Math.signum(amount)));
		if (next != scroll) {
			scroll = next;
			layoutLines();
		}
	}

	private int formHeight() {
		if (view == null) {
			return 0;
		}
		return view.fields().size() * FIELD_ROW + (view.formButtons().isEmpty() ? 0 : FIELD_ROW);
	}

	private int visibleLines() {
		int fit = Math.max(1, (y1 - y0 - formHeight()) / LINE);
		return view != null && view.lines().size() > fit ? Math.max(1, fit - 1) : fit; // a row for "more"
	}

	private int maxScroll() {
		return view == null ? 0 : Math.max(0, view.lines().size() - visibleLines());
	}

	private Map<String, String> values() {
		Map<String, String> out = new LinkedHashMap<>();
		boxes.forEach((id, box) -> out.put(id, box.getValue()));
		return out;
	}

	private void rebuildForm(boolean keepTyped) {
		Map<String, String> typed = keepTyped ? values() : Map.of();
		formWidgets.forEach(remove);
		formWidgets.clear();
		boxes.clear();
		serverValues.clear();
		int y = y1 - formHeight();
		for (AppView.Field f : view.fields()) {
			EditBox box = new EditBox(font, x0 + 96, y + 1, Math.min(170, x1 - x0 - 100), 16, Component.literal(f.label()));
			box.setMaxLength(f.maxLength());
			box.setValue(typed.getOrDefault(f.id(), f.value()));
			boxes.put(f.id(), box);
			serverValues.put(f.id(), f.value());
			formWidgets.add(box);
			add.accept(box);
			y += FIELD_ROW;
		}
		int x = x0;
		for (AppView.Button b : view.formButtons()) {
			int w = font.width(b.label()) + 12;
			Button button = Button.builder(Component.literal(b.label()), btn -> send.accept(b.action(), values())).bounds(x, y + 1, w, 16).build();
			button.active = b.enabled();
			formWidgets.add(button);
			add.accept(button);
			x += w + 4;
		}
	}

	private void layoutLines() {
		lineWidgets.forEach(remove);
		lineWidgets.clear();
		if (view == null) {
			return;
		}
		int shown = visibleLines();
		for (int i = 0; i < shown && scroll + i < view.lines().size(); i++) {
			AppView.Line line = view.lines().get(scroll + i);
			int x = textEnd();
			int y = y0 + i * LINE;
			for (int b = line.buttons().size() - 1; b >= 0; b--) {
				AppView.Button spec = line.buttons().get(b);
				int w = font.width(spec.label()) + 8;
				x -= w;
				Button button = Button.builder(Component.literal(spec.label()), btn -> send.accept(spec.action(), values()))
						.bounds(x, y - 1, w, 11).build();
				button.active = spec.enabled();
				lineWidgets.add(button);
				add.accept(button);
				x -= 2;
			}
		}
	}

	/** @return the size of a pixel of the picture: whole, and the picture leaves more than half of the width to the lines */
	private int pixel() {
		AppPage.Picture picture = view.picture();
		return picture.width() == 0 ? 0 : Math.max(1, Math.min((x1 - x0) * 9 / 20 / picture.width(), (y1 - y0 - formHeight()) / picture.height()));
	}

	/** @return where lines end on the right */
	private int textEnd() {
		return view.picture().width() == 0 ? x1 : x1 - view.picture().width() * pixel() - 6;
	}

	/** Draws the picture, neighbours of one colour in one go. */
	private void picture(GuiGraphics g) {
		AppPage.Picture picture = view.picture();
		int size = pixel();
		int left = x1 - picture.width() * size;
		for (int y = 0; y < picture.height(); y++) {
			for (int x = 0; x < picture.width();) {
				int from = x;
				int colour = picture.pixels().get(y * picture.width() + x);
				while (x < picture.width() && picture.pixels().get(y * picture.width() + x) == colour) {
					x++;
				}
				if (colour != AppPage.Picture.CLEAR) {
					g.fill(left + from * size, y0 + y * size, left + x * size, y0 + (y + 1) * size, 0xFF000000 | colour);
				}
			}
		}
	}

	/** Draws the text (widgets draw themselves). */
	void render(GuiGraphics g) {
		if (view == null) {
			g.drawString(font, "Loading...", x0, y0, LaptopScreen.DIM, false);
			return;
		}
		picture(g);
		int shown = visibleLines();
		for (int i = 0; i < shown && scroll + i < view.lines().size(); i++) {
			AppView.Line line = view.lines().get(scroll + i);
			int buttonsWidth = line.buttons().stream().mapToInt(b -> font.width(b.label()) + 10).sum();
			int x = x0;
			int limit = textEnd() - buttonsWidth - 2;
			for (AppView.Span span : line.spans()) {
				if (x >= limit) {
					break;
				}
				String text = font.plainSubstrByWidth(span.text(), limit - x);
				g.drawString(font, text, x, y0 + i * LINE + 1, color(span.tone()), false);
				x += font.width(text);
			}
		}
		if (scroll > 0) {
			g.drawString(font, "▲", x1 - 6, y0 - 10, LaptopScreen.DIM, false);
		}
		if (scroll < maxScroll()) {
			g.drawString(font, "▼ more (scroll)", x1 - font.width("▼ more (scroll)"), y0 + visibleLines() * LINE + 1, LaptopScreen.DIM, false);
		}
		int y = y1 - formHeight();
		for (AppView.Field f : view.fields()) {
			g.drawString(font, font.plainSubstrByWidth(f.label(), 92), x0, y + 5, LaptopScreen.DIM, false);
			y += FIELD_ROW;
		}
	}

	/** Draws the feedback line at a place the screen chooses. */
	void renderFeedback(GuiGraphics g, int x, int y, int width) {
		if (view != null && !view.feedback().isEmpty()) {
			g.drawString(font, font.plainSubstrByWidth(view.feedback(), width), x, y, view.feedbackOk() ? LaptopScreen.GREEN : LaptopScreen.RED, false);
		}
	}

	static int color(AppView.Tone tone) {
		return switch (tone) {
			case TEXT -> LaptopScreen.TEXT;
			case DIM -> LaptopScreen.DIM;
			case HEADING -> LaptopScreen.CYAN;
			case GOOD -> LaptopScreen.GREEN;
			case WARN -> LaptopScreen.AMBER;
			case BAD -> LaptopScreen.RED;
			case ACCENT -> 0xFF9FD8FF;
		};
	}
}
