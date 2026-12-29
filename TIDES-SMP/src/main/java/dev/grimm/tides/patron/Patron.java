package dev.grimm.tides.patron;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * An animalistic mythological patron: a tradition of abilities, which Frames, menu themes and
 * visual effects follow. {@code theme} is the one-line role, not a mechanic.
 */
public record Patron(Identifier id, String theme) {

	public Component displayName() {
		return Component.translatable("patron." + id.getNamespace() + "." + id.getPath());
	}
}
