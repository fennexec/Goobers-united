package dev.malady.client.animation;

import dev.malady.client.TreatingClient;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Arms that go where they should, whatever the animation says: to the wound of another player, or out to the one who helps. */
public final class Reaching {
	/** An arm that is held out to someone, in pixels of the model. */
	public record Offer(Vector3f to, boolean right, float weight) {
	}

	public static final RenderStateDataKey<Offer> OFFER = RenderStateDataKey.create(() -> "malady offered arm");
	/** From the shoulder to the palm, in pixels. */
	private static final float ARM = 10;
	/** So far a scalpel sticks out of the hand. */
	private static final float INSTRUMENT = 4;
	private static final float SHOULDER_BACK = 2.5f;
	private static final float SHOULDER_FORTH = 3;

	private Reaching() {
	}

	/** Both hands to the wound, and the eyes as well. */
	public static void tend(HumanoidModel<?> model, TreatingClient.Pose pose) {
		Vector3f wound = pose.wound();
		look(model.head, wound, pose.weight());
		for (int side = -1; side <= 1; side += 2) { // -1 is the right
			boolean works = side < 0 == pose.rightWorks();
			Vector3f hand = new Vector3f(wound);
			if (pose.pulse()) {
				if (works) { // two fingers on top, quite still
					hand.set(pose.hand() == null ? wound : pose.hand());
				} else { // carries the arm from below
					hand.add(side * 1.5f, 2.6f, 0.5f);
				}
			} else if (!works) {
				hand.add(side * 3.5f, 1.5f, 0); // holds still beside it
			} else if (pose.hand() != null) {
				hand.set(pose.hand());
			} else {
				hand.add(busy(pose, side));
			}
			ModelPart arm = side < 0 ? model.rightArm : model.leftArm;
			if (works && Holding.instrument(pose.item())) { // its point is at the wound, not the hand
				Vector3f back = new Vector3f(arm.x, arm.y, arm.z).sub(hand);
				hand.add(back.mul(INSTRUMENT / Math.max(back.length(), 0.01f)));
			}
			aim(arm, hand, pose.weight());
		}
	}

	/** The working hand at a wound of one's own. The other arm and the rest are as the animation says. */
	public static void tendOwn(HumanoidModel<?> model, TreatingClient.Pose pose) {
		if (pose.pulse()) { // the arm comes up before the chest, its wrist to the fingers of the other
			ModelPart arm = pose.rightWorks() ? model.leftArm : model.rightArm;
			aim(arm, new Vector3f(pose.rightWorks() ? 0.5f : -0.5f, 7.6f, -7.6f), pose.weight());
		}
		Vector3f hand = Wound.onOwn(model, pose.part(), pose.lower());
		TreatingClient.Work work = pose.work();
		if (pose.pulse()) {
			look(model.head, new Vector3f(hand), 0.85f * pose.weight());
			if (work != null) {
				hand.add(-0.5f * work.right(), -1.5f * work.off(), -0.5f * work.lower());
			}
			aim(pose.rightWorks() ? model.rightArm : model.leftArm, hand.add(0, -0.6f, 0), pose.weight());
			return;
		}
		if (work == null) {
			hand.add(busy(pose, pose.rightWorks() ? -1 : 1));
		} else { // as one sees it oneself: right is -x
			hand.add(-1.3f * work.right(), 1.3f * work.lower(), -1 - 2 * work.off());
		}
		aim(pose.rightWorks() ? model.rightArm : model.leftArm, hand, pose.weight());
	}

	/** What a hand does when nobody tells how. */
	private static Vector3f busy(TreatingClient.Pose pose, int side) {
		float turn = pose.ticks() / 20 * Mth.TWO_PI;
		if (pose.wraps()) {
			return new Vector3f(3 * Mth.cos(turn), 1.5f * Mth.sin(turn), 2 * Mth.sin(turn));
		}
		float pull = Math.max(0, Mth.sin(turn)); // in, and a longer pull out
		return new Vector3f(side * (0.5f + 2 * pull), -3 * pull, 3.5f * pull);
	}

	/** Holds an arm out, as far as a shoulder turns. */
	public static void offer(HumanoidModel<?> model, Offer offer) {
		ModelPart arm = offer.right ? model.rightArm : model.leftArm;
		int side = offer.right ? -1 : 1;
		Vector3f way = new Vector3f(offer.to).sub(arm.x, arm.y, arm.z);
		float outward = (float) Mth.clamp(Math.atan2(side * way.x, -way.z), Math.toRadians(-25), Math.toRadians(110));
		Vector3f to = new Vector3f(side * Mth.sin(outward), 0.3f, -Mth.cos(outward)); // a little lower than the shoulder, however near the other is
		turn(arm, to, offer.weight);
	}

	private static void look(ModelPart head, Vector3f at, float weight) {
		Vector3f way = new Vector3f(at).sub(head.x, head.y - 4, head.z);
		float yaw = (float) Mth.clamp(Math.atan2(-way.x, -way.z), -1.2, 1.2);
		float pitch = (float) Mth.clamp(Math.atan2(way.y, Mth.sqrt(way.x * way.x + way.z * way.z)), -1.1, 0.75);
		head.xRot = Mth.lerp(weight, head.xRot, pitch);
		head.yRot = Mth.rotLerpRad(weight, head.yRot, yaw);
		head.zRot = Mth.lerp(weight, head.zRot, 0);
	}

	/**
	 * Turns an arm with what it holds.
	 *
	 * @param way  where the arm points, from the shoulder
	 * @param tool where the handle in its hand points
	 */
	public static void swing(ModelPart arm, Vector3f way, Vector3f tool, float weight) {
		Vector3f y = new Vector3f(way).normalize();
		Vector3f z = new Vector3f(tool).sub(new Vector3f(y).mul(y.dot(tool))).normalize().negate(); // an arm that hangs holds it ahead
		Vector3f turn = new Matrix3f(new Vector3f(y).cross(z), y, z).getNormalizedRotation(new Quaternionf()).getEulerAnglesZYX(new Vector3f());
		arm.xRot = Mth.rotLerpRad(weight, arm.xRot, turn.x);
		arm.yRot = Mth.rotLerpRad(weight, arm.yRot, turn.y);
		arm.zRot = Mth.rotLerpRad(weight, arm.zRot, turn.z);
	}

	/** Turns an arm so that its palm is at a place; the shoulder gives a little. */
	public static void aim(ModelPart arm, Vector3f place, float weight) {
		Vector3f way = new Vector3f(place).sub(arm.x, arm.y, arm.z);
		float length = way.length();
		turn(arm, way, weight);
		way.mul(weight * Mth.clamp(length - ARM, -SHOULDER_BACK, SHOULDER_FORTH) / Math.max(length, 0.01f));
		arm.x += way.x;
		arm.y += way.y;
		arm.z += way.z;
	}

	/** An arm hangs along +y. It is lifted around x and then turned around y. */
	private static void turn(ModelPart arm, Vector3f way, float weight) {
		float lift = (float) -Math.acos(Mth.clamp(way.y / Math.max(way.length(), 0.01f), -1, 1));
		float around = (float) Math.atan2(-way.x, -way.z);
		arm.xRot = Mth.lerp(weight, arm.xRot, lift);
		arm.yRot = Mth.rotLerpRad(weight, arm.yRot, around);
		arm.zRot = Mth.lerp(weight, arm.zRot, 0);
	}
}
