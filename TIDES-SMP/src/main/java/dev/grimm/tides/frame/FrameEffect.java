package dev.grimm.tides.frame;

import java.util.Locale;

/**
 * The effect of one crafted Frame. Each Frame carries exactly one, and it works only for the class
 * it was made for. Numbers live in the {@code frames} section of the config.
 */
public enum FrameEffect {
	// Arbiter
	GILDED_SHOOT("arbiter"),
	HUNGERING_BLADE("arbiter"),
	// Bulwark
	BASTION_PEG("bulwark"),
	THORNWARD_BROOCH("bulwark"),
	// Drifter
	TIDE_TEAR("drifter"),
	RENDING_FANG("drifter"),
	// Mirage
	DEWDROP_COIN("mirage"),
	VEILED_MEDAL("mirage"),
	// Hermit
	HOLLOW_BONE("hermit"),
	WILTED_VIAL("hermit"),
	// Marauder
	ASHEN_CLAW("marauder"),
	FRAYED_CORD("marauder"),
	// Farsight
	ADDER_QUIVER("farsight"),
	FLETCHERS_EDGE("farsight"),
	// Wraith
	FADED_PORTRAIT("wraith"),
	MOURNERS_BRUSH("wraith");

	private final String patron;

	FrameEffect(String patron) {
		this.patron = patron;
	}

	/** The path of the class this Frame is for, such as {@code arbiter}. */
	public String patron() {
		return patron;
	}

	public String id() {
		return name().toLowerCase(Locale.ROOT);
	}
}
