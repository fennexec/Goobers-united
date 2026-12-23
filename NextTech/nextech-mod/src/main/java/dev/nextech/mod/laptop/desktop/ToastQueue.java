package dev.nextech.mod.laptop.desktop;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Predicate;

/**
 * The desktop's toasts: at most {@link #VISIBLE} shown at once (newest at the bottom of the stack,
 * nearest the taskbar), at most {@link #WAITING} waiting behind them; each shown toast counts down
 * its own time. Pure state, ticked by the screen; no Minecraft types.
 *
 * @param <T> what a toast shows
 */
public final class ToastQueue<T> {
	/** Most toasts shown at once. */
	public static final int VISIBLE = 3;
	/** Most toasts waiting; the oldest waiting one drops out first. */
	public static final int WAITING = 8;

	/**
	 * A toast.
	 *
	 * @param item what it shows
	 * @param left ticks left on screen
	 */
	public record Toast<T>(T item, int left) {
	}

	private final List<Toast<T>> shown = new ArrayList<>();
	private final Deque<Toast<T>> waiting = new ArrayDeque<>();

	/**
	 * Adds a toast; it shows now if there is room, else when one goes.
	 *
	 * @param item  what it shows
	 * @param ticks how long it stays once shown
	 */
	public void offer(T item, int ticks) {
		waiting.addLast(new Toast<>(item, Math.max(1, ticks)));
		while (waiting.size() > WAITING) {
			waiting.removeFirst();
		}
		fill();
	}

	/** One tick: shown toasts count down, expired ones go, waiting ones move up. */
	public void tick() {
		shown.replaceAll(t -> new Toast<>(t.item(), t.left() - 1));
		shown.removeIf(t -> t.left() <= 0);
		fill();
	}

	/**
	 * Removes toasts (closed by the player, or their notification was read elsewhere).
	 *
	 * @param which which items
	 */
	public void remove(Predicate<T> which) {
		shown.removeIf(t -> which.test(t.item()));
		waiting.removeIf(t -> which.test(t.item()));
		fill();
	}

	/** Removes every toast (the screen closed). */
	public void clear() {
		shown.clear();
		waiting.clear();
	}

	/** @return the shown toasts, oldest first */
	public List<Toast<T>> shown() {
		return List.copyOf(shown);
	}

	/** @return how many wait */
	public int waiting() {
		return waiting.size();
	}

	private void fill() {
		while (shown.size() < VISIBLE && !waiting.isEmpty()) {
			shown.add(waiting.removeFirst());
		}
	}
}
