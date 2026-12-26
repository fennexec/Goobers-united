package dev.bellum.ballistics;

import dev.bellum.gun.Cartridge;
import dev.malady.anatomy.Organ;
import dev.malady.anatomy.Passage;
import dev.malady.injury.BodyPart;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * What one bullet did on its way through one body.
 *
 * @param passage what it really reached
 * @param parts   the body parts, in order
 * @param after   joules it has left behind the body, 0 if it stayed in
 * @param stopped the part whose armor held it, or null
 * @param blow    joules that this armor passed on
 * @param burst   whether it broke into pieces
 */
public record Track(Passage passage, List<Hole> parts, double after, BodyPart stopped, double blow, boolean burst) {
	/** The part of its energy that armor passes on when it holds. */
	private static final double THROUGH_ARMOR = 0.15;
	private static final float RIB_IS_HIT = 0.55f;

	/**
	 * One body part with a hole in it.
	 *
	 * @param joules what the bullet left there
	 * @param through whether it came out again
	 * @param broken the bones it hit
	 */
	public record Hole(BodyPart part, double joules, boolean through, Set<Organ> broken) {
	}

	/** Joules that a bone takes from a bullet. */
	private static double toughness(Organ bone) {
		return switch (bone) {
			case SKULL -> 55;
			case SPINE -> 110;
			case RIBS -> 20;
			default -> 80;
		};
	}

	/** Joules left in the body, by which it is hurt. */
	public double given() {
		return parts.stream().mapToDouble(Hole::joules).sum();
	}

	/** How bad the worst of what was hit is, for creatures with nothing but Minecraft's health. */
	public float gravity() {
		float worst = 1;
		for (Passage.Stretch stretch : passage.organs()) {
			worst = Math.max(worst, stretch.organ().gravity());
		}
		return worst;
	}

	static Track of(LivingEntity body, Passage way, Cartridge cartridge, double energy, double spent, RandomSource random) {
		List<Hole> holes = new ArrayList<>();
		double left = energy;
		boolean burst = false;
		double end = Double.MAX_VALUE;
		BodyPart stopped = null;
		double blow = 0;
		parts:
		for (Passage.Stretch part : way.parts()) {
			double armor = Armor.stops(body, part.part(), cartridge, random);
			if (armor > 0) {
				Armor.wear(body, part.part(), Math.min(left, armor));
				if (left - armor < spent) {
					stopped = part.part();
					blow = left * THROUGH_ARMOR;
					left = 0;
					end = part.in();
					break;
				}
				left -= armor;
			}
			double before = left;
			double at = part.in();
			Set<Organ> broken = EnumSet.noneOf(Organ.class);
			for (Passage.Stretch inside : way.organs()) {
				if (inside.part() != part.part() || inside.in() < part.in() || inside.in() > part.out() || !inside.organ().bone()) {
					continue;
				}
				double there = Math.max(at, inside.in());
				double reached = left - (there - at) * cartridge.inBody();
				if (reached < spent) {
					break; // it stays in the flesh before the bone
				}
				at = there;
				left = reached;
				if (inside.organ() == Organ.RIBS && random.nextFloat() > RIB_IS_HIT) {
					continue; // between two of them
				}
				broken.add(inside.organ());
				burst |= random.nextFloat() < (cartridge.opens() ? 0.45f : 0.12f);
				left -= toughness(inside.organ());
				if (left < spent) {
					holes.add(new Hole(part.part(), before, false, broken));
					left = 0;
					end = at + 0.01;
					break parts;
				}
			}
			double rest = left - (part.out() - at) * cartridge.inBody();
			if (rest < spent) {
				end = at + Math.max(0.005, (left - spent) / cartridge.inBody());
				holes.add(new Hole(part.part(), before, false, broken));
				left = 0;
				break;
			}
			left = rest;
			// Armor on the far side holds what is slow by now
			if (armor > 0 && left - armor < spent) {
				holes.add(new Hole(part.part(), before, false, broken));
				left = 0;
				end = part.out();
				break;
			}
			left -= armor;
			holes.add(new Hole(part.part(), before - left - armor, true, broken));
		}
		return new Track(way.until(end), List.copyOf(holes), left, stopped, blow, burst && left == 0);
	}
}
