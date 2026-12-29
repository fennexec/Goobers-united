package dev.bellum.client.bench;

import dev.bellum.bench.Act;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.EnumSet;
import java.util.Set;

/** Where everything is on the bench, in millimetres: x to the right, y up from its top, z to the worker. tools/bench.py builds what stands there. */
final class Layout {
	static final float WIDE = 660;
	/** A gun that lies on the mat: its muzzle to the left and its left side up. The gun's middle is there. */
	private static final Vector3f MAT = new Vector3f(552, 20.6f, 190);
	private static final Quaternionf LYING = new Quaternionf().setFromNormalized(new Matrix3f(new Vector3f(0, -1, 0), new Vector3f(0, 0, -1), new Vector3f(1, 0, 0)));
	private static final float D = Mth.DEG_TO_RAD;
	/** Muzzle to the left. */
	private static final Quaternionf UPRIGHT = new Quaternionf().rotationY(90 * D);
	/** Muzzle to the right. */
	private static final Quaternionf OVERHEAD = new Quaternionf().rotationY(90 * D).rotateX(180 * D);
	/** A tool that points away from the worker. */
	private static final Quaternionf AWAY = new Quaternionf().rotationY(-90 * D);
	private static final Vector3f CRANK = new Vector3f(95, 262, 238);
	private static final Vector3f WINDER = new Vector3f(330, 105, 190);
	/** Outline of the rough frame's underside, see tools/bench.py. */
	private static final float[][] FRAME_EDGE = {{-139, -10}, {-72, -10}, {-70, -31}, {-22, -31}, {-10, -101}, {54, -101}};

	record Place(Vector3f at, Quaternionf turn) {
		Place to(Place other, float by) {
			return new Place(new Vector3f(at).lerp(other.at, by), new Quaternionf(turn).slerp(other.turn, by));
		}

		Place moved(Vector3f by) {
			return new Place(new Vector3f(at).add(by), turn);
		}

		Vector3f of(float x, float y, float z) {
			return turn.transform(new Vector3f(x, y, z)).add(at);
		}
	}

	enum Part {
		BAR(Act.DRILL, Act.RIFLE), BARREL(Act.SAW, Act.MAGAZINE), SLIDE_BLOCK(Act.SAW, Act.FILE_SLIDE), OFFCUT(Act.SAW, Act.FILE_GRIPS), SLIDE(Act.FILE_SLIDE, Act.MAGAZINE),
		FRAME_BLOCK(Act.FILE_FRAME, Act.FILE_FRAME), FRAME(Act.FILE_FRAME, Act.MAGAZINE), GRIP_BLOCK(Act.FILE_GRIPS, Act.FILE_GRIPS), GRIPS(Act.FILE_GRIPS, Act.MAGAZINE),
		SPRING(Act.TRIGGER, Act.MAGAZINE), TRIGGER(Act.SPRING, Act.MAGAZINE), HAMMER(Act.SPRING, Act.MAGAZINE), MAGAZINE(Act.SPRING, Act.MAGAZINE),
		FIRST_PIN(Act.TRIGGER_PIN, Act.TRIGGER_PIN), SECOND_PIN(Act.HAMMER_PIN, Act.HAMMER_PIN);

		private final Act from;
		private final Act to;

		Part(Act from, Act to) {
			this.from = from;
			this.to = to;
		}

		boolean seen(Act act) {
			if (act.cleans()) {
				return switch (this) {
					case BARREL, SLIDE, FRAME, GRIPS, SPRING, TRIGGER, HAMMER, MAGAZINE -> true;
					default -> false;
				};
			}
			return act.compareTo(from) >= 0 && act.compareTo(to) <= 0;
		}
	}

	enum Tool {
		FILE, SAW, HAMMER, DRIVER, ROD, WINDER, BRUSH, BORE, OILER
	}

	private Layout() {
	}

	// ------------------------------------------------------------------ parts

	/** Beside its place in the gun, which lies on the mat: so far up from the grip, and back from the muzzle, as the gun sees it. */
	private static Place lying(float up, float back) {
		return new Place(new Vector3f(MAT.x + back, MAT.y, MAT.z - up), LYING);
	}

	private static Place centred(Vector3f at, Quaternionf turn, float x, float y, float z) {
		return new Place(turn.transform(new Vector3f(x, y, z)).negate().add(at), turn);
	}

	/** Where something was before an act. */
	static Place was(Part part, Act act) {
		return act.previous() != null ? place(part, act.previous()) : act.cleans() ? lying(0, 0) : place(part, act);
	}

	/** Of a gun that is taken apart and put together again: it lies as when it was made. */
	private static Place placeCleaned(Part part, Act act) {
		boolean open = act.compareTo(Act.SLIDE_OFF) >= 0 && act.compareTo(Act.SLIDE_BACK) < 0;
		return switch (part) {
			case SLIDE -> open ? lying(52, 0) : lying(0, 0);
			case SPRING -> act.compareTo(Act.SPRING_OUT) >= 0 && act.compareTo(Act.SPRING_IN) < 0 ? lying(-96, -14) : placeCleaned(Part.SLIDE, act);
			case BARREL -> act == Act.BRUSH_BARREL ? new Place(new Vector3f(411, 51, 191.6f), UPRIGHT)
					: act.compareTo(Act.BARREL_OUT) >= 0 && act.compareTo(Act.BARREL_IN) < 0 ? lying(-78, -14) : placeCleaned(Part.SLIDE, act);
			case MAGAZINE -> act != Act.MAGAZINE_IN ? lying(-4, 64) : lying(0, 0);
			default -> lying(0, 0);
		};
	}

	/** Whether the spring is to be seen, and not inside the gun. */
	static boolean springSeen(Act act) {
		return act.cleans() ? act.compareTo(Act.SLIDE_OFF) >= 0 && act.compareTo(Act.SLIDE_BACK) <= 0 : act.compareTo(Act.SLIDE_ON) <= 0;
	}

	/** Where something is during an act; for what is carried in it, at its end. */
	static Place place(Part part, Act act) {
		if (act.cleans()) {
			return placeCleaned(part, act);
		}
		int now = act.ordinal();
		return switch (part) {
			case BAR -> act == Act.DRILL ? new Place(new Vector3f(95, 13, 165), new Quaternionf()) : new Place(new Vector3f(273, 77, 194), new Quaternionf().rotationZ(-90 * D));
			case BARREL -> now <= Act.RIFLE.ordinal() ? new Place(new Vector3f(411, 51, 194), UPRIGHT) : now < Act.FIT_BARREL.ordinal() ? lying(-78, -14) : place(Part.SLIDE, act);
			case SPRING -> now <= Act.SPRING.ordinal() ? new Place(new Vector3f(427, 88.4f, 190), UPRIGHT) : now < Act.FIT_SPRING.ordinal() ? lying(-96, -14) : place(Part.SLIDE, act);
			case SLIDE_BLOCK, OFFCUT, SLIDE -> {
				if (now < Act.SAW.ordinal()) {
					yield new Place(new Vector3f(520, 0, 70), UPRIGHT);
				}
				if (now <= (part == Part.OFFCUT ? Act.SAW : Act.FILE_SLIDE).ordinal()) {
					yield new Place(new Vector3f(365, 51, 198.5f), UPRIGHT);
				}
				yield part == Part.OFFCUT ? centred(new Vector3f(425, 18, 64), new Quaternionf().rotationY(70 * D), 0, 29, 51) : now < Act.SLIDE_ON.ordinal() ? lying(52, 0) : lying(0, 0);
			}
			case FRAME_BLOCK, FRAME -> now < Act.FILE_FRAME.ordinal() ? new Place(new Vector3f(480, 40, 70), OVERHEAD) : act == Act.FILE_FRAME ? new Place(new Vector3f(288, 74, 200.4f), OVERHEAD) : lying(0, 0);
			case GRIP_BLOCK, GRIPS -> now < Act.FILE_GRIPS.ordinal() ? new Place(new Vector3f(600, 100, 64), OVERHEAD)
					: act == Act.FILE_GRIPS ? new Place(new Vector3f(343, 62, 202.4f), OVERHEAD) : now < Act.GRIPS.ordinal() ? lying(97, 66) : lying(0, 0);
			case TRIGGER -> now < Act.TRIGGER.ordinal() ? centred(new Vector3f(480, 5, 66), LYING, 0, -8, -37) : lying(0, 0);
			case HAMMER -> now < Act.HAMMER.ordinal() ? centred(new Vector3f(520, 5, 66), LYING, 0, 23, 31) : lying(0, 0);
			case MAGAZINE -> now < Act.MAGAZINE.ordinal() ? lying(-4, 64) : lying(0, 0);
			case FIRST_PIN -> pin(now < Act.TRIGGER_PIN.ordinal(), -3);
			case SECOND_PIN -> pin(now < Act.HAMMER_PIN.ordinal(), 14);
		};
	}

	private static Place pin(boolean waits, float back) {
		return waits ? new Place(new Vector3f(560, 3, 64), new Quaternionf()) : new Place(new Vector3f(MAT.x + back, MAT.y + 12.5f - 22.5f, MAT.z - 3.2f), new Quaternionf().rotationX(-90 * D));
	}

	static Set<Part> carried(Act act) {
		return switch (act) {
			case TRIGGER -> EnumSet.of(Part.TRIGGER);
			case HAMMER -> EnumSet.of(Part.HAMMER);
			case FIT_BARREL, BARREL_OUT, BARREL_IN -> EnumSet.of(Part.BARREL);
			case FIT_SPRING, SPRING_OUT, SPRING_IN -> EnumSet.of(Part.SPRING);
			case SLIDE_ON, SLIDE_OFF, SLIDE_BACK -> EnumSet.of(Part.SLIDE, Part.BARREL, Part.SPRING);
			case GRIPS -> EnumSet.of(Part.GRIPS);
			case MAGAZINE, MAGAZINE_OUT, MAGAZINE_IN -> EnumSet.of(Part.MAGAZINE);
			default -> Set.of();
		};
	}

	/** How far the carried part has to go, along the bench. */
	static Vector3f goal(Act act) {
		if (act.gesture() != Act.Gesture.PLACE) {
			return new Vector3f();
		}
		Part part = carried(act).iterator().next();
		return new Vector3f(place(part, act).at).sub(was(part, act).at);
	}

	/** Where it has to go first, because it slides into its place from there. Null if it goes straight. */
	@Nullable
	static Vector3f before(Act act) {
		return switch (act) {
			case SLIDE_ON, SLIDE_BACK -> goal(act).add(-34, 0, 0);
			case MAGAZINE, MAGAZINE_IN -> goal(act).add(0.259f * 74, 0, 0.966f * 74);
			default -> null;
		};
	}

	/** How far it has to be drawn out before it is free. Null if it only lies there. */
	@Nullable
	static Vector3f out(Act act) {
		return switch (act) {
			case SLIDE_OFF -> new Vector3f(-34, 0, 0);
			case MAGAZINE_OUT -> new Vector3f(0.259f * 74, 0, 0.966f * 74);
			default -> null;
		};
	}

	static Vector3f path(Act act, float done) {
		Vector3f out = out(act);
		if (out != null) {
			float free = (done - 0.4f) / 0.6f;
			return done < 0.4f ? out.mul(done / 0.4f) : out.lerp(goal(act), free).add(0, 14 * Mth.clamp(4 * Math.min(free, 1 - free), 0, 1), 0);
		}
		Vector3f goal = goal(act);
		Vector3f before = before(act);
		float up = 14 * Mth.clamp(4 * Math.min(done, (before == null ? 1 : 0.6f) - done), 0, 1);
		Vector3f at = before == null ? goal.mul(done) : done < 0.6f ? before.mul(done / 0.6f) : before.lerp(goal, (done - 0.6f) / 0.4f);
		return at.add(0, up, 0);
	}

	/** Where one takes hold of what is carried, before it is moved. */
	static Vector3f grip(Act act) {
		return switch (act) {
			case TRIGGER -> new Vector3f(480, 9, 66);
			case HAMMER -> new Vector3f(520, 9, 66);
			case FIT_BARREL, BARREL_IN -> new Vector3f(515, 28, 242);
			case FIT_SPRING, SPRING_IN -> new Vector3f(484, 28, 270);
			case SLIDE_ON, SLIDE_BACK -> new Vector3f(545, 36, 112);
			case GRIPS -> new Vector3f(646, 38, 172);
			case MAGAZINE, MAGAZINE_IN -> new Vector3f(638, 32, 285);
			case MAGAZINE_OUT -> new Vector3f(574, 32, 289);
			case SLIDE_OFF -> new Vector3f(545, 36, 164);
			case SPRING_OUT -> new Vector3f(498, 28, 122);
			case BARREL_OUT -> new Vector3f(529, 28, 112);
			default -> new Vector3f();
		};
	}

	/** Gap of the vice, which is 12 when it is shut. */
	static float gap(Act act) {
		return switch (act) {
			case RIFLE -> 20;
			case SAW, FILE_SLIDE -> 29;
			case FILE_FRAME -> 32.8f;
			case FILE_GRIPS -> 36.8f;
			case BRUSH_BARREL -> 14.8f;
			default -> 12;
		};
	}

	/** Ingots and planks that are left during an act. */
	static int ingots(Act act) {
		return act.cleans() ? 0 : act.ordinal() < Act.SAW.ordinal() ? 7 : act.ordinal() < Act.FILE_FRAME.ordinal() ? 4 : act.ordinal() < Act.SPRING.ordinal() ? 1 : 0;
	}

	static int planks(Act act) {
		return act.ordinal() < Act.FILE_GRIPS.ordinal() ? 2 : 0;
	}

	// ------------------------------------------------------------------ tools

	@Nullable
	static Tool tool(Act act) {
		return switch (act) {
			case RIFLE -> Tool.ROD;
			case SAW -> Tool.SAW;
			case FILE_SLIDE, FILE_FRAME, FILE_GRIPS -> Tool.FILE;
			case SPRING -> Tool.WINDER;
			case TRIGGER_PIN, HAMMER_PIN -> Tool.HAMMER;
			case SCREWS -> Tool.DRIVER;
			case BRUSH_BARREL -> Tool.BORE;
			case BRUSH_SLIDE, BRUSH_FRAME -> Tool.BRUSH;
			case OIL -> Tool.OILER;
			default -> null;
		};
	}

	static Place rack(Tool tool) {
		return switch (tool) {
			case SAW -> new Place(new Vector3f(430, 92, 24), new Quaternionf());
			case FILE -> new Place(new Vector3f(426, 50, 24), new Quaternionf().rotationX(90 * D));
			case HAMMER -> new Place(new Vector3f(610, 130, 26), new Quaternionf());
			case ROD -> new Place(new Vector3f(636, 86, 24), new Quaternionf());
			case DRIVER -> new Place(new Vector3f(200, 110, 26), new Quaternionf());
			case BRUSH -> new Place(new Vector3f(262, 9, 284), new Quaternionf().rotationY(6 * D));
			case BORE -> new Place(new Vector3f(384, 8, 304), new Quaternionf());
			case OILER -> new Place(new Vector3f(196, 34, 226), new Quaternionf().rotationY(50 * D));
			case WINDER -> new Place(new Vector3f(216, 34, 120), new Quaternionf());
		};
	}

	/** Where the line of a saw or file is along the bench. */
	static float line(Act act, float done) {
		return switch (act) {
			case SAW -> 395.3f;
			case FILE_SLIDE -> 395 - 180 * done;
			case FILE_FRAME -> 288 + 139 - 193 * done;
			case FILE_GRIPS -> 343 + 20 - 68 * done;
			default -> 0;
		};
	}

	private static float height(Act act, float done) {
		return switch (act) {
			case SAW -> 120 - 36 * done;
			case FILE_SLIDE -> 101;
			case FILE_FRAME -> {
				float at = -139 + 193 * done;
				float edge = -101;
				for (int i = 1; i < FRAME_EDGE.length; i++) {
					if (at <= FRAME_EDGE[i][0]) {
						edge = Mth.map(at, FRAME_EDGE[i - 1][0], FRAME_EDGE[i][0], FRAME_EDGE[i - 1][1], FRAME_EDGE[i][1]);
						break;
					}
				}
				yield 77 - edge;
			}
			default -> 162;
		};
	}

	/** Both ends of a stroke for the hand: it cuts or cleans on the way to the second. */
	static Vector3f[] stroke(Act act, float done) {
		return switch (act) {
			case RIFLE -> new Vector3f[] {new Vector3f(408, 77, 194), new Vector3f(520, 77, 194)};
			case BRUSH_BARREL -> new Vector3f[] {new Vector3f(558, 77, 191.6f), new Vector3f(456, 77, 191.6f)};
			case BRUSH_SLIDE -> new Vector3f[] {new Vector3f(662, 41, 108), new Vector3f(542, 41, 108)};
			case BRUSH_FRAME -> new Vector3f[] {new Vector3f(652, 39, 184), new Vector3f(532, 39, 184)};
			default -> new Vector3f[] {new Vector3f(line(act, done), height(act, done), 338), new Vector3f(line(act, done), height(act, done), 240)};
		};
	}

	private static Vector3f stroked(Act act, Motion motion) {
		Vector3f[] ends = stroke(act, motion.done());
		return ends[0].lerp(ends[1], motion.stroke());
	}

	/** The screw that is turned now lies there. */
	private static Vector3f screw(float done) {
		return done < 0.5f ? new Vector3f(MAT.x + 4, MAT.y + 17.4f, MAT.z + 9.3f) : new Vector3f(MAT.x + 22.7f, MAT.y + 17.4f, MAT.z + 78.8f);
	}

	/** Where a blow or a drop has to go: the upper end of a pin, or the next place that wants oil. */
	static Vector3f pin(Act act, float done) {
		if (act == Act.OIL) {
			return switch (Math.min(3, Mth.floor(done * 4 + 0.01f))) {
				case 0 -> new Vector3f(440, 34, 183);
				case 1 -> new Vector3f(545, 34, 183);
				case 2 -> new Vector3f(450, 35, 117);
				default -> new Vector3f(545, 35, 117);
			};
		}
		return new Vector3f(MAT.x + (act == Act.TRIGGER_PIN ? -3 : 14), MAT.y + 12.5f + 16 * (1 - done), MAT.z - 3.2f);
	}

	/** In the hand; around the place where the hand holds it. */
	static Place held(Act act, Motion motion) {
		float done = motion.done();
		return switch (act) {
			case RIFLE -> new Place(stroked(act, motion), new Quaternionf().rotationX(100 * D * motion.stroke()));
			case SAW, FILE_SLIDE, FILE_FRAME, FILE_GRIPS -> new Place(stroked(act, motion), new Quaternionf().rotationY(motion.tilt() * D).mul(AWAY));
			case BRUSH_BARREL -> new Place(stroked(act, motion), new Quaternionf().rotationX(-200 * D * motion.stroke()));
			case BRUSH_SLIDE, BRUSH_FRAME -> new Place(stroked(act, motion), new Quaternionf().rotationY(motion.tilt() * D).rotateZ(-5 * D));
			case OIL -> new Place(pin(act, done).add(motion.aim()).add(43, 62 + 12 * motion.lifted(), 0), new Quaternionf().rotationZ(12 * D * (1 - motion.lifted())));
			case SPRING -> new Place(new Vector3f(WINDER), new Quaternionf());
			case TRIGGER_PIN, HAMMER_PIN -> {
				float up = 30 * D * motion.lifted();
				Vector3f pin = pin(act, done).add(motion.aim());
				yield new Place(pin.add(124, 34 + 6 * motion.lifted(), 0), new Quaternionf().rotationZ(-up));
			}
			case SCREWS -> new Place(screw(done).add(0, 92, 0), new Quaternionf().rotationY(-motion.angle() * Mth.TWO_PI));
			default -> throw new IllegalArgumentException(act.name());
		};
	}

	// ------------------------------------------------------------------ cranks

	/** Middle of what goes round: how a circle on the screen becomes an angle. */
	static Vector3f middle(Act act, float done) {
		return switch (act) {
			case DRILL -> new Vector3f(CRANK);
			case SPRING -> new Vector3f(WINDER).add(88, 0, 0);
			default -> screw(done).add(0, 92, 0);
		};
	}

	/** Direction of the knob at a quarter turn; and at none. */
	static Vector3f quarter(Act act) {
		return act == Act.SPRING ? new Vector3f(0, 0, -1) : new Vector3f(1, 0, 0);
	}

	static Vector3f top(Act act) {
		return act == Act.SCREWS ? new Vector3f(0, 0, -1) : new Vector3f(0, 1, 0);
	}

	private static Vector3f knob(Act act, Motion motion, float radius) {
		float angle = motion.angle() * Mth.TWO_PI;
		return middle(act, motion.done()).add(quarter(act).mul(radius * Mth.sin(angle))).add(top(act).mul(radius * Mth.cos(angle)));
	}

	// ------------------------------------------------------------------ hands

	/** Where the right hand, or the left one, holds on. */
	static Vector3f hand(Act act, Motion motion, boolean right) {
		return switch (act) {
			case DRILL -> right ? knob(act, motion, 50) : new Vector3f(146, 40, 168);
			case SPRING -> right ? knob(act, motion, 36) : new Vector3f(WINDER).add(-44 + 84 * motion.done(), -8, 74);
			case BRUSH_SLIDE, BRUSH_FRAME -> right ? held(act, motion).of(8, 4, 0) : new Vector3f(398, 36, act == Act.BRUSH_SLIDE ? 122 : 196);
			case OIL -> right ? held(act, motion).of(8, -6, 0) : new Vector3f(424, 14, 292);
			case RIFLE, BRUSH_BARREL -> right ? held(act, motion).at : new Vector3f(282, 88, 222);
			case SAW -> right ? held(act, motion).of(4, -20, 0) : new Vector3f(300, 104, 214);
			case FILE_SLIDE, FILE_FRAME, FILE_GRIPS -> right ? held(act, motion).of(10, 0, 0) : new Vector3f(act == Act.FILE_SLIDE ? 236 : 252, act == Act.FILE_SLIDE ? 92 : 128, 214);
			case TRIGGER_PIN, HAMMER_PIN -> right ? held(act, motion).of(16, 0, 0) : new Vector3f(502, 44, 215);
			case SCREWS -> right ? held(act, motion).of(0, 14, 0) : new Vector3f(500, 44, 205);
			default -> right ? grip(act).add(motion.carry()) : EnumSet.of(Act.FIT_BARREL, Act.FIT_SPRING, Act.SPRING_OUT, Act.BARREL_OUT, Act.BARREL_IN, Act.SPRING_IN).contains(act) ? new Vector3f(418, 38, 118) : new Vector3f(488, 40, 205);
		};
	}

	// ------------------------------------------------------------------ eyes

	/** Where one looks from during an act, and to. */
	static Vector3f eye(Act act) {
		return switch (act) {
			case DRILL -> new Vector3f(250, 310, 610);
			case RIFLE, BRUSH_BARREL -> new Vector3f(425, 270, 500);
			case SAW -> new Vector3f(505, 285, 480);
			case FILE_SLIDE -> new Vector3f(420, 300, 520);
			case FILE_FRAME, FILE_GRIPS -> new Vector3f(430, 335, 540);
			case SPRING -> new Vector3f(600, 265, 400);
			case FIT_BARREL, FIT_SPRING, SLIDE_ON, TRIGGER, HAMMER, SLIDE_OFF, SPRING_OUT, BARREL_OUT, BRUSH_SLIDE, BRUSH_FRAME, OIL, BARREL_IN, SPRING_IN, SLIDE_BACK -> new Vector3f(530, 345, 345);
			case SCREWS -> new Vector3f(395, 270, 425);
			default -> new Vector3f(548, 335, 400);
		};
	}

	static Vector3f focus(Act act) {
		return switch (act) {
			case DRILL -> new Vector3f(128, 180, 170);
			case RIFLE, BRUSH_BARREL -> new Vector3f(395, 60, 194);
			case SAW -> new Vector3f(385, 70, 215);
			case FILE_SLIDE -> new Vector3f(330, 75, 215);
			case FILE_FRAME, FILE_GRIPS -> new Vector3f(330, 95, 215);
			case SPRING -> new Vector3f(345, 95, 200);
			case FIT_BARREL, FIT_SPRING, SLIDE_ON, TRIGGER, HAMMER, SLIDE_OFF, SPRING_OUT, BARREL_OUT, BRUSH_SLIDE, BRUSH_FRAME, OIL, BARREL_IN, SPRING_IN, SLIDE_BACK -> new Vector3f(525, 10, 180);
			case SCREWS -> new Vector3f(560, 45, 222);
			default -> new Vector3f(545, 20, 215);
		};
	}

	/** Where along the bench the worker stands. */
	static float stands(Act act) {
		return switch (act) {
			case DRILL -> 190;
			case RIFLE, BRUSH_BARREL, SAW, FILE_SLIDE, FILE_FRAME, FILE_GRIPS, SPRING -> 370;
			default -> 500;
		};
	}
}
