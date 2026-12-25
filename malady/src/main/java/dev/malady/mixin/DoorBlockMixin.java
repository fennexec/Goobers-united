package dev.malady.mixin;

import dev.malady.agility.Doors;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A hand goes to the handle, if it gets there. */
@Mixin(DoorBlock.class)
abstract class DoorBlockMixin {
	@Shadow
	public abstract BlockSetType type();

	/** Too far away nothing happens, also not with what is held: no block is put against the door instead. */
	@Inject(method = "useWithoutItem", at = @At("HEAD"), cancellable = true)
	private void malady$reach(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> info) {
		if (type().canOpenByHand() && !Doors.near(player, pos, state)) {
			info.setReturnValue(InteractionResult.CONSUME);
		}
	}

	@Inject(method = "useWithoutItem", at = @At("RETURN"))
	private void malady$hand(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> info) {
		if (info.getReturnValue() == InteractionResult.SUCCESS) {
			Doors.used(player, pos);
		}
	}
}
