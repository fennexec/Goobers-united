package dev.malady.client.agility;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.agility.Move;
import dev.malady.client.animation.FirstPersonArm;
import dev.malady.client.api.Hands;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.function.BiConsumer;

/** One's own hands: they are where they really hold on, on the edge or on the ground. */
public final class FirstPersonAgility {
	/** The arm is no longer than that. */
	private static final float REACH = 1.05f;
	private static final Vector3f SHOULDER = new Vector3f(0.34f, -0.5f, 0.12f);
	/** How far below or above the middle of the view a hand may be: who looks ahead still sees it. */
	private static final float SEEN = 0.52f;
	/** Out of sight. */
	private static final Vector3f AWAY = new Vector3f(0.45f, -1.15f, -0.45f);

	private FirstPersonAgility() {
	}

	/** Whether a hand is needed for it, so that it holds nothing in sight. */
	public static boolean busy(LocalPlayer player, HumanoidArm arm, float partialTick) {
		AgilityClient.Over over = AgilityClient.over(player, partialTick);
		if (over != null) {
			return over.move().kind() != Move.Kind.VAULT || arm != player.getMainArm();
		}
		DoorHands.Pose door = DoorHands.of(player, partialTick);
		if (door != null && door.right() == (arm == HumanoidArm.RIGHT)) {
			return true;
		}
		Hanging.Pose hanging = Hanging.of(player, partialTick);
		if (hanging != null && hanging.weight() > 0.05f) {
			return true;
		}
		if (slides(player, partialTick) > 0.05f) {
			return arm != player.getMainArm();
		}
		AgilityClient.Crawl crawl = AgilityClient.crawl(player, partialTick);
		return crawl != null && crawling(player, crawl) > 0.05f && !Hands.kept(player, arm);
	}

	private static float slides(LocalPlayer player, float partialTick) {
		Running.Pose running = Running.of(player, partialTick);
		return running == null ? 0 : running.slide();
	}

	/** Who lies still or does something with a hand sees it as ever. */
	private static float crawling(LocalPlayer player, AgilityClient.Crawl crawl) {
		return player.isUsingItem() || player.swinging ? 0 : crawl.weight() * crawl.moves();
	}

	public static void inView(PoseStack poses, LocalPlayer player, float partialTick, BiConsumer<HumanoidArm, PoseStack> draw) {
		AgilityClient.Over over = AgilityClient.over(player, partialTick);
		AgilityClient.Crawl crawl = over == null ? AgilityClient.crawl(player, partialTick) : null;
		Hanging.Pose hanging = over == null ? Hanging.of(player, partialTick) : null;
		DoorHands.Pose door = DoorHands.of(player, partialTick);
		for (HumanoidArm arm : HumanoidArm.values()) {
			if (!busy(player, arm, partialTick)) {
				continue;
			}
			int side = arm == HumanoidArm.RIGHT ? 1 : -1;
			if (door != null && door.right() == side > 0) {
				poses.pushPose();
				if (door.barges()) {
					DoorHands.shield(poses, door);
				} else {
					place(poses, door.handle(), side, door.weight());
				}
				draw.accept(arm, poses);
				poses.popPose();
				continue;
			}
			Vec3 hand;
			float weight;
			if (over != null) {
				Move move = over.move();
				float up = move.rise() + move.pull();
				boolean vault = move.kind() == Move.Kind.VAULT;
				hand = move.hand(over.ticks(), side * (vault ? 0.2f : 0.27f));
				float letGo = vault ? move.ticks() - (move.down() > 0 ? 1.5f : 3) : up + 0.5f;
				weight = (move.kind() == Move.Kind.PULL ? 1 : smooth(over.ticks() / (move.rise() * 0.8f))) * (1 - smooth((over.ticks() - letGo) / 3));
			} else if (hanging != null) {
				hand = side > 0 ? hanging.right() : hanging.left();
				weight = hanging.weight() * smooth(1.6f * Mth.cos((player.getViewYRot(partialTick) - hanging.yaw()) * Mth.DEG_TO_RAD)); // not seen by who looks away
			} else if (slides(player, partialTick) > 0.05f) { // over the ground beside the body
				float yaw = player.getViewYRot(partialTick) * Mth.DEG_TO_RAD;
				float out = side * 0.42f;
				hand = player.getPosition(partialTick).add(-Mth.sin(yaw) * 0.55 - Mth.cos(yaw) * out, 0.06, Mth.cos(yaw) * 0.55 - Mth.sin(yaw) * out);
				weight = slides(player, partialTick);
			} else if (crawl == null) {
				continue;
			} else {
				float phase = crawl.phase() + (side > 0 ? 0 : 0.5f);
				float ahead = 0.3f + 0.62f * AgilityPose.stroke(phase);
				float yaw = player.getViewYRot(partialTick) * Mth.DEG_TO_RAD;
				float out = side * (0.36f - 0.12f * AgilityPose.stroke(phase));
				hand = player.getPosition(partialTick).add(-Mth.sin(yaw) * ahead - Mth.cos(yaw) * out, 0.05 + 0.13 * AgilityPose.raised(phase), Mth.cos(yaw) * ahead - Mth.sin(yaw) * out);
				weight = smooth(crawling(player, crawl));
			}
			poses.pushPose();
			place(poses, hand, side, weight);
			draw.accept(arm, poses);
			poses.popPose();
		}
	}

	private static float smooth(float at) {
		return (float) Mth.smoothstep(Mth.clamp(at, 0, 1));
	}

	/** Puts the hand to a place in the world. */
	private static void place(PoseStack poses, Vec3 place, int side, float weight) {
		Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
		Vector3f hand = new Quaternionf(camera.rotation()).conjugate().transform(place.subtract(camera.getPosition()).toVector3f());
		hand.x *= side; // to the arm's own side, as all is measured there
		if (hand.length() > REACH) {
			hand.normalize(REACH);
		}
		hand.z = Math.min(hand.z, -0.55f);
		hand.y = Mth.clamp(hand.y, SEEN * hand.z, -SEEN * hand.z);
		hand = new Vector3f(AWAY).lerp(hand, weight);
		Vector3f way = new Vector3f(hand).sub(SHOULDER);
		FirstPersonArm.place(poses, hand, FirstPersonArm.turn(way.x, way.y, way.z, 0), side > 0);
	}

	/** How far the eyes are below those of one who stands, in blocks. */
	public static float low(LocalPlayer player, float partialTick) {
		AgilityClient.Over over = AgilityClient.over(player, partialTick);
		if (over == null) {
			Hanging.Pose hanging = Hanging.of(player, partialTick);
			return hanging == null ? 0 : 0.16f * hanging.weight() * Mth.sin(hanging.caught() * 0.5f) * (float) Math.exp(-hanging.caught() * 0.2f); // the arms give when they catch the body
		}
		Move move = over.move();
		if (move.kind() == Move.Kind.PULL) {
			return 0.2f * Mth.sin(over.ticks() / move.ticks() * Mth.PI) * over.weight();
		}
		float bell = Mth.sin(over.ticks() / move.ticks() * Mth.PI);
		return over.weight() * (move.kind() == Move.Kind.VAULT ? (0.2f + 0.8f * (move.lift() - move.top())) * bell * bell : 0.3f * bell * bell);
	}

	/** How the view leans, in degrees: to the side and down. */
	public static float[] lean(LocalPlayer player, float partialTick) {
		if (!Minecraft.getInstance().options.bobView().get()) {
			return new float[2];
		}
		AgilityClient.Over over = AgilityClient.over(player, partialTick);
		if (over != null) {
			Move move = over.move();
			float far = over.ticks() / move.ticks();
			if (move.kind() == Move.Kind.VAULT) {
				float bell = Mth.sin(far * Mth.PI) * over.weight();
				return new float[] {(over.right() ? 6 : -6) * bell, 4 * bell};
			}
			float strain = Mth.sin(over.ticks() * 0.75f) * over.weight() * (1 - far);
			return new float[] {1.8f * strain, 7 * Mth.sin(Mth.clamp((far - 0.45f) / 0.55f, 0, 1) * Mth.PI) * over.weight()};
		}
		DoorHands.Pose door = DoorHands.of(player, partialTick);
		if (door != null) {
			return DoorHands.lean(door);
		}
		Hanging.Pose hanging = Hanging.of(player, partialTick);
		if (hanging != null) {
			return new float[] {2.5f * hanging.sway() * hanging.weight(), 0};
		}
		float slides = slides(player, partialTick);
		if (slides > 0) {
			return new float[] {(player.getMainArm() == HumanoidArm.RIGHT ? -5 : 5) * slides, -2 * slides};
		}
		AgilityClient.Crawl crawl = AgilityClient.crawl(player, partialTick);
		return crawl == null ? new float[2] : new float[] {2.2f * Mth.sin(crawl.phase() * Mth.TWO_PI) * crawl.moves() * crawl.weight(), 0};
	}
}
