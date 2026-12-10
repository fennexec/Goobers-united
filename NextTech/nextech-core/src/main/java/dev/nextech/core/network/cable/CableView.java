package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;

import java.util.Objects;

/**
 * The only way the cable algorithms read the world: every call charges exactly one unit to the
 * meter before delegating to the {@link CableWorld}. The tracer, editor and probe never hold the
 * raw world, so their work cannot escape the counters.
 */
public final class CableView {
	private final CableWorld world;
	private final WorkMeter meter;

	/**
	 * Creates a view.
	 *
	 * @param world the world
	 * @param meter the meter
	 */
	public CableView(CableWorld world, WorkMeter meter) {
		this.world = Objects.requireNonNull(world, "world");
		this.meter = Objects.requireNonNull(meter, "meter");
	}

	/** @return the meter */
	public WorkMeter meter() {
		return meter;
	}

	/**
	 * Reads a cell (one R).
	 *
	 * @param pos the position
	 * @return the mask, {@link CableWorld#NO_CELL} or {@link CableWorld#UNKNOWN}
	 */
	public int cell(CablePos pos) {
		meter.charge(WorkMeter.Unit.R);
		return world.cellAt(pos);
	}

	/**
	 * Reads a host (one E).
	 *
	 * @param pos the position
	 * @return the read
	 */
	public HostRead host(CablePos pos) {
		meter.charge(WorkMeter.Unit.E);
		return world.hostAt(pos);
	}

	/**
	 * Finds a live device's host (one E).
	 *
	 * @param device the device
	 * @return the position, or {@code null}
	 */
	public CablePos hostOf(DeviceId device) {
		meter.charge(WorkMeter.Unit.E);
		return world.hostOf(device);
	}

	/**
	 * Looks up a face of a device (one M).
	 *
	 * @param device the device
	 * @param face   the face
	 * @return the interface index, {@link CableWorld#NO_PORT} or {@link CableWorld#UNKNOWN}
	 */
	public int port(DeviceId device, CableFace face) {
		meter.charge(WorkMeter.Unit.M);
		return world.wiredInterfaceAt(device, face);
	}
}
