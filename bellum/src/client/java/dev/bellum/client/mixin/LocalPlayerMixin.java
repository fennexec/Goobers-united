package dev.bellum.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.bellum.client.gun.GunClient;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Whoever aims walks slower. */
@Mixin(LocalPlayer.class)
abstract class LocalPlayerMixin {
	@ModifyReturnValue(method = "modifyInput", at = @At("RETURN"))
	private Vec2 bellum$aims(Vec2 way) {
		return way.scale(GunClient.slows((LocalPlayer) (Object) this));
	}
}
