package dev.grimm.tides.ability;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.patron.Resonance;
import dev.grimm.tides.vfx.Vfx;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilityContext;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.platform.Event;
import dev.grimm.tides.platform.EventFactory;
import dev.grimm.tides.platform.ServerLifecycleEvents;
import dev.grimm.tides.platform.ServerTickEvents;
import dev.grimm.tides.platform.ServerPlayerEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Runs the chosen abilities, enforcing cooldowns and the Art gauge on the server. */
public final class AbilityService {

	public enum Result { SUCCESS, NO_ABILITY, ON_COOLDOWN, FAILED, NOT_READY }

	/** Lets another system, as Frames and wounds do, change a cooldown before it starts. */
	public static final Event<CooldownModifier> COOLDOWN_MODIFIER = EventFactory.createArrayBacked(
			CooldownModifier.class, modifiers -> (player, ability, ticks) -> {
				for (CooldownModifier modifier : modifiers) {
					ticks = modifier.modify(player, ability, ticks);
				}
				return ticks;
			});

	@FunctionalInterface
	public interface CooldownModifier {
		int modify(ServerPlayer player, Ability ability, int ticks);
	}

	/** The passive currently affecting each online player. */
	private static final Map<UUID, Ability> PASSIVES = new HashMap<>();

	private AbilityService() {}

	public static void init() {
		ServerTickEvents.END_SERVER_TICK.register(server -> server.getPlayerList().getPlayers()
				.forEach(AbilityService::tickPassive));
		// Attribute bonuses stay on the leaving player, so that extra health is still there on return.
		ServerPlayerEvents.LEAVE.register(player -> {
			Ability passive = PASSIVES.remove(player.getUUID());
			if (passive != null) {
				passive.onLost(player);
			}
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> PASSIVES.clear());
	}

	/** Apply the chosen passive for one tick, ending any passive that no longer applies. */
	public static void tickPassive(ServerPlayer player) {
		AttributeBonuses.apply(player);
		Ability passive = player.isAlive() && !player.isSpectator()
				? LoadoutService.ability(player, AbilitySlot.PASSIVE) : null;
		Ability previous = passive == null
				? PASSIVES.remove(player.getUUID())
				: PASSIVES.put(player.getUUID(), passive);
		if (previous != null && previous != passive) {
			previous.onLost(player);
		}
		if (passive != null) {
			passive.tick(new AbilityContext(player));
		}
	}

	/**
	 * Creative players wait for nothing: no cooldowns, charges or gauge. Timers already running are
	 * ignored, not erased, so they still apply back in survival.
	 */
	public static boolean unlimited(Player player) {
		return player.getAbilities().instabuild;
	}

	/** Use the chosen skill or ultimate. */
	public static Result activate(ServerPlayer player, AbilitySlot slot) {
		if (slot == AbilitySlot.PASSIVE || !player.isAlive() || player.isSpectator()) {
			return Result.FAILED;
		}
		Ability ability = LoadoutService.ability(player, slot);
		if (ability == null) {
			return Result.NO_ABILITY;
		}
		if (ability.usesGauge() && !unlimited(player) && !Resonance.full(player)) {
			player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.tides.gauge_empty"), true);
			return Result.NOT_READY;
		}
		if (!unlimited(player) && cooldownRemaining(player, ability.id()) > 0 && !ability.bypassesCooldown(player)) {
			return Result.ON_COOLDOWN;
		}
		long now = player.level().getGameTime();
		TidesConfig.Resonance resonance = TidesConfig.get().resonance;
		boolean charged = ability.chargeable() && !ability.usesGauge() && Resonance.full(player);
		boolean primed = slot == AbilitySlot.ACTIVE && resonance.primedSeconds > 0
				&& AbilityState.windows(player).primedUntil() > now;
		AbilityContext context = new AbilityContext(player, charged, primed);
		if (!ability.activate(context)) {
			return Result.FAILED;
		}
		if (ability.usesGauge()) {
			Resonance.spend(player);
		}
		if (charged) {
			Resonance.spend(player);
			Vfx.play(TidesSMP.id("common/charged"), player, player);
			player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
					SoundEvents.TRIDENT_THUNDER.value(), SoundSource.PLAYERS, 0.8F, 1.4F);
		}
		// A skill primes the next ultimate; using the ultimate uses the priming up.
		if (slot == AbilitySlot.UTILITY && resonance.primedSeconds > 0 && ability.chargeable()) {
			AbilityState.set(player, AbilityState.windows(player).primed(now + resonance.primedSeconds * 20L));
		} else if (primed) {
			AbilityState.set(player, AbilityState.windows(player).primed(0));
		}
		int ticks = COOLDOWN_MODIFIER.invoker().modify(player, ability, ability.cooldownTicks(context));
		if (ticks > 0) {
			startCooldown(player, ability.id(), ticks);
		}
		return Result.SUCCESS;
	}

	/** The key of the skill or ultimate was let go. */
	public static void release(ServerPlayer player, AbilitySlot slot) {
		Ability ability = slot == AbilitySlot.PASSIVE ? null : LoadoutService.ability(player, slot);
		if (ability != null) {
			ability.released(player);
		}
	}

	/** Set an ability's cooldown, replacing any already running. */
	public static void startCooldown(ServerPlayer player, ResourceLocation ability, int ticks) {
		if (unlimited(player)) {
			return;
		}
		Map<ResourceLocation, Long> cooldowns = new HashMap<>(
				dev.grimm.tides.platform.Attach.get(player, TidesAttachments.COOLDOWNS, Map.of()));
		long now = player.level().getGameTime();
		cooldowns.values().removeIf(ready -> ready <= now);
		cooldowns.put(ability, now + ticks);
		dev.grimm.tides.platform.Attach.set(player, TidesAttachments.COOLDOWNS, Map.copyOf(cooldowns));
	}

	public static long cooldownRemaining(ServerPlayer player, ResourceLocation ability) {
		long ready = dev.grimm.tides.platform.Attach.get(player, TidesAttachments.COOLDOWNS, Map.<ResourceLocation, Long>of())
				.getOrDefault(ability, 0L);
		return Math.max(0, ready - player.level().getGameTime());
	}
}
