package dev.malady.client.minigame;

import dev.malady.anatomy.Organ;
import dev.malady.injury.Injury;
import net.minecraft.util.Mth;

/** Finds out what is hurt inside: six places, of which one is wrong. In the chest one hears it, in the belly one feels it. Whoever stays at a place has decided. */
class SearchGame extends Minigame {
	private static final int COLUMNS = 3;
	private static final int REACH = 17;
	/** Ticks at a place until it is clear what is there. */
	private static final int NOTICED = 14;
	/** And until one is sure that this is it. */
	private static final int SURE = 60;
	private static final int TRACE = 100;

	private final boolean listens;
	private final int wrongPlace;
	private final int[] stayed = new int[6];
	private int mistakes;

	SearchGame(Injury injury, boolean listens) {
		super(injury);
		this.listens = listens;
		int middle = injury.type().organ() == Organ.HEART ? 1 : -1; // it beats in the middle
		wrongPlace = middle >= 0 ? middle : Math.floorMod(Float.floatToIntBits(injury.bleeding()) >>> 7, 6);
	}

	private static int placeX(int place) {
		return MIDDLE_X + (place % COLUMNS - 1) * 56;
	}

	private static int placeY(int place) {
		return MIDDLE_Y + (place / COLUMNS == 0 ? -21 : 21);
	}

	/** Where the hand is, or -1. */
	private int at() {
		for (int place = 0; place < stayed.length; place++) {
			if (Math.hypot(x - placeX(place), y - placeY(place)) < REACH) {
				return place;
			}
		}
		return -1;
	}

	@Override
	public String hint() {
		return listens ? "listen" : "press";
	}

	@Override
	public void tick() {
		super.tick();
		int at = at();
		if (!held || at < 0 || done()) {
			return;
		}
		stayed[at]++;
		if (at == wrongPlace) {
			if (!listens && stayed[at] == NOTICED) {
				hurt();
			}
		} else if (stayed[at] == SURE) { // thought that this was it
			mistakes++;
			hurt();
		}
	}

	@Override
	public boolean done() {
		return stayed[wrongPlace] >= SURE;
	}

	@Override
	public float well() {
		return Math.max(0.1f, 1 - 0.3f * mistakes);
	}

	@Override
	public float progress() {
		return Math.min(1, stayed[wrongPlace] / (float) SURE);
	}

	@Override
	public Aim aim() {
		int goal = wrongPlace;
		for (int place = 0; place < wrongPlace; place++) { // one after another
			if (stayed[place] <= NOTICED) {
				goal = place;
				break;
			}
		}
		return new Aim(placeX(goal), placeY(goal), at() == goal, 9);
	}

	@Override
	public void render(Canvas graphics, float partialTick) {
		int at = held ? at() : -1;
		for (int place = 0; place < stayed.length; place++) {
			int px = placeX(place);
			int py = placeY(place);
			boolean known = stayed[place] > NOTICED;
			int colour = !known ? 0x90FFF0A0 : place == wrongPlace ? 0xE0E04030 : 0x7080C070;
			for (int corner = 0; corner < 4; corner++) {
				int cx = px + (corner % 2 == 0 ? -REACH : REACH - 4);
				int cy = py + (corner / 2 == 0 ? -REACH : REACH - 4);
				graphics.fill(cx, corner / 2 == 0 ? cy : cy + 3, cx + 4, corner / 2 == 0 ? cy + 1 : cy + 4, colour);
				graphics.fill(corner % 2 == 0 ? cx : cx + 3, cy, corner % 2 == 0 ? cx + 1 : cx + 4, cy + 4, colour);
			}
		}
		if (listens) {
			trace(graphics, at, partialTick);
			disc(graphics);
		} else if (at >= 0) {
			dent(graphics, at);
		}
	}

	/** What one hears: breath as slow waves, a heart as spikes. */
	private void trace(Canvas graphics, int at, float partialTick) {
		int left = MIDDLE_X - TRACE / 2;
		graphics.fill(left - 3, 2, left + TRACE + 3, 21, 0xE0141C1A);
		boolean heart = injury.type().organ() == Organ.HEART;
		for (int i = 0; i < TRACE; i += 2) {
			float time = ticks + partialTick + i * 0.5f;
			float high = 0;
			if (at >= 0) {
				boolean bad = at == wrongPlace;
				if (heart && at == 1) {
					float beat = time % 17 / 17 + (Mth.sin(time * 0.05f) > 0.2f ? 0.22f : 0); // stumbles
					high = beat < 0.12f ? 8 : beat > 0.2f && beat < 0.3f ? -5 : 0;
				} else {
					high = Mth.sin(time * 0.13f) * (bad ? 1.5f : 7);
					if (bad && noise((int) time, 4) > 0.75f) { // it crackles
						high += noise((int) time, 9) * 9 - 4.5f;
					}
				}
			}
			int py = 11 - Math.round(high);
			graphics.fill(left + i, py, left + i + 2, py + 2, at == wrongPlace && stayed[at] > NOTICED ? 0xFFFF7050 : 0xFF70E0A0);
		}
	}

	/** Of the stethoscope, with its tube. */
	private void disc(Canvas graphics) {
		int px = (int) x;
		int py = (int) y;
		line(graphics, px, py, px + 60, HEIGHT + 10, 14, 4, 0xFF20242C);
		graphics.fill(px - 9, py - 6, px + 9, py + 6, 0xFF7D8694);
		graphics.fill(px - 6, py - 9, px + 6, py + 9, 0xFF7D8694);
		graphics.fill(px - 7, py - 5, px + 7, py + 5, 0xFFD8DCE2);
		graphics.fill(px - 5, py - 7, px + 5, py + 7, 0xFFD8DCE2);
		graphics.fill(px - 3, py - 3, px + 3, py + 3, 0xFF9AA2AE);
	}

	/** A soft belly gives way, a hard one does not. */
	private void dent(Canvas graphics, int at) {
		boolean hard = at == wrongPlace;
		float in = Math.min(1, stayed[at] / (float) NOTICED);
		int size = Math.round((hard ? 5 : 15) * in);
		int px = placeX(at);
		int py = placeY(at);
		for (int ring = size; ring > 0; ring -= 3) {
			graphics.fill(px - ring, py - ring * 2 / 3, px + ring, py + ring * 2 / 3, 0x1E000000);
		}
		if (hard && in >= 1) {
			for (int i = -2; i <= 2; i++) { // the muscles are tight as boards
				graphics.fill(px - 20, py + i * 7, px + 20, py + i * 7 + 2, 0x60A03028);
			}
		}
	}
}
