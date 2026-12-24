package dev.malady.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** No experience orbs, whoever makes them: mobs, ores, furnaces, fishing, breeding, trading. */
@Mixin(ServerLevel.class)
abstract class ServerLevelMixin {
	@Inject(method = "addEntity", at = @At("HEAD"), cancellable = true)
	private void malady$noOrbs(Entity entity, CallbackInfoReturnable<Boolean> info) {
		if (entity instanceof ExperienceOrb) {
			info.setReturnValue(false);
		}
	}
}
