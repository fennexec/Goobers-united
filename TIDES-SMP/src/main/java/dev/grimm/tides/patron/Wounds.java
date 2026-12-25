package dev.grimm.tides.patron;

import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesAttachments;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;

/**
 * What dying costs a Totem-bearer: a wound, up to a maximum. Wounds lengthen cooldowns and slow
 * Resonance, and take nothing away. They are healed with Ash of Mending at the Totem Shrine that
 * holds the bearer's Totem, and by nothing else.
 */
public final class Wounds {

	private Wounds() {}

	public static void init() {
		// A wound lengthens every cooldown the bearer starts.
		AbilityService.COOLDOWN_MODIFIER.register((player, ability, ticks) ->
				Math.round(ticks * (1 + get(player) * TidesConfig.get().wounds.cooldownPerWound)));
	}

	public static int get(Player player) {
		return TidesConfig.get().wounds.enabled ? player.getAttachedOrElse(TidesAttachments.WOUNDS, 0) : 0;
	}

	public static void set(ServerPlayer player, int wounds) {
		int clamped = Math.clamp(wounds, 0, TidesConfig.get().wounds.max);
		player.setAttached(TidesAttachments.WOUNDS, clamped);
	}

	/** A bearer died: wound them if the cause counts. */
	public static void onDeath(ServerPlayer player, DamageSource source) {
		TidesConfig.Wounds rules = TidesConfig.get().wounds;
		if (!rules.enabled || !(EquipmentService.equipment(player).totem().getItem() instanceof TotemItem)) {
			return;
		}
		boolean byPlayer = source != null && source.getEntity() instanceof Player killer && killer != player
				|| player.getLastHurtByPlayer() != null;
		if (!rules.cause.equals("any") && !byPlayer) {
			return;
		}
		int before = get(player);
		if (before >= rules.max) {
			return;
		}
		set(player, before + 1);
		player.sendSystemMessage(Component.translatable("message.tides.wounded", before + 1, rules.max));
	}

	/** Close one wound. Returns false if there is none. */
	public static boolean mend(ServerPlayer player) {
		int wounds = get(player);
		if (wounds <= 0) {
			return false;
		}
		set(player, wounds - 1);
		return true;
	}
}
