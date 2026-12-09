package dev.nextech.mod.content.energy;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A block that cables draw a visual connection to. This is cosmetic only: grid connections come
 * from {@link dev.nextech.mod.energy.EnergyWorld}'s index of active energy devices, never from
 * block states. Addon blocks may implement it so NexTech cables look attached to them.
 */
public interface EnergyBlock {
	/**
	 * Whether a cable on the given face should be drawn connected.
	 *
	 * @param state this block's state
	 * @param face  the face the cable touches
	 * @return {@code true} to draw a connection
	 */
	default boolean connectsVisually(BlockState state, Direction face) {
		return true;
	}
}
