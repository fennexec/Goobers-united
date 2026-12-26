package dev.malady.client.minigame;

import dev.malady.injury.Dressing;
import dev.malady.injury.Injury;
import net.minecraft.util.Mth;

/** An old dressing comes off from right to left. It sticks: whoever tears at it opens the wound. */
final class PeelGame extends Minigame {
	private final int right;
	private final int leftEnd;
	private double end;
	private double lastEnd;
	private boolean grips;
	private float torn;

	PeelGame(Injury injury) {
		super(injury);
		right = MIDDLE_X + half + 12;
		leftEnd = MIDDLE_X - half - 12;
		end = right;
		lastEnd = right;
	}

	@Override
	public String hint() {
		return "peel";
	}

	@Override
	public void press() {
		super.press();
		grips = Math.abs(x - end) < 20 && y > TOP - 10 && y < BOTTOM + 10;
	}

	@Override
	public void release() {
		super.release();
		grips = false;
	}

	@Override
	public void move(double x, double y) {
		super.move(x, y);
		if (grips) {
			end = Mth.clamp(x, leftEnd, end);
		}
	}

	@Override
	public void tick() {
		super.tick();
		if (lastEnd - end > 9) {
			torn += 0.15f;
			hurt();
		}
		lastEnd = end;
	}

	@Override
	public boolean done() {
		return end <= leftEnd;
	}

	@Override
	public float progress() {
		return (float) ((right - end) / (right - leftEnd));
	}

	@Override
	public float well() {
		return Mth.clamp(1 - torn, 0, 1);
	}

	@Override
	public Aim aim() {
		return grips ? new Aim(leftEnd - 4, MIDDLE_Y, true, 5) : new Aim(end, MIDDLE_Y, Math.abs(x - end) < 4 && Math.abs(y - MIDDLE_Y) < 4, 10);
	}

	@Override
	public void render(Canvas graphics, float partialTick) {
		drawWound(graphics, FRESH);
		boolean rag = injury.care().dressing() == Dressing.RAG;
		int stains = injury.care().stains();
		int light = (rag ? new int[] {0xFFCDBF9F, 0xFFBDA983, 0xFF927B52} : new int[] {0xFFF4F0E6, 0xFFE6DFCC, 0xFFB9A57C})[stains];
		int shade = (rag ? new int[] {0xFFA99A78, 0xFF988560, 0xFF6F5B3A} : new int[] {0xFFD2CAB8, 0xFFC4B99E, 0xFF94805A})[stains];
		if (injury.care().dressing() == Dressing.TOURNIQUET) {
			light = 0xFF3A4250;
			shade = 0xFF20242C;
		}
		for (int px = leftEnd; px < end; px += 3) {
			int to = (int) Math.min(px + 3, end);
			graphics.fill(px, TOP - 2, to, BOTTOM + 2, (px - leftEnd) % 27 < 3 ? shade : light);
			for (int py = TOP; py < BOTTOM; py += 3) {
				float distance = Math.abs(px - MIDDLE_X) / (float) half + Math.abs(py - MIDDLE_Y) / 30f;
				float spot = noise(px, py);
				if (stains > 0 && spot > 0.45f + distance * 0.5f / stains) {
					graphics.fill(px, py, to, py + 3, stains == 2 ? 0xFF6E2A20 : 0xFFA8443A);
				} else if (spot > 0.94f - stains * 0.08f) {
					graphics.fill(px, py, to, py + 3, stains == 2 ? 0xFF7A6640 : shade);
				}
			}
		}
		if (!done()) { // the loose end, rolled up
			int px = (int) end;
			graphics.fill(px - 3, TOP - 5, px + 9, BOTTOM + 5, 0xFF3A352E);
			graphics.fill(px - 2, TOP - 4, px + 8, BOTTOM + 4, light);
			graphics.fill(px + 3, TOP - 4, px + 5, BOTTOM + 4, shade);
			if (!grips) {
				outline(graphics, px - 5, MIDDLE_Y - 8, 16, 16, 0xFFFFF0A0);
			}
		}
	}
}
