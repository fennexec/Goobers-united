package dev.bellum.client.mixin;

import dev.bellum.client.bench.BenchClient;
import dev.bellum.client.bench.BenchScreen;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Whoever works at a bench bends over it. */
@Mixin(value = Camera.class, priority = 1500)
abstract class CameraMixin {
	@Shadow
	protected abstract void setPosition(Vec3 at);

	@Shadow
	protected abstract void setRotation(float yaw, float pitch);

	@Inject(method = "setup", at = @At("TAIL"))
	private void bellum$bench(BlockGetter level, Entity entity, boolean detached, boolean mirrored, float partialTick, CallbackInfo info) {
		BenchScreen.Eyes eyes = BenchClient.eyes();
		if (eyes != null) {
			setRotation(eyes.yaw(), eyes.pitch());
			setPosition(eyes.at());
		}
	}
}
