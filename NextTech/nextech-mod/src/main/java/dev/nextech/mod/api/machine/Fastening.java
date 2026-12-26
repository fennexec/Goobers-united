package dev.nextech.mod.api.machine;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;

/** What a player does by hand so that a part holds: a short game after it is put in. */
public enum Fastening implements StringRepresentable {
	/** Nothing: it holds at once. */
	NONE("none", ""),
	/** Turns bolts with a wrench. */
	BOLTS("bolts", "Then tighten its bolts."),
	/** Leads pipes to where they belong and screws them on. */
	PIPES("pipes", "Then connect its pipes and screw them on."),
	/** Plugs wires in. */
	WIRES("wires", "Then plug in its wires.");

	/** How it is written in a build plan. */
	public static final Codec<Fastening> CODEC = StringRepresentable.fromEnum(Fastening::values);

	private final String name;
	private final String text;

	Fastening(String name, String text) {
		this.name = name;
		this.text = text;
	}

	@Override
	public String getSerializedName() {
		return name;
	}

	/** @return what the build guide says about it, empty for {@link #NONE} */
	public String text() {
		return text;
	}
}
