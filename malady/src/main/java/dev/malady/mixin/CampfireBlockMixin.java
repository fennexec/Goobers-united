package dev.malady.mixin;

import dev.malady.hearth.OldCampfires;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

/** Minecraft's campfires turn into those of split logs. */
@Mixin(CampfireBlock.class)
abstract class CampfireBlockMixin extends BaseEntityBlock {
	private CampfireBlockMixin(Properties properties) {
		super(properties);
	}

	@Override
	protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState before, boolean moved) {
		super.onPlace(state, level, pos, before, moved);
		if (level instanceof ServerLevel server && (state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE))) {
			OldCampfires.found(server, pos);
		}
	}
}
