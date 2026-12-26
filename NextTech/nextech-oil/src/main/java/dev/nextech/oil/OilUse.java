package dev.nextech.oil;

/**
 * What is taken out of one field. All pumpjacks on it share what it gives, tick by tick: more of them do not make it give more.
 */
final class OilUse {
	private final OilField field;
	private long taken;
	private long tick = Long.MIN_VALUE;
	private long left;
	private int now;
	private int before;

	OilUse(OilField field, long taken) {
		this.field = field;
		this.taken = taken;
	}

	/**
	 * A pumpjack takes its share.
	 *
	 * @param time   the world's time; each pumpjack asks once a tick
	 * @param wanted droplets
	 * @return droplets it gets
	 */
	long take(long time, long wanted) {
		if (time != tick) {
			before = time == tick + 1 ? now : 0;
			now = 0;
			tick = time;
			left = field.flow(taken);
		}
		now++;
		long share = Math.ceilDiv(field.flow(taken), (long) Math.max(before, now)); // as many as in the last tick
		long out = Math.clamp(wanted, 0, Math.min(share, left));
		left -= out;
		taken += out;
		return out;
	}

	OilField field() {
		return field;
	}

	long taken() {
		return taken;
	}

	void taken(long droplets) {
		taken = Math.max(0, droplets);
	}
}
