package dev.grimm.tides.patron;

import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * Server-side behaviour of one ability. Implement the methods the ability needs.
 * Choose targets with {@link dev.grimm.tides.ability.Targeting} so that allies are respected.
 */
public interface Ability {
	/** Stable ID. Cooldowns are saved under it, so never rename it. */
	Identifier id();

	/** The stage that unlocks this ability, or null for the usual stage of its slot. */
	default @org.jspecify.annotations.Nullable TotemStage unlocksAt() {
		return null;
	}

	/** True for an Ultimate: it needs a full Art gauge, spends all of it, and has no cooldown. */
	default boolean usesGauge() {
		return false;
	}

	/** False for the new classes' skills: the gauge belongs to the Ultimate alone. */
	default boolean chargeable() {
		return true;
	}

	/** Cooldown started by a successful {@link #activate}. */
	default int cooldownTicks(AbilityContext context) {
		return 0;
	}

	/** True if this ability may be used even while its cooldown runs (the Wraith's recall). */
	default boolean bypassesCooldown(ServerPlayer player) {
		return false;
	}

	/** The key of this ability was let go. Used by abilities that behave differently when held. */
	default void released(ServerPlayer player) {}

	/** Utility and active abilities. Return false if nothing happened, so no cooldown starts. */
	default boolean activate(AbilityContext context) {
		return false;
	}

	/** Passive abilities: called every server tick while the Totem is equipped. */
	default void tick(AbilityContext context) {}

	/** Passive abilities: attribute changes that apply right now. They are removed when they end. */
	default List<Bonus> bonuses(AbilityContext context) {
		return List.of();
	}

	/** An attribute change; {@code key} tells apart two changes to the same attribute. */
	record Bonus(Holder<Attribute> attribute, String key, double amount, AttributeModifier.Operation operation) {}

	/** Passive abilities: undo lasting effects. Also called on leaving the server. */
	default void onLost(ServerPlayer player) {}
}
