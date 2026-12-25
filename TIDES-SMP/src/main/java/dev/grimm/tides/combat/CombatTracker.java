package dev.grimm.tides.combat;

import dev.grimm.tides.ally.AllyService;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.equipment.TidesAttachments;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.tag.convention.v2.ConventionalEntityTypeTags;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

/**
 * Who is in combat. Damage between non-allied players, or with a boss, locks for the long time;
 * damage from a mob or to a hostile one for the short time. The environment never counts.
 * Dying ends combat.
 */
public final class CombatTracker {

	private CombatTracker() {}

	public static void init() {
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
			if (base > 0 || blocked) {
				damaged(entity, source);
			}
		});
		// AFTER_DAMAGE is not called for a killing blow.
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			damaged(entity, source);
			if (entity instanceof ServerPlayer player) {
				player.removeAttached(TidesAttachments.COMBAT_UNTIL);
			}
		});
		// Earlier versions saved the time of the last attack; carry that lock over.
		ServerPlayConnectionEvents.JOIN.register((listener, sender, server) -> {
			Long attack = listener.player.removeAttached(TidesAttachments.LAST_ATTACK);
			if (attack != null) {
				lock(listener.player, attack + 15 * 60 * 20);
			}
		});
	}

	/** The player responsible for a source of damage: the player, or the owner of the pet. */
	public static @Nullable ServerPlayer playerBehind(DamageSource source) {
		Entity cause = source.getEntity();
		if (cause instanceof ServerPlayer player) {
			return player;
		}
		return cause instanceof OwnableEntity pet && pet.getOwner() instanceof ServerPlayer owner ? owner : null;
	}

	/** An attack that was parried or intercepted is still a fight for both sides. */
	public static void fought(ServerPlayer victim, LivingEntity attacker) {
		if (attacker instanceof ServerPlayer player) {
			enter(victim, TidesConfig.get().combat.playerSeconds);
			enter(player, TidesConfig.get().combat.playerSeconds);
		} else {
			enter(victim, seconds(attacker));
		}
	}

	private static void damaged(LivingEntity target, DamageSource source) {
		ServerPlayer attacker = playerBehind(source);
		if (target instanceof ServerPlayer victim) {
			if (attacker != null) {
				if (attacker != victim && !AllyService.get(victim.level().getServer())
						.areAllies(attacker.getUUID(), victim.getUUID())) {
					enter(victim, TidesConfig.get().combat.playerSeconds);
					enter(attacker, TidesConfig.get().combat.playerSeconds);
				}
			} else if (source.getEntity() instanceof LivingEntity mob) {
				enter(victim, seconds(mob));
			}
		} else if (attacker != null && (target instanceof Enemy || isBoss(target))) {
			enter(attacker, seconds(target));
		}
	}

	private static boolean isBoss(LivingEntity entity) {
		return entity.typeHolder().is(ConventionalEntityTypeTags.BOSSES);
	}

	private static int seconds(LivingEntity mob) {
		return isBoss(mob) ? TidesConfig.get().combat.playerSeconds : TidesConfig.get().combat.mobSeconds;
	}

	private static void enter(ServerPlayer player, int seconds) {
		lock(player, player.level().getGameTime() + seconds * 20L);
	}

	private static void lock(ServerPlayer player, long until) {
		if (until > player.getAttachedOrElse(TidesAttachments.COMBAT_UNTIL, 0L)) {
			player.setAttached(TidesAttachments.COMBAT_UNTIL, until);
		}
	}

	public static boolean inCombat(Player player) {
		return secondsLeft(player) > 0;
	}

	public static long secondsLeft(Player player) {
		long ticks = player.getAttachedOrElse(TidesAttachments.COMBAT_UNTIL, 0L) - player.level().getGameTime();
		return ticks <= 0 ? 0 : (ticks + 19) / 20;
	}
}
