package dev.bellum.test.mixin;

import dev.bellum.test.BellumPictures;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lets the pictures look at the player from where they like. Only in the test mod. */
@Mixin(value = Camera.class, priority = 2000)
abstract class CameraTestMixin {
	@Shadow
	private boolean detached;

	@Shadow
	protected abstract void setPosition(double x, double y, double z);

	@Shadow
	protected abstract void setRotation(float yaw, float pitch);

	@Inject(method = "setup", at = @At("RETURN"))
	private void bellum$free(BlockGetter level, Entity entity, boolean third, boolean mirrored, float partialTick, CallbackInfo info) {
		double[] free = BellumPictures.camera;
		if (free != null) {
			detached = true;
			setPosition(free[0], free[1], free[2]);
			setRotation((float) free[3], (float) free[4]);
		}
	}
}
