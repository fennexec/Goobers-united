package dev.nextech.mod.mixin;

import dev.nextech.mod.NexTechRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Tells the fluid world about block changes. A pipe hidden in a block has no block of its own that vanilla would tell when
 * that block is mined, pushed away or blown up, or when a tank appears beside it.
 */
@Mixin(LevelChunk.class)
abstract class LevelChunkMixin {
	@Shadow
	@Final
	Level level;

	@Inject(method = "setBlockState", at = @At("RETURN"))
	private void nextech$changed(BlockPos pos, BlockState state, int flags, CallbackInfoReturnable<BlockState> info) {
		if (info.getReturnValue() != null && level instanceof ServerLevel server) {
			NexTechRuntime.fluids().ifPresent(f -> f.blockChanged(server, pos, state));
		}
	}
}
