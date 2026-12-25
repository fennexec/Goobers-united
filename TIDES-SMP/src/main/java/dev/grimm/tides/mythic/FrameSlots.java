package dev.grimm.tides.mythic;

import net.minecraft.resources.Identifier;

import java.util.List;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * The equipment slots surrounding the Totem slot. Any Frame fits any of them. One is registered,
 * for the one Frame that exists; the final number is undecided.
 *
 * <p>This is not a Minecraft registry because Minecraft reports an empty one as an error. Register
 * during mod initialisation, identically on client and server.</p>
 */
public final class FrameSlots {

	private static final SortedSet<Identifier> SLOTS = new TreeSet<>();

	private FrameSlots() {}

	public static void register(Identifier id) {
		if (!SLOTS.add(id)) {
			throw new IllegalStateException("Frame slot already registered: " + id);
		}
	}

	/** Every slot ID, in screen order. */
	public static List<Identifier> ids() {
		return List.copyOf(SLOTS);
	}
}
