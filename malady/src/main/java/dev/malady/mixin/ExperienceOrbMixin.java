package dev.malady.mixin;

import net.minecraft.world.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Orbs saved in a world before Malady was installed vanish. */
@Mixin(ExperienceOrb.class)
abstract class ExperienceOrbMixin {
	@Inject(method = "tick", at = @At("HEAD"), cancellable = true)
	private void malady$vanish(CallbackInfo info) {
		ExperienceOrb orb = (ExperienceOrb) (Object) this;
		if (!orb.level().isClientSide()) {
			orb.discard();
			info.cancel();
		}
	}
}
