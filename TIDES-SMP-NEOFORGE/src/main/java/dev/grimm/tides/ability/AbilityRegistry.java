package dev.grimm.tides.ability;

import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.patron.Patron;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every ability, with the patron whose tradition it belongs to and the slot it fits. Filled while
 * mods are constructed, in the same order on client and server; see {@code TidesContent.registerKit}.
 */
public final class AbilityRegistry {

	/** One registered ability. */
	public record Entry(Ability ability, Patron patron, AbilitySlot slot) {
		public ResourceLocation id() {
			return ability.id();
		}

		public Component name() {
			return Component.translatable(nameKey(ability.id()));
		}

		/** What it does, for the menu and the Glyph's tooltip. */
		public Component description() {
			return Component.translatable(nameKey(ability.id()) + ".desc");
		}
	}

	private static final Map<ResourceLocation, Entry> ENTRIES = new LinkedHashMap<>();

	private AbilityRegistry() {}

	public static Entry register(Patron patron, AbilitySlot slot, Ability ability) {
		if (ENTRIES.containsKey(ability.id())) {
			throw new IllegalStateException("Ability registered twice: " + ability.id());
		}
		Entry entry = new Entry(ability, patron, slot);
		ENTRIES.put(ability.id(), entry);
		return entry;
	}

	public static @Nullable Entry get(@Nullable ResourceLocation id) {
		return id == null ? null : ENTRIES.get(id);
	}

	public static @Nullable Entry of(Ability ability) {
		return ENTRIES.get(ability.id());
	}

	/** Every ability, in registration order: patron by patron, passive, skill, ultimate. */
	public static List<Entry> all() {
		return List.copyOf(ENTRIES.values());
	}

	/** The patrons with abilities, in registration order. */
	public static List<Patron> patrons() {
		List<Patron> out = new ArrayList<>();
		for (Entry entry : ENTRIES.values()) {
			if (!out.contains(entry.patron())) {
				out.add(entry.patron());
			}
		}
		return out;
	}

	/** {@code ability.<namespace>.<path with dots>}, e.g. {@code ability.tides.bulwark.windburst}. */
	public static String nameKey(ResourceLocation id) {
		return "ability." + id.getNamespace() + "." + id.getPath().replace('/', '.');
	}
}
