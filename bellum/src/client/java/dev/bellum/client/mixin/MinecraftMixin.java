package dev.bellum.client.mixin;

import dev.bellum.client.gun.GunClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The use key aims. */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	@Shadow
	public LocalPlayer player;

	@Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
	private void bellum$aim(CallbackInfo info) {
		if (GunClient.holds(player) && !GunClient.opens((Minecraft) (Object) this)) {
			info.cancel();
		}
	}
}
