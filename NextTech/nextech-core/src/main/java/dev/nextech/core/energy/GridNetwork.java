package dev.nextech.core.energy;

import java.util.ArrayList;

/** A connected group of active nodes. Internal. */
final class GridNetwork {
	final int id;
	/** Members; may contain stale entries (nodes that left), filtered on split checks. */
	ArrayList<GridNode> nodes = new ArrayList<>();
	boolean splitCheck;
	boolean recompile = true;
	CompiledNetwork compiled;
	NetworkSolver solver;

	GridNetwork(int id) {
		this.id = id;
	}
}
