package dev.nextech.core.network.cable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Finds the way of a cable between two ends (docs/NETWORK_SYSTEM.md §17.15): the cheapest run of new
 * cells, where cells hidden inside blocks cost less than cells in open air and every bend costs a
 * little, so a cable dives into the floor or a wall when that is not much longer, and runs straight.
 * Deterministic. The work is bounded; it reads the world only through {@link Ground}.
 */
public final class CableRouter {
	/** Cost of a cell inside a full block. */
	public static final int HIDDEN = 10;
	/** Cost of a cell in a block that does not hide it (glass, a slab, a plant). */
	public static final int PARTIAL = 14;
	/** Cost of a cell in open air. */
	public static final int OPEN = 20;
	/** A position no new cell may take. */
	public static final int BLOCKED = -1;
	/** Positions examined at most before giving up. */
	public static final int BUDGET = 60_000;
	private static final int BEND = 1;

	private CableRouter() {
	}

	/** What a new cell at a position would cost. */
	@FunctionalInterface
	public interface Ground {
		/**
		 * Rates a position. Asked at most once per position and search.
		 *
		 * @param pos the position
		 * @return {@link #HIDDEN}, {@link #PARTIAL}, {@link #OPEN} or {@link #BLOCKED}
		 */
		int cost(CablePos pos);
	}

	/** How a search ended. */
	public enum Outcome {
		/** A way was found. */
		FOUND,
		/** Every way is blocked. */
		NO_WAY,
		/** The search was given up: too far or too many obstacles. */
		TOO_FAR
	}

	/**
	 * The result of a search.
	 *
	 * @param outcome how it ended
	 * @param cells   the new cells in order, for {@link Outcome#FOUND}
	 */
	public record Route(Outcome outcome, List<CablePos> cells) {
	}

	private record Step(CablePos pos, CableFace came, int cost, int estimate, int length, long serial, Step before) {
	}

	/**
	 * Searches.
	 *
	 * @param starts   where the first new cell may be
	 * @param goals    where the last new cell may be
	 * @param ground   the world
	 * @param maxCells the most new cells
	 * @return the route
	 */
	public static Route find(Collection<CablePos> starts, Collection<CablePos> goals, Ground ground, int maxCells) {
		if (starts.isEmpty() || goals.isEmpty()) {
			return new Route(Outcome.NO_WAY, List.of());
		}
		Set<CablePos> targets = new HashSet<>(goals);
		CablePos low = bound(goals, true);
		CablePos high = bound(goals, false);
		Map<CablePos, Integer> rated = new HashMap<>();
		Map<CablePos, int[]> best = new HashMap<>(); // cheapest cost so far, by the face it was entered through (6: a start)
		PriorityQueue<Step> open = new PriorityQueue<>(Comparator.comparingInt(Step::estimate).thenComparingLong(Step::serial));
		long serial = 0;
		boolean cut = false;
		for (CablePos start : new java.util.LinkedHashSet<>(starts)) {
			int cost = rated.computeIfAbsent(start, ground::cost);
			if (cost != BLOCKED) {
				open.add(new Step(start, null, cost, cost + HIDDEN * distance(start, low, high), 1, serial++, null));
			}
		}
		int examined = 0;
		while (!open.isEmpty()) {
			Step step = open.poll();
			int[] costs = best.computeIfAbsent(step.pos(), k -> new int[] {-1, -1, -1, -1, -1, -1, -1});
			int from = step.came() == null ? 6 : step.came().ordinal();
			if (costs[from] >= 0) {
				continue; // reached before, no dearer
			}
			costs[from] = step.cost();
			if (targets.contains(step.pos())) {
				return new Route(Outcome.FOUND, cells(step));
			}
			if (++examined > BUDGET) {
				return new Route(Outcome.TOO_FAR, List.of());
			}
			if (step.length() >= maxCells) {
				cut = true;
				continue;
			}
			for (CableFace face : CableFace.all()) {
				if (step.came() == face.opposite()) {
					continue;
				}
				CablePos next = step.pos().offset(face);
				int[] known = best.get(next);
				if (known != null && known[face.ordinal()] >= 0) {
					continue;
				}
				int cost = rated.computeIfAbsent(next, ground::cost);
				if (cost == BLOCKED) {
					continue;
				}
				int total = step.cost() + cost + (step.came() != null && step.came() != face ? BEND : 0);
				open.add(new Step(next, face, total, total + HIDDEN * distance(next, low, high), step.length() + 1, serial++, step));
			}
		}
		return new Route(cut ? Outcome.TOO_FAR : Outcome.NO_WAY, List.of());
	}

	private static List<CablePos> cells(Step end) {
		List<CablePos> out = new ArrayList<>();
		for (Step s = end; s != null; s = s.before()) {
			out.add(s.pos());
		}
		java.util.Collections.reverse(out);
		return List.copyOf(out);
	}

	/** Steps to the box around the goals: never more than the real way, so the first way found is the cheapest. */
	private static int distance(CablePos pos, CablePos low, CablePos high) {
		return outside(pos.x(), low.x(), high.x()) + outside(pos.y(), low.y(), high.y()) + outside(pos.z(), low.z(), high.z());
	}

	private static int outside(int v, int low, int high) {
		return v < low ? low - v : Math.max(0, v - high);
	}

	private static CablePos bound(Collection<CablePos> all, boolean low) {
		int x = low ? Integer.MAX_VALUE : Integer.MIN_VALUE;
		int y = x;
		int z = x;
		for (CablePos p : all) {
			x = low ? Math.min(x, p.x()) : Math.max(x, p.x());
			y = low ? Math.min(y, p.y()) : Math.max(y, p.y());
			z = low ? Math.min(z, p.z()) : Math.max(z, p.z());
		}
		return new CablePos(x, y, z);
	}
}
