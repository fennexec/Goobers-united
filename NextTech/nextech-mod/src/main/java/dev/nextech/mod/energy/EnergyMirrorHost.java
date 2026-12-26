package dev.nextech.mod.energy;

import dev.nextech.core.energy.NodeStatus;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A host that shows part of the server's energy state in its block state (a lit lamp, a battery
 * charge level, a tripped breaker). Block states reach every tracking client through vanilla
 * block updates, so this is how energy state is synchronised to clients. The mirror is derived
 * data: it never feeds back into the simulation.
 *
 * <p>Called by {@link EnergyWorld} in the SYNC phase, after the POWER phase of the same tick.
 * The block state is written only when the returned state differs.
 */
public interface EnergyMirrorHost {
	/**
	 * Computes the block state that shows the given status.
	 *
	 * @param current the current block state
	 * @param status  the node's status after this tick's simulation
	 * @param world   the energy world (for host-owned state such as breaker trips)
	 * @return the desired block state (return {@code current} for no change)
	 */
	BlockState mirror(BlockState current, NodeStatus status, EnergyWorld world);

	/**
	 * Whether what it shows can change in any tick. If not, it is asked when it joins the grid and after {@link EnergyWorld#mirrorSoon}.
	 *
	 * @return {@code true} by default
	 */
	default boolean mirrorsEveryTick() {
		return true;
	}
}
