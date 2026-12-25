package dev.grimm.tides.ability;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.domain.DomainService;
import dev.grimm.tides.patron.Resonance;
import dev.grimm.tides.vfx.Vfx;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.equipment.TidesEquipment;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilityContext;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.patron.TotemItem;
import dev.grimm.tides.patron.TotemStage;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Runs the abilities of equipped Totems, enforcing stages and cooldowns on the server. */
public final class AbilityService {

	public enum Result { SUCCESS, NO_TOTEM, LOCKED, NO_ABILITY, ON_COOLDOWN, FAILED, NOT_READY }

	/** Lets another system, as Domains do, change a cooldown before it starts. */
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

	/** Apply the equipped Totem's passive for one tick, ending any passive that no longer applies. */
	public static void tickPassive(ServerPlayer player) {
		AttributeBonuses.apply(player);
		TidesEquipment equipment = EquipmentService.equipment(player);
		Ability passive = player.isAlive() && !player.isSpectator()
				&& equipment.totem().getItem() instanceof TotemItem totem
				? totem.ability(AbilitySlot.PASSIVE) : null;
		Ability previous = passive == null
				? PASSIVES.remove(player.getUUID())
				: PASSIVES.put(player.getUUID(), passive);
		if (previous != null && previous != passive) {
			previous.onLost(player);
		}
		if (passive != null) {
			passive.tick(new AbilityContext(player, TotemItem.stageOf(equipment.totem()), equipment.avatar(),
					DomainService.isInOwnDomain(player)));
		}
	}

	/**
	 * Creative players wait for nothing: no cooldowns, charges or Soul timers. Timers already running
	 * are ignored, not erased, so they still apply back in survival.
	 */
	public static boolean unlimited(Player player) {
		return player.getAbilities().instabuild;
	}

	/** Use the utility or active ability of the equipped Totem. */
	public static Result activate(ServerPlayer player, AbilitySlot slot) {
		if (slot == AbilitySlot.PASSIVE || !player.isAlive() || player.isSpectator()) {
			return Result.FAILED;
		}
		TidesEquipment equipment = EquipmentService.equipment(player);
		if (!(equipment.totem().getItem() instanceof TotemItem totem)) {
			return Result.NO_TOTEM;
		}
		TotemStage stage = TotemItem.stageOf(equipment.totem());
		Ability ability = totem.ability(slot);
		if (ability == null) {
			return Result.NO_ABILITY;
		}
		TotemStage needed = ability.unlocksAt() != null ? ability.unlocksAt() : slot.requiredStage();
		if (!stage.atLeast(needed)) {
			return Result.LOCKED;
		}
		if (ability.usesGauge() && !unlimited(player) && !Resonance.full(player)) {
			player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("message.tides.gauge_empty"));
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
		AbilityContext context = new AbilityContext(player, stage, equipment.avatar(),
				DomainService.isInOwnDomain(player), charged, primed);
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
		// A utility ability primes the next active one; using the active one uses the priming up.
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

	/** The key of the utility or active ability was let go. */
	public static void release(ServerPlayer player, AbilitySlot slot) {
		if (slot != AbilitySlot.PASSIVE && EquipmentService.equipment(player).totem().getItem() instanceof TotemItem totem) {
			Ability ability = totem.ability(slot);
			if (ability != null) {
				ability.released(player);
			}
		}
	}

	/** Set an ability's cooldown, replacing any already running. */
	public static void startCooldown(ServerPlayer player, Identifier ability, int ticks) {
		if (unlimited(player)) {
			return;
		}
		Map<Identifier, Long> cooldowns = new HashMap<>(
				player.getAttachedOrElse(TidesAttachments.COOLDOWNS, Map.of()));
		long now = player.level().getGameTime();
		cooldowns.values().removeIf(ready -> ready <= now);
		cooldowns.put(ability, now + ticks);
		player.setAttached(TidesAttachments.COOLDOWNS, Map.copyOf(cooldowns));
	}

	public static long cooldownRemaining(ServerPlayer player, Identifier ability) {
		long ready = player.getAttachedOrElse(TidesAttachments.COOLDOWNS, Map.<Identifier, Long>of())
				.getOrDefault(ability, 0L);
		return Math.max(0, ready - player.level().getGameTime());
	}
}
