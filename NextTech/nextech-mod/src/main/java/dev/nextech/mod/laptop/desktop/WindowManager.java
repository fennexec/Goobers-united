package dev.nextech.mod.laptop.desktop;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * The laptop desktop's window model: which applications run in a window, their stacking order,
 * which one is minimized and which one has the focus. Pure state with no Minecraft types, so it is
 * unit tested on its own; the client's laptop screen owns one per open screen and draws it. Its
 * {@link #layout()} is a short text the laptop keeps while it is on, so {@link #restore} can put the
 * same windows back.
 *
 * <p>Rules: at most one window per application; the focused window is always a running, not
 * minimized one (or there is none and the desktop has the focus); only the focused window takes
 * input ({@link #accepts}). The listener hears about every window that opens and closes and every
 * change of focus, so the owner can start and end the application's session.
 */
public final class WindowManager {
	/** How many cascade positions windows cycle through. */
	public static final int SLOTS = 3;

	/** The desktop's size, GUI pixels: places are inside it. */
	public static final int DESK_W = 408;
	/** The desktop's size. */
	public static final int DESK_H = 198;
	/** Smallest window. */
	public static final int MIN_W = 150;
	/** Smallest window. */
	public static final int MIN_H = 70;
	private static final int STEP_X = 4;
	private static final int STEP_Y = 14;

	/**
	 * Where a window is on the desktop, GUI pixels.
	 *
	 * @param x left
	 * @param y top
	 * @param w width
	 * @param h height
	 */
	public record Place(int x, int y, int w, int h) {
		/** The whole desktop. */
		public static final Place FULL = new Place(0, 0, DESK_W, DESK_H);

		/** @return this place, not too small and wholly on the desktop */
		public Place fit() {
			int fw = Math.clamp(w, MIN_W, DESK_W);
			int fh = Math.clamp(h, MIN_H, DESK_H);
			return new Place(Math.clamp(x, 0, DESK_W - fw), Math.clamp(y, 0, DESK_H - fh), fw, fh);
		}
	}

	/** A window's state. */
	public enum State {
		/** Shown on the desktop. */
		NORMAL,
		/** Only on the taskbar. */
		MINIMIZED
	}

	/** Lifecycle callbacks. */
	public interface Listener {
		/** @param app an application's window opened (it is focused next) */
		void opened(String app);

		/** @param app an application's window closed (dispose of its session) */
		void closed(String app);

		/** @param app the window that has the focus now, or null for the desktop */
		void focused(@Nullable String app);
	}

	/**
	 * A window.
	 *
	 * @param app   the application's id
	 * @param state shown or minimized
	 * @param slot  its cascade position, 0 to {@link #SLOTS} - 1
	 * @param order when it opened (taskbar order), increasing
	 * @param moved where the player put it, or null: at its cascade position
	 */
	public record Window(String app, State state, int slot, long order, @Nullable Place moved) {
		/** A window at its cascade position. */
		public Window(String app, State state, int slot, long order) {
			this(app, state, slot, order, null);
		}

		/** @return where it is */
		public Place place() {
			return moved != null ? moved : new Place(slot * STEP_X, slot * STEP_Y, DESK_W - (SLOTS - 1) * STEP_X, DESK_H - (SLOTS - 1) * STEP_Y);
		}

		private Window with(State next) {
			return new Window(app, next, slot, order, moved);
		}
	}

	private static final Listener NONE = new Listener() {
		@Override
		public void opened(String app) {
		}

		@Override
		public void closed(String app) {
		}

		@Override
		public void focused(@Nullable String app) {
		}
	};

	/** Bottom to top. */
	private final List<Window> stack = new ArrayList<>();
	private final Listener listener;
	private @Nullable String focused;
	private long opened;

	/** A window manager nobody listens to (tests). */
	public WindowManager() {
		this(NONE);
	}

	/** @param listener told about lifecycle changes */
	public WindowManager(Listener listener) {
		this.listener = listener;
	}

	/** @return the windows, bottom to top */
	public List<Window> stack() {
		return List.copyOf(stack);
	}

	/** @return the windows in the order they opened (the taskbar's running order) */
	public List<Window> byOpening() {
		return stack.stream().sorted(Comparator.comparingLong(Window::order)).toList();
	}

	/** @return the focused window's application, or empty when the desktop has the focus */
	public Optional<String> focused() {
		return Optional.ofNullable(focused);
	}

	/**
	 * @param app an application
	 * @return its window, if it runs
	 */
	public Optional<Window> window(String app) {
		return stack.stream().filter(w -> w.app().equals(app)).findFirst();
	}

	/** @return whether the application has a window (shown or minimized) */
	public boolean running(String app) {
		return window(app).isPresent();
	}

	/** @return whether the application's window is minimized */
	public boolean minimized(String app) {
		return window(app).map(w -> w.state() == State.MINIMIZED).orElse(false);
	}

	/**
	 * Whether input meant for an application may reach it: only the focused window's may.
	 *
	 * @param app the application
	 * @return whether it has the focus
	 */
	public boolean accepts(String app) {
		return app.equals(focused);
	}

	/**
	 * Opens an application's window and focuses it; an application that already runs is restored
	 * and focused instead (one window per application).
	 *
	 * @param app the application
	 * @return true if a new window opened
	 */
	public boolean open(String app) {
		if (running(app)) {
			focus(app);
			return false;
		}
		stack.add(new Window(app, State.NORMAL, freeSlot(), opened++));
		listener.opened(app);
		setFocus(app);
		return true;
	}

	/**
	 * Focuses a running window, restoring it if it was minimized and raising it to the top.
	 *
	 * @param app the application
	 * @return false if it does not run
	 */
	public boolean focus(String app) {
		Optional<Window> w = window(app);
		if (w.isEmpty()) {
			return false;
		}
		stack.remove(w.get());
		stack.add(w.get().with(State.NORMAL));
		setFocus(app);
		return true;
	}

	/**
	 * Restores a minimized window (same as focusing it).
	 *
	 * @param app the application
	 * @return false if it does not run
	 */
	public boolean restore(String app) {
		return focus(app);
	}

	/**
	 * Minimizes a window; if it had the focus, the topmost window still shown gets it (or the
	 * desktop).
	 *
	 * @param app the application
	 * @return false if it does not run
	 */
	public boolean minimize(String app) {
		Optional<Window> w = window(app);
		if (w.isEmpty()) {
			return false;
		}
		int at = stack.indexOf(w.get());
		stack.set(at, w.get().with(State.MINIMIZED));
		if (app.equals(focused)) {
			setFocus(topShown());
		}
		return true;
	}

	/**
	 * Closes a window; if it had the focus, the topmost window still shown gets it (or the desktop).
	 *
	 * @param app the application
	 * @return false if it did not run
	 */
	public boolean close(String app) {
		Optional<Window> w = window(app);
		if (w.isEmpty()) {
			return false;
		}
		stack.remove(w.get());
		listener.closed(app);
		if (app.equals(focused)) {
			setFocus(topShown());
		}
		return true;
	}

	/** Closes every window (the screen closes or the laptop switches off). */
	public void closeAll() {
		for (Window w : List.copyOf(stack)) {
			stack.remove(w);
			listener.closed(w.app());
		}
		setFocus(null);
	}

	/**
	 * Moves or resizes a window.
	 *
	 * @param app   the application
	 * @param place where to (made to fit the desktop), or null for its cascade position
	 * @return whether it changed
	 */
	public boolean place(String app, @Nullable Place place) {
		Place next = place == null ? null : place.fit();
		Optional<Window> w = window(app).filter(x -> !java.util.Objects.equals(x.moved(), next));
		w.ifPresent(x -> stack.set(stack.indexOf(x), new Window(app, x.state(), x.slot(), x.order(), next)));
		return w.isPresent();
	}

	/** Minimizes every window: the desktop gets the focus. */
	public void showDesktop() {
		stack.replaceAll(w -> w.with(State.MINIMIZED));
		setFocus(null);
	}

	/**
	 * A taskbar click: starts an application that does not run, focuses one that runs without the
	 * focus, and minimizes the focused one.
	 *
	 * @param app the application
	 */
	public void taskbar(String app) {
		if (!running(app)) {
			open(app);
		} else if (app.equals(focused)) {
			minimize(app);
		} else {
			focus(app);
		}
	}

	/**
	 * Switches to the next running window in taskbar order (restoring it if minimized), wrapping
	 * around; from the desktop, to the first.
	 *
	 * @return the window focused now, empty if none runs
	 */
	public Optional<String> cycle() {
		List<Window> order = byOpening();
		if (order.isEmpty()) {
			return Optional.empty();
		}
		int at = -1;
		for (int i = 0; i < order.size(); i++) {
			if (order.get(i).app().equals(focused)) {
				at = i;
			}
		}
		String next = order.get((at + 1) % order.size()).app();
		focus(next);
		return Optional.of(next);
	}

	/**
	 * Closes the windows of applications that are no longer available (a refreshed app list).
	 *
	 * @param available whether an application id is still offered
	 */
	public void retain(java.util.function.Predicate<String> available) {
		for (Window w : List.copyOf(stack)) {
			if (!available.test(w.app())) {
				close(w.app());
			}
		}
	}

	/**
	 * The windows as text, bottom to top: {@code app|slot|N or M (minimized)|opening rank}, separated by
	 * {@code ;}, a window the player moved with {@code |x|y|width|height} more. Application ids only, nothing of what the windows show. The focus is not written: it is
	 * always the topmost window shown.
	 *
	 * @return the layout, "" without windows
	 */
	public String layout() {
		return format(stack);
	}

	/**
	 * Puts the windows of a layout back, in their opening order. Only on a manager without windows.
	 *
	 * @param layout    a {@link #layout()}; malformed parts are skipped
	 * @param available whether an application id is offered now
	 */
	public void restore(String layout, java.util.function.Predicate<String> available) {
		if (!stack.isEmpty()) {
			throw new IllegalStateException("windows are open");
		}
		stack.addAll(parse(layout).stream().filter(w -> available.test(w.app())).toList());
		for (Window w : byOpening()) {
			opened = w.order() + 1;
			listener.opened(w.app());
		}
		setFocus(topShown());
	}

	/** Most windows a layout may name. */
	public static final int MAX_LAYOUT_WINDOWS = 32;
	private static final java.util.regex.Pattern APP_ID = java.util.regex.Pattern.compile("[a-z0-9_.:/-]{1,64}");

	/**
	 * Reads a layout; it may come from another player's client, so everything is checked.
	 *
	 * @param layout the text
	 * @return its valid windows, bottom to top, one per application, opening ranks 0 upwards
	 */
	public static List<Window> parse(String layout) {
		List<Window> out = new ArrayList<>();
		for (String part : layout.split(";")) {
			String[] f = part.split("\\|", -1);
			if (out.size() >= MAX_LAYOUT_WINDOWS || f.length != 4 && f.length != 8 || !APP_ID.matcher(f[0]).matches()
					|| !f[1].matches("[0-9]") || !f[2].matches("[NM]") || !f[3].matches("[0-9]{1,3}")
					|| Integer.parseInt(f[1]) >= SLOTS || out.stream().anyMatch(w -> w.app().equals(f[0]))) {
				continue;
			}
			Place place = null;
			if (f.length == 8) {
				if (!java.util.Arrays.stream(f, 4, 8).allMatch(n -> n.matches("[0-9]{1,3}"))) {
					continue;
				}
				place = new Place(Integer.parseInt(f[4]), Integer.parseInt(f[5]), Integer.parseInt(f[6]), Integer.parseInt(f[7])).fit();
			}
			out.add(new Window(f[0], f[2].equals("N") ? State.NORMAL : State.MINIMIZED, Integer.parseInt(f[1]), Integer.parseInt(f[3]), place));
		}
		return ranked(out);
	}

	/**
	 * @param windows windows, bottom to top
	 * @return their {@link #layout()}
	 */
	public static String format(List<Window> windows) {
		return ranked(windows).stream().map(w -> w.app() + "|" + w.slot() + "|" + (w.state() == State.NORMAL ? "N" : "M") + "|" + w.order()
				+ (w.moved() == null ? "" : "|" + w.moved().x() + "|" + w.moved().y() + "|" + w.moved().w() + "|" + w.moved().h()))
				.collect(java.util.stream.Collectors.joining(";"));
	}

	private static List<Window> ranked(List<Window> windows) {
		List<Window> order = windows.stream().sorted(Comparator.comparingLong(Window::order)).toList();
		return windows.stream().map(w -> new Window(w.app(), w.state(), w.slot(), order.indexOf(w), w.moved())).toList();
	}

	private @Nullable String topShown() {
		for (int i = stack.size() - 1; i >= 0; i--) {
			if (stack.get(i).state() == State.NORMAL) {
				return stack.get(i).app();
			}
		}
		return null;
	}

	private int freeSlot() {
		for (int s = 0; s < SLOTS; s++) {
			int slot = s;
			if (stack.stream().noneMatch(w -> w.slot() == slot)) {
				return s;
			}
		}
		return stack.size() % SLOTS;
	}

	private void setFocus(@Nullable String app) {
		if (java.util.Objects.equals(app, focused)) {
			return;
		}
		focused = app;
		listener.focused(app);
	}
}
