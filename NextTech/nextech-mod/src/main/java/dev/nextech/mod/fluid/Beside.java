package dev.nextech.mod.fluid;

import net.fabricmc.fabric.api.lookup.v1.block.BlockApiCache;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.jetbrains.annotations.Nullable;

/** What is around one block and takes or gives fluid, for those who ask again and again: the same answers as {@link LevelFluids#storage}, found faster. */
public final class Beside {
	private static final int SIDES = Direction.values().length;

	private final LevelFluids fluids;
	private final BlockPos[] positions = new BlockPos[SIDES];
	@SuppressWarnings({"unchecked", "rawtypes"})
	private final BlockApiCache<Storage<FluidVariant>, @Nullable Direction>[] caches = new BlockApiCache[SIDES];

	/**
	 * Looks around a block.
	 *
	 * @param fluids the fluids of its level
	 * @param pos    the block; never another one
	 */
	public Beside(LevelFluids fluids, BlockPos pos) {
		this.fluids = fluids;
		for (Direction side : Direction.values()) {
			positions[side.ordinal()] = pos.relative(side).immutable();
		}
	}

	/** @return the fluids of its level */
	public LevelFluids fluids() {
		return fluids;
	}

	/**
	 * What is at a side, without loading its chunk.
	 *
	 * @param side the side of the block in the middle
	 * @return the neighbour's storage at the side they share, or {@code null}
	 */
	public @Nullable Storage<FluidVariant> storage(Direction side) {
		int i = side.ordinal();
		if (fluids.loaded(positions[i]) == null) {
			return null;
		}
		if (caches[i] == null) {
			caches[i] = BlockApiCache.create(FluidStorage.SIDED, fluids.level(), positions[i]);
		}
		return caches[i].find(side.getOpposite());
	}
}
