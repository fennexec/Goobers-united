package dev.nextech.oil;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.SplittableRandom;

/**
 * Where the oil is. The world is cut into square regions; about half of them have one field, which lies inside its region. So
 * whether there is oil at a place takes one look, no chunk is needed, and worlds that are already explored have oil too.
 */
public final class OilMap {
	/** Length of a region's side, blocks. */
	public static final int REGION = 384;
	/** How much of a field's average radius its uneven edge can reach beyond it. */
	private static final double BULGE = 1.28;
	private static final int SMALLEST = 48;
	private static final int LARGEST = 112;
	/** Fields from this size on have seeps. */
	private static final float RICH = 0.35f;

	private final long seed;

	/**
	 * The oil of a world.
	 *
	 * @param seed the world's seed
	 */
	public OilMap(long seed) {
		this.seed = seed;
	}

	/**
	 * The field of a region.
	 *
	 * @param regionX the region, block x / {@link #REGION}
	 * @param regionZ the region
	 * @return its field, if it has one
	 */
	public Optional<OilField> field(int regionX, int regionZ) {
		// never change how this is worked out: the fields of every world would move
		SplittableRandom random = new SplittableRandom(mix(mix(seed ^ 0x4F494C4649454C44L) + regionX * 0x9E3779B97F4A7C15L) + regionZ * 0xC2B2AE3D27D4EB4FL);
		if (random.nextInt(100) >= 50) {
			return Optional.empty();
		}
		double chance = random.nextDouble();
		float size = (float) (chance * chance); // large ones are rare
		int radius = SMALLEST + (int) ((LARGEST - SMALLEST) * (0.7 * size + 0.3 * random.nextDouble()));
		int margin = (int) Math.ceil(radius * BULGE);
		int x = regionX * REGION + margin + random.nextInt(REGION - 2 * margin);
		int z = regionZ * REGION + margin + random.nextInt(REGION - 2 * margin);
		float bend = (float) (random.nextDouble() * 2 * Math.PI);
		List<OilField.Seep> seeps = new ArrayList<>();
		if (size >= RICH) {
			for (int i = 1 + random.nextInt(3); i > 0; i--) {
				double angle = random.nextDouble() * 2 * Math.PI;
				double far = random.nextDouble() * 0.6 * radius;
				seeps.add(new OilField.Seep((int) (x + far * Math.cos(angle)), (int) (z + far * Math.sin(angle)), 1.6f + 2 * (float) random.nextDouble()));
			}
		}
		return Optional.of(new OilField(regionX, regionZ, x, z, radius, size, bend, List.copyOf(seeps)));
	}

	/**
	 * The field under a place.
	 *
	 * @param x block x
	 * @param z block z
	 * @return the field, if there is oil exactly there
	 */
	public Optional<OilField> at(int x, int z) {
		return near(x, z).filter(f -> f.richness(x, z) > 0);
	}

	/**
	 * The field of the region a place is in, wherever it lies in it.
	 *
	 * @param x block x
	 * @param z block z
	 * @return the field, if the region has one
	 */
	public Optional<OilField> near(int x, int z) {
		return field(Math.floorDiv(x, REGION), Math.floorDiv(z, REGION));
	}

	/**
	 * All fields with a part in a square.
	 *
	 * @param x     its middle
	 * @param z     its middle
	 * @param range blocks from the middle to each side
	 * @return the fields
	 */
	public List<OilField> within(int x, int z, int range) {
		List<OilField> out = new ArrayList<>();
		for (int rx = Math.floorDiv(x - range, REGION); rx <= Math.floorDiv(x + range, REGION); rx++) {
			for (int rz = Math.floorDiv(z - range, REGION); rz <= Math.floorDiv(z + range, REGION); rz++) {
				field(rx, rz).ifPresent(out::add);
			}
		}
		return out;
	}

	/** SplitMix64's last step: near numbers become far ones. */
	private static long mix(long v) {
		long a = (v ^ v >>> 30) * 0xBF58476D1CE4E5B9L;
		long b = (a ^ a >>> 27) * 0x94D049BB133111EBL;
		return b ^ b >>> 31;
	}
}
