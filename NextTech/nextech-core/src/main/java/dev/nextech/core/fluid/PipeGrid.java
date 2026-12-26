package dev.nextech.core.fluid;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;

/**
 * Fluid in pipes (docs/FLUID_SYSTEM.md §2). Every pipe holds its own fluid, and each tick some of it moves to the
 * neighbours that hold less. What moves keeps moving for a while, so a front runs along an empty pipe and a long pipe still
 * carries a useful amount; a thick fluid loses its speed sooner.
 *
 * <p>Rules: nothing is created or lost (except a {@link #TRACE}, see there); a pipe holds one fluid, and different fluids
 * stop at each other; the result does not depend on the order in which pipes were added, except that the lower direction
 * wins when two fluids reach an empty pipe in equal amounts. Pipes at rest cost nothing.
 *
 * <p>Amounts are droplets (81 to the millibucket), as in Fabric's transfer API. Directions are 0 to 5: down, up, north,
 * south, west, east, so {@code d ^ 1} is the opposite of {@code d}.
 *
 * @param <F> what a fluid is; compared with {@code equals}
 */
public final class PipeGrid<F> {
	/** Droplets in a millibucket. */
	public static final int MB = 81;
	/** What a pipe holds: 500 mB. */
	public static final int CAPACITY = 500 * MB;
	/** The most that passes from one pipe to the next in a tick: 100 mB. */
	public static final int MAX_FLOW = 100 * MB;
	/** A rest this small (5 mB) is washed away by another fluid; otherwise a pipe could never be used for something else. */
	public static final int TRACE = 5 * MB;
	/** Least and most speed lost per tick. */
	public static final double MIN_FRICTION = 0.04;
	/** See {@link #MIN_FRICTION}. */
	public static final double MAX_FRICTION = 0.6;

	/** How strongly a difference in level pushes; above 1/3 the levels would start to swing by themselves. */
	private static final double PUSH = 0.25;
	/** Differences this small, droplets, do not move anything ... */
	private static final int REST = 4;
	/** ... unless the fluid is faster than this, droplets per tick; otherwise pipes would swing by a few droplets for ever. */
	private static final int CREEP = 8;

	/**
	 * One pipe. It can exist outside a grid (in a chunk that is not simulated) and then only holds its content.
	 *
	 * @param <F> what a fluid is
	 */
	public static final class Cell<F> {
		private final long pos;
		private F fluid;
		private int amount;
		private final Cell<F>[] links = cells();
		/** Speed towards up, south and east, droplets per tick; and this tick's part of the work on that link. */
		private final double[] speed = new double[3];
		private final int[] flow = new int[3];
		private final long[] seen = new long[3];
		/** The grid it is in, if any. */
		private PipeGrid<F> grid;
		private boolean awake;
		private boolean told;
		private long touched;
		private long out;
		private long in;
		private F arriving;
		private int arrivingMost;

		/**
		 * An empty pipe.
		 *
		 * @param pos its position, as its owner writes it
		 */
		public Cell(long pos) {
			this.pos = pos;
		}

		@SuppressWarnings("unchecked")
		private static <F> Cell<F>[] cells() {
			return (Cell<F>[]) new Cell<?>[6];
		}

		/** @return its position */
		public long pos() {
			return pos;
		}

		/** @return its fluid, or {@code null} while empty */
		public F fluid() {
			return fluid;
		}

		/** @return droplets in it, 0 to {@link #CAPACITY} */
		public int amount() {
			return amount;
		}

		/**
		 * The pipe it is joined to.
		 *
		 * @param direction 0 to 5
		 * @return the neighbour, or {@code null}
		 */
		public Cell<F> link(int direction) {
			return links[direction];
		}

		/**
		 * Sets the content without a grid (loading, clients). In a grid use {@link PipeGrid#set}.
		 *
		 * @param fluid  the fluid; ignored when the amount is 0
		 * @param amount droplets, cut to what fits
		 */
		public void put(F fluid, int amount) {
			this.amount = fluid == null ? 0 : Math.clamp(amount, 0, CAPACITY);
			this.fluid = this.amount == 0 ? null : fluid;
		}
	}

	private final ToDoubleFunction<F> friction;
	private final Map<Long, Cell<F>> cells = new HashMap<>();
	private List<Cell<F>> awake = new ArrayList<>();
	private List<Cell<F>> working = new ArrayList<>();
	private final List<Cell<F>> changed = new ArrayList<>();
	/** This tick's links, by the pipe on their lower side: owner, then axis. */
	private final List<Cell<F>> linkOwners = new ArrayList<>();
	private int[] linkAxes = new int[64];
	private long now;

	/**
	 * An empty grid.
	 *
	 * @param friction the part of its speed a fluid loses each tick; cut to {@link #MIN_FRICTION} .. {@link #MAX_FRICTION}
	 */
	public PipeGrid(ToDoubleFunction<F> friction) {
		this.friction = friction;
	}

	/** @return how many pipes there are */
	public int size() {
		return cells.size();
	}

	/** @return how many pipes the next tick looks at */
	public int busy() {
		return awake.size();
	}

	/**
	 * A pipe.
	 *
	 * @param pos its position
	 * @return the pipe, or {@code null}
	 */
	public Cell<F> get(long pos) {
		return cells.get(pos);
	}

	/**
	 * Adds a pipe, joined to nothing yet.
	 *
	 * @param cell the pipe, with its content
	 */
	public void add(Cell<F> cell) {
		if (cells.putIfAbsent(cell.pos, cell) != null) {
			throw new IllegalStateException("There is a pipe at " + cell.pos + " already");
		}
		cell.grid = this;
		cell.awake = false;
		cell.told = false;
		wake(cell);
	}

	/**
	 * Takes a pipe out, with its content.
	 *
	 * @param pos its position
	 * @return the pipe, or {@code null} if there is none
	 */
	public Cell<F> remove(long pos) {
		Cell<F> cell = cells.remove(pos);
		if (cell != null) {
			for (int d = 0; d < 6; d++) {
				join(cell, d, null);
			}
			awake.remove(cell);
			changed.remove(cell);
			cell.grid = null;
		}
		return cell;
	}

	/**
	 * Joins two neighbours, or parts a pipe from its neighbour.
	 *
	 * @param cell      a pipe
	 * @param direction the side, 0 to 5
	 * @param other     the pipe on that side, or {@code null} for none
	 */
	public void join(Cell<F> cell, int direction, Cell<F> other) {
		Cell<F> before = cell.links[direction];
		if (before == other) {
			return;
		}
		if (before != null) {
			before.links[direction ^ 1] = null;
			before.speed[direction >> 1] = 0;
			wake(before);
		}
		cell.links[direction] = other;
		cell.speed[direction >> 1] = direction % 2 == 1 ? 0 : cell.speed[direction >> 1];
		if (other != null) {
			other.links[direction ^ 1] = cell;
			other.speed[direction >> 1] = direction % 2 == 1 ? other.speed[direction >> 1] : 0;
			wake(other);
		}
		wake(cell);
	}

	/**
	 * Changes a pipe's content from outside (a pump, a machine).
	 *
	 * @param cell   the pipe
	 * @param fluid  the fluid
	 * @param amount droplets
	 */
	public void set(Cell<F> cell, F fluid, int amount) {
		cell.put(fluid, amount);
		if (cell.grid == this) {
			wake(cell);
			tell(cell);
		}
	}

	/** @return the pipes whose content changed since the last call; the list is the caller's */
	public List<Cell<F>> takeChanged() {
		List<Cell<F>> out = new ArrayList<>(changed);
		for (Cell<F> cell : changed) {
			cell.told = false;
		}
		changed.clear();
		return out;
	}

	private void wake(Cell<F> cell) {
		if (!cell.awake) {
			cell.awake = true;
			awake.add(cell);
		}
	}

	private void tell(Cell<F> cell) {
		if (!cell.told) {
			cell.told = true;
			changed.add(cell);
		}
	}

	/** Moves fluid for one tick. */
	public void tick() {
		now++;
		List<Cell<F>> work = awake;
		awake = working;
		working = work;
		for (Cell<F> cell : work) {
			cell.awake = false;
		}
		linkOwners.clear();
		for (Cell<F> cell : work) {
			for (int d = 0; d < 6; d++) {
				Cell<F> other = cell.links[d];
				if (other != null) {
					Cell<F> low = d % 2 == 1 ? cell : other;
					if (low.seen[d >> 1] != now) {
						low.seen[d >> 1] = now;
						touch(cell);
						touch(other);
						linkOwners.add(low);
						if (linkOwners.size() > linkAxes.length) {
							linkAxes = java.util.Arrays.copyOf(linkAxes, linkAxes.length * 2);
						}
						linkAxes[linkOwners.size() - 1] = d >> 1;
					}
				}
			}
		}
		int links = linkOwners.size();
		// what every link wants to move
		for (int i = 0; i < links; i++) {
			Cell<F> low = linkOwners.get(i);
			int axis = linkAxes[i];
			int flow = wanted(low, low.links[axis * 2 + 1], axis);
			low.flow[axis] = flow;
			source(low, axis).out += Math.abs(flow);
		}
		// no pipe gives more than it has
		for (int i = 0; i < links; i++) {
			Cell<F> low = linkOwners.get(i);
			int axis = linkAxes[i];
			Cell<F> from = source(low, axis);
			if (from.out > from.amount) {
				low.flow[axis] = (int) (low.flow[axis] * (long) from.amount / from.out);
			}
			Cell<F> to = target(low, axis);
			int size = Math.abs(low.flow[axis]);
			if (size > 0 && to.amount == 0 && size > to.arrivingMost) {
				to.arrivingMost = size;
				to.arriving = from.fluid;
			}
		}
		// an empty pipe takes the fluid of which most arrives
		for (int i = 0; i < links; i++) {
			Cell<F> low = linkOwners.get(i);
			int axis = linkAxes[i];
			if (low.flow[axis] != 0) {
				Cell<F> to = target(low, axis);
				if (to.amount == 0 && !to.arriving.equals(source(low, axis).fluid)) {
					low.flow[axis] = 0;
				}
				to.in += Math.abs(low.flow[axis]);
			}
		}
		// no pipe takes more than fits
		for (int i = 0; i < links; i++) {
			Cell<F> low = linkOwners.get(i);
			int axis = linkAxes[i];
			Cell<F> to = target(low, axis);
			long room = CAPACITY - to.amount;
			if (low.flow[axis] != 0 && to.in > room) {
				low.flow[axis] = (int) (low.flow[axis] * room / to.in);
			}
		}
		for (int i = 0; i < links; i++) {
			Cell<F> low = linkOwners.get(i);
			Cell<F> high = low.links[linkAxes[i] * 2 + 1];
			int flow = low.flow[linkAxes[i]];
			if (flow != 0) {
				Cell<F> to = flow > 0 ? high : low;
				if (to.fluid == null) {
					to.fluid = to.arriving;
				}
			}
		}
		for (int i = 0; i < links; i++) {
			Cell<F> low = linkOwners.get(i);
			int axis = linkAxes[i];
			Cell<F> high = low.links[axis * 2 + 1];
			int flow = low.flow[axis];
			if (Math.abs(flow) < Math.abs((long) low.speed[axis])) {
				low.speed[axis] = flow; // held up: it does not push on with a speed it does not have
			}
			if (flow != 0) {
				low.amount -= flow;
				high.amount += flow;
				tell(low);
				tell(high);
			}
			if (flow != 0 || Math.abs(low.speed[axis]) >= 1 || moving(low, high)) {
				wake(low);
				wake(high);
			}
		}
		for (int i = 0; i < links; i++) {
			Cell<F> low = linkOwners.get(i);
			settle(low);
			settle(low.links[linkAxes[i] * 2 + 1]);
		}
		work.clear();
	}

	private void touch(Cell<F> cell) {
		if (cell.touched != now) {
			cell.touched = now;
			cell.out = 0;
			cell.in = 0;
			cell.arriving = null;
			cell.arrivingMost = 0;
		}
	}

	private static <F> void settle(Cell<F> cell) {
		if (cell.amount == 0) {
			cell.fluid = null;
		}
	}

	/** Whether a difference is left that has not become a flow yet: a small one needs a few ticks to get going. */
	private static <F> boolean moving(Cell<F> low, Cell<F> high) {
		return Math.abs(low.amount - high.amount) > REST && (low.amount == 0 || high.amount == 0 || low.fluid.equals(high.fluid));
	}

	private Cell<F> source(Cell<F> low, int axis) {
		return low.flow[axis] >= 0 ? low : low.links[axis * 2 + 1];
	}

	private Cell<F> target(Cell<F> low, int axis) {
		return low.flow[axis] >= 0 ? low.links[axis * 2 + 1] : low;
	}

	private int wanted(Cell<F> low, Cell<F> high, int axis) {
		if (low.amount > 0 && high.amount > 0 && !low.fluid.equals(high.fluid)) {
			if (low.amount <= TRACE && high.amount > TRACE) {
				wash(low);
			} else if (high.amount <= TRACE && low.amount > TRACE) {
				wash(high);
			} else {
				low.speed[axis] = 0;
				return 0;
			}
		}
		int difference = low.amount - high.amount;
		if (low.amount == 0 && high.amount == 0 || Math.abs(difference) <= REST && Math.abs(low.speed[axis]) < CREEP) {
			low.speed[axis] = 0;
			return 0;
		}
		F fluid = low.amount > 0 ? low.fluid : high.fluid;
		double keep = 1 - Math.clamp(friction.applyAsDouble(fluid), MIN_FRICTION, MAX_FRICTION);
		double speed = Math.clamp(low.speed[axis] * keep + PUSH * difference, -MAX_FLOW, MAX_FLOW);
		if ((speed > 0 ? low : high).amount == 0) {
			speed = 0;
		}
		low.speed[axis] = speed;
		return (int) speed;
	}

	private void wash(Cell<F> cell) {
		cell.amount = 0;
		cell.fluid = null;
		tell(cell);
	}
}
