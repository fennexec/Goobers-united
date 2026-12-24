package dev.malady.mixin;

import dev.malady.needs.Needs;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** No experience, eating whenever one likes, and exertion that reaches {@link Needs}. */
@Mixin(Player.class)
abstract class PlayerMixin {
	@Inject(method = {"giveExperiencePoints", "giveExperienceLevels"}, at = @At("HEAD"), cancellable = true)
	private void malady$noExperience(int amount, CallbackInfo info) {
		info.cancel();
	}

	@Inject(method = "canEat", at = @At("HEAD"), cancellable = true)
	private void malady$mayAlwaysEat(boolean always, CallbackInfoReturnable<Boolean> info) {
		info.setReturnValue(true);
	}

	/** Minecraft reports sprinting, jumping, swimming, mining and fighting here. */
	@Inject(method = "causeFoodExhaustion", at = @At("HEAD"), cancellable = true)
	private void malady$exertion(float amount, CallbackInfo info) {
		if ((Object) this instanceof ServerPlayer player) {
			Needs.exert(player, amount);
		}
		info.cancel();
	}
}
