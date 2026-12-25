package dev.nextech.mod.content.energy;

/**
 * The game that starts a twin or quad generator: a needle swings over a bar, and a pull while it is in the
 * green zone counts. Enough good pulls start the engine; a bad one costs the last good one. Each good pull
 * makes the needle faster and the zone narrower.
 *
 * <p>The server owns the game and the screen shows it, so a pull carries the moment the player saw. It
 * counts if that moment is at most {@link #LAG} ticks old, which makes up for the connection.
 */
public final class GeneratorStarter {
	/** Length of the bar. */
	public static final int TRACK = 100;
	/** How old the moment a player pulled at may be, ticks. */
	public static final int LAG = 12;
	/** The needle starts at 0; no zone begins before this, so clicking without looking never works. */
	static final int FIRST_ZONE = 35;

	/** What a pull did. */
	public enum Pull {
		/** In the zone. */
		GOOD,
		/** Outside it. */
		BAD,
		/** In the zone, and it was the last one needed. */
		STARTED
	}

	private final int size;
	private final java.util.function.IntUnaryOperator random;
	private int done;
	private int zone;

	/**
	 * @param size   the generator's cells: 2 or 4
	 * @param random gives a random number from 0 up to, not including, its argument
	 */
	public GeneratorStarter(int size, java.util.function.IntUnaryOperator random) {
		this.size = size;
		this.random = random;
		next();
	}

	private void next() {
		zone = FIRST_ZONE + random.applyAsInt(TRACK - zoneWidth(size, done) - FIRST_ZONE + 1);
	}

	/**
	 * How many good pulls start a generator.
	 *
	 * @param size its cells
	 * @return the pulls
	 */
	public static int pulls(int size) {
		return size >= 4 ? 5 : 3;
	}

	/**
	 * The width of the green zone.
	 *
	 * @param size the generator's cells
	 * @param done good pulls so far
	 * @return its width on the bar
	 */
	public static int zoneWidth(int size, int done) {
		return size >= 4 ? 26 - 2 * done : 30 - 3 * done;
	}

	/** Ticks the needle takes from one end of the bar to the other. */
	static int sweep(int size, int done) {
		return size >= 4 ? 24 - 2 * done : 28 - 2 * done;
	}

	/**
	 * Where the needle is.
	 *
	 * @param size the generator's cells
	 * @param done good pulls so far
	 * @param time ticks since this pull's turn began
	 * @return its place on the bar, 0 to {@link #TRACK}
	 */
	public static float needle(int size, int done, float time) {
		float way = Math.max(0, time) / sweep(size, done) % 2;
		return TRACK * (way <= 1 ? way : 2 - way);
	}

	/**
	 * A pull.
	 *
	 * @param seen the moment the player saw, ticks since the turn began
	 * @param now  the server's time in this turn, ticks
	 * @return what it did; in every case a new turn begins
	 */
	public Pull pull(float seen, long now) {
		float at = seen < now - LAG || seen > now + 1 ? now : seen;
		float needle = needle(size, done, at);
		boolean good = needle >= zone - 1 && needle <= zone + zoneWidth(size, done) + 1;
		if (good && done + 1 >= pulls(size)) {
			return Pull.STARTED;
		}
		done = good ? done + 1 : Math.max(0, done - 1);
		next();
		return good ? Pull.GOOD : Pull.BAD;
	}

	/** @return good pulls so far */
	public int done() {
		return done;
	}

	/** @return where the green zone begins */
	public int zone() {
		return zone;
	}
}
