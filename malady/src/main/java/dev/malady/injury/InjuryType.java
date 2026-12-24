package dev.malady.injury;

import net.minecraft.util.StringRepresentable;

/** Kinds of injury. All values are for the worst case, severity 100. Worlds are saved with the ids: never rename one. */
public enum InjuryType implements StringRepresentable {
	BRUISE("bruise", 0, 0, 15, 0.4f, 12, 0),
	SCRATCH("scratch", 1.5f, 8, 8, 0.1f, 12, 1),
	LACERATION("laceration", 13, 4, 25, 0.4f, 2.2f, 5.5f),
	DEEP_WOUND("deep_wound", 20, 3, 40, 0.6f, 1.5f, 6),
	BITE("bite", 8, 4, 30, 0.4f, 2, 14),
	BURN("burn", 0, 0, 45, 0.4f, 2, 5),
	BROKEN_BONE("broken_bone", 0, 0, 60, 1, 0.8f, 0),
	FROSTBITE("frostbite", 0, 0, 35, 0.5f, 1.5f, 3);

	public static final StringRepresentable.EnumCodec<InjuryType> CODEC = StringRepresentable.fromEnum(InjuryType::values);

	private final String id;
	private final float bleeding;
	private final float clotting;
	private final float pain;
	private final float impairment;
	private final float healing;
	private final float germs;

	InjuryType(String id, float bleeding, float clotting, float pain, float impairment, float healing, float germs) {
		this.id = id;
		this.bleeding = bleeding;
		this.clotting = clotting;
		this.pain = pain;
		this.impairment = impairment;
		this.healing = healing;
		this.germs = germs;
	}

	@Override
	public String getSerializedName() {
		return id;
	}

	/** Blood lost at first, % a minute. */
	float bleeding() {
		return bleeding;
	}

	/** By how much the bleeding falls each minute. */
	float clotting() {
		return clotting;
	}

	float pain() {
		return pain;
	}

	/** How much of the body part's use is lost, 0 to 1. */
	float impairment() {
		return impairment;
	}

	/** Severity healed each minute without treatment. */
	float healing() {
		return healing;
	}

	/** How fast it gets infected if nothing is done, a minute. */
	float germs() {
		return germs;
	}
}
