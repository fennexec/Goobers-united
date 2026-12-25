package dev.grimm.tides.patron;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * An animalistic mythological patron. Totems refer to their patron; a patron may have any number
 * of them. {@code theme} is the confirmed one-line role, not a mechanic.
 */
public record Patron(Identifier id, String theme, int domainHearts, float domainRegeneration) {

	/** A patron with the usual Domain bonuses: one extra heart and a tenth more natural healing. */
	public Patron(Identifier id, String theme) {
		this(id, theme, 1, 0.10F);
	}

	public Component displayName() {
		return Component.translatable("patron." + id.getNamespace() + "." + id.getPath());
	}
}
