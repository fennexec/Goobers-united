package dev.malady.wear;

import dev.malady.injury.BodyPart;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;

import java.util.List;

/**
 * A place on the body for something to wear, besides armor. Other mods register theirs in {@link WearSlots#REGISTRY} while they are initialized.
 * Its name is the translation {@code malady.wear.slot.<namespace>.<path>}, its empty picture the GUI sprite {@code <namespace>:wear/<path>}.
 *
 * @param parts   the parts of the body it covers; a renderer starts at the first
 * @param warms   where clothes in it keep warm, as armor in that slot would
 * @param always  shown even while no item fits into it
 */
public record WearSlot(List<BodyPart> parts, EquipmentSlot warms, boolean always) {
	public WearSlot {
		parts = List.copyOf(parts);
		if (parts.isEmpty()) {
			throw new IllegalArgumentException("a slot has to be somewhere on the body");
		}
	}

	public ResourceLocation id() {
		return WearSlots.REGISTRY.getKey(this);
	}

	public Component name() {
		return Component.translatable("malady.wear.slot." + id().toLanguageKey());
	}

	public ResourceLocation icon() {
		return id().withPrefix("wear/");
	}

	/** Two mods may well have the same kind of slot. */
	@Override
	public boolean equals(Object other) {
		return this == other;
	}

	@Override
	public int hashCode() {
		return System.identityHashCode(this);
	}
}
