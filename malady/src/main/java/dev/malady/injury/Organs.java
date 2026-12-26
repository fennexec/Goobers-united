package dev.malady.injury;

import dev.malady.anatomy.Organ;
import dev.malady.anatomy.Passage;
import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** What happens to organs of players, and how a body tells of it. */
public final class Organs {
	/** Whoever only touches an organ, in blocks, does not hurt it. */
	private static final double TOUCHED = 0.015;
	/** Right through the middle of one, in blocks. */
	private static final double DEEP = 0.2;
	private static final int TELLS_EVERY = 14;

	private Organs() {
	}

	/** @return the injury of an organ, or null for bones, which simply break, and for the brain, which nobody survives or which is spared */
	private static InjuryType type(Organ organ) {
		return switch (organ) {
			case HEART -> InjuryType.HURT_HEART;
			case LEFT_LUNG, RIGHT_LUNG -> InjuryType.HURT_LUNG;
			case LIVER -> InjuryType.HURT_LIVER;
			case STOMACH -> InjuryType.HURT_STOMACH;
			case GUTS -> InjuryType.HURT_GUTS;
			case LEFT_KIDNEY, RIGHT_KIDNEY -> InjuryType.HURT_KIDNEY;
			case ARTERY -> InjuryType.TORN_ARTERY;
			case SPINE -> InjuryType.HURT_SPINE;
			case BRAIN, SKULL, RIBS, BONE -> null;
		};
	}

	/** See {@link dev.malady.api.Health#hurtInside}. */
	public static List<Injury> wounds(Passage passage, float force) {
		Map<Organ, Injury> worst = new EnumMap<>(Organ.class); // one for both lungs
		for (Passage.Stretch stretch : passage.organs()) {
			InjuryType type = type(stretch.organ());
			if (type == null || stretch.length() < TOUCHED && !stretch.organ().bone()) {
				continue;
			}
			float deep = type.bone() ? 1 : (float) Math.min(1, 0.55 + 0.45 * stretch.length() / DEEP);
			Injury injury = Injury.fresh(type, stretch.part(), force * deep);
			worst.merge(type.organ(), injury, (a, b) -> a.severity() >= b.severity() ? a : b);
		}
		return List.copyOf(worst.values());
	}

	/** Once a second: what one feels, and what others see. */
	static void tell(ServerPlayer player, Injuries injuries) {
		RandomSource random = player.getRandom();
		if (injuries.list().stream().noneMatch(injury -> injury.type().hidden()) || random.nextInt(TELLS_EVERY) != 0) {
			return;
		}
		List<Injury> hidden = injuries.list().stream().filter(injury -> injury.type().hidden()).toList();
		Injury one = hidden.get(random.nextInt(hidden.size()));
		String word;
		if (one.type() == InjuryType.HURT_LUNG) {
			boolean pressed = one.care().strain() >= Injury.PRESSED;
			word = pressed ? "breath" : one.bleeding() > 0.5f ? "cough" : null;
			if (!pressed && word != null) {
				InnerSigns.cough(player);
			}
		} else if (one.care().infection() >= 25) {
			word = "fever";
		} else if (one.flow() > 3 && Bodies.get(player).get(BodyStat.BLOOD) < 85) {
			word = random.nextBoolean() ? "cold" : "pulse";
		} else {
			word = one.flow() < 0.5f && one.care().infection() < 10 ? null : one.type() == InjuryType.HURT_HEART ? "pulse" : one.type() == InjuryType.HURT_KIDNEY ? "back" : "belly";
		}
		if (word != null) {
			player.displayClientMessage(Component.translatable("malady.inside." + word), true);
		}
	}
}
