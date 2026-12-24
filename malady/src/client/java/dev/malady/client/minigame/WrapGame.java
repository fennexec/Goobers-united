package dev.malady.client.minigame;

import dev.malady.injury.Injury;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/** A roll goes around the limb: each time it crosses from one edge to the other it lays a strip. The wound has to be covered. */
class WrapGame extends Minigame {
	private static final int STRIP = 28;
	/** Faster than this, in ticks, and it is loose. */
	private static final int HASTY = 4;

	private record Strip(double top, double bottom) {
		double at(double y) {
			return Mth.lerp((y - TOP) / (BOTTOM - TOP), top, bottom);
		}
	}

	private final boolean rag;
	private final List<Strip> strips = new ArrayList<>();
	/** The edge the running strip began at: -1 above, 1 below, 0 none. */
	private int edge;
	private double edgeX;
	private int edgeAt;
	private int loose;

	WrapGame(Injury injury, boolean rag) {
		super(injury);
		this.rag = rag;
	}

	/** Where cloth is needed, from left to right. */
	protected double[] places() {
		int count = Math.max(2, Mth.ceil(half * 2 / 10f));
		double[] places = new double[count];
		for (int i = 0; i < count; i++) {
			places[i] = MIDDLE_X - half + (i + 0.5) * 2 * half / count;
		}
		return places;
	}

	private boolean covered(double place) {
		return strips.stream().anyMatch(strip -> Math.abs(strip.at(MIDDLE_Y) - place) < STRIP / 2.0 - 3); // strips must overlap
	}

	@Override
	public String hint() {
		return "wrap";
	}

	@Override
	public void press() {
		super.press();
		edge = 0;
	}

	@Override
	public void move(double x, double y) {
		super.move(x, y);
		if (!held || done()) {
			return;
		}
		int at = y <= TOP + 8 ? -1 : y >= BOTTOM - 8 ? 1 : 0;
		if (at == 0) {
			return;
		}
		if (edge == -at) {
			strips.add(at == 1 ? new Strip(edgeX, x) : new Strip(x, edgeX));
			if (ticks - edgeAt < HASTY) {
				loose++;
			}
		}
		edge = at;
		edgeX = x;
		edgeAt = ticks;
	}

	@Override
	public void release() {
		super.release();
		edge = 0;
	}

	@Override
	public boolean done() {
		return progress() >= 1;
	}

	@Override
	public float progress() {
		double[] places = places();
		int count = 0;
		for (double place : places) {
			if (covered(place)) {
				count++;
			}
		}
		return count / (float) places.length;
	}

	@Override
	public float well() {
		int needed = Math.max(2, Mth.ceil(half * 2f / 20) + 1);
		float wasted = 0.1f * Math.max(0, strips.size() - needed);
		float crooked = 0;
		for (Strip strip : strips) {
			crooked += (float) Math.max(0, Math.abs(strip.top - strip.bottom) - 14) / 250;
		}
		return Mth.clamp(1 - wasted - crooked - 0.12f * loose, 0.1f, 1);
	}

	@Override
	public Aim aim() {
		double goal = x;
		for (double place : places()) {
			if (!covered(place)) {
				goal = place + 6;
				break;
			}
		}
		if (edge == 0) {
			return Math.abs(x - goal) > 2 || y > TOP + 2 ? new Aim(goal, TOP - 2, y <= TOP + 3, 14) : new Aim(goal, TOP - 2, true, 14);
		}
		return Math.abs(x - goal) > 2 ? new Aim(goal, edge < 0 ? TOP - 2 : BOTTOM + 2, true, 10) : new Aim(goal, edge < 0 ? BOTTOM + 2 : TOP - 2, true, 14);
	}

	@Override
	public void render(Canvas graphics, float partialTick) {
		drawBlood(graphics, injury.flow() * (1 - progress()), partialTick);
		drawWound(graphics, FRESH);
		drawStrips(graphics);
	}

	final void drawStrips(Canvas graphics) {
		for (int i = 0; i < strips.size(); i++) {
			strip(graphics, strips.get(i), TOP - 2, BOTTOM + 2, i);
		}
		if (held && edge != 0) { // the one being laid
			double reach = Mth.clamp(y, TOP - 2, BOTTOM + 2);
			double from = edge < 0 ? TOP - 2 : BOTTOM + 2;
			double length = Math.max(1, Math.abs(reach - from));
			Strip running = edge < 0 ? new Strip(edgeX, edgeX + (x - edgeX) * (BOTTOM - TOP) / length) : new Strip(edgeX + (x - edgeX) * (BOTTOM - TOP) / length, edgeX);
			if (length > 12) {
				strip(graphics, running, (int) Math.min(from, reach), (int) Math.max(from, reach), strips.size());
			}
		}
		if (!done()) {
			for (double place : places()) {
				if (!covered(place)) {
					int px = (int) place;
					int size = 2 + ticks / 6 % 2;
					graphics.fill(px - size / 2, TOP - 8, px + size / 2 + 1, TOP - 8 + size, 0xFFFFF0A0);
					graphics.fill(px - size / 2, BOTTOM + 6, px + size / 2 + 1, BOTTOM + 6 + size, 0xFFFFF0A0);
				}
			}
		}
		roll(graphics);
	}

	private void strip(Canvas graphics, Strip strip, int from, int to, int index) {
		int light = rag ? 0xFFCDBF9F : 0xFFF4F0E6;
		int shade = rag ? 0xFFA99A78 : 0xFFD2CAB8;
		int soaked = rag ? 0xFFB08468 : 0xFFE2B4A4;
		for (int py = from; py < to; py += 3) {
			int left = (int) Math.round(strip.at(py)) - STRIP / 2;
			int end = Math.min(py + 3, to);
			graphics.fill(left, py, left + STRIP, end, light);
			graphics.fill(left, py, left + 2, end, shade);
			graphics.fill(left + STRIP - 2, py, left + STRIP, end, shade);
			for (int px = left + 4; px < left + STRIP - 3; px += 4) {
				float weave = noise(px - left, py + index * 31);
				boolean blood = injury.flow() > 1 && Math.abs(px - MIDDLE_X) < half && Math.abs(py - cut(px)) < 8 && weave > 0.35f && index < 3;
				if (blood || weave > 0.8f) {
					graphics.fill(px, py, px + (rag ? 3 : 2), end, blood ? soaked : shade);
				}
			}
			int dark = Math.max(0, py - MIDDLE_Y) * 2 + Math.max(0, TOP + 8 - py) * 4; // round, as the limb below
			graphics.fill(left, py, left + STRIP, end, dark << 24);
		}
	}

	private void roll(Canvas graphics) {
		int px = (int) x;
		int py = (int) y;
		int light = rag ? 0xFFCDBF9F : 0xFFF4F0E6;
		int shade = rag ? 0xFFA99A78 : 0xFFD2CAB8;
		graphics.fill(px - 15, py - 8, px + 15, py + 8, 0xFF3A352E);
		graphics.fill(px - 14, py - 7, px + 14, py + 7, light);
		for (int i = -1; i <= 1; i++) { // turns as it goes
			int turn = Math.floorMod(py + i * 5, 14) - 7;
			graphics.fill(px - 14, py + turn, px + 14, py + Math.min(7, turn + 2), shade);
		}
	}
}
