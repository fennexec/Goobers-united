package dev.nextech.mod.fluid;

import dev.nextech.core.fluid.PipeGrid;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * What clients know of a pipe's content.
 *
 * @param local its place in the chunk
 * @param fluid its fluid, blank while empty
 * @param level how full it is, 0 to 100
 */
public record PipeView(int local, FluidVariant fluid, int level) {
	/**
	 * A pipe's content now.
	 *
	 * @param pipe the pipe
	 * @return what to tell
	 */
	public static PipeView of(Pipe pipe) {
		return new PipeView(pipe.local, pipe.fluid(), pipe.level());
	}

	/**
	 * Applies it to the client's copy of the chunk.
	 *
	 * @param chunk the client's chunk
	 */
	public void apply(LevelChunk chunk) {
		PipeChunk here = chunk.getAttached(PipeChunk.TYPE);
		Pipe pipe = here == null ? null : here.get(local);
		if (pipe != null) {
			pipe.cell.put(fluid.isBlank() ? null : fluid, level * (PipeGrid.CAPACITY / PipeChunk.LEVELS));
		}
	}
}
