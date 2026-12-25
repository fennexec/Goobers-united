package dev.grimm.tides.client.mixin;

import dev.grimm.tides.client.ability.BloodSight;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Blood Sight's outlines, drawn by the game's own glowing outline, on this client only. */
@Mixin(Minecraft.class)
public class MinecraftGlowMixin {
	@Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true)
	private void tides$bloodSight(Entity entity, CallbackInfoReturnable<Boolean> cir) {
		if (BloodSight.sees(entity)) {
			cir.setReturnValue(true);
		}
	}
}
