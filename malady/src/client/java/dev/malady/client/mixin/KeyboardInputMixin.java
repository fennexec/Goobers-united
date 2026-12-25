package dev.malady.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.malady.client.agility.Keys;
import net.minecraft.client.player.KeyboardInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The key for jogging also sneaks where nobody jogs. */
@Mixin(KeyboardInput.class)
abstract class KeyboardInputMixin {
	@ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;isDown()Z", ordinal = 5))
	private boolean malady$sneaks(boolean down) {
		return down || Keys.sneaks();
	}
}
