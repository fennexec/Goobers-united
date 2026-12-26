package dev.nextech.oil;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

import java.util.function.IntBinaryOperator;

/** Puts the seeps of a large field on the surface of new chunks. Asked once for each chunk; almost always there is nothing to do. */
final class OilSeepFeature extends Feature<NoneFeatureConfiguration> {
	OilSeepFeature(Codec<NoneFeatureConfiguration> codec) {
		super(codec);
	}

	@Override
	public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
		WorldGenLevel level = context.level();
		if (!OilFields.hasOil(level.getLevel())) {
			return false;
		}
		int chunkX = SectionPos.blockToSectionCoord(context.origin().getX());
		int chunkZ = SectionPos.blockToSectionCoord(context.origin().getZ());
		OilField field = OilFields.map(level.getLevel()).near(context.origin().getX(), context.origin().getZ()).orElse(null);
		boolean any = false;
		if (field != null) {
			for (OilField.Seep seep : field.seeps()) {
				if (SectionPos.blockToSectionCoord(seep.x()) == chunkX && SectionPos.blockToSectionCoord(seep.z()) == chunkZ) {
					any |= puddle(level, seep);
				}
			}
		}
		return any;
	}

	/**
	 * Lets the ground of an uneven round patch become oil, where it is about level.
	 *
	 * @return whether any did
	 */
	static boolean puddle(WorldGenLevel level, OilField.Seep seep) {
		return puddle(level, seep, (x, z) -> top(level, x, z));
	}

	/** The same, with the height of the ground given. */
	static boolean puddle(WorldGenLevel level, OilField.Seep seep, IntBinaryOperator ground) {
		int middle = ground.applyAsInt(seep.x(), seep.z());
		int reach = (int) Math.ceil(seep.radius() * 1.3f);
		boolean any = false;
		for (int dx = -reach; dx <= reach; dx++) {
			for (int dz = -reach; dz <= reach; dz++) {
				double angle = Math.atan2(dz, dx);
				double edge = seep.radius() * (1 + 0.28 * Math.sin(2 * angle + seep.x()) + 0.12 * Math.sin(5 * angle + seep.z()));
				if (dx * dx + dz * dz > edge * edge) {
					continue;
				}
				int y = ground.applyAsInt(seep.x() + dx, seep.z() + dz);
				BlockPos pos = new BlockPos(seep.x() + dx, y, seep.z() + dz);
				BlockState above = level.getBlockState(pos.above());
				if (Math.abs(y - middle) <= 1 && level.getBlockState(pos).is(NexTechOil.SEEP_REPLACEABLE) && above.getFluidState().isEmpty()) {
					level.setBlock(pos, NexTechOil.SEEP.defaultBlockState(), Block.UPDATE_CLIENTS);
					if (!above.isAir() && above.canBeReplaced()) { // snow, grass
						level.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
					}
					any = true;
				}
			}
		}
		return any;
	}

	/** @return the height of the ground; grass and snow on it do not count */
	private static int top(WorldGenLevel level, int x, int z) {
		int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
		BlockState state = level.getBlockState(new BlockPos(x, y, z));
		return state.canBeReplaced() && state.getFluidState().isEmpty() ? y - 1 : y;
	}
}
