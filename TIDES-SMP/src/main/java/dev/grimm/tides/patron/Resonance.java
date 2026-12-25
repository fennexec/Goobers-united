package dev.grimm.tides.patron;

import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.ability.Targeting;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesAttachments;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Resonance fills while a Totem-bearer fights, and a full meter charges their next ability. Every
 * gain comes from a real opponent (a player who is not an ally, or a hostile mob), so waiting
 * around fills nothing. The base abilities never need it.
 */
public final class Resonance {

	private static final Map<UUID, Long> LAST_FIGHT = new HashMap<>();
	/** The fractions of a point that the whole-number gauge cannot hold yet. */
	private static final Map<UUID, Float> REMAINDER = new HashMap<>();

	private Resonance() {}

	public static void init() {
		ServerLivingEntityEvents.AFTER_DAMAGE.register((victim, source, base, taken, blocked) -> {
			if (taken <= 0) {
				return;
			}
			TidesConfig.Resonance rules = TidesConfig.get().resonance;
			if (source.getEntity() instanceof ServerPlayer hitter && enemy(hitter, victim)) {
				gain(hitter, victim instanceof Player ? rules.hitPlayer : rules.hitMob);
			}
			if (victim instanceof ServerPlayer hurt && source.getEntity() instanceof ServerPlayer attacker
					&& attacker != hurt && Targeting.canHarm(hurt, attacker)) {
				gain(hurt, rules.hurtByPlayer);
			}
		});
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (server.getTickCount() % 20 != 0) {
				return;
			}
			TidesConfig.Resonance rules = TidesConfig.get().resonance;
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				if (player.isAlive() && !player.isSpectator() && rules.passivePerSecond > 0) {
					add(player, rules.passivePerSecond, false);
				}
				int value = value(player);
				long idle = player.level().getGameTime() - LAST_FIGHT.getOrDefault(player.getUUID(), 0L);
				if (value > 0 && idle > rules.drainAfterSeconds * 20L) {
					set(player, Math.max(0, value - rules.drainPerSecond));
				}
			}
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			LAST_FIGHT.clear();
			REMAINDER.clear();
		});
	}

	/** A target that fighting earns Resonance against: an enemy player or a hostile mob. */
	private static boolean enemy(ServerPlayer hitter, LivingEntity victim) {
		return victim != hitter && Targeting.canHarm(hitter, victim) && (victim instanceof Player
				|| victim instanceof Enemy);
	}

	public static int value(Player player) {
		return player.getAttachedOrElse(TidesAttachments.RESONANCE, 0);
	}

	public static int max() {
		return Math.max(1, TidesConfig.get().resonance.max);
	}

	private static void set(ServerPlayer player, int value) {
		int clamped = Math.clamp(value, 0, max());
		if (clamped != value(player)) {
			player.setAttached(TidesAttachments.RESONANCE, clamped);
		}
	}

	/** Add to the meter from a fight, slower with wounds and faster when low on health. */
	public static void gain(ServerPlayer player, int amount) {
		TidesConfig.Resonance rules = TidesConfig.get().resonance;
		float low = 1 - player.getHealth() / player.getMaxHealth();
		add(player, amount * (1 + low * (rules.comebackMultiplier - 1)), true);
	}

	/**
	 * Add charge, scaled by wounds and by the {@code tides:charge_speed} rule. {@code fight} marks it as
	 * coming from combat, which holds off the drain.
	 */
	private static void add(ServerPlayer player, float amount, boolean fight) {
		TidesConfig.Resonance rules = TidesConfig.get().resonance;
		if (!rules.enabled || !(EquipmentService.equipment(player).totem().getItem() instanceof TotemItem)) {
			return;
		}
		if (fight) {
			LAST_FIGHT.put(player.getUUID(), player.level().getGameTime());
		}
		float percent = ((net.minecraft.server.level.ServerLevel) player.level()).getGameRules()
				.get(dev.grimm.tides.content.TidesRules.CHARGE_SPEED) / 100F * Elixirs.chargeFactor(player)
				* dev.grimm.tides.frame.Frames.chargeFactor(player);
		float factor = Math.max(0.1F, 1 - Wounds.get(player) * TidesConfig.get().wounds.resonancePerWound);
		float exact = amount * factor * percent + REMAINDER.getOrDefault(player.getUUID(), 0F);
		int whole = (int) exact;
		REMAINDER.put(player.getUUID(), exact - whole);
		if (whole > 0) {
			set(player, value(player) + whole);
		}
	}

	/** True when the next ability will be charged. */
	public static boolean full(ServerPlayer player) {
		return TidesConfig.get().resonance.enabled && value(player) >= max();
	}

	/** An ability was used charged: empty the meter. Creative players keep theirs, which stays full. */
	public static void spend(ServerPlayer player) {
		if (!AbilityService.unlimited(player)) {
			set(player, 0);
		}
	}
}
