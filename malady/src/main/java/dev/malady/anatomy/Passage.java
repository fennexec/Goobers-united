package dev.malady.anatomy;

import dev.malady.injury.BodyPart;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * What lies on a straight way through a body, in the order in which it is met. Empty if the way misses it.
 * Nothing here says how far something really gets: whoever asked knows what it is and where it stops, see {@link #until}.
 */
public record Passage(List<Stretch> stretches) {
	public static final Passage MISS = new Passage(List.of());

	/**
	 * One thing that is gone through. Organs lie in body parts, so their stretches lie within one of the part, and may overlap each other.
	 *
	 * @param organ null for the body part itself
	 * @param in    where it begins, in blocks from the start of the way
	 */
	public record Stretch(BodyPart part, @Nullable Organ organ, double in, double out) {
		public double length() {
			return out - in;
		}
	}

	public boolean missed() {
		return stretches.isEmpty();
	}

	/** Where the body begins, in blocks from the start of the way. */
	public double in() {
		return missed() ? Double.MAX_VALUE : stretches.getFirst().in;
	}

	/** Where it ends for good. */
	public double out() {
		return stretches.stream().mapToDouble(Stretch::out).max().orElse(0);
	}

	/** The body parts alone. */
	public List<Stretch> parts() {
		return stretches.stream().filter(stretch -> stretch.organ == null).toList();
	}

	/** The organs and bones alone. */
	public List<Stretch> organs() {
		return stretches.stream().filter(stretch -> stretch.organ != null).toList();
	}

	public boolean hits(Organ organ) {
		return stretches.stream().anyMatch(stretch -> stretch.organ == organ);
	}

	/** Whether the brain or the heart is hit. */
	public boolean vital() {
		return stretches.stream().anyMatch(stretch -> stretch.organ != null && stretch.organ.vital());
	}

	/** The way of something that gets stuck so many blocks from the start. */
	public Passage until(double end) {
		return new Passage(stretches.stream().filter(stretch -> stretch.in < end).map(stretch -> new Stretch(stretch.part, stretch.organ, stretch.in, Math.min(end, stretch.out))).toList());
	}
}
