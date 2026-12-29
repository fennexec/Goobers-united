package dev.grimm.tides.content;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.patron.Patron;
import net.fabricmc.fabric.api.event.registry.FabricRegistryBuilder;
import net.fabricmc.fabric.api.event.registry.RegistryAttribute;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;

/**
 * TIDES content registries. Other code iterates these instead of naming entries, so new content
 * only has to be registered. Abilities are in {@link dev.grimm.tides.ability.AbilityRegistry}.
 */
public final class TidesRegistries {

	public static final Registry<Patron> PATRONS = create("patron");

	private TidesRegistries() {}

	private static <T> Registry<T> create(String name) {
		ResourceKey<Registry<T>> key = ResourceKey.createRegistryKey(TidesSMP.id(name));
		return FabricRegistryBuilder.createSimple(key).attribute(RegistryAttribute.SYNCED).buildAndRegister();
	}

	/** Loading this class creates the registries. */
	public static void init() {}
}
