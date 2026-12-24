package dev.malady.test.mixin;

import dev.malady.test.MaladyPictures;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lets the pictures look at the player from the side. Only in the test mod. */
@Mixin(Camera.class)
abstract class CameraTestMixin {
	@Shadow
	private boolean detached;

	@Shadow
	protected abstract void setPosition(double x, double y, double z);

	@Shadow
	protected abstract void setRotation(float yaw, float pitch);

	@Inject(method = "setup", at = @At("RETURN"))
	private void malady$fromTheSide(BlockGetter level, Entity entity, boolean third, boolean mirrored, float partialTick, CallbackInfo info) {
		if (MaladyPictures.fromTheSide) {
			detached = true;
			setPosition(entity.getX() - 3.6, entity.getY() + 1.5, entity.getZ() + 1.2);
			setRotation(-105, 8);
		}
		double[] free = MaladyPictures.camera; // x, y, z, yaw, pitch
		if (free != null) {
			detached = true;
			setPosition(free[0], free[1], free[2]);
			setRotation((float) free[3], (float) free[4]);
		}
	}
}
