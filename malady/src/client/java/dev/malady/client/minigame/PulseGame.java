package dev.malady.client.minigame;

import dev.malady.anatomy.Organ;
import dev.malady.body.BodyStat;
import dev.malady.body.Bodies;
import dev.malady.body.Vitals;
import dev.malady.injury.Injury;
import dev.malady.injury.InnerSigns;
import dev.malady.injury.Trauma;
import dev.malady.treatment.Pulse;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

/** Fingers at a wrist: the nearer they are to the artery, the stronger they feel each beat, which is the patient's own. There they have to keep still and count. */
public class PulseGame extends Minigame {
	/** Here it is felt best, and from this far a little. */
	private static final int ON = 11;
	private static final int FELT = 58;
	/** Ticks to count. */
	private static final int COUNT = 110;
	/** Who had it for so long loses the count when the fingers slip. */
	private static final int FOUND = 12;
	private static final int TRACE = 100;

	private final Player patient;
	private final boolean tied;
	private final int spotX;
	private final int spotY;
	private final float[] trace = new float[TRACE / 2];
	private float phase;
	private float beat;
	private int beats;
	private int counted;
	private int slipped;

	public PulseGame(Injury injury, Player patient) {
		super(injury);
		this.patient = patient;
		tied = Pulse.tied(Trauma.injuries(patient), injury.part());
		var random = patient.getRandom();
		spotX = MIDDLE_X + random.nextInt(-66, 67);
		spotY = MIDDLE_Y + random.nextInt(-24, 25);
	}

	/** 0 to 1. */
	private float near() {
		double distance = Math.hypot(x - spotX, y - spotY);
		return !held || tied ? 0 : distance <= ON ? 1 : 0.75f * (float) Mth.clamp(1 - (distance - ON) / FELT, 0, 1);
	}

	/** Little blood makes it thin. */
	private float strength() {
		return Mth.clamp((Bodies.get(patient).get(BodyStat.BLOOD) - 35) / 50, 0.3f, 1);
	}

	@Override
	public String hint() {
		return tied && counted > COUNT / 2 ? "pulse_none" : near() == 1 ? "pulse_count" : "pulse";
	}

	@Override
	public void tick() {
		super.tick();
		boolean stumbles = Trauma.injuries(patient).list().stream().anyMatch(each -> each.type().organ() == Organ.HEART);
		phase += Vitals.of(patient).pulse() / 1200f * (stumbles ? 1 + 0.6f * Mth.sin(ticks * 0.23f) : 1);
		beat *= 0.62f;
		float near = near();
		if (phase >= 1) {
			phase -= 1;
			beat = near * strength();
			beats += near == 1 ? 1 : 0;
			if (beat > 0.04f) {
				Minecraft.getInstance().player.playSound(InnerSigns.PULSE, 0.15f + 0.75f * beat, 0.95f + 0.1f * strength());
			}
		}
		System.arraycopy(trace, 1, trace, 0, trace.length - 1);
		trace[trace.length - 1] = beat;
		if (done()) {
			return;
		}
		if (tied ? held && y > TOP && y < BOTTOM : near == 1) {
			counted++;
		} else if (counted > FOUND && !tied) {
			slipped++;
		}
	}

	@Override
	public boolean done() {
		return counted >= COUNT;
	}

	@Override
	public float well() {
		return Math.max(0.1f, 1 - slipped / 80f);
	}

	@Override
	public float progress() {
		return Math.min(1, counted / (float) COUNT);
	}

	@Override
	public Aim aim() {
		return new Aim(spotX, spotY, Math.hypot(x - spotX, y - spotY) < FELT, 5);
	}

	@Override
	public void render(Canvas graphics, float partialTick) {
		for (int px = 0; px < WIDTH; px += 3) { // veins shine through, but the artery lies elsewhere
			int one = MIDDLE_Y - 17 + Math.round(5 * Mth.sin(px * 0.035f) + 2 * Mth.sin(px * 0.11f));
			int two = MIDDLE_Y + 21 + Math.round(4 * Mth.sin(px * 0.03f + 2));
			graphics.fill(px, one, px + 3, one + 3, 0x30405A90);
			graphics.fill(px, two, px + 3, two + 3, 0x28405A90);
		}
		for (int i = 0; i < 2; i++) { // folds before the hand
			graphics.fill(WIDTH - 34 + 7 * i, TOP + 4, WIDTH - 33 + 7 * i, BOTTOM - 4, 0x38000000);
		}
		float now = beat * (1 - 0.38f * partialTick);
		if (now > 0.03f) {
			ring(graphics, 8 + Math.round(20 * (1 - now)), (int) (170 * now) << 24 | 0xE04848);
			ring(graphics, 5 + Math.round(10 * (1 - now)), (int) (220 * now) << 24 | 0xFF8A70);
		}
		if (held) { // the skin gives way
			graphics.fill((int) x - 9, (int) y - 6, (int) x + 9, (int) y + 6, 0x28000000);
		}
		int left = MIDDLE_X - TRACE / 2;
		graphics.fill(left - 3, 2, left + TRACE + 3, 21, 0xD01A1614);
		for (int i = 0; i < trace.length; i++) {
			int high = Math.round(14 * trace[graphics.mirrored() ? trace.length - 1 - i : i]); // always read from left to right
			graphics.fill(left + 2 * i, 18 - high, left + 2 * i + 2, 19, near() == 1 ? 0xFFF07060 : 0xFF9A6A60);
		}
	}

	private void ring(Canvas graphics, int size, int colour) {
		for (int i = 0; i < 20; i++) {
			int px = (int) x + Math.round(size * Mth.cos(i * Mth.TWO_PI / 20));
			int py = (int) y + Math.round(size * 0.8f * Mth.sin(i * Mth.TWO_PI / 20));
			graphics.fill(px - 1, py - 1, px + 2, py + 2, colour);
		}
	}

	/** Counted so far, for the pictures. */
	public int beats() {
		return beats;
	}
}
