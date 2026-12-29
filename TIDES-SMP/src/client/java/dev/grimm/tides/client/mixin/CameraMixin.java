package dev.grimm.tides.client.mixin;

import dev.grimm.tides.client.vfx.CameraAccess;
import dev.grimm.tides.client.vfx.CameraShake;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Heavy impacts shake the view: only the camera moves, never the player. */
@Mixin(Camera.class)
public abstract class CameraMixin implements CameraAccess {
	@org.spongepowered.asm.mixin.Shadow
	protected abstract void setRotation(float yaw, float pitch);

	@Override
	public void tides$rotate(float yaw, float pitch) {
		setRotation(yaw, pitch);
	}

	@Inject(method = "update", at = @At("TAIL"))
	private void tides$shake(DeltaTracker deltaTracker, CallbackInfo ci) {
		CameraShake.apply((Camera) (Object) this, deltaTracker.getGameTimeDeltaPartialTick(false));
	}
}
