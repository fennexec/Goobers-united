package dev.nextech.core.energy;

import dev.nextech.api.energy.EnergyConnector;
import dev.nextech.api.energy.EnergyUnits;

import java.util.ArrayList;

/** Mutable node of an {@link EnergyGrid}. Internal. */
final class GridNode {
	final long id;
	final NodeKind kind;
	final EnergyConnector connector;
	/** BREAKER: its trip settings (replaced by {@link EnergyGrid#setBreakerSettings}). */
	BreakerSettings breaker;
	final DeviceEndpoints endpoints;
	final ArrayList<GridLink> links = new ArrayList<>(2);

	/** Throughput limit (FlowNetwork.INF = unlimited) and loss, read from the connector at add/refresh. */
	long capacity = FlowNetwork.INF;
	int lossPpm;

	boolean closed = true;
	boolean tripped;
	int overloadTicks;

	GridNetwork network;
	int index;
	int visit;
	/** Taken out of the grid; whoever still holds it must ask again. */
	boolean gone;

	long lastProduced;
	long lastReceived;
	long lastRequested;
	long lastStorageNet;
	long lastLoad = -1;

	GridNode(long id, NodeKind kind, EnergyConnector connector, BreakerSettings breaker, DeviceEndpoints endpoints) {
		this.id = id;
		this.kind = kind;
		this.connector = connector;
		this.breaker = breaker;
		this.endpoints = endpoints;
	}

	boolean active() {
		return switch (kind) {
			case SWITCH -> closed;
			case BREAKER -> !tripped;
			default -> true;
		};
	}

	void readConnector() {
		if (connector == null) {
			return;
		}
		long c = connector.transferCapacity();
		int loss = connector.lossPpm();
		if (c <= 0) {
			throw new IllegalArgumentException("Connector transfer capacity must be > 0: " + c);
		}
		if (loss < 0 || loss > EnergyUnits.PPM) {
			throw new IllegalArgumentException("Connector loss must be in [0, " + EnergyUnits.PPM + "] ppm: " + loss);
		}
		capacity = c > EnergyUnits.MAX_RATE ? FlowNetwork.INF : c;
		lossPpm = loss;
	}

	GridLink linkTo(GridNode other) {
		for (GridLink l : links) {
			if (l.other(this) == other) {
				return l;
			}
		}
		return null;
	}
}
