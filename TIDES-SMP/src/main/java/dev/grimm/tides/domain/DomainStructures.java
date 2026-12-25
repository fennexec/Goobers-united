package dev.grimm.tides.domain;

import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/** The registered Domain structures. Register during mod initialisation. */
public final class DomainStructures {

	private static final Map<Identifier, DomainStructure> STRUCTURES = new HashMap<>();

	private DomainStructures() {}

	public static void register(DomainStructure structure) {
		if (STRUCTURES.putIfAbsent(structure.id(), structure) != null) {
			throw new IllegalStateException("Domain structure already registered: " + structure.id());
		}
	}

	public static @Nullable DomainStructure get(Identifier id) {
		return STRUCTURES.get(id);
	}
}
