package dev.bellum.client.gun;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.bellum.client.effect.Effects;
import dev.bellum.client.model.Geometry;
import dev.bellum.client.model.HeldModel;
import dev.bellum.client.model.Jammed;
import dev.bellum.client.model.Models;
import dev.bellum.client.model.Movement;
import dev.bellum.gun.Cartridge;
import dev.bellum.gun.Dirt;
import dev.bellum.gun.GunItem;
import dev.bellum.gun.GunState;
import dev.bellum.gun.Jam;
import dev.malady.client.api.Hands;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.Set;

/** The gun before one's own eyes, and both hands on it. */
public final class GunView {
	/** How far back the slide goes, in millimetres. */
	public static final float OPEN = 36;
	/** Blocks for a millimetre. */
	private static final float SCALE = 1 / 255f;
	/** Arms are smaller than Minecraft's, or nothing would be seen of the gun. */
	private static final float ARM = 0.78f;
	private static final Vector3f HIP = new Vector3f(0.25f, -0.225f, -0.74f);
	/** The line over the sights, in millimetres above the grip. */
	private static final float SIGHTS = 44.6f;
	private static final float SIGHTS_AWAY = -0.66f;
	private static final float SLIDE_TICKS = 1.7f;

	/** A weight on a spring that is pushed and swings back. */
	private static final class Spring {
		private final float stiff;
		private final float damped;
		private float at;
		private float speed;

		private Spring(float stiff, float damped) {
			this.stiff = stiff;
			this.damped = damped;
		}

		private void push(float by) {
			speed += by;
		}

		/** Swings around that instead of 0. */
		private void run(float seconds, float to) {
			at -= to;
			run(seconds);
			at += to;
		}

		private void run(float seconds) {
			for (float left = Math.min(seconds, 0.25f); left > 0; left -= 0.004f) { // in short steps, whatever the frame rate
				float step = Math.min(left, 0.004f);
				speed += (-stiff * at - damped * speed) * step;
				at += speed * step;
			}
		}
	}

	private static final Spring BACK = new Spring(420, 26);
	private static final Spring UP = new Spring(260, 21);
	private static final Spring ROLL = new Spring(300, 18);
	private static final Spring VIEW_UP = new Spring(150, 20);
	private static final Spring VIEW_SIDE = new Spring(150, 20);
	// What the gun's weight does when the eyes turn, the body starts and stops, or lands
	private static final Spring TURN_X = new Spring(130, 17);
	private static final Spring TURN_Y = new Spring(130, 17);
	private static final Spring ASIDE = new Spring(70, 13);
	private static final Spring ALONG = new Spring(70, 13);
	private static final Spring FALL = new Spring(110, 13);
	private static float yaw;
	private static float pitch;
	private static boolean grounded = true;
	private static float worldFov = 70;
	private static float handFov = 70;
	private static float viewUp;
	private static float viewSide;
	private static float time;
	private static float dry = -100;

	private GunView() {
	}

	/** @param weak 1 for sound arms, more for hurt ones */
	static void kick(RandomSource random, float aim, float weak) {
		float hold = (1 - 0.3f * aim) * weak;
		BACK.push(30 * hold);
		UP.push(29 * hold);
		ROLL.push((random.nextFloat() - 0.35f) * 34 * hold);
		VIEW_UP.push((26 + 7 * random.nextFloat()) * weak);
		VIEW_SIDE.push((random.nextFloat() - 0.42f) * 17 * weak);
	}

	static void dryFire() {
		dry = time;
	}

	/** Once a frame. */
	private static void run(LocalPlayer player, float partialTick) {
		float now = player.tickCount + partialTick;
		float seconds = Mth.clamp((now - time) / 20, 0, 0.25f);
		time = now;
		for (Spring spring : new Spring[] {BACK, UP, ROLL, VIEW_UP, VIEW_SIDE}) {
			spring.run(seconds);
		}
		float turnedX = Mth.wrapDegrees(player.getViewYRot(partialTick) - yaw);
		float turnedY = player.getViewXRot(partialTick) - pitch;
		yaw += turnedX;
		pitch += turnedY;
		if (Math.abs(turnedX) < 40 && Math.abs(turnedY) < 40) {
			TURN_X.at = Mth.clamp(TURN_X.at - 0.16f * turnedX, -7, 7);
			TURN_Y.at = Mth.clamp(TURN_Y.at - 0.16f * turnedY, -6, 6);
		}
		TURN_X.run(seconds);
		TURN_Y.run(seconds);
		float d = player.getYRot() * Mth.DEG_TO_RAD;
		double x = player.getX() - player.xo;
		double z = player.getZ() - player.zo;
		ASIDE.run(seconds, Mth.clamp((float) (-x * Mth.cos(d) - z * Mth.sin(d)) / 0.216f, -1.5f, 1.5f));
		ALONG.run(seconds, Mth.clamp((float) (-x * Mth.sin(d) + z * Mth.cos(d)) / 0.216f, -1.5f, 1.5f));
		float falls = (float) (player.getY() - player.yo);
		if (player.onGround() && !grounded) {
			FALL.push(-3.2f);
		}
		grounded = player.onGround();
		FALL.run(seconds, grounded ? 0 : Mth.clamp(-1.4f * falls, -0.6f, 0.9f));
		// The eyes go up with the gun and come most of the way back
		float up = VIEW_UP.at;
		float side = VIEW_SIDE.at;
		float rises = up - viewUp;
		player.turn((side - viewSide) / 0.15, -(rises > 0 ? rises : 0.8f * rises) / 0.15);
		viewUp = up;
		viewSide = side;
	}

	private static boolean shotNow(LocalPlayer player, float partialTick) {
		return HandlingClient.sinceShot(player, partialTick) < 0.9f;
	}

	/** Remembers how wide the world and the hands are seen, which is not the same. */
	public static void fov(boolean world, float degrees) {
		if (world) {
			worldFov = degrees;
		} else {
			handFov = degrees;
		}
	}

	/** Where in the world something is seen that belongs to the gun. */
	private static Vec3 inWorld(PoseStack poses) {
		Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
		Vector3f at = poses.last().pose().getTranslation(new Vector3f());
		new Quaternionf(camera.rotation()).conjugate().transform(at);
		float wider = (float) (Math.tan(worldFov * Mth.DEG_TO_RAD / 2) / Math.tan(handFov * Mth.DEG_TO_RAD / 2));
		at.mul(wider, wider, 1);
		return camera.getPosition().add(new Vec3(camera.rotation().transform(at)));
	}

	/** The head goes along with what the hands do. For the world only, so that the gun moves against it. */
	public static void look(PoseStack poses, float partialTick) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null || !Minecraft.getInstance().options.getCameraType().isFirstPerson() || !(player.getMainHandItem().getItem() instanceof GunItem item)) {
			return;
		}
		poses.mulPose(Axis.ZP.rotationDegrees(0.35f * ROLL.at));
		HandlingClient.Now doing = HandlingClient.now(player, partialTick);
		Movement movement = doing == null ? null : Models.movement(item.model(), doing.handling().animation());
		if (movement != null) {
			Movement.Pose pose = new Movement.Pose();
			movement.apply(pose, doing.seconds());
			Vector3f turns = pose.at("camera").rotation();
			poses.mulPose(new Quaternionf().rotationXYZ(turns.x * Mth.DEG_TO_RAD, turns.y * Mth.DEG_TO_RAD, turns.z * Mth.DEG_TO_RAD));
		}
	}

	/** In view space: x to the right, y up, -z ahead. */
	public static void submit(PoseStack poses, SubmitNodeCollector collector, LocalPlayer player, float partialTick, int light) {
		run(player, partialTick);
		if (!(player.getMainHandItem().getItem() instanceof GunItem item) || !GunClient.free(player, partialTick) || player.isScoping()) {
			return;
		}
		Geometry model = Models.geometry(item.model());
		if (model == null) {
			return;
		}
		if (shotNow(player, partialTick)) {
			light = LightTexture.FULL_BRIGHT; // lit by its own flame
		}
		boolean right = player.getMainArm() == HumanoidArm.RIGHT;
		GunState state = GunItem.state(player.getMainHandItem());
		HandlingClient.Now doing = HandlingClient.now(player, partialTick);
		float shot = HandlingClient.sinceShot(player, partialTick);

		Movement.Pose pose = new Movement.Pose();
		Set<String> hidden = new HashSet<>(HeldModel.missing(state.magazine().orElse(null)));
		if (doing != null) {
			Movement movement = Models.movement(item.model(), doing.handling().animation());
			if (movement != null) {
				movement.apply(pose, doing.seconds());
			}
			int out = doing.handling().magazineOut();
			if (out >= 0) { // one goes, another comes, whatever the server has said by now
				boolean before = doing.ticks() < out + 0.3f;
				if (before && doing.loaded() || !before && doing.handling().magazineIn() >= 0) {
					hidden.removeAll(Set.of("magazine", "follower", "round"));
				} else {
					hidden.addAll(Set.of("magazine", "follower", "round"));
				}
			}
		}
		Vector3f slide = pose.at("slide").position();
		if (state.open() || shot < SLIDE_TICKS) {
			slide.z += state.open() ? OPEN * Math.min(1, shot / 0.5f) : OPEN * Mth.sin(Math.min(1, shot / SLIDE_TICKS + 0.12f) * Mth.PI);
		}
		Jam jam = HandlingClient.jam(player, partialTick);
		slide.z = Mth.clamp(Math.max(slide.z, Jammed.open(jam)), 0, OPEN);
		float cocks = Math.max(slide.z / OPEN, jam != Jam.DUD && (state.chamber().isPresent() || state.open() || jam != Jam.NONE) ? 1 : 0);
		pose.at("hammer").rotation().x += 30 * cocks;
		float pull = Math.max(shot < 3 ? 1 - shot / 3 : 0, time - dry < 3 && time >= dry ? 1 - (time - dry) / 3 : 0);
		pose.at("trigger").rotation().x += -16 * pull;
		pose.at("safety").rotation().x += state.safe() ? 0 : -18;

		float drops = GunClient.drops(partialTick);
		pose.at("left_hand").position().add(-60 * drops, -260 * drops, 40 * drops);

		poses.pushPose();
		place(poses, player, right, pull, partialTick);
		for (HumanoidArm arm : HumanoidArm.values()) {
			if (player.isInvisible() || Hands.busy(player, arm, partialTick) || drops == 1 && arm != player.getMainArm()) {
				continue;
			}
			arm(poses, collector, model, pose, player, arm, arm == player.getMainArm(), light);
		}
		model.submit(poses, collector, pose, hidden, Dirt.grade(state.dirt()), light, OverlayTexture.NO_OVERLAY);
		Jammed.submit(poses, collector, model, pose, jam, state.chamber().orElse(Cartridge.FMJ_9MM), false, light);
		poses.pushPose();
		model.enter(poses, "muzzle", pose);
		Vec3 muzzle = inWorld(poses);
		if (shot < 1.1f) {
			Effects.flash(poses, collector, 74, player.tickCount, true);
		}
		poses.popPose();
		slide.z = 0; // the opening is where the case leaves, not where the slide has gone
		poses.pushPose();
		model.enter(poses, "port", pose);
		Vec3 port = inWorld(poses);
		poses.translate(100, 0, 0);
		Effects.ownGun(muzzle, port, inWorld(poses).subtract(port).normalize());
		poses.popPose();
		poses.popPose();
	}

	/** Puts the gun before the eyes, and makes a unit a millimetre. */
	private static void place(PoseStack poses, LocalPlayer player, boolean right, float pull, float partialTick) {
		float aim = GunClient.aim(partialTick);
		float rest = 1 - aim;
		float low = GunClient.low(partialTick);
		float prone = GunClient.prone(partialTick);
		Hands.Gait gait = Hands.gait(player, partialTick);
		int side = right ? 1 : -1;
		float[] drift = GunClient.drift(player, partialTick);
		poses.mulPose(Axis.YP.rotationDegrees(-drift[0]));
		poses.mulPose(Axis.XP.rotationDegrees(-drift[1]));
		float breath = Mth.sin((player.tickCount + partialTick) * 0.075f);
		float walks = GunClient.walks(player, partialTick) * (1 - low);
		float stride = GunClient.stride(player, partialTick);
		float sways = walks * Mth.lerp(aim, 1, 0.12f);
		float heavy = Mth.lerp(aim, 1, 0.22f);

		Vector3f hip = new Vector3f(side * HIP.x, HIP.y + 0.0035f * breath, HIP.z);
		hip.lerp(new Vector3f(side * 0.13f, -0.215f, -0.72f), prone);
		if (prone > 0 && Hands.busy(player, GunClient.other(player), partialTick)) { // pushed ahead over the ground
			hip.add(0, -0.03f * prone * Mth.cos(2 * stride), 0.03f * prone * Mth.sin(stride));
		}
		float step = Mth.sin(gait.phase());
		float bounce = 0.5f + 0.5f * Mth.cos(2 * gait.phase());
		hip.add(low * (-side * 0.03f + 0.035f * step), low * (-0.07f + 0.035f * bounce), low * 0.05f);
		Vector3f at = hip.lerp(new Vector3f(0, -SIGHTS * SCALE, SIGHTS_AWAY), aim);
		// Comes up in a bow, close to the body, not on a straight line
		float bow = Mth.sin(aim * Mth.PI);
		at.add(-side * 0.012f * bow, -0.016f * bow, 0.035f * bow);
		// A step carries it to the side and lets it sink when the foot is down; the wrists follow a little later
		at.add(sways * 0.013f * Mth.sin(stride), -sways * 0.0085f * (1 + Mth.cos(2 * stride)), 0);
		at.add(-0.010f * ASIDE.at * heavy, 0.05f * FALL.at * heavy, 0.014f * ALONG.at * heavy);
		at.add(0.0035f * TURN_X.at * heavy, -0.003f * TURN_Y.at * heavy, 0);
		poses.translate(at.x, at.y, at.z);
		poses.mulPose(Axis.YP.rotationDegrees(side * (4.5f * rest * (1 - 0.6f * prone) + low * (24 + 4 * step)) + sways * 0.9f * Mth.sin(stride - 0.5f) - TURN_X.at * heavy * 0.8f));
		poses.mulPose(Axis.XP.rotationDegrees(2 * rest - low * (32 - 3 * bounce) + sways * 0.7f * Mth.cos(2 * stride - 0.7f) - TURN_Y.at * heavy * 0.8f + 6 * FALL.at * heavy - ALONG.at * 0.8f * heavy));
		poses.mulPose(Axis.ZP.rotationDegrees(side * (-2 * rest + low * 10 + 7 * prone * rest + 5 * bow + 9 * GunClient.drops(partialTick) * rest) - sways * 1.5f * Mth.sin(stride - 0.3f) - 2.6f * ASIDE.at * Mth.lerp(aim, 1, 0.45f) + 0.5f * TURN_X.at * heavy));
		// Turns around the wrist when it kicks
		poses.translate(0, -0.12f, 0.06f + 0.05f * BACK.at);
		poses.mulPose(Axis.XP.rotationDegrees(5.5f * UP.at - 0.5f * pull));
		poses.mulPose(Axis.ZP.rotationDegrees(-side * ROLL.at * 1.6f));
		poses.translate(0, 0.12f, -0.06f);
		poses.scale(SCALE, SCALE, SCALE);
	}

	/** Draws an arm whose palm is at the hand's bone. For the left-handed the hands change places. */
	private static void arm(PoseStack poses, SubmitNodeCollector collector, Geometry model, Movement.Pose pose, LocalPlayer player, HumanoidArm arm, boolean main, int light) {
		boolean right = arm == HumanoidArm.RIGHT;
		int side = right ? 1 : -1;
		poses.pushPose();
		model.enter(poses, main ? "right_hand" : "left_hand", pose);
		if (main) {
			poses.translate(side * 7, 2, 6);
			poses.mulPose(Axis.YP.rotationDegrees(side * 14));
			poses.mulPose(Axis.XP.rotationDegrees(24));
		} else {
			poses.translate(side * 13, 0, 1);
			poses.mulPose(Axis.YP.rotationDegrees(side * 33));
			poses.mulPose(Axis.XP.rotationDegrees(27));
		}
		float blocks = ARM / SCALE;
		poses.scale(blocks, blocks, blocks);
		// Minecraft's arm hangs from (5, 2) in sixteenths, tilted by 0.1, with the palm 8.5 below and 1 outwards
		poses.mulPose(Axis.XP.rotationDegrees(-90));
		poses.translate(side * 1 / 16f, -8.5f / 16, 0);
		poses.mulPose(new Quaternionf().rotationZ(-side * 0.1f));
		poses.translate(side * 5 / 16f, -2 / 16f, 0);
		AvatarRenderer<net.minecraft.client.player.AbstractClientPlayer> renderer = Minecraft.getInstance().getEntityRenderDispatcher().getPlayerRenderer(player);
		var skin = player.getSkin().body().texturePath();
		if (right) {
			renderer.renderRightHand(poses, collector, light, skin, player.isModelPartShown(PlayerModelPart.RIGHT_SLEEVE));
		} else {
			renderer.renderLeftHand(poses, collector, light, skin, player.isModelPartShown(PlayerModelPart.LEFT_SLEEVE));
		}
		poses.popPose();
	}
}
