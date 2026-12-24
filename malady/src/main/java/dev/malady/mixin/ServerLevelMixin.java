package dev.malady.mixin;

import dev.malady.device.HiddenDucts;
import dev.malady.needs.Needs;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** No experience orbs, whoever makes them: mobs, ores, furnaces, fishing, breeding, trading. And nights that rest the sleepers, and hidden ducts whose block is gone. */
@Mixin(ServerLevel.class)
abstract class ServerLevelMixin {
	@Shadow
	@Final
	private List<ServerPlayer> players;

	@Inject(method = "addEntity", at = @At("HEAD"), cancellable = true)
	private void malady$noOrbs(Entity entity, CallbackInfoReturnable<Boolean> info) {
		if (entity instanceof ExperienceOrb) {
			info.setReturnValue(false);
		}
	}

	/** Called after every change of a block. */
	@Inject(method = "updatePOIOnBlockStateChange", at = @At("HEAD"))
	private void malady$uncoverDucts(BlockPos pos, BlockState before, BlockState after, CallbackInfo info) {
		HiddenDucts.changed((ServerLevel) (Object) this, pos, after);
	}

	/** Only called when a night was skipped. */
	@Inject(method = "wakeUpAllPlayers", at = @At("HEAD"))
	private void malady$morning(CallbackInfo info) {
		players.stream().filter(ServerPlayer::isSleeping).forEach(Needs::sleptThroughNight);
	}
}
