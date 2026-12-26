package dev.malady.client.mixin;

import dev.malady.client.agility.AgilityClient;
import dev.malady.client.agility.FirstPersonAgility;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Final;
import dev.malady.client.DrinkingClient;
import dev.malady.client.climate.ClimateClient;
import dev.malady.client.TraumaPose;
import dev.malady.client.TreatingClient;
import dev.malady.client.animation.Wound;
import dev.malady.client.hearth.WorkClient;
import dev.malady.client.herbs.MortarWork;
import dev.malady.client.screen.TreatmentScreen;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Bends the view down with the body when drinking from water, kneeling at a wound, and lets it dip when limping. */
@Mixin(Camera.class)
abstract class CameraMixin {
	@Shadow
	private Vec3 position;

	@Shadow
	private boolean detached;

	@Shadow
	@Final
	private Quaternionf rotation;

	@Shadow
	protected abstract void setRotation(float yaw, float pitch);

	/** One sees from outside what one does, beside the close-up. */
	@Unique
	private boolean malady$lookAtWork(BlockGetter level, TreatmentScreen screen, LocalPlayer player, float partialTick) {
		if (!(screen.patient() instanceof AbstractClientPlayer patient)) {
			return false;
		}
		boolean self = patient == player;
		Vec3 feet = player.getPosition(partialTick);
		float facing = Mth.rotLerp(partialTick, player.yBodyRotO, player.yBodyRot);
		Vec3 from = feet.add(-1.5 * Mth.sin(facing * Mth.DEG_TO_RAD), 1.2, 1.5 * Mth.cos(facing * Mth.DEG_TO_RAD));
		Wound wound = Wound.find(patient, screen.part(), screen.lower(), self ? from : feet.add(0, 1.2, 0), partialTick);
		if (wound == null) {
			return false;
		}
		Vec3 way = wound.place().subtract(feet);
		float ahead = self ? facing : (float) Math.toDegrees(Math.atan2(-way.x, way.z));
		float yaw = ahead + screen.around() + 180;
		setRotation(yaw, screen.above());
		Vec3 goal = wound.place().subtract(new Vec3(getLookVector()).scale(self ? 1.6 : 1.9));
		// Then a little past it, so that it is beside the panel and not behind it
		var window = Minecraft.getInstance().getWindow();
		double wide = Math.tan(Math.toRadians(Minecraft.getInstance().options.fov().get() / 2.0)) * window.getWidth() / window.getHeight();
		setRotation(yaw - (float) Math.toDegrees(Math.atan(screen.free() * wide)), screen.above() * 0.8f);
		HitResult wall = level.clip(new ClipContext(wound.place(), goal, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
		if (wall.getType() != HitResult.Type.MISS) {
			goal = wound.place().lerp(wall.getLocation(), 0.85);
		}
		setPosition(goal);
		detached = true;
		return true;
	}

	@Shadow
	public abstract Vector3f getLookVector();

	@Shadow
	protected abstract void setPosition(Vec3 position);

	@Inject(method = "setup", at = @At("HEAD"))
	private void malady$turnAround(BlockGetter level, Entity entity, boolean third, boolean mirrored, float partialTick, CallbackInfo info) {
		if (entity instanceof LocalPlayer player) {
			AgilityClient.turnAround(player, partialTick);
		}
	}

	@Inject(method = "setup", at = @At("TAIL"))
	private void malady$bend(BlockGetter level, Entity entity, boolean third, boolean mirrored, float partialTick, CallbackInfo info) {
		if (Minecraft.getInstance().screen instanceof TreatmentScreen screen && entity == Minecraft.getInstance().player && malady$lookAtWork(level, screen, (LocalPlayer) entity, partialTick)) {
			return;
		}
		if (!detached && entity instanceof Player player) {
			DrinkingClient.Pose pose = DrinkingClient.pose(player, partialTick);
			if (pose != null) {
				setPosition(position.add(0, -0.6 * pose.weight() + 0.08 * DrinkingClient.atMouth(pose), 0));
			}
			WorkClient.Pose work = WorkClient.pose(player, partialTick);
			if (work != null) {
				setPosition(position.add(0, -WorkClient.eyes(work), 0));
				float[] looks = MortarWork.looks(work, position, player.getViewYRot(partialTick), player.getViewXRot(partialTick));
				if (looks != null) {
					setRotation(looks[0], looks[1]);
				}
			}
			TreatingClient.Pose tending = TreatingClient.pose(player, partialTick);
			if (tending != null) {
				setPosition(position.add(0, -tending.stance().kneels() * tending.weight(), 0));
			}
			if (player instanceof LocalPlayer self) {
				setPosition(position.add(0, -FirstPersonAgility.low(self, partialTick), 0));
				float[] lean = FirstPersonAgility.lean(self, partialTick);
				rotation.rotateX(-lean[1] * Mth.DEG_TO_RAD).rotateZ(lean[0] * Mth.DEG_TO_RAD);
			}
			setPosition(position.add(0, TraumaPose.limpDip(player, partialTick) + ClimateClient.tremble(player, partialTick), 0));
		}
	}
}
