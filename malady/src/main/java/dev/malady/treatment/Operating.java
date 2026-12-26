package dev.malady.treatment;

import dev.malady.agility.Agility;
import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import dev.malady.injury.Trauma;
import dev.malady.wear.Wearing;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

/** What it takes to open a body: a second pair of hands, a patient who lies still, something against the pain, and it should be clean and bright. */
public final class Operating {
	/** Pain relief without which nobody lets themselves be cut, %. */
	public static final float NUMB = 45;
	/** Darker than this one does not see well. */
	private static final int BRIGHT = 9;
	private static final float GERMS = 16;

	/** Why it cannot be done now. */
	public enum Obstacle {
		ALONE, STANDS, FEELS;

		public Component text() {
			return Component.translatable("malady.surgery." + name().toLowerCase(java.util.Locale.ROOT));
		}
	}

	private Operating() {
	}

	/** What is in the way of a treatment, or null; on either side. Only the cut needs pain relief: what is open must be closed again. */
	public static Obstacle obstacle(Player surgeon, Player patient, Treatment treatment) {
		if (!treatment.surgical()) {
			return null;
		}
		if (surgeon == patient) {
			return Obstacle.ALONE;
		}
		if (Trauma.collapsed(patient)) {
			return null;
		}
		if (!patient.isSleeping() && !Trauma.onBack(patient) && !Agility.crawls(patient)) {
			return Obstacle.STANDS;
		}
		return treatment == Treatment.OPEN && Bodies.get(patient).get(BodyStat.PAIN_RELIEF) < NUMB ? Obstacle.FEELS : null;
	}

	/** How badly one sees where a patient is, 0 to 1; on either side. */
	public static float dark(Player patient) {
		int light = patient.level().getMaxLocalRawBrightness(BlockPos.containing(patient.position().add(0, 0.5, 0)));
		return Math.clamp((BRIGHT - light) / (float) BRIGHT, 0, 1);
	}

	/** The germs that come in with the cut, as infection. */
	static float germs(Player surgeon, Player patient, boolean sterile) {
		float germs = GERMS * (sterile ? 0.4f : 1) * (Wearing.wears(surgeon, Wearing.COVERS_BREATH) ? 0.6f : 1);
		return germs * (patient.level().isRainingAt(patient.blockPosition()) ? 1.4f : 1);
	}
}
