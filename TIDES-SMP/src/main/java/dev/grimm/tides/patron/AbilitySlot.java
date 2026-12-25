package dev.grimm.tides.patron;

/** The three abilities every patron has, and the stage that unlocks each. */
public enum AbilitySlot {
	PASSIVE(TotemStage.PASSIVE),
	UTILITY(TotemStage.UTILITY),
	ACTIVE(TotemStage.ACTIVE);

	private final TotemStage requiredStage;

	AbilitySlot(TotemStage requiredStage) {
		this.requiredStage = requiredStage;
	}

	public TotemStage requiredStage() {
		return requiredStage;
	}
}
