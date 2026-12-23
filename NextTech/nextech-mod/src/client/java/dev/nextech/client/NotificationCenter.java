package dev.nextech.client;

import dev.nextech.mod.laptop.AppIcons;
import net.minecraft.resources.ResourceLocation;

import dev.nextech.mod.laptop.desktop.ToastQueue;
import dev.nextech.mod.sync.LaptopActionPayload;
import dev.nextech.mod.sync.LaptopActionPayload.Action;
import dev.nextech.mod.sync.LaptopScreenPayload;
import dev.nextech.mod.sync.LaptopScreenPayload.Note;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * The desktop's notifications, client side: toasts for notifications that arrive while the screen
 * is open, the taskbar bell with its unread count, and the notification center panel. The server
 * owns the notifications and each player's read state ({@code LaptopScreenPayload.notes}); this
 * class only presents them and sends read, dismiss and clear requests.
 *
 * <p>Toasts: a notification is toasted once, when a snapshot first shows it with an id above the
 * newest one this screen has seen (the first snapshot sets that mark, so reopening the laptop,
 * refreshes and window switches never toast again). A notification of the focused application is
 * marked read instead of toasted. A notification the player's preferences keep quiet ({@code Note.toast}
 * false, decided on the server) is not toasted but is listed, unread, like any other.
 */
final class NotificationCenter {
	private static final int TOAST_W = 172;
	private static final int TOAST_H = 30;
	private static final int TOAST_TICKS = 100;
	private static final int IMPORTANT_TICKS = 160;
	private static final int PANEL_W = 214;
	private static final int ROW_H = 28;
	/** The bell and the icon of a notification from an app this desktop does not list. */
	private static final ResourceLocation BELL = ResourceLocation.parse(AppIcons.NOTIFICATIONS);

	/** What the center needs from the screen. */
	interface Desk {
		Font font();

		LaptopScreenPayload data();

		void act(LaptopActionPayload payload);

		/**
		 * Opens (or focuses) an application's window and shows a target in it (a conversation in
		 * Messages); false if the desktop has no such application.
		 */
		boolean open(String app, String target);

		Optional<DesktopEntry> entry(String app);

		/** The focused window's application, if one is shown and no panel covers it. */
		Optional<String> focusedApp();

		<T extends AbstractWidget> T addWidget(T widget);

		<T extends AbstractWidget> T addRenderable(T widget);

		void changed();
	}

	private final Desk desk;
	private final ToastQueue<Note> toasts = new ToastQueue<>();
	private int seenUpTo = -1;
	private boolean open;
	private int scroll;
	private Rect panel = new Rect(0, 0, 0, 0);
	private Rect area = new Rect(0, 0, 0, 0);
	private final List<AbstractWidget> panelWidgets = new ArrayList<>();
	private @Nullable Button bell;

	NotificationCenter(Desk desk) {
		this.desk = desk;
	}

	// ---- state ----

	/** @return whether the panel is open */
	boolean isOpen() {
		return open;
	}

	void setOpen(boolean open) {
		if (this.open != open) {
			this.open = open;
			scroll = 0;
			desk.changed();
		}
	}

	List<Note> notes() {
		return desk.data().notes();
	}

	int unread() {
		return (int) notes().stream().filter(n -> !n.read()).count();
	}

	/** @return the shown toasts' notifications, oldest first */
	List<Note> toasts() {
		return toasts.shown().stream().map(ToastQueue.Toast::item).toList();
	}

	@Nullable Button bell() {
		return bell;
	}

	// ---- server data ----

	/** A snapshot arrived (also the first one): toast what is new, drop toasts of what is read. */
	void snapshot(LaptopScreenPayload data) {
		List<Note> notes = data.on() ? data.notes() : List.of();
		int newest = notes.stream().mapToInt(Note::id).max().orElse(0);
		if (seenUpTo < 0) {
			seenUpTo = newest; // what exists when the screen opens is never toasted
		} else {
			Optional<String> focused = desk.focusedApp();
			boolean readFocused = false;
			for (Note n : notes.reversed()) { // oldest first
				if (n.id() > seenUpTo && !n.read()) {
					if (focused.isPresent() && focused.get().equals(n.app())) {
						readFocused = true; // the player is looking at it
					} else if (n.toast()) { // the player's preferences (muted, off, Do Not Disturb) may keep it quiet
						toasts.offer(n, n.important() ? IMPORTANT_TICKS : TOAST_TICKS);
					}
				}
			}
			seenUpTo = Math.max(seenUpTo, newest);
			if (readFocused) {
				readAll(focused.get());
			}
		}
		Set<Integer> unread = notes.stream().filter(n -> !n.read()).map(Note::id).collect(Collectors.toSet());
		toasts.remove(t -> !unread.contains(t.id()));
		if (open) {
			desk.changed(); // the panel's rows follow the server
		}
	}

	/** A window got the focus: its application's notifications count as read. */
	void focused(@Nullable String app) {
		if (app != null && notes().stream().anyMatch(n -> !n.read() && n.app().equals(app))) {
			readAll(app);
			toasts.remove(n -> n.app().equals(app));
		}
	}

	private void readAll(String app) {
		desk.act(new LaptopActionPayload(desk.data().pos(), Action.NOTE_READ, Optional.empty(), -1, app));
	}

	/** Opens a notification's application and marks it read. */
	private void activate(Note n) {
		desk.act(new LaptopActionPayload(desk.data().pos(), Action.NOTE_READ, Optional.empty(), n.id(), ""));
		toasts.remove(t -> t.id() == n.id());
		setOpen(false);
		desk.open(n.app(), n.target()); // an unknown application opens nothing
	}

	void tick() {
		toasts.tick();
	}

	/** The screen closed. */
	void clear() {
		toasts.clear();
		open = false;
		seenUpTo = -1; // opened again later: what exists by then is not toasted either
	}

	// ---- widgets ----

	/**
	 * Adds the bell to the taskbar and, if open, the panel's widgets.
	 *
	 * @param x    the bell's left edge
	 * @param bar  the taskbar
	 * @param area the desktop area
	 * @return the bell's right edge
	 */
	int init(int x, Rect bar, Rect area) {
		this.area = area;
		panelWidgets.clear();
		bell = desk.addRenderable(new BellButton(x, bar.y0() + 1, 22, bar.height() - 2));
		if (open) {
			List<Note> notes = notes();
			int rows = Math.max(1, Math.min(Math.max(1, notes.size()), (area.height() - 46) / ROW_H));
			scroll = Math.max(0, Math.min(scroll, notes.size() - rows));
			int h = 20 + rows * ROW_H + 24;
			panel = new Rect(area.x1() - 2 - PANEL_W, area.y1() - h, area.x1() - 2, area.y1());
			for (int i = 0; i < rows && scroll + i < notes.size(); i++) {
				Note n = notes.get(scroll + i);
				int y = panel.y0() + 18 + i * ROW_H;
				// the dismiss button first: it is over the row and takes its clicks
				panelWidgets.add(desk.addWidget(new ShellButton(panel.x1() - 15, y + 2, 11, 10, "×", b -> {
					desk.act(new LaptopActionPayload(desk.data().pos(), Action.NOTE_DISMISS, Optional.empty(), n.id(), ""));
					toasts.remove(t -> t.id() == n.id());
				}, ShellButton.Style.CLOSE, null, () -> ShellButton.Mark.NONE)));
				panelWidgets.add(desk.addWidget(new NoteButton(panel.x0() + 3, y, PANEL_W - 6, ROW_H - 2, n)));
			}
			int fy = panel.y1() - 20;
			Button readAll = desk.addWidget(new ShellButton(panel.x0() + 4, fy, 90, 16, "Mark all read", b -> desk.act(
					new LaptopActionPayload(desk.data().pos(), Action.NOTE_READ, Optional.empty(), -1, "")),
					ShellButton.Style.FLAT, null, () -> ShellButton.Mark.NONE));
			readAll.active = unread() > 0;
			Button clear = desk.addWidget(new ShellButton(panel.x1() - 64, fy, 60, 16, "Clear all", b -> {
				desk.act(LaptopActionPayload.of(desk.data().pos(), Action.NOTE_CLEAR));
				toasts.clear();
			}, ShellButton.Style.FLAT, null, () -> ShellButton.Mark.NONE));
			clear.active = !notes.isEmpty();
			panelWidgets.add(readAll);
			panelWidgets.add(clear);
		}
		return x + 22;
	}

	/** @return the panel's area while open */
	Rect panel() {
		return panel;
	}

	/** The mouse wheel over the open panel. */
	boolean scroll(double x, double y, double amount) {
		if (!open || !panel.contains(x, y)) {
			return false;
		}
		int next = Math.max(0, scroll - (int) Math.signum(amount));
		if (next != scroll && next < notes().size()) {
			scroll = next;
			desk.changed();
		}
		return true;
	}

	/** A click on a toast: × closes it, elsewhere opens its application. */
	boolean clickToast(double x, double y) {
		List<ToastQueue.Toast<Note>> shown = toasts.shown();
		for (int i = 0; i < shown.size(); i++) {
			Rect r = toastRect(shown.size(), i);
			if (r.contains(x, y)) {
				Note n = shown.get(i).item();
				if (x >= r.x1() - 12 && y < r.y0() + 12) {
					toasts.remove(t -> t.id() == n.id()); // closed: stays unread in the center
				} else {
					activate(n);
				}
				return true;
			}
		}
		return false;
	}

	/**
	 * Where a toast is drawn (tests click it).
	 *
	 * @param title its title
	 * @return {x0, y0, x1, y1}, if shown
	 */
	Optional<int[]> toastBounds(String title) {
		List<ToastQueue.Toast<Note>> shown = toasts.shown();
		for (int i = 0; i < shown.size(); i++) {
			if (shown.get(i).item().title().equals(title)) {
				Rect r = toastRect(shown.size(), i);
				return Optional.of(new int[] {r.x0(), r.y0(), r.x1(), r.y1()});
			}
		}
		return Optional.empty();
	}

	/** The newest toast sits nearest the taskbar, older ones above it. */
	private Rect toastRect(int count, int index) {
		int fromBottom = count - 1 - index;
		int y1 = area.y1() - 3 - fromBottom * (TOAST_H + 3);
		return new Rect(area.x1() - 3 - TOAST_W, y1 - TOAST_H, area.x1() - 3, y1);
	}

	// ---- drawing ----

	void renderToasts(GuiGraphics g) {
		List<ToastQueue.Toast<Note>> shown = toasts.shown();
		Font font = desk.font();
		for (int i = 0; i < shown.size(); i++) {
			Note n = shown.get(i).item();
			Rect r = toastRect(shown.size(), i);
			int accent = n.important() ? LaptopScreen.RED : LaptopScreen.GREEN;
			g.fill(r.x0(), r.y0(), r.x1(), r.y1(), n.important() ? 0xFF7A2A26 : 0xFF2B6A48);
			g.fill(r.x0() + 1, r.y0() + 1, r.x1() - 1, r.y1() - 1, 0xF2101A15);
			g.fill(r.x0() + 1, r.y0() + 1, r.x0() + 3, r.y1() - 1, accent);
			icon(g, font, n.app(), r.x0() + 6, r.y0() + 7);
			String title = (n.important() ? "! " : "") + n.title();
			g.drawString(font, font.plainSubstrByWidth(title, r.width() - 40), r.x0() + 26, r.y0() + 5, n.important() ? LaptopScreen.RED : LaptopScreen.TEXT, false);
			g.drawString(font, font.plainSubstrByWidth(n.body(), r.width() - 32), r.x0() + 26, r.y0() + 17, LaptopScreen.DIM, false);
			g.drawString(font, "×", r.x1() - 9, r.y0() + 3, LaptopScreen.DIM, false);
			// time left, as a thin bar along the bottom
			int full = n.important() ? IMPORTANT_TICKS : TOAST_TICKS;
			int w = (r.width() - 4) * Math.max(0, shown.get(i).left()) / full;
			g.fill(r.x0() + 3, r.y1() - 2, r.x0() + 3 + w, r.y1() - 1, accent & 0x80FFFFFF);
		}
	}

	void renderPanel(GuiGraphics g, int mouseX, int mouseY, float partial) {
		if (!open) {
			return;
		}
		Font font = desk.font();
		Rect r = panel;
		g.fill(r.x0(), r.y0(), r.x1(), r.y1(), 0xFF3FAE62);
		g.fill(r.x0() + 1, r.y0() + 1, r.x1() - 1, r.y1() - 1, 0xF0101A15);
		int unread = unread();
		g.drawString(font, "Notifications", r.x0() + 6, r.y0() + 5, LaptopScreen.DIM, false);
		String count = unread == 0 ? "all read" : unread + " unread";
		g.drawString(font, count, r.x1() - 6 - font.width(count), r.y0() + 5, unread == 0 ? LaptopScreen.DIM : LaptopScreen.AMBER, false);
		if (notes().isEmpty()) {
			g.drawCenteredString(font, "No notifications", (r.x0() + r.x1()) / 2, r.y0() + 26, LaptopScreen.DIM);
		}
		int hidden = notes().size() - scroll - (int) panelWidgets.stream().filter(w -> w instanceof NoteButton).count();
		if (hidden > 0 || scroll > 0) {
			String more = (scroll > 0 ? "▲ " : "") + (hidden > 0 ? hidden + " more ▼" : "");
			g.drawString(font, more, r.x1() - 70 - font.width(more), r.y1() - 16, LaptopScreen.DIM, false);
		}
		g.fill(r.x0() + 1, r.y1() - 24, r.x1() - 1, r.y1() - 23, 0xFF2B4A3C);
		for (AbstractWidget w : panelWidgets) {
			if (!(w instanceof ShellButton s) || s.style() != ShellButton.Style.CLOSE) {
				w.render(g, mouseX, mouseY, partial);
			}
		}
		for (AbstractWidget w : panelWidgets) { // dismiss buttons over their rows
			if (w instanceof ShellButton s && s.style() == ShellButton.Style.CLOSE) {
				w.render(g, mouseX, mouseY, partial);
			}
		}
	}

	private void icon(GuiGraphics g, Font font, String app, int x, int y) {
		Optional<DesktopEntry> e = desk.entry(app);
		if (e.isPresent()) {
			e.get().drawIcon(g, font, x, y);
		} else {
			DesktopEntry.drawSprite(g, BELL, x, y);
		}
	}

	private static String age(long ticks) {
		long s = ticks / 20;
		if (s < 60) {
			return s + "s";
		}
		return s < 3600 ? s / 60 + "m" : s / 3600 + "h";
	}

	/** A row of the panel: icon, title, text, age, unread dot. Clicking opens its application. */
	final class NoteButton extends Button {
		private final Note note;

		NoteButton(int x, int y, int w, int h, Note note) {
			super(x, y, w, h, Component.literal(note.title()), b -> activate(note), DEFAULT_NARRATION);
			this.note = note;
		}

		Note note() {
			return note;
		}

		@Override
		protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
			Font font = desk.font();
			int x = getX();
			int y = getY();
			if (isHoveredOrFocused()) {
				g.fill(x, y, x + width, y + height, 0xFF24402F);
			} else if (!note.read()) {
				g.fill(x, y, x + width, y + height, 0xFF17291F);
			}
			if (note.important()) {
				g.fill(x, y, x + 2, y + height, LaptopScreen.RED);
			}
			icon(g, font, note.app(), x + 4, y + 5);
			int color = note.read() ? LaptopScreen.DIM : note.important() ? LaptopScreen.RED : LaptopScreen.TEXT;
			String a = age(note.age());
			g.drawString(font, font.plainSubstrByWidth(note.title(), width - 60 - font.width(a)), x + 24, y + 4, color, false);
			g.drawString(font, a, x + width - 16 - font.width(a), y + 4, LaptopScreen.DIM, false);
			g.drawString(font, font.plainSubstrByWidth(note.body(), width - 30), x + 24, y + 15, note.read() ? 0xFF6A716D : LaptopScreen.DIM, false);
			if (!note.read()) {
				g.fill(x + 1, y + 11, x + 3, y + 13, LaptopScreen.CYAN);
			}
		}
	}

	/** The taskbar's bell: unread count as a badge; opens and closes the panel. */
	final class BellButton extends Button {
		BellButton(int x, int y, int w, int h) {
			super(x, y, w, h, Component.literal("Notifications"), b -> setOpen(!open), DEFAULT_NARRATION);
		}

		@Override
		protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
			Font font = desk.font();
			int x = getX();
			int y = getY();
			if (open) {
				g.fill(x, y, x + width, y + height, 0xFF2C5A45);
			} else if (isHoveredOrFocused()) {
				g.fill(x, y, x + width, y + height, 0xFF22382D);
			}
			DesktopEntry.drawSprite(g, BELL, x + 2, y);
			int unread = unread();
			if (unread > 0) {
				String n = unread > 9 ? "9+" : String.valueOf(unread);
				int bw = font.width(n) + 3;
				int bx = x + width - bw;
				g.fill(bx, y, bx + bw, y + 9, LaptopScreen.RED);
				g.drawString(font, n, bx + 2, y + 1, 0xFFFFFFFF, false);
			}
		}
	}

	/** Visible for the screen's test hooks. */
	void forEachPanelWidget(Consumer<AbstractWidget> action) {
		panelWidgets.forEach(action);
	}
}
