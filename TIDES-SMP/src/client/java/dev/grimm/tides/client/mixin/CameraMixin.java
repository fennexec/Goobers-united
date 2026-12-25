package dev.grimm.tides.client.mixin;

import dev.grimm.tides.client.ability.ViewKick;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
public class CameraMixin {
	@Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true)
	private void tides$viewKick(float partialTick, CallbackInfoReturnable<Float> cir) {
		cir.setReturnValue(cir.getReturnValue() * ViewKick.factor(partialTick));
	}
}
