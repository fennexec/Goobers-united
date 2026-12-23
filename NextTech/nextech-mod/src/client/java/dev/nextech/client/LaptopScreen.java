package dev.nextech.client;

import dev.nextech.mod.laptop.AppIcons;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.desktop.WindowManager;
import dev.nextech.mod.sync.LaptopActionPayload;
import dev.nextech.mod.sync.LaptopActionPayload.Action;
import dev.nextech.mod.sync.LaptopAppActionPayload;
import dev.nextech.mod.sync.LaptopAppPayload;
import dev.nextech.mod.sync.LaptopScreenPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The laptop's screen: a small desktop. A desktop with application shortcuts, a taskbar (launcher
 * button, every application with a running marker, hostname, clock and battery), a launcher, and
 * application windows managed by a {@link WindowManager}: open, focus, minimize, restore, close,
 * switch (taskbar, clicking a window behind, Ctrl+Tab), move (drag the title), resize (drag an edge) and
 * maximize (double-click the title). A window cuts off what does not fit into it.
 *
 * <p>Everything here is presentation and input routing. The content of the built-in applications
 * (Status, Network, Messages, Redstone) comes from the server's {@link LaptopScreenPayload}; the
 * server applications' views come from their sessions on the server, one per running window, of
 * which the server sends the focused one's. Every action is a request the server checks. Every
 * window shows its content, but only the focused one's widgets are the screen's, so no other can take input.
 */
public final class LaptopScreen extends Screen {
	static final int W = 416; // fits a 427-wide GUI (GUI scale 2 on 854 px)
	static final int H = 224;
	static final int TASKBAR = 18;
	/**
	 * Room kept on the taskbar's right for the bell, the hostname (a default one in full), the clock and
	 * the battery. Applications past it have no taskbar icon until they run (the launcher and the
	 * desktop list every one): 175 since M11.2 added a seventh app (150 left the default name cut).
	 */
	private static final int TASKBAR_RIGHT = 175;
	/** The same without the hostname: what running applications leave free. */
	private static final int TASKBAR_LEAST = 100;
	static final int TITLE = 13;
	/** How far inside its border a window can be grabbed to resize it. */
	private static final int EDGE = 4;
	private static final int TILE_W = 52;
	private static final int TILE_H = 36;
	private static final int ENTRY_H = 16;
	private static final int ENTRY_W = 124;

	private static final int BEZEL = 0xFF1B1C1F;
	private static final int FRAME = 0xFF34363B;
	static final int DESK_TOP = 0xFF12302A;
	static final int DESK_BOTTOM = 0xFF0A1A17;
	static final int BAR = 0xFF101C17;
	static final int WINDOW = 0xFF0E1712;
	static final int WINDOW_IDLE = 0xFF0B110E;
	static final int TITLE_ON = 0xFF1E4D36;
	static final int TITLE_OFF = 0xFF1C2420;
	static final int BORDER_ON = 0xFF3FAE62;
	static final int BORDER_OFF = 0xFF2B3530;
	static final int TEXT = 0xFFE2E6E3;
	static final int DIM = 0xFF8C948F;
	static final int GREEN = 0xFF55F07A;
	static final int CYAN = 0xFF5AB4FF;
	static final int AMBER = 0xFFFFC044;
	static final int RED = 0xFFFF5A50;

	private final BlockPos pos;
	private LaptopScreenPayload data;
	private final Map<String, WindowContent> contents = new HashMap<>();
	private final Map<String, Pane> panes = new HashMap<>();
	/** Where a maximized window was (empty: at its cascade position). */
	private final Map<String, Optional<WindowManager.Place>> beforeFull = new HashMap<>();
	private @Nullable Drag drag;
	/** The window whose title the last click was on: a second one there maximizes it. */
	private @Nullable String titleClicked;

	/** A window being moved (no edge) or resized. */
	private record Drag(String app, WindowManager.Place from, double x, double y, int left, int right, int bottom) {
	}

	/** What a window's content sees of the screen: its widgets are kept here, and take input only with the focus. */
	private final class Pane implements LaptopHost {
		private final String app;
		private final List<AbstractWidget> widgets = new ArrayList<>();

		private Pane(String app) {
			this.app = app;
		}

		@Override
		public Font font() {
			return font;
		}

		@Override
		public LaptopScreenPayload data() {
			return data;
		}

		@Override
		public boolean focused() {
			return windows.accepts(app);
		}

		@Override
		public void act(LaptopActionPayload payload) {
			LaptopScreen.this.act(payload);
		}

		@Override
		public void sendApp(String to, String action, Map<String, String> fields) {
			LaptopScreen.this.sendApp(to, action, fields);
		}

		@Override
		public <T extends AbstractWidget> T add(T widget) {
			widgets.add(widget);
			return focused() && !overlay() ? addWidget(widget) : widget;
		}

		@Override
		public void remove(AbstractWidget widget) {
			widgets.remove(widget);
			removeWidget(widget);
		}
	}
	private final WindowManager windows = new WindowManager(new WindowManager.Listener() {
		@Override
		public void opened(String app) {
			panes.put(app, new Pane(app));
			contents.put(app, create(app));
			if (!local(app)) {
				sendApp(app, LaptopAppActionPayload.OPEN, Map.of());
				justOpened = app;
			}
		}

		@Override
		public void closed(String app) {
			WindowContent content = contents.remove(app);
			if (content != null) {
				content.dispose();
				panes.remove(app);
				beforeFull.remove(app);
			}
			if (!local(app) && !closingAll) {
				sendApp(app, LaptopAppActionPayload.CLOSE, Map.of());
			}
			dirty = true;
		}

		@Override
		public void focused(@Nullable String app) {
			if (!closingAll) {
				if (app != null && !local(app)) {
					if (!app.equals(justOpened)) {
						sendApp(app, LaptopAppActionPayload.FOCUS, Map.of());
					}
				} else {
					sendApp("", LaptopAppActionPayload.BLUR, Map.of());
				}
			}
			justOpened = null;
			dirty = true;
			notes.focused(app);
		}
	});
	private final NotificationCenter notes = new NotificationCenter(new NotificationCenter.Desk() {
		@Override
		public Font font() {
			return font;
		}

		@Override
		public LaptopScreenPayload data() {
			return data;
		}

		@Override
		public void act(LaptopActionPayload payload) {
			LaptopScreen.this.act(payload);
		}

		@Override
		public boolean open(String app, String target) {
			if (entry(app).isEmpty()) {
				return false;
			}
			launch(app);
			if (!target.isEmpty() && contents.get(app) instanceof MessagesWindow m) {
				m.open(target);
			}
			if (!target.isEmpty() && contents.get(app) instanceof FilesWindow f) {
				f.open(target);
			}
			return true;
		}

		@Override
		public Optional<DesktopEntry> entry(String app) {
			return LaptopScreen.this.entry(app);
		}

		@Override
		public Optional<String> focusedApp() {
			return windows.focused();
		}

		@Override
		public <T extends AbstractWidget> T addWidget(T widget) {
			return LaptopScreen.this.addWidget(widget);
		}

		@Override
		public <T extends AbstractWidget> T addRenderable(T widget) {
			return addRenderableWidget(widget);
		}

		@Override
		public void changed() {
			if (notes != null && notes.isOpen()) {
				launcherOpen = false;
			}
			dirty = true;
		}
	});
	private List<DesktopEntry> entries = List.of();
	private @Nullable String justOpened;
	private boolean closingAll;
	private boolean launcherOpen;
	private boolean dirty;
	private int ticks;
	private boolean shuttingDown;
	private int left;
	private int top;
	private Rect desk = new Rect(0, 0, 0, 0);
	private Rect bar = new Rect(0, 0, 0, 0);
	private Rect launcher = new Rect(0, 0, 0, 0);
	private final List<ShellButton> launcherWidgets = new ArrayList<>();
	private @Nullable ShellButton start;
	private int taskbarEnd;

	/** The layout the server has (what the lid shows to others). */
	private String sentDesk;
	/** Windows to put back when the screen is first shown (windows need its font); "" when done. */
	private String toRestore;

	/**
	 * @param data the snapshot
	 * @param desk the windows left open on the laptop ({@link WindowManager#layout()})
	 */
	LaptopScreen(LaptopScreenPayload data, String desk) {
		super(Component.translatable("block.nextech.laptop"));
		this.pos = data.pos();
		this.data = data;
		this.entries = entries(data);
		notes.snapshot(data); // marks what exists now as seen: no toasts for it
		this.sentDesk = desk;
		this.toRestore = data.on() ? desk : "";
	}

	/**
	 * Shows this screen again after it was closed: the same windows, texts and pages.
	 *
	 * @param next the laptop's snapshot now
	 */
	void resume(LaptopScreenPayload next) {
		update(next);
		String app = openApp();
		if (app != null) {
			sendApp(app, LaptopAppActionPayload.FOCUS, Map.of()); // the server kept its page, or starts it afresh
		}
		ticks = 14;
		dirty = true;
	}

	private void sendDesk() {
		String now = windows.layout();
		if (!now.equals(sentDesk) && data.on()) {
			sentDesk = now;
			act(new LaptopActionPayload(pos, Action.DESK, Optional.empty(), 0, now));
		}
	}

	/** @return where the desktop is in the GUI: x, y, width, height */
	int[] deskArea() {
		return new int[] {left + 4, top + 4, W - 8, H - 8};
	}

	// ---- state the tests read ----

	/** @return the snapshot shown now */
	public LaptopScreenPayload data() {
		return data;
	}

	/** @return the window model (tests) */
	public WindowManager windows() {
		return windows;
	}

	/** @return whether the launcher is open (tests) */
	public boolean launcherOpen() {
		return launcherOpen;
	}

	/** @return the focused window's server app id, or null (none, or a built-in one has the focus) */
	public @Nullable String openApp() {
		return windows.focused().filter(a -> !local(a)).orElse(null);
	}

	/** @return the focused server app window's last view, or null (tests) */
	public @Nullable AppView appView() {
		String app = openApp();
		return app != null && contents.get(app) instanceof AppWindow w ? w.view() : null;
	}

	/**
	 * The last view a running server app window received, focused or not (tests).
	 *
	 * @param app the app's id
	 * @return its view, if its window runs and has one
	 */
	public Optional<AppView> appView(String app) {
		return contents.get(app) instanceof AppWindow w ? Optional.ofNullable(w.view()) : Optional.empty();
	}

	/**
	 * The desktop id of an application by its name, such as {@code local:status} for "Status" (tests).
	 *
	 * @param title the name
	 * @return its id
	 */
	public Optional<String> appId(String title) {
		return entries.stream().filter(e -> e.title().equals(title)).map(DesktopEntry::id).findFirst();
	}

	/**
	 * A visible desktop button, for tests that click it with real input.
	 *
	 * @param kind  {@code desktop} (shortcut), {@code launcher} (entry), {@code taskbar} (application
	 *              icon), {@code start} (the launcher button), {@code minimize} or {@code close} (the
	 *              focused window's controls), {@code notifications} (the bell), {@code note} or
	 *              {@code note-dismiss} (a notification center row by title)
	 * @param label the application's name (ignored for the window controls)
	 * @return the button, if shown
	 */
	public Optional<AbstractWidget> shellButton(String kind, String label) {
		if (kind.equals("notifications") || kind.startsWith("note")) {
			return notificationButton(kind, label);
		}
		ShellButton.Style style = switch (kind) {
			case "desktop" -> ShellButton.Style.DESKTOP;
			case "launcher" -> ShellButton.Style.LAUNCHER;
			case "taskbar" -> ShellButton.Style.TASKBAR;
			case "minimize" -> ShellButton.Style.CONTROL;
			case "close" -> ShellButton.Style.CLOSE;
			case "start" -> ShellButton.Style.START;
			default -> throw new IllegalArgumentException(kind);
		};
		boolean control = style == ShellButton.Style.CONTROL || style == ShellButton.Style.CLOSE || style == ShellButton.Style.START;
		return children().stream().filter(c -> c instanceof ShellButton b && b.visible && b.style() == style
				&& (control || b.getMessage().getString().equals(label)) && !isPanelWidget(b)).map(c -> (AbstractWidget) c).findFirst();
	}

	private Optional<AbstractWidget> notificationButton(String kind, String label) {
		if (kind.equals("notifications")) {
			return Optional.ofNullable(notes.bell()).filter(b -> b.visible).map(b -> b);
		}
		List<AbstractWidget> panel = new ArrayList<>();
		notes.forEachPanelWidget(panel::add);
		for (int i = 0; i < panel.size(); i++) {
			if (panel.get(i) instanceof NotificationCenter.NoteButton n && n.getMessage().getString().equals(label)) {
				// a row's dismiss button is added just before it
				return Optional.of(kind.equals("note") ? panel.get(i) : panel.get(i - 1));
			}
		}
		return Optional.empty();
	}

	private boolean isPanelWidget(AbstractWidget w) {
		boolean[] found = {false};
		notes.forEachPanelWidget(p -> found[0] |= p == w);
		return found[0];
	}

	/**
	 * Where a window is drawn (tests click a window behind the focused one).
	 *
	 * @param app the application's id
	 * @return {x0, y0, x1, y1} in GUI pixels, if its window is shown
	 */
	public Optional<int[]> windowBounds(String app) {
		return windows.window(app).filter(w -> w.state() == WindowManager.State.NORMAL).map(this::window)
				.map(r -> new int[] {r.x0(), r.y0(), r.x1(), r.y1()});
	}

	/** @return the conversation the Messages window shows, or "" */
	public String chatSelection() {
		return contents.get("local:messages") instanceof MessagesWindow m ? m.selection() : "";
	}

	/** @return this player's notifications as the server sent them, newest first (tests) */
	public List<LaptopScreenPayload.Note> notifications() {
		return data.notes();
	}

	/** @return each desktop entry's sprite icon id, or "item"/"letter" when it has none, in desktop order (tests) */
	public List<String> iconSprites() {
		return entries.stream().map(e -> e.sprite() != null ? e.sprite().toString() : e.item() != null ? "item" : "letter").toList();
	}

	/** @return the titles of the toasts shown, oldest first (tests) */
	public List<String> toastTitles() {
		return notes.toasts().stream().map(LaptopScreenPayload.Note::title).toList();
	}

	/** @return whether the notification center is open (tests) */
	public boolean notificationsOpen() {
		return notes.isOpen();
	}

	/**
	 * Where a toast is drawn (tests click it with real input).
	 *
	 * @param title its title
	 * @return {x0, y0, x1, y1}, if shown
	 */
	public Optional<int[]> toastBounds(String title) {
		return notes.toastBounds(title);
	}

	/**
	 * Whether a widget is one of the desktop's own (shortcut, taskbar icon, launcher, bell,
	 * notification row, window control) rather than an application's. Tests that click an
	 * application's button by its label skip these: an icon carries its application's name, which
	 * an application's button may share ("Settings").
	 *
	 * @param widget a child of this screen
	 * @return whether it belongs to the desktop
	 */
	public static boolean isShellWidget(Object widget) {
		return widget instanceof ShellButton || widget instanceof NotificationCenter.BellButton || widget instanceof NotificationCenter.NoteButton;
	}

	/** @return the laptop this screen shows */
	BlockPos pos() {
		return pos;
	}

	// ---- server data ----

	/**
	 * Shows a newer snapshot.
	 *
	 * @param next the snapshot
	 */
	void update(LaptopScreenPayload next) {
		boolean wasOn = data.on();
		boolean appsChanged = !next.apps().equals(data.apps());
		this.data = next;
		if (wasOn && !next.on()) {
			closeAll(); // the server dropped the sessions too
			launcherOpen = false;
			if (shuttingDown) {
				onClose(); // the player shut it down here: show the lid closing
				return;
			}
		}
		if (wasOn != next.on()) {
			dirty = true;
		}
		if (appsChanged) {
			List<DesktopEntry> nextEntries = entries(next);
			entries = nextEntries;
			windows.retain(app -> nextEntries.stream().anyMatch(e -> e.id().equals(app)));
			dirty = true;
		}
		notes.snapshot(next);
		if (!dirty) {
			shown().forEach(app -> contents.get(app).refresh());
		}
	}

	/**
	 * Shows an app's view from the server (kept by its window even if it lost the focus meanwhile).
	 *
	 * @param payload the view
	 */
	void showApp(LaptopAppPayload payload) {
		if (contents.get(payload.app()) instanceof AppWindow w) {
			w.show(payload.view());
		}
	}

	private static List<DesktopEntry> entries(LaptopScreenPayload data) {
		return entries(data.apps());
	}

	static List<DesktopEntry> entries(List<LaptopScreenPayload.App> apps) {
		List<DesktopEntry> out = new ArrayList<>();
		out.add(DesktopEntry.local("status", "Status", AppIcons.STATUS));
		out.add(DesktopEntry.local("network", "Network", AppIcons.NETWORK));
		out.add(DesktopEntry.local("messages", "Messages", AppIcons.MESSAGES));
		out.add(DesktopEntry.local("files", "Files", AppIcons.FILES));
		out.add(DesktopEntry.local("redstone", "Redstone", AppIcons.REDSTONE));
		for (LaptopScreenPayload.App app : apps) {
			if (!app.id().startsWith(DesktopEntry.LOCAL)) {
				out.add(DesktopEntry.server(app.id(), app.title(), app.icon()));
			}
		}
		return List.copyOf(out);
	}

	private static boolean local(String app) {
		return app.startsWith(DesktopEntry.LOCAL);
	}

	private WindowContent create(String app) {
		Pane pane = panes.get(app);
		return switch (app) {
			case "local:status" -> new StatusWindow(pane);
			case "local:network" -> new NetworkWindow(pane);
			case "local:messages" -> new MessagesWindow(pane);
			case "local:files" -> new FilesWindow(pane);
			case "local:redstone" -> new RedstoneWindow(pane);
			default -> new AppWindow(pane, app);
		};
	}

	private Optional<DesktopEntry> entry(String app) {
		return entries.stream().filter(e -> e.id().equals(app)).findFirst();
	}

	private void closeAll() {
		closingAll = true;
		try {
			windows.closeAll();
		} finally {
			closingAll = false;
		}
		sendApp("", LaptopAppActionPayload.CLOSE_ALL, Map.of());
	}

	// ---- requests ----

	private void act(LaptopActionPayload payload) {
		if (ClientPlayNetworking.canSend(LaptopActionPayload.TYPE)) {
			ClientPlayNetworking.send(payload);
		}
	}

	private void sendApp(String app, String action, Map<String, String> fields) {
		if (ClientPlayNetworking.canSend(LaptopAppActionPayload.TYPE)) {
			ClientPlayNetworking.send(new LaptopAppActionPayload(pos, app, action, fields));
		}
	}

	// ---- window operations (every one rebuilds the widgets before the next frame) ----

	private void launch(String app) {
		launcherOpen = false;
		notes.setOpen(false);
		windows.open(app);
		dirty = true;
	}

	/** @return whether a panel (launcher or notification center) covers the windows */
	private boolean overlay() {
		return launcherOpen || notes.isOpen();
	}

	private void toggleLauncher() {
		launcherOpen = !launcherOpen;
		if (launcherOpen) {
			notes.setOpen(false);
		}
		dirty = true;
	}

	// ---- layout ----

	private Rect window(WindowManager.Window w) {
		WindowManager.Place p = w.place();
		return new Rect(desk.x0() + p.x(), desk.y0() + p.y(), desk.x0() + p.x() + p.w(), desk.y0() + p.y() + p.h());
	}

	/** @return the applications whose window is on the desktop, the focused one first */
	private List<String> shown() {
		List<String> out = new ArrayList<>();
		windows.focused().ifPresent(out::add);
		windows.stack().stream().filter(w -> w.state() == WindowManager.State.NORMAL && !out.contains(w.app())).forEach(w -> out.add(w.app()));
		return out;
	}

	/** Fills the desktop with a window, or puts it back where it was. */
	private void maximize(String app) {
		windows.window(app).ifPresent(w -> {
			if (WindowManager.Place.FULL.equals(w.moved())) {
				windows.place(app, beforeFull.getOrDefault(app, Optional.empty()).orElse(null));
			} else {
				beforeFull.put(app, Optional.ofNullable(w.moved()));
				windows.place(app, WindowManager.Place.FULL);
			}
			dirty = true;
		});
	}

	private static Rect content(Rect window) {
		return new Rect(window.x0() + 6, window.y0() + TITLE + 3, window.x1() - 6, window.y1() - 4);
	}

	/** Where a window's content is laid out: a built-in one keeps room for its parts, and a smaller window cuts them off. */
	private Rect layout(WindowManager.Window w) {
		Rect r = content(window(w));
		return local(w.app()) ? new Rect(r.x0(), r.y0(), Math.max(r.x1(), r.x0() + 270), Math.max(r.y1(), r.y0() + 112)) : r;
	}

	private boolean desktopShown() {
		return windows.stack().stream().allMatch(w -> w.state() == WindowManager.State.MINIMIZED);
	}

	private ShellButton.Mark mark(String app) {
		if (windows.accepts(app)) {
			return ShellButton.Mark.FOCUSED;
		}
		if (!windows.running(app)) {
			return ShellButton.Mark.NONE;
		}
		return windows.minimized(app) ? ShellButton.Mark.MINIMIZED : ShellButton.Mark.RUNNING;
	}

	@Override
	protected void init() {
		if (!toRestore.isEmpty()) {
			String desk = toRestore;
			toRestore = "";
			windows.restore(desk, app -> entry(app).isPresent());
			ticks = 14; // the focused window's content comes with the first refresh: ask soon
		}
		dirty = false;
		left = (width - W) / 2;
		top = (height - H) / 2;
		desk = new Rect(left + 4, top + 4, left + W - 4, top + H - 4 - TASKBAR);
		bar = new Rect(left + 4, top + H - 4 - TASKBAR, left + W - 4, top + H - 4);
		launcherWidgets.clear();
		start = null;
		contents.values().forEach(WindowContent::detach);
		panes.values().forEach(p -> p.widgets.clear());
		if (!data.on()) {
			return;
		}
		// The focused window first: its buttons win over shell buttons with the same label.
		Optional<WindowManager.Window> focused = windows.focused().flatMap(windows::window);
		if (focused.isPresent()) {
			String app = focused.get().app();
			Rect r = window(focused.get());
			show(focused.get());
			addRenderableWidget(new ShellButton(r.x1() - 42, r.y0() + 1, 13, TITLE - 2, "_", b -> {
				windows.minimize(app);
				dirty = true;
			}, ShellButton.Style.CONTROL, null, () -> ShellButton.Mark.NONE));
			addRenderableWidget(new ShellButton(r.x1() - 28, r.y0() + 1, 13, TITLE - 2, "□", b -> maximize(app),
					ShellButton.Style.CONTROL, null, () -> ShellButton.Mark.NONE));
			addRenderableWidget(new ShellButton(r.x1() - 14, r.y0() + 1, 13, TITLE - 2, "×", b -> {
				windows.close(app);
				dirty = true;
			}, ShellButton.Style.CLOSE, null, () -> ShellButton.Mark.NONE));
		}
		for (WindowManager.Window w : windows.stack()) {
			if (w.state() == WindowManager.State.NORMAL && !windows.accepts(w.app())) {
				show(w);
			}
		}
		// Desktop shortcuts, column by column, when no window covers the desktop
		if (desktopShown() && !overlay()) {
			int rows = Math.max(1, (desk.height() - 8) / TILE_H);
			for (int i = 0; i < entries.size(); i++) {
				DesktopEntry e = entries.get(i);
				int x = desk.x0() + 6 + (i / rows) * (TILE_W + 4);
				int y = desk.y0() + 6 + (i % rows) * TILE_H;
				addRenderableWidget(new ShellButton(x, y, TILE_W, TILE_H - 2, e.title(), b -> launch(e.id()), ShellButton.Style.DESKTOP, e,
						() -> ShellButton.Mark.NONE));
			}
		}
		// Taskbar: launcher button, then every application
		// a glyph-only launcher button (its label stays "Apps", for narration and the tooltip)
		start = addRenderableWidget(new ShellButton(bar.x0() + 2, bar.y0() + 1, 18, TASKBAR - 2, "Apps", b -> toggleLauncher(),
				ShellButton.Style.START, null, () -> launcherOpen ? ShellButton.Mark.FOCUSED : ShellButton.Mark.NONE));
		start.setTooltip(Tooltip.create(Component.literal("Apps")));
		int x = bar.x0() + 22;
		for (DesktopEntry e : entries) {
			if (x + 19 > bar.x1() - (windows.running(e.id()) ? TASKBAR_LEAST : TASKBAR_RIGHT)) {
				continue; // no room left (the launcher lists and marks every application); running ones may use the hostname's
			}
			ShellButton b = addRenderableWidget(new ShellButton(x, bar.y0() + 1, 18, TASKBAR - 2, e.title(), btn -> {
				launcherOpen = false;
				windows.taskbar(e.id());
				dirty = true;
			}, ShellButton.Style.TASKBAR, e, () -> mark(e.id())));
			b.setTooltip(Tooltip.create(Component.literal(e.title())));
			x += 19;
		}
		taskbarEnd = notes.init(x + 1, bar, desk);
		// Launcher: entries in columns above the taskbar, then its footer (drawn over the windows: see render)
		if (launcherOpen) {
			int rowsFit = Math.max(1, (desk.height() - 16 - 24) / ENTRY_H);
			int columns = (entries.size() + rowsFit - 1) / rowsFit;
			int rows = Math.min(entries.size(), rowsFit);
			int entryWidth = Math.min(ENTRY_W, (desk.width() - 12) / Math.max(1, columns)); // many apps: narrower columns
			int lw = 8 + Math.max(1, columns) * entryWidth;
			int lh = 16 + rows * ENTRY_H + 24;
			launcher = new Rect(desk.x0() + 2, desk.y1() - lh, desk.x0() + 2 + lw, desk.y1());
			for (int i = 0; i < entries.size(); i++) {
				DesktopEntry e = entries.get(i);
				int ex = launcher.x0() + 4 + (i / rowsFit) * entryWidth;
				int ey = launcher.y0() + 16 + (i % rowsFit) * ENTRY_H;
				launcherWidgets.add(addWidget(new ShellButton(ex, ey, entryWidth - 2, ENTRY_H, e.title(), b -> launch(e.id()),
						ShellButton.Style.LAUNCHER, e, () -> mark(e.id()))));
			}
			int fy = launcher.y1() - 20;
			launcherWidgets.add(addWidget(new ShellButton(launcher.x0() + 4, fy, 80, 16, "Show desktop", b -> {
				launcherOpen = false;
				windows.showDesktop();
				dirty = true;
			}, ShellButton.Style.FLAT, null, () -> ShellButton.Mark.NONE)));
			launcherWidgets.add(addWidget(new ShellButton(launcher.x1() - 64, fy, 60, 16, "Shut down", b -> {
				launcherOpen = false;
				dirty = true;
				shuttingDown = true;
				act(LaptopActionPayload.of(pos, Action.SHUT_DOWN));
			}, ShellButton.Style.FLAT, null, () -> ShellButton.Mark.NONE)));
		}
	}

	private void show(WindowManager.Window w) {
		WindowContent content = contents.get(w.app());
		if (content != null) {
			content.init(layout(w));
			content.refresh();
		}
	}

	// ---- input ----

	/** A widget that its window cuts off gets no clicks there. */
	@Override
	public Optional<net.minecraft.client.gui.components.events.GuiEventListener> getChildAt(double x, double y) {
		Optional<WindowManager.Window> w = windows.focused().flatMap(windows::window);
		Pane pane = w.map(f -> panes.get(f.app())).orElse(null);
		if (pane == null || content(window(w.get())).grow(1).contains(x, y)) {
			return super.getChildAt(x, y);
		}
		for (net.minecraft.client.gui.components.events.GuiEventListener c : children()) {
			if (c.isMouseOver(x, y) && !(c instanceof AbstractWidget a && pane.widgets.contains(a))) {
				return Optional.of(c);
			}
		}
		return Optional.empty();
	}

	/** Starts moving or resizing the window under the mouse, if it is on its title or an edge. */
	private boolean grab(MouseButtonEvent event, boolean doubleClick) {
		Optional<WindowManager.Window> w = windowAt(event.x(), event.y()).flatMap(windows::window);
		if (w.isEmpty() || event.button() != 0) {
			return false;
		}
		Rect r = window(w.get());
		int left = event.x() < r.x0() + EDGE ? 1 : 0;
		int right = event.x() >= r.x1() - EDGE ? 1 : 0;
		int bottom = event.y() >= r.y1() - EDGE ? 1 : 0;
		boolean title = event.y() < r.y0() + TITLE;
		if (left + right + bottom == 0 && !title) {
			return false;
		}
		if (doubleClick && title && w.get().app().equals(titleClicked)) {
			titleClicked = null;
			maximize(w.get().app());
			return true;
		}
		titleClicked = title ? w.get().app() : null;
		drag = new Drag(w.get().app(), w.get().place(), event.x(), event.y(), left, right, bottom);
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (drag == null) {
			return super.mouseDragged(event, dx, dy);
		}
		int mx = (int) Math.round(event.x() - drag.x());
		int my = (int) Math.round(event.y() - drag.y());
		WindowManager.Place p = drag.from();
		WindowManager.Place next;
		if (drag.left() + drag.right() + drag.bottom() == 0) {
			next = new WindowManager.Place(p.x() + mx, p.y() + my, p.w(), p.h());
		} else {
			// the edges that are not dragged stay where they are
			int x0 = drag.left() == 0 ? p.x() : Math.clamp(p.x() + mx, 0, p.x() + p.w() - WindowManager.MIN_W);
			int x1 = drag.right() == 0 ? p.x() + p.w() : Math.clamp(p.x() + p.w() + mx, Math.min(WindowManager.DESK_W, p.x() + WindowManager.MIN_W), WindowManager.DESK_W);
			int y1 = drag.bottom() == 0 ? p.y() + p.h() : Math.clamp(p.y() + p.h() + my, Math.min(WindowManager.DESK_H, p.y() + WindowManager.MIN_H), WindowManager.DESK_H);
			next = new WindowManager.Place(x0, p.y(), x1 - x0, y1 - p.y());
		}
		if ((mx != 0 || my != 0 || !windows.window(drag.app()).map(w -> w.place().equals(p)).orElse(true)) && windows.place(drag.app(), next)) {
			dirty = true;
		}
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (drag != null) {
			drag = null;
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		String title = titleClicked;
		titleClicked = null;
		if (notes.isOpen() && !notes.panel().contains(event.x(), event.y())
				&& (notes.bell() == null || !notes.bell().isMouseOver(event.x(), event.y()))) {
			notes.setOpen(false); // a click outside closes the notification center and does nothing else
			return true;
		}
		if (launcherOpen && !launcher.contains(event.x(), event.y()) && (start == null || !start.isMouseOver(event.x(), event.y()))) {
			launcherOpen = false; // a click outside closes the launcher and does nothing else
			dirty = true;
			return true;
		}
		if (!overlay() && data.on() && notes.clickToast(event.x(), event.y())) {
			return true; // toasts lie over the windows
		}
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		if (!overlay()) {
			titleClicked = title;
			Optional<String> hit = windowAt(event.x(), event.y());
			if (hit.isPresent() && !windows.accepts(hit.get())) {
				windows.focus(hit.get()); // a click on a window behind brings it to the front
				dirty = true;
				grab(event, doubleClick);
				return true;
			}
			return hit.isPresent() && grab(event, doubleClick);
		}
		return false;
	}

	/** The topmost shown window under a point. */
	private Optional<String> windowAt(double x, double y) {
		List<WindowManager.Window> stack = windows.stack();
		for (int i = stack.size() - 1; i >= 0; i--) {
			WindowManager.Window w = stack.get(i);
			if (w.state() == WindowManager.State.NORMAL && window(w).contains(x, y)) {
				return Optional.of(w.app());
			}
		}
		return Optional.empty();
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (notes.scroll(mouseX, mouseY, scrollY)) {
			return true;
		}
		Optional<String> focused = windows.focused();
		if (!overlay() && focused.isPresent() && windowAt(mouseX, mouseY).equals(focused)) {
			WindowContent content = contents.get(focused.get());
			if (content != null && content.scroll(scrollY)) {
				return true;
			}
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (data.on() && event.key() == GLFW.GLFW_KEY_TAB && (event.hasControlDown() || minecraft != null && minecraft.hasControlDown())) {
			launcherOpen = false;
			windows.cycle();
			dirty = true;
			return true;
		}
		if (event.isEscape() && overlay()) {
			launcherOpen = false;
			notes.setOpen(false);
			dirty = true;
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void removed() {
		// The windows stay: the laptop is still on. The server keeps this player's app pages while they are near.
		sendDesk();
		sendApp("", LaptopAppActionPayload.BLUR, Map.of());
		LaptopScreens.closed(this);
		if (pos.equals(LaptopActionPayload.HELD) && data.on()) {
			act(new LaptopActionPayload(pos, Action.FOLD, Optional.empty(), 0, ""));
		}
		notes.clear();
		launcherOpen = false;
		super.removed();
	}

	@Override
	public void tick() {
		super.tick();
		if (minecraft == null || minecraft.player == null || !pos.equals(LaptopActionPayload.HELD)
				&& minecraft.player.distanceToSqr(Vec3.atCenterOf(pos)) > 8.5 * 8.5) {
			onClose();
			return;
		}
		notes.tick();
		if (dirty) {
			rebuildWidgets();
		}
		if (ticks % 5 == 0) {
			sendDesk();
		}
		if (++ticks % 20 == 0) {
			// the refresh names the conversation the Messages window shows: the server sends its messages
			act(new LaptopActionPayload(pos, Action.REFRESH, Optional.empty(), 0, chatSelection()));
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	// ---- drawing ----

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
		super.renderBackground(g, mouseX, mouseY, partial);
		g.fill(left - 4, top - 4, left + W + 4, top + H + 4, FRAME);
		g.fill(left, top, left + W, top + H, BEZEL);
		g.fill(left + 4, top + 4, left + W - 4, top + H - 4, data.on() ? DESK_BOTTOM : 0xFF050605);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
		if (dirty) {
			rebuildWidgets();
		}
		if (!data.on()) {
			drawOff(g);
			super.render(g, mouseX, mouseY, partial);
			return;
		}
		g.fillGradient(desk.x0(), desk.y0(), desk.x1(), desk.y1(), DESK_TOP, DESK_BOTTOM);
		String mark = "NexTech OS";
		g.drawString(font, mark, desk.x1() - font.width(mark) - 6, desk.y1() - 12, 0xFF2E5A4A, false);
		// Windows behind, bottom to top, then the focused one over them
		Optional<String> focused = windows.focused();
		for (WindowManager.Window w : windows.stack()) {
			if (w.state() == WindowManager.State.NORMAL && !focused.equals(Optional.of(w.app()))) {
				g.nextStratum();
				drawWindow(g, w, false, mouseX, mouseY, partial);
			}
		}
		if (focused.isPresent()) {
			g.nextStratum();
			windows.window(focused.get()).ifPresent(w -> drawWindow(g, w, true, mouseX, mouseY, partial));
		}
		drawTaskbar(g);
		super.render(g, mouseX, mouseY, partial);
		g.nextStratum();
		if (!overlay()) {
			notes.renderToasts(g);
		}
		if (launcherOpen) {
			drawLauncher(g, mouseX, mouseY, partial);
		}
		notes.renderPanel(g, mouseX, mouseY, partial);
	}

	private void drawWindow(GuiGraphics g, WindowManager.Window w, boolean active, int mouseX, int mouseY, float partial) {
		Rect r = window(w);
		DesktopEntry e = entry(w.app()).orElse(null);
		WindowContent content = contents.get(w.app());
		g.fill(r.x0(), r.y0(), r.x1(), r.y1(), active ? BORDER_ON : BORDER_OFF);
		g.fill(r.x0() + 1, r.y0() + 1, r.x1() - 1, r.y1() - 1, active ? WINDOW : WINDOW_IDLE);
		g.fill(r.x0() + 1, r.y0() + 1, r.x1() - 1, r.y0() + TITLE, active ? TITLE_ON : TITLE_OFF);
		String title = content != null && content.title() != null ? content.title() : e != null ? e.title() : w.app();
		int tx = r.x0() + 5;
		if (e != null) {
			g.pose().pushMatrix();
			g.pose().translate(r.x0() + 3, r.y0() + 2);
			g.pose().scale(0.625f, 0.625f);
			e.drawIcon(g, font, 0, 0);
			g.pose().popMatrix();
			tx = r.x0() + 16;
		}
		g.drawString(font, font.plainSubstrByWidth(title, r.width() - 62), tx, r.y0() + 3, active ? TEXT : DIM, false);
		if (!active) {
			g.drawString(font, "_", r.x1() - 38, r.y0() + 3, DIM, false);
			g.drawString(font, "□", r.x1() - 25, r.y0() + 3, DIM, false);
			g.drawString(font, "×", r.x1() - 10, r.y0() + 3, DIM, false);
		}
		Pane pane = panes.get(w.app());
		if (content == null || pane == null) {
			return;
		}
		Rect area = content(r).grow(1);
		g.enableScissor(area.x0(), r.y0() + TITLE, area.x1(), area.y1());
		content.render(g, layout(w));
		boolean live = active && !overlay() && area.contains(mouseX, mouseY);
		for (AbstractWidget widget : List.copyOf(pane.widgets)) {
			widget.render(g, live ? mouseX : -1, live ? mouseY : -1, partial);
		}
		g.disableScissor();
		g.fill(r.x1() - 5, r.y1() - 2, r.x1() - 1, r.y1() - 1, active ? BORDER_ON : BORDER_OFF); // the corner to drag
		g.fill(r.x1() - 2, r.y1() - 5, r.x1() - 1, r.y1() - 1, active ? BORDER_ON : BORDER_OFF);
	}

	/**
	 * Where the taskbar's right side goes: battery (icon and percent), clock, and the hostname in the
	 * room left between the notification bell and the clock, shortened with "…" when it does not fit.
	 *
	 * @param name    the hostname shown (maybe shortened)
	 * @param nameX0  its left edge
	 * @param nameX1  its right edge
	 * @param clockX  the clock's left edge
	 * @param batteryX the battery percent's left edge
	 * @param iconsEnd the right edge of the application icons and the bell
	 */
	public record TaskbarLayout(String name, int nameX0, int nameX1, int clockX, int batteryX, int iconsEnd) {
	}

	/** @return the taskbar's right side as drawn now (tests check it never overlaps) */
	public TaskbarLayout taskbarLayout() {
		int right = bar.x1() - 4;
		String battery = batteryText();
		int batteryX = right - 14 - font.width(battery);
		String clock = clock();
		int clockX = batteryX - 7 - font.width(clock);
		int nameRight = clockX - 7;
		int nameLeft = taskbarEnd + 5;
		String name = ellipsize(data.hostname(), nameRight - nameLeft);
		int nameX0 = nameRight - font.width(name);
		return new TaskbarLayout(name, name.isEmpty() ? nameRight : nameX0, nameRight, clockX, batteryX, taskbarEnd);
	}

	private String ellipsize(String text, int width) {
		if (width <= font.width("…")) {
			return "";
		}
		if (font.width(text) <= width) {
			return text;
		}
		String cut = font.plainSubstrByWidth(text, width - font.width("…"));
		return cut + "…";
	}

	private String batteryText() {
		return (data.gridIn() >= data.draw() && data.gridIn() > 0 ? "⚡" : "") + percent(data) + "%";
	}

	private void drawTaskbar(GuiGraphics g) {
		g.fill(bar.x0(), bar.y0(), bar.x1(), bar.y1(), BAR);
		g.fill(bar.x0(), bar.y0(), bar.x1(), bar.y0() + 1, 0xFF2B4A3C);
		TaskbarLayout layout = taskbarLayout();
		int color = batteryColor(data);
		// battery: percent, then a small battery
		g.drawString(font, batteryText(), layout.batteryX(), bar.y0() + 5, color, false);
		int bx = bar.x1() - 4 - 12;
		int by = bar.y0() + 6;
		g.fill(bx, by, bx + 10, by + 7, DIM);
		g.fill(bx + 10, by + 2, bx + 11, by + 5, DIM);
		g.fill(bx + 1, by + 1, bx + 9, by + 6, 0xFF000000);
		g.fill(bx + 1, by + 1, bx + 1 + (int) (8L * percent(data) / 100), by + 6, color);
		g.drawString(font, clock(), layout.clockX(), bar.y0() + 5, TEXT, false);
		if (!layout.name().isEmpty()) {
			g.drawString(font, layout.name(), layout.nameX0(), bar.y0() + 5, GREEN, false);
		}
	}

	private String clock() {
		return minecraft == null || minecraft.level == null ? "--:--" : clock(minecraft.level.getDayTime());
	}

	static String clock(long dayTime) {
		long t = Math.floorMod(dayTime + 6000, 24000);
		return String.format(java.util.Locale.ROOT, "%02d:%02d", t / 1000, t % 1000 * 60 / 1000);
	}

	private void drawLauncher(GuiGraphics g, int mouseX, int mouseY, float partial) {
		Rect r = launcher;
		g.fill(r.x0(), r.y0(), r.x1(), r.y1(), BORDER_ON);
		g.fill(r.x0() + 1, r.y0() + 1, r.x1() - 1, r.y1() - 1, 0xF0101A15);
		g.drawString(font, "Applications", r.x0() + 6, r.y0() + 5, DIM, false);
		g.fill(r.x0() + 1, r.y1() - 24, r.x1() - 1, r.y1() - 23, 0xFF2B4A3C);
		for (ShellButton b : launcherWidgets) {
			b.render(g, mouseX, mouseY, partial);
		}
	}

	private void drawOff(GuiGraphics g) {
		int cx = left + W / 2;
		int cy = top + H / 2;
		g.drawCenteredString(font, "The laptop is off", cx, cy - 20, DIM);
		g.drawCenteredString(font, "Battery " + percent(data) + "%" + (data.gridIn() > 0 ? ", charging" : ""), cx, cy - 6,
				data.stored() > 0 || data.gridIn() > 0 ? TEXT : RED);
		g.drawCenteredString(font, "Use the laptop to start it again", cx, cy + 8, DIM);
		if (!data.log().isEmpty()) {
			g.drawCenteredString(font, data.log().getLast(), cx, cy + 26, AMBER);
		}
	}

	// ---- shared helpers ----

	static boolean isDown(String connection) {
		return connection.startsWith("not") || connection.endsWith("no power") || connection.endsWith("offline") || connection.endsWith("unloaded");
	}

	static int percent(LaptopScreenPayload data) {
		return data.capacity() <= 0 ? 0 : (int) (data.stored() * 100 / data.capacity());
	}

	static int batteryColor(LaptopScreenPayload data) {
		int p = percent(data);
		return p > 50 ? GREEN : p > 20 ? AMBER : RED;
	}
}
