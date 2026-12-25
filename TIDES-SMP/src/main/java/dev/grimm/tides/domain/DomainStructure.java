package dev.grimm.tides.domain;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;

/**
 * A kind of Totem structure that can establish a Domain. No structure has been designed yet. The
 * code that builds one also lets players put a Totem in, through {@link DomainService#place}.
 */
public interface DomainStructure {
	/** Stable ID, saved with each Domain. */
	Identifier id();

	/** True if the structure anchored at {@code pos} is complete. Only called for loaded positions. */
	boolean isComplete(ServerLevel level, BlockPos pos);
}
