package dev.bellum.client.bench;

import dev.bellum.bench.Act;
import dev.bellum.gun.Grip;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/** One's own piece of work: turns what the mouse does into turns, strokes, blows and a part that is carried. Knows nothing of the screen, only of a ray into the bench. */
final class Work {
	/** Turns and strokes a second; more is not possible, and more than the second makes bad work. */
	private static final float MOST = 4;
	private static final float GOOD = 2.3f;
	private static final float SNAPS = 11;

	/** What is wrong, to be told. */
	enum Fault {
		NONE, FAST, CROOKED, MISSED
	}

	final Act act;
	private float done;
	private float angle;
	private float stroke;
	private float tilt;
	private final Vector3f carry = new Vector3f();
	private final Vector3f aim = new Vector3f();
	/** Seconds since the last blow, and where it goes. */
	private float struck = 9;
	private float blow;
	private boolean holds;
	private boolean guided;
	private boolean free;
	private float snapped;
	private float score;
	private float weight;
	private float pace;
	private Fault fault = Fault.NONE;
	private float faulty;
	private float time;

	Work(Act act) {
		this.act = act;
	}

	/** The hand trembles, more so if it hurts. */
	private Vector3f shakes(Player player) {
		float by = 5 * (Grip.unsteady(player) - 1);
		return new Vector3f(Mth.sin(time * 9.1f) + 0.6f * Mth.sin(time * 23.7f + 1), 0, Mth.sin(time * 11.3f + 2) + 0.6f * Mth.sin(time * 19.9f)).mul(Math.min(by, 14));
	}

	/**
	 * @param from    the eye, on the bench
	 * @param way     where the mouse points
	 * @param held    whether its button is down
	 * @param clicked whether it has just gone down
	 */
	void move(Player player, Vector3f from, Vector3f way, boolean held, boolean clicked, float seconds) {
		time += seconds;
		faulty -= seconds;
		if (faulty <= 0) {
			fault = Fault.NONE;
		}
		if (finished() || seconds <= 0) {
			return;
		}
		switch (act.gesture()) {
			case CRANK -> crank(from, way, held, seconds);
			case STROKE -> stroke(shakes(player), from, way, held, seconds);
			case TAP -> tap(shakes(player), from, way, clicked, seconds);
			case PLACE -> carry(shakes(player), from, way, held, clicked, seconds);
		}
	}

	private void judge(float good, float much, Fault what) {
		score += Mth.clamp(good, 0, 1) * much;
		weight += much;
		if (good < 0.7f) {
			fault = what;
			faulty = 0.8f;
		}
	}

	/** How fast it has gone for a moment, a second: a mouse moves in small jumps. */
	private float pace(float by, float seconds) {
		return pace = Mth.lerp(1 - (float) Math.exp(-seconds / 0.12f), pace, by / seconds);
	}

	private void crank(Vector3f from, Vector3f way, boolean held, float seconds) {
		if (!held) {
			return;
		}
		Vector3f middle = Layout.middle(act, done);
		Vector3f quarter = Layout.quarter(act);
		Vector3f top = Layout.top(act);
		Vector3f at = meet(from, way, middle, new Vector3f(quarter).cross(top));
		if (at == null || at.sub(middle).length() < 7) {
			return;
		}
		float wanted = (float) (Mth.atan2(at.dot(quarter), at.dot(top)) / Mth.TWO_PI);
		float ahead = Mth.positiveModulo(wanted - angle, 1);
		if (ahead > 0.6f) { // the hand is behind the knob
			return;
		}
		float by = Math.min(ahead, MOST * seconds);
		angle += by;
		done = Math.min(1, angle / act.times());
		judge(1.6f - 0.6f * pace(by, seconds) / GOOD, by, Fault.FAST);
	}

	private void stroke(Vector3f shakes, Vector3f from, Vector3f way, boolean held, float seconds) {
		Layout.Place tool = Layout.held(act, motion());
		Vector3f at = meet(from, way, tool.at(), new Vector3f(0, 1, 0));
		if (at == null || !held) {
			tilt = Mth.lerp(Math.min(1, 8 * seconds), tilt, 0);
			return;
		}
		at.add(shakes);
		Vector3f[] ends = Layout.stroke(act, done);
		Vector3f along = new Vector3f(ends[1]).sub(ends[0]);
		at.sub(ends[0]);
		float wanted = Mth.clamp(at.dot(along) / along.lengthSquared(), 0, 1);
		float aside = at.dot(new Vector3f(along).cross(0, 1, 0).normalize());
		tilt = Mth.lerp(Math.min(1, 12 * seconds), tilt, Mth.clamp(-aside * 0.3f, -14, 14));
		float by = Mth.clamp(wanted - stroke, -MOST * 1.6f * seconds, MOST * 1.6f * seconds);
		stroke += by;
		float pace = pace(by, seconds);
		if (by > 0) { // only one way cuts
			done = Math.min(1, done + by / act.times());
			float crooked = (Math.abs(aside) - 24) / 60;
			float fast = 0.5f * (pace / (GOOD * 1.6f) - 1);
			judge(1 - Math.max(0, crooked) - Math.max(0, fast), by, crooked > fast ? Fault.CROOKED : Fault.FAST);
		}
	}

	private void tap(Vector3f shakes, Vector3f from, Vector3f way, boolean clicked, float seconds) {
		float before = struck;
		struck += seconds;
		if (before < 0.09f && struck >= 0.09f) {
			done = Math.min(1, done + blow / act.times());
			if (done > 0.995f) {
				done = 1;
			}
		}
		if (struck < 0.24f) {
			return;
		}
		Vector3f pin = Layout.pin(act, done);
		Vector3f at = meet(from, way, pin, new Vector3f(0, 1, 0));
		if (at == null) {
			return;
		}
		aim.set(at.sub(pin).add(shakes));
		if (aim.length() > 60) {
			aim.normalize(60);
		}
		if (clicked) {
			float off = aim.length();
			struck = 0;
			blow = off < 26 ? 1 : 0; // beside it, nothing goes in
			judge(1 - (off - 5) / 24, 1, Fault.MISSED);
		}
	}

	private void carry(Vector3f shakes, Vector3f from, Vector3f way, boolean held, boolean clicked, float seconds) {
		Vector3f goal = Layout.goal(act);
		Vector3f before = Layout.before(act);
		Vector3f out = Layout.out(act);
		if (snapped > 0) {
			snapped += seconds;
			carry.lerp(goal, Math.min(1, 22 * seconds));
			if (snapped > 0.16f) {
				carry.set(goal);
				done = 1;
			}
			return;
		}
		Vector3f grip = Layout.grip(act);
		Vector3f at = meet(from, way, new Vector3f(grip).add(0, 10, 0), new Vector3f(0, 1, 0));
		if (at == null) {
			return;
		}
		at.sub(grip);
		if (clicked) {
			holds = new Vector3f(at.x - carry.x, 0, at.z - carry.z).length() < 58;
		}
		if (!held || !holds) {
			holds = false;
			if (!guided && (free || out == null)) { // falls back to where it lay
				carry.lerp(free ? out : new Vector3f(), Math.min(1, 9 * seconds));
			}
			return;
		}
		if (guided) {
			Vector3f along = new Vector3f(goal).sub(before);
			Vector3f now = new Vector3f(before).lerp(goal, inWay());
			float to = Mth.clamp(new Vector3f(at.x, 0, at.z).sub(before.x, 0, before.z).dot(along) / along.lengthSquared(), inWay(), 1);
			float in = Mth.approach(inWay(), to, 5 * seconds);
			carry.set(before).lerp(goal, in);
			if (now.distance(goal) < 5) {
				snapped = 0.01f;
			}
			return;
		}
		if (out != null && !free) {
			float in = Mth.approach(carry.length() / out.length(), Mth.clamp(new Vector3f(at.x, 0, at.z).dot(out) / out.lengthSquared(), 0, 1), 5 * seconds);
			carry.set(out).mul(in);
			free = in > 0.97f;
			return;
		}
		at.add(shakes).y = 14;
		carry.lerp(at, Math.min(1, 24 * seconds));
		Vector3f first = before == null ? goal : before;
		if (new Vector3f(carry.x - first.x, 0, carry.z - first.z).length() < SNAPS) {
			if (before == null) {
				snapped = 0.01f;
			} else {
				guided = true;
				carry.set(before);
			}
		}
	}

	/** How far it has slid into its place, 0 to 1. */
	private float inWay() {
		Vector3f before = Layout.before(act);
		return Mth.clamp(carry.distance(before) / Layout.goal(act).distance(before), 0, 1);
	}

	/** Where a ray meets a plane, or null. */
	@Nullable
	private static Vector3f meet(Vector3f from, Vector3f way, Vector3f on, Vector3f normal) {
		float across = way.dot(normal);
		float far = Math.abs(across) < 1.0E-4f ? -1 : new Vector3f(on).sub(from).dot(normal) / across;
		return far < 0 ? null : new Vector3f(way).mul(far).add(from);
	}

	Motion motion() {
		float shown = done;
		if (act.gesture() == Act.Gesture.PLACE && done < 1) {
			Vector3f goal = Layout.goal(act);
			Vector3f out = Layout.out(act);
			float close = Mth.clamp(1 - new Vector3f(carry).sub(goal).length() / Math.max(1, goal.length()), 0, 1);
			shown = out != null ? free ? 0.4f + 0.6f * close : 0.4f * Math.min(1, carry.length() / out.length()) : guided ? 0.6f + 0.4f * inWay() : 0.6f * close;
		}
		float lifted = struck < 0.09f ? 1 - struck / 0.09f : Mth.clamp((struck - 0.1f) / 0.14f, 0, 1);
		return new Motion(shown, angle, stroke, new Vector3f(carry), new Vector3f(aim), lifted, tilt, true);
	}

	boolean finished() {
		return done >= 1;
	}

	/** Percent. */
	int quality() {
		return weight == 0 ? 100 : Math.round(100 * score / weight);
	}

	Fault fault() {
		return fault;
	}
}
