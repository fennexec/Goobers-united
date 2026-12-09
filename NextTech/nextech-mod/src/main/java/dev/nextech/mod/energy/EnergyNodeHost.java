package dev.nextech.mod.energy;

import net.minecraft.core.Direction;

/**
 * Optional interface for a {@link dev.nextech.mod.device.DeviceHostBlockEntity} that takes part in
 * the energy grid. A host does <b>not</b> need it to join the grid: exposing one of the energy
 * capabilities ({@code nextech:energy_producer/consumer/storage/connector}) is enough, and such a
 * host connects on all six faces. Implement this to restrict faces, or through the sub-interfaces
 * to act as a switch or breaker.
 *
 * <p>When an answer of this interface changes (for example a face is closed), the host must call
 * {@link EnergyWorld#markDirty(dev.nextech.api.device.DeviceId)} so the change is applied in the
 * next TOPOLOGY phase.
 */
public interface EnergyNodeHost {
	/**
	 * Whether energy may cross this face. Both neighbours must agree before they connect.
	 *
	 * @param face the face, in world directions
	 * @return {@code true} (the default) if the face connects
	 */
	default boolean energyFace(Direction face) {
		return true;
	}
}
