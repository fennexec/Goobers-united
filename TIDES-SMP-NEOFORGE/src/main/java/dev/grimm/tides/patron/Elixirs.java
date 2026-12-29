package dev.grimm.tides.patron;

import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.ability.AbilityState;
import dev.grimm.tides.config.TidesConfig;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * The two elixirs: Resonance in a Bottle shortens every cooldown, and an Attuned Soul quickens the
 * Art gauge, each for a while after drinking.
 */
public final class Elixirs {

	public enum Kind { RESONANCE_IN_A_BOTTLE, ATTUNED_SOUL }

	private Elixirs() {}

	public static void init() {
		// A cooldown of 0 means "none" and must stay 0: turning it into 1 would overwrite a real cooldown.
		AbilityService.COOLDOWN_MODIFIER.register((player, ability, ticks) -> ticks > 0
				&& active(player, Kind.RESONANCE_IN_A_BOTTLE)
				? Math.max(1, ticks * TidesConfig.get().classes.elixirCooldownPercent / 100) : ticks);
	}

	public static boolean active(Player player, Kind kind) {
		var type = kind == Kind.RESONANCE_IN_A_BOTTLE ? AbilityState.ELIXIR_COOLDOWN : AbilityState.ELIXIR_CHARGE;
		return dev.grimm.tides.platform.Attach.get(player, type, 0L) > player.level().getGameTime();
	}

	/** How much faster the Art gauge charges for this player: 1 when no Attuned Soul is working. */
	public static float chargeFactor(Player player) {
		return active(player, Kind.ATTUNED_SOUL) ? TidesConfig.get().classes.elixirChargePercent / 100F : 1;
	}

	public static void drink(ServerPlayer player, Kind kind) {
		TidesConfig.Classes rules = TidesConfig.get().classes;
		long now = player.level().getGameTime();
		if (kind == Kind.RESONANCE_IN_A_BOTTLE) {
			dev.grimm.tides.platform.Attach.set(player, AbilityState.ELIXIR_COOLDOWN, now + Math.round(rules.elixirCooldownSeconds * 20));
			player.displayClientMessage(Component.translatable("message.tides.elixir.cooldown", 100 - rules.elixirCooldownPercent,
					Math.round(rules.elixirCooldownSeconds / 60)), true);
		} else {
			dev.grimm.tides.platform.Attach.set(player, AbilityState.ELIXIR_CHARGE, now + Math.round(rules.elixirChargeSeconds * 20));
			player.displayClientMessage(Component.translatable("message.tides.elixir.charge", rules.elixirChargePercent - 100,
					Math.round(rules.elixirChargeSeconds / 60)), true);
		}
	}
}
