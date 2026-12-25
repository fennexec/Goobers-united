package dev.malady.client.mixin;

import dev.malady.client.agility.DoorSwings;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Doors begin to swing. */
@Mixin(ClientLevel.class)
abstract class ClientLevelMixin {
	@Inject(method = "sendBlockUpdated", at = @At("HEAD"))
	private void malady$swing(BlockPos pos, BlockState before, BlockState after, int flags, CallbackInfo info) {
		DoorSwings.changed((ClientLevel) (Object) this, pos, before, after);
	}
}
