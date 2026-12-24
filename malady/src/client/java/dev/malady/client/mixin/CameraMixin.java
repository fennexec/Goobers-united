package dev.malady.client.mixin;

import dev.malady.client.DrinkingClient;
import dev.malady.client.TraumaPose;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Bends the view down with the body when drinking from water, and lets it dip when limping. */
@Mixin(Camera.class)
abstract class CameraMixin {
	@Shadow
	private Vec3 position;

	@Shadow
	protected abstract void setPosition(Vec3 position);

	@Inject(method = "setup", at = @At("TAIL"))
	private void malady$bend(BlockGetter level, Entity entity, boolean detached, boolean mirrored, float partialTick, CallbackInfo info) {
		if (!detached && entity instanceof Player player) {
			DrinkingClient.Pose pose = DrinkingClient.pose(player, partialTick);
			if (pose != null) {
				setPosition(position.add(0, -0.6 * pose.weight() + 0.08 * DrinkingClient.atMouth(pose), 0));
			}
			setPosition(position.add(0, TraumaPose.limpDip(player, partialTick), 0));
		}
	}
}
