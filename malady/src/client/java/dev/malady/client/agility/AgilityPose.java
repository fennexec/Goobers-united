package dev.malady.client.agility;

import dev.malady.agility.Move;
import dev.malady.client.animation.Reaching;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** How others see it. Places are in pixels of the model: +y down with the ground at 24, -z ahead, the right side at -x. */
public final class AgilityPose {
	private static final float HIP = 12;

	/** Where the hands hold on, in the model, beside how the player moves. */
	public record Hold(AgilityClient.Over over, Vector3f left, Vector3f right) {
	}

	private AgilityPose() {
	}

	/** Bends the upper body ahead in the hips. */
	private static void bend(HumanoidModel<?> model, float angle) {
		float cos = Mth.cos(angle);
		float sin = Mth.sin(angle);
		model.body.xRot += angle;
		for (ModelPart part : new ModelPart[] {model.body, model.head, model.leftArm, model.rightArm}) {
			float up = HIP - part.y;
			part.y = HIP - up * cos;
			part.z -= up * sin;
		}
	}

	/** Turns all of the body around a place. Every part by itself, so that whatever is worn on it follows. */
	private static void turn(HumanoidModel<?> model, Quaternionf turn, Vector3f around, Vector3f shift) {
		for (ModelPart part : new ModelPart[] {model.head, model.body, model.leftArm, model.rightArm, model.leftLeg, model.rightLeg}) {
			Vector3f place = turn.transform(new Vector3f(part.x, part.y, part.z).sub(around)).add(around).add(shift);
			part.x = place.x;
			part.y = place.y;
			part.z = place.z;
			Vector3f angles = new Quaternionf(turn).mul(new Quaternionf().rotationZYX(part.zRot, part.yRot, part.xRot)).getEulerAnglesZYX(new Vector3f());
			part.xRot = angles.x;
			part.yRot = angles.y;
			part.zRot = angles.z;
		}
	}

	private static void leg(ModelPart leg, float ahead, float out, float weight) {
		leg.xRot = Mth.lerp(weight, leg.xRot, -ahead);
		leg.zRot = Mth.lerp(weight, leg.zRot, out);
	}

	private static float over(float from, float to, float at) {
		return (float) Mth.smoothstep(Mth.clamp((at - from) / (to - from), 0, 1));
	}

	public static void apply(HumanoidModel<?> model, Hold hold) {
		if (hold.over.move().kind() == Move.Kind.VAULT) {
			vault(model, hold);
		} else {
			climb(model, hold);
		}
	}

	/** One hand on it, and the legs swing over at the other side. */
	private static void vault(HumanoidModel<?> model, Hold hold) {
		AgilityClient.Over over = hold.over;
		Move move = over.move();
		float weight = over.weight();
		int side = over.right() ? 1 : -1; // of the hand that is put down, the one without a tool: 1 is the left
		float rise = move.rise();
		float all = move.ticks();
		float across = rise + move.cross();
		float feet = all - 0.3f * move.down(); // are down about then
		float swing = over(rise * 0.3f, rise + 1.5f, over.ticks()) * (1 - over(across - (move.down() > 0 ? 0.5f : 1.5f), feet, over.ticks()));
		float down = move.down() > 0 ? Mth.clamp((over.ticks() - across) / move.down(), 0, 1) : 1 - swing;
		float low = over(rise * 0.3f, rise + 1.5f, over.ticks()) * (1 - (move.down() > 0 ? down * down : down)); // sits on the hand until the way itself goes down
		float land = over(across - (move.down() > 0 ? 0.5f : 2), feet, over.ticks());
		ModelPart leading = side > 0 ? model.rightLeg : model.leftLeg;
		ModelPart following = side > 0 ? model.leftLeg : model.rightLeg;
		// Pushed off with one leg, then both beside the body, then the first one down again
		leg(leading, 1.25f * swing + 0.55f * land * weight, side * 0.3f * swing, weight);
		leg(following, Mth.lerp(swing, -0.5f * (1 - land), 0.75f) - 0.35f * land, side * 0.42f * swing, weight);
		bend(model, (0.2f + 0.25f * swing) * weight);
		turn(model, new Quaternionf().rotateZ(side * 0.78f * swing * weight), new Vector3f(0, 2, 0), new Vector3f(-side * 1.5f * swing, (9 + 17 * (move.lift() - move.top())) * low, 0).mul(weight));
		model.head.zRot *= 0.35f; // stays level
		ModelPart planted = side > 0 ? model.leftArm : model.rightArm;
		ModelPart other = side > 0 ? model.rightArm : model.leftArm;
		float hand = over(rise * 0.2f, rise * 0.9f, over.ticks()) * (1 - over(all - (move.down() > 0 ? 1 : 3), all + (move.down() > 0 ? 1.5f : 0), over.ticks())); // lets go once the feet are down
		Reaching.aim(planted, side > 0 ? hold.left : hold.right, hand * weight);
		Reaching.aim(other, new Vector3f(other.x - side * 7, other.y + 3, other.z + 4 - 9 * land), 0.85f * weight);
	}

	/** Takes hold of the edge, walks up the wall while the arms pull, presses the body up, and gets a leg over. */
	private static void climb(HumanoidModel<?> model, Hold hold) {
		AgilityClient.Over over = hold.over;
		Move move = over.move();
		float weight = over.weight();
		float now = over.ticks();
		float held = move.rise();
		float up = held + move.pull();
		float pull = over(held, up, now);
		float cross = over(up - 1, move.ticks(), now);
		float knee = over(up - 5, up, now) * (1 - over(up + 2.5f, move.ticks(), now));
		float walk = Mth.sin((now - held) * 0.75f) * over(held, held + 2, now) * (1 - over(up - 5, up - 1, now));
		ModelPart first = over.right() ? model.rightLeg : model.leftLeg;
		ModelPart second = over.right() ? model.leftLeg : model.rightLeg;
		float follows = Mth.sin(Mth.clamp((now - up - 1.5f) / 4.5f, 0, 1) * Mth.PI);
		leg(first, 0.35f * (1 - cross) * (1 - knee) + 0.5f * walk + 1.45f * knee, (over.right() ? 1 : -1) * 0.25f * knee, weight);
		leg(second, 0.35f * (1 - pull) - 0.5f * walk - 0.15f * knee + 0.8f * follows, 0, weight);
		bend(model, (0.12f + 0.95f * over(held + move.pull() * 0.45f, up, now)) * (1 - cross) * weight);
		float low = 8.5f * over(held + move.pull() * 0.3f, up, now) * (1 - cross) * weight; // hangs below the edge
		low += 12 * (1 - Mth.cos(Math.min(Math.abs(first.xRot), Math.abs(second.xRot)))) * cross * weight; // one foot stands on it
		turn(model, new Quaternionf(), new Vector3f(), new Vector3f(0, low, 0));
		float hands = (move.kind() == Move.Kind.PULL ? 1 : over(0, held * 0.8f, now)) * (1 - over(up + 1, up + 4, now)) * weight;
		Reaching.aim(model.leftArm, hold.left, hands);
		Reaching.aim(model.rightArm, hold.right, hands);
	}

	private static boolean swings(HumanoidModel.ArmPose pose) {
		return pose == HumanoidModel.ArmPose.EMPTY || pose == HumanoidModel.ArmPose.ITEM;
	}

	/** What differs between the paces. Angles are in radians, ways in pixels of the model. */
	private record Gait(float knee, float heel, float lift, float arms, float armsUp, float inwards, float twist, float lean, float flight, float impact) {
		private static final Gait WALK = new Gait(0.62f, 0.6f, 0.9f, 0.55f, 0.08f, 0.05f, 0.07f, 0.04f, 0, 0);
		private static final Gait JOG = new Gait(0.88f, 0.8f, 1.1f, 0.85f, 0.4f, 0.15f, 0.1f, 0.13f, 0.8f, 1.3f);
		private static final Gait SPRINT = new Gait(1.22f, 1.1f, 1.6f, 1.3f, 0.5f, 0.45f, 0.15f, 0.33f, 0.5f, 1.9f);

		private Gait to(Gait other, float at) {
			return new Gait(Mth.lerp(at, knee, other.knee), Mth.lerp(at, heel, other.heel), Mth.lerp(at, lift, other.lift), Mth.lerp(at, arms, other.arms), Mth.lerp(at, armsUp, other.armsUp),
					Mth.lerp(at, inwards, other.inwards), Mth.lerp(at, twist, other.twist), Mth.lerp(at, lean, other.lean), Mth.lerp(at, flight, other.flight), Mth.lerp(at, impact, other.impact));
		}
	}

	/** How hard the weight is on the standing leg: quickly after the foot is down, then slowly pushed up again. Once for each foot. */
	private static float impact(float phase) {
		return Mth.sin(Mth.PI * (float) Math.pow(Mth.positiveModulo(phase, Mth.PI) / Mth.PI, 0.65));
	}

	/**
	 * A calm walk that sinks into every step, a jog that bounces, or a sprint: bent ahead with long steps and pumping arms.
	 * The body goes up and down and the shoulders turn against the legs, but nothing sways to the sides.
	 */
	public static void run(HumanoidModel<?> model, Running.Pose pose, HumanoidRenderState state) {
		float weight = pose.steps() * (1 - pose.slide());
		if (weight < 0.01f || state.isCrouching || state.swimAmount > 0) {
			return;
		}
		Gait gait = Gait.WALK.to(Gait.JOG.to(Gait.SPRINT, pose.sprint()), pose.run());
		float moves = Mth.clamp(state.walkAnimationSpeed * 1.6f, 0, 1); // slow steps are small ones
		float phase = pose.phase();
		float stride = Mth.cos(phase); // of the right leg, 1 is ahead
		stride = Mth.lerp(0.5f * pose.run(), stride, Mth.sin(stride * Mth.HALF_PI)) * moves; // a run stays longer in its widest step, and is quicker in between
		float ground = (1 - pose.air()) * moves * weight;
		float impact = impact(phase) * gait.impact * ground;
		float blow = 1 - Mth.sin(state.attackTime * Mth.PI);
		for (int side = -1; side <= 1; side += 2) { // -1 is the right
			float step = side < 0 ? stride : -stride;
			ModelPart leg = side < 0 ? model.rightLeg : model.leftLeg;
			leg(leg, (step > 0 ? gait.knee : gait.heel) * step + 0.12f * pose.sprint() * pose.run(), 0, weight); // the knee comes higher than the heel goes back
			float swings = side < 0 ? -Mth.sin(phase) : Mth.sin(phase); // above 0 while it goes ahead through the air
			leg.y -= gait.lift * Math.max(0, swings) * moves * weight;
			if (swings <= 0) {
				leg.y -= impact; // without knees, the standing leg goes into the hip
			}
			ModelPart arm = side < 0 ? model.rightArm : model.leftArm;
			HumanoidModel.ArmPose holds = side < 0 ? state.rightArmPose : state.leftArmPose;
			if (swings(holds)) {
				float free = weight * blow;
				float wide = holds == HumanoidModel.ArmPose.ITEM ? 0.6f : 1;
				float swing = -step; // against the leg
				float up = holds == HumanoidModel.ArmPose.ITEM ? Math.max(gait.armsUp, 0.3f) : gait.armsUp;
				arm.xRot = Mth.lerp(free, arm.xRot, -up - gait.arms * wide * swing);
				arm.yRot = Mth.lerp(free, arm.yRot, side * (0.12f * pose.run() + gait.inwards * Math.max(0, swing))); // ahead and inwards, in a sprint up to the middle
				arm.zRot = Mth.lerp(free, arm.zRot, -side * 0.05f);
			}
		}
		if (state.attackTime == 0) {
			float twist = gait.twist * stride * weight;
			model.body.yRot = twist;
			for (ModelPart arm : new ModelPart[] {model.leftArm, model.rightArm}) {
				float x = arm.x;
				arm.x = x * Mth.cos(twist);
				arm.z -= x * Mth.sin(twist);
			}
		}
		bend(model, gait.lean * moves * weight + 0.04f * impact);
		float sinks = 0.8f * HIP * (1 - Mth.cos(gait.knee * stride)) * (1 - pose.run()) * ground; // so that the feet of a wide step stay on the ground
		float flies = gait.flight * stride * stride * ground; // between two steps of a run
		turn(model, new Quaternionf(), new Vector3f(), new Vector3f(0, sinks + impact - flies, 0));
		model.head.zRot = 0;
	}

	/** In the air: a long leap while running, one knee drawn up while standing; the arms keep the balance. And a moment to soften the landing. */
	public static void jump(HumanoidModel<?> model, Running.Pose pose, HumanoidRenderState state) {
		float free = 1 - pose.slide();
		float air = pose.air() * free;
		float run = Math.max(pose.run(), 0.7f * pose.walk());
		float sprint = pose.sprint();
		if (air > 0) {
			float rises = Mth.clamp(pose.climbs() / 0.4f, -1, 1) * 0.5f + 0.5f; // 1 going up, 0 coming down
			ModelPart lead = pose.leftLeads() ? model.leftLeg : model.rightLeg;
			ModelPart trail = pose.leftLeads() ? model.rightLeg : model.leftLeg;
			float far = Mth.lerp(run, 0.75f, Mth.lerp(sprint, 0.95f, 1.35f));
			leg(lead, Mth.lerp(rises, Mth.lerp(run, 0.12f, 0.6f), far), 0, air);
			leg(trail, -Mth.lerp(run, Mth.lerp(rises, -0.2f, 0.25f), Mth.lerp(sprint, 0.65f, 1.1f) * Mth.lerp(rises, 0.55f, 1)), 0, air);
			lead.y -= 1.5f * rises * air;
			for (int side = -1; side <= 1; side += 2) { // -1 is the right
				HumanoidModel.ArmPose holds = side < 0 ? state.rightArmPose : state.leftArmPose;
				if (!swings(holds)) {
					continue;
				}
				ModelPart arm = side < 0 ? model.rightArm : model.leftArm;
				float weight = air * (1 - Mth.sin(state.attackTime * Mth.PI)) * (holds == HumanoidModel.ArmPose.ITEM ? 0.7f : 1);
				boolean ahead = pose.leftLeads() == side < 0; // against the legs
				float leaps = ahead ? -Mth.lerp(sprint, 1.1f, 1.6f) : Mth.lerp(sprint, 0.5f, 0.9f);
				arm.xRot = Mth.lerp(weight, arm.xRot, Mth.lerp(run, Mth.lerp(rises, -0.35f, -1.25f), leaps));
				arm.yRot = Mth.lerp(weight, arm.yRot, ahead ? side * 0.25f * run : 0);
				arm.zRot = Mth.lerp(weight, arm.zRot, -side * Mth.lerp(rises, Mth.lerp(run, 0.95f, 0.6f), 0.2f));
			}
			bend(model, Mth.lerp(run, 0.1f, 0.14f) * air);
		}
		float land = pose.lands() * free * Mth.lerp(run, 1, 0.45f);
		if (land > 0) {
			ModelPart lead = pose.leftLeads() ? model.leftLeg : model.rightLeg;
			ModelPart trail = pose.leftLeads() ? model.rightLeg : model.leftLeg;
			lead.xRot -= 0.5f * land * (1 - run);
			trail.xRot += 0.4f * land * (1 - run);
			bend(model, 0.3f * land);
			turn(model, new Quaternionf(), new Vector3f(), new Vector3f(0, 1.5f * land, 0));
		}
	}

	/** On the hip, one leg ahead and the other one drawn up, leaning back on one hand. */
	public static void slide(HumanoidModel<?> model, Running.Pose pose, HumanoidRenderState state) {
		float weight = pose.slide();
		if (weight == 0) {
			return;
		}
		int side = state.mainArm == HumanoidArm.RIGHT ? 1 : -1; // of the hand on the ground: 1 is the left
		ModelPart ahead = side > 0 ? model.leftLeg : model.rightLeg;
		ModelPart drawn = side > 0 ? model.rightLeg : model.leftLeg;
		ModelPart ground = side > 0 ? model.leftArm : model.rightArm;
		ModelPart other = side > 0 ? model.rightArm : model.leftArm;
		leg(ahead, 1.5f, -side * 0.08f, weight);
		leg(drawn, 1.92f, side * 0.22f, weight);
		model.body.yRot *= 1 - weight;
		bend(model, -0.85f * weight);
		turn(model, new Quaternionf().rotateY(side * 0.3f * weight).rotateZ(-side * 0.12f * weight), new Vector3f(0, HIP, 0), new Vector3f(0, 9.6f * weight, 0));
		model.head.xRot = Mth.lerp(weight, model.head.xRot, Mth.clamp(state.xRot * Mth.DEG_TO_RAD, -0.6f, 0.35f));
		model.head.zRot = 0;
		Reaching.aim(ground, new Vector3f(ground.x + side * 5, 23.5f, ground.z + 4), weight);
		Reaching.aim(other, new Vector3f(other.x - side * 6, other.y - 1, other.z - 7), weight * (state.rightArmPose == HumanoidModel.ArmPose.EMPTY && side > 0 || state.leftArmPose == HumanoidModel.ArmPose.EMPTY && side < 0 ? 1 : 0.7f));
	}

	/** Hangs on both hands with the feet against the wall, and swings a little; or pushes off it. */
	public static void hang(HumanoidModel<?> model, Hanging.InModel hanging) {
		Hanging.Pose pose = hanging.pose();
		float weight = pose.weight();
		if (weight > 0) {
			float swing = 0.75f * Mth.sin(pose.caught() * 0.4f) * (float) Math.exp(-pose.caught() * 0.11f); // the legs go on when the hands stop
			float idle = 0.05f * Mth.sin(hanging.age() * 0.09f);
			float steps = Mth.sin(hanging.age() * 0.25f) * Math.min(1, Math.abs(pose.sway()));
			leg(model.rightLeg, 0.12f + swing + idle + 0.22f * steps, 0.05f - 0.22f * pose.sway(), weight);
			leg(model.leftLeg, 0.42f + 0.8f * swing - idle - 0.22f * steps, -0.05f - 0.22f * pose.sway(), weight);
			model.leftLeg.y = Mth.lerp(weight, model.leftLeg.y, 11.2f); // one knee is drawn up
			turn(model, new Quaternionf().rotateZ(0.12f * pose.sway() * weight).rotateX(-0.06f * swing * weight), new Vector3f(0, -4, 0), new Vector3f(0, 0, -0.8f * weight));
			model.head.zRot *= 0.3f;
			Reaching.aim(model.leftArm, hanging.left(), weight);
			Reaching.aim(model.rightArm, hanging.right(), weight);
		}
		if (pose.leap() >= 0) {
			float far = Mth.clamp(pose.leap() / 11, 0, 1);
			float tuck = Mth.sin(Mth.sqrt(far) * Mth.PI);
			leg(model.rightLeg, 1.35f * tuck, 0.08f, tuck);
			leg(model.leftLeg, 0.55f * tuck - 0.5f * far, -0.08f, tuck);
			bend(model, 0.35f * tuck);
			for (int side = -1; side <= 1; side += 2) {
				ModelPart arm = side < 0 ? model.rightArm : model.leftArm;
				arm.xRot = Mth.lerp(tuck, arm.xRot, -1.9f + 1.4f * far);
				arm.zRot = Mth.lerp(tuck, arm.zRot, -side * 0.75f);
			}
		}
	}

	/** How far a limb is drawn up: slowly pushed back, and quickly ahead again. */
	static float stroke(float phase) {
		float at = Mth.positiveModulo(phase, 1);
		return at < 0.58f ? 1 - at / 0.58f : (float) Mth.smoothstep((at - 0.58f) / 0.42f);
	}

	/** How high it is lifted for that. */
	static float raised(float phase) {
		float at = Mth.positiveModulo(phase, 1);
		return at < 0.58f ? 0 : Mth.sin((at - 0.58f) / 0.42f * Mth.PI);
	}

	/** Low over the ground on the elbows: an arm reaches out and pulls while the knee of the other side is drawn up and pushes, and the back winds with it. */
	public static void crawl(HumanoidModel<?> model, AgilityClient.Crawl crawl, HumanoidRenderState state) {
		float weight = crawl.weight();
		float moves = crawl.moves();
		float down = weight * Mth.HALF_PI;
		float wind = Mth.sin(crawl.phase() * Mth.TWO_PI) * moves * weight;
		for (int side = -1; side <= 1; side += 2) { // -1 is the right
			ModelPart leg = side < 0 ? model.rightLeg : model.leftLeg;
			float drawn = Mth.lerp(moves, side < 0 ? 0.35f : 0, stroke(crawl.phase() + (side < 0 ? 0.5f : 0))); // with the other arm
			leg.xRot *= 1 - weight;
			leg.zRot = Mth.lerp(weight, leg.zRot, -side * (0.07f + 0.3f * drawn));
			leg.y -= 3.5f * drawn * weight; // without knees, the hip goes along
			leg.yRot = Mth.lerp(weight, leg.yRot, -side * 0.2f * drawn);
		}
		model.body.yRot *= 1 - weight;
		bend(model, -0.24f * weight);
		Quaternionf turn = new Quaternionf().rotateZ(0.13f * wind).rotateY(0.1f * Mth.cos(crawl.phase() * Mth.TWO_PI) * moves * weight).rotateX(down);
		turn(model, turn, new Vector3f(), new Vector3f(0, 24 - 24 * Mth.cos(down) - 2.2f * Mth.sin(down), -6 * weight));

		model.head.xRot = Mth.lerp(weight, state.xRot * Mth.DEG_TO_RAD, Mth.clamp(state.xRot * Mth.DEG_TO_RAD, -0.8f, 0.45f));
		model.head.yRot = state.yRot * Mth.DEG_TO_RAD;
		model.head.zRot = -0.06f * wind;
		for (int side = -1; side <= 1; side += 2) {
			boolean right = side < 0;
			ModelPart arm = right ? model.rightArm : model.leftArm;
			float phase = crawl.phase() + (right ? 0 : 0.5f);
			float ahead = stroke(phase);
			float raised = raised(phase);
			Vector3f still = new Vector3f(side * 4, 23, model.head.z - 9.5f + (right ? 0 : 1.5f)); // leans on both
			Vector3f hand = new Vector3f(side * (7.5f - 2.5f * ahead + 1.5f * raised), 23 - 2.5f * raised, model.head.z - 1 - 12 * ahead);
			float busy = state.isUsingItem ? 1 : state.attackArm == HumanoidArm.RIGHT == right ? Mth.sin(state.attackTime * Mth.PI) : 0;
			Reaching.aim(arm, still.lerp(hand, moves), weight * (1 - busy));
		}
	}
}
