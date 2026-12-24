package dev.malady.injury;

import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;

/** Where an injury is. Worlds are saved with the ids: never rename one. */
public enum BodyPart implements StringRepresentable {
	HEAD("head", 8),
	TORSO("torso", 36),
	RIGHT_ARM("right_arm", 15),
	LEFT_ARM("left_arm", 15),
	RIGHT_LEG("right_leg", 13),
	LEFT_LEG("left_leg", 13);

	public static final StringRepresentable.EnumCodec<BodyPart> CODEC = StringRepresentable.fromEnum(BodyPart::values);

	private final String id;
	private final int hitChance;

	BodyPart(String id, int hitChance) {
		this.id = id;
		this.hitChance = hitChance;
	}

	@Override
	public String getSerializedName() {
		return id;
	}

	/** The part a blow lands on, by its size. */
	static BodyPart hit(RandomSource random) {
		int at = random.nextInt(100);
		for (BodyPart part : values()) {
			at -= part.hitChance;
			if (at < 0) {
				return part;
			}
		}
		return TORSO;
	}

	public static BodyPart arm(RandomSource random) {
		return random.nextBoolean() ? RIGHT_ARM : LEFT_ARM;
	}

	public static BodyPart leg(RandomSource random) {
		return random.nextBoolean() ? RIGHT_LEG : LEFT_LEG;
	}
}
