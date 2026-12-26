package dev.malady.mixin;

import dev.malady.hunting.Hunting;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.PanicGoal;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Wounded animals run away from who shot them, not in circles. */
@Mixin(PanicGoal.class)
abstract class PanicGoalMixin {
	@Shadow
	@Final
	protected PathfinderMob mob;
	@Shadow
	protected double posX;
	@Shadow
	protected double posY;
	@Shadow
	protected double posZ;

	@Inject(method = "shouldPanic", at = @At("HEAD"), cancellable = true)
	private void malady$flees(CallbackInfoReturnable<Boolean> info) {
		if (Hunting.fleeing(mob)) {
			info.setReturnValue(true);
		}
	}

	@Inject(method = "findRandomPosition", at = @At("HEAD"), cancellable = true)
	private void malady$away(CallbackInfoReturnable<Boolean> info) {
		Vec3 to = Hunting.fleeing(mob) ? Hunting.away(mob) : null;
		if (to != null) {
			posX = to.x;
			posY = to.y;
			posZ = to.z;
			info.setReturnValue(true);
		}
	}
}
