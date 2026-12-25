package dev.malady.client.mixin;

import dev.malady.agility.Agility;
import dev.malady.client.agility.AgilityClient;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** One's own player is led over things. */
@Mixin(Player.class)
abstract class PlayerMoveMixin {
	/** Nobody slides off an edge, as nobody sneaks off one. */
	@Inject(method = "isStayingOnGroundSurface", at = @At("HEAD"), cancellable = true)
	private void malady$edge(CallbackInfoReturnable<Boolean> info) {
		if ((Object) this instanceof LocalPlayer player && Agility.sliding(player) != null) {
			info.setReturnValue(true);
		}
	}

	@Inject(method = "travel", at = @At("HEAD"), cancellable = true)
	private void malady$move(Vec3 input, CallbackInfo info) {
		if ((Object) this instanceof LocalPlayer player && AgilityClient.travel(player)) {
			info.cancel();
		}
	}
}
