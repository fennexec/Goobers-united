package dev.grimm.tides.mythic;

import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * The Frame slots of the abilities menu. Any Frame fits any of them; three are registered.
 *
 * <p>This is not a Minecraft registry because Minecraft reports an empty one as an error. Register
 * during mod initialisation, identically on client and server.</p>
 */
public final class FrameSlots {

	private static final SortedSet<ResourceLocation> SLOTS = new TreeSet<>();

	private FrameSlots() {}

	public static void register(ResourceLocation id) {
		if (!SLOTS.add(id)) {
			throw new IllegalStateException("Frame slot already registered: " + id);
		}
	}

	/** Every slot ID, in screen order. */
	public static List<ResourceLocation> ids() {
		return List.copyOf(SLOTS);
	}
}
