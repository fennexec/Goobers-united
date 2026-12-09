package dev.nextech.core.energy;

/** Connection between two {@link GridNode}s. Internal. */
final class GridLink {
	final GridNode a;
	final GridNode b;
	final long capacity;
	boolean enabled = true;

	GridLink(GridNode a, GridNode b, long capacity) {
		this.a = a;
		this.b = b;
		this.capacity = capacity;
	}

	GridNode other(GridNode n) {
		return n == a ? b : a;
	}

	boolean active() {
		return enabled && a.active() && b.active();
	}
}
