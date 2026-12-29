package dev.grimm.tides.content;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.patron.Patron;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.NewRegistryEvent;
import net.neoforged.neoforge.registries.RegistryBuilder;

/**
 * TIDES content registries. Other code iterates these instead of naming entries, so new content
 * only has to be registered. Abilities are in {@link dev.grimm.tides.ability.AbilityRegistry}.
 */
public final class TidesRegistries {

	public static final ResourceKey<Registry<Patron>> PATRON_KEY = ResourceKey.createRegistryKey(TidesSMP.id("patron"));

	/** Synchronised to clients, which must have the same patrons. */
	public static final Registry<Patron> PATRONS = new RegistryBuilder<>(PATRON_KEY).sync(true).create();

	private TidesRegistries() {}

	public static void init(IEventBus modBus) {
		modBus.addListener(NewRegistryEvent.class, event -> event.register(PATRONS));
	}
}
