package dev.grimm.tides.patron;

import org.jetbrains.annotations.Nullable;

/**
 * The abilities of one patron's tradition, one per slot; {@code null} where it has none (the Arbiter's
 * parry lives in its passive, so it has no skill). Each is learned and equipped on its own.
 */
public record Kit(@Nullable Ability passive, @Nullable Ability utility, @Nullable Ability active) {

	public @Nullable Ability get(AbilitySlot slot) {
		return switch (slot) {
			case PASSIVE -> passive;
			case UTILITY -> utility;
			case ACTIVE -> active;
		};
	}
}
