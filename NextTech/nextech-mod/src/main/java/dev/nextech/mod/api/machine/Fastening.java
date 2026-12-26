package dev.nextech.mod.api.machine;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;

/** What a player does by hand on a piece of a machine so that it holds, at each of its spots ({@link BuildPlan.Spot}). */
public enum Fastening implements StringRepresentable {
	/** Nothing: it holds at once. */
	NONE("none", 0, 0, ""),
	/** Turns bolts in with a wrench. */
	BOLTS("bolts", 4, 8, "Aim at each bolt and hold the use key to turn it in."),
	/** Leads hoses and pipes to where they belong. */
	PIPES("pipes", 2, 4, "Hold the use key on a loose end, lead it to its socket and let go."),
	/** Plugs wires in. */
	WIRES("wires", 3, 4, "Hold the use key on a loose wire, lead it to its socket and let go."),
	/** Welds a seam. */
	WELD("weld", 2, 12, "Hold the use key on the seam and follow the glowing point."),
	/** Knocks things into place with a hammer. */
	HAMMER("hammer", 4, 5, "Strike when the ring closes: such a blow counts double.");

	/** How it is written in a build plan. */
	public static final Codec<Fastening> CODEC = StringRepresentable.fromEnum(Fastening::values);

	private final String name;
	private final int spots;
	private final int least;
	private final String text;

	Fastening(String name, int spots, int least, String text) {
		this.name = name;
		this.spots = spots;
		this.least = least;
		this.text = text;
	}

	@Override
	public String getSerializedName() {
		return name;
	}

	/** @return how many spots a piece has whose plan names none */
	public int spots() {
		return spots;
	}

	/** @return ticks nobody is faster than at one spot */
	public int least() {
		return least;
	}

	/** @return what a player is told about it, empty for {@link #NONE} */
	public String text() {
		return text;
	}
}
