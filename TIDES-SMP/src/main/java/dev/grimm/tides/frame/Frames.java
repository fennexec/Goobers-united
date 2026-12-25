package dev.grimm.tides.frame;

import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.Resonance;
import dev.grimm.tides.patron.TotemItem;
import dev.grimm.tides.patron.abilities.Wraith;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the crafted Frames do. Each acts only for the class it was made for, through hooks every class shares. */
public final class Frames {

	private static final Map<UUID, Long> LAST_HURT = new HashMap<>();
	private static boolean reflecting;

	private Frames() {}

	/** True when this player wears the Frame and is of the class it was made for. */
	public static boolean active(Player player, FrameEffect effect) {
		var equipment = EquipmentService.equipment(player);
		if (equipment.frames().isEmpty() || !(equipment.totem().getItem() instanceof TotemItem totem)
				|| !totem.patron().id().getPath().equals(effect.patron())) {
			return false;
		}
		for (var stack : equipment.frames().values()) {
			if (stack.getItem() instanceof EffectFrameItem frame && frame.effect() == effect) {
				return true;
			}
		}
		return false;
	}

	public static void init() {
		AbilityService.COOLDOWN_MODIFIER.register((player, ability, ticks) -> ticks > 0
				&& active(player, FrameEffect.BASTION_PEG)
				? Math.max(1, ticks * TidesConfig.get().frames.cooldownPercent / 100) : ticks);

		ServerLivingEntityEvents.AFTER_DAMAGE.register((victim, source, base, taken, blocked) -> {
			if (taken <= 0) {
				return;
			}
			if (victim instanceof ServerPlayer hurt) {
				LAST_HURT.put(hurt.getUUID(), hurt.level().getGameTime());
				reflect(hurt, source, taken);
			}
			if (source.getEntity() instanceof ServerPlayer hitter && victim != hitter) {
				onHit(hitter, victim, source);
			}
		});
		ServerLivingEntityEvents.AFTER_DEATH.register((dead, source) -> {
			if (source.getEntity() instanceof ServerPlayer killer && dead != killer) {
				TidesConfig.Frames r = TidesConfig.get().frames;
				if (active(killer, FrameEffect.ASHEN_CLAW)) {
					killer.heal(r.clawHeal);
				}
				if (active(killer, FrameEffect.FADED_PORTRAIT)) {
					Resonance.gain(killer, r.portraitGauge);
				}
			}
		});
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (server.getTickCount() % 40 == 0) {
				for (ServerPlayer player : server.getPlayerList().getPlayers()) {
					if (player.isAlive() && active(player, FrameEffect.DEWDROP_COIN)) {
						player.heal(TidesConfig.get().frames.coinHeal);
					}
				}
			}
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> LAST_HURT.clear());
	}

	/** Damage a player deals is changed by the attacker's Frames. */
	public static float dealt(LivingEntity victim, DamageSource source, float amount) {
		if (!(source.getEntity() instanceof ServerPlayer attacker) || attacker == victim) {
			return amount;
		}
		TidesConfig.Frames r = TidesConfig.get().frames;
		float factor = 1;
		if (source.getDirectEntity() == attacker && active(attacker, FrameEffect.HUNGERING_BLADE)) {
			factor += r.bladePercent / 100F;
		}
		if (active(attacker, FrameEffect.VEILED_MEDAL)) {
			factor += r.medalPercent / 100F;
		}
		if (source.is(DamageTypeTags.IS_PROJECTILE) && active(attacker, FrameEffect.FLETCHERS_EDGE)) {
			factor += r.fletcherPercent / 100F;
		}
		if (active(attacker, FrameEffect.FRAYED_CORD)
				&& attacker.level().getGameTime() - LAST_HURT.getOrDefault(attacker.getUUID(), -100000L) <= r.cordSeconds * 20) {
			factor += r.cordPercent / 100F;
		}
		if (active(attacker, FrameEffect.MOURNERS_BRUSH)) {
			factor += Math.min(5, Wraith.servantCount(attacker.getUUID())) * r.brushPercentPerServant / 100F;
		}
		return amount * factor;
	}

	private static void onHit(ServerPlayer hitter, LivingEntity victim, DamageSource source) {
		TidesConfig.Frames r = TidesConfig.get().frames;
		boolean melee = source.getDirectEntity() == hitter;
		if (melee && active(hitter, FrameEffect.GILDED_SHOOT)) {
			hitter.heal(r.shootHeal);
		}
		if (melee && active(hitter, FrameEffect.HUNGERING_BLADE) && hitter.getHealth() > r.bladeCost) {
			hitter.setHealth(hitter.getHealth() - r.bladeCost);
		}
		if (melee && active(hitter, FrameEffect.RENDING_FANG)) {
			victim.addEffect(new MobEffectInstance(MobEffects.WITHER, (int) (r.fangSeconds * 20), 0));
		}
		if (active(hitter, FrameEffect.WILTED_VIAL)) {
			victim.addEffect(new MobEffectInstance(MobEffects.POISON, (int) (r.poisonSeconds * 20), 0));
		}
		if (source.is(DamageTypeTags.IS_PROJECTILE) && active(hitter, FrameEffect.ADDER_QUIVER)) {
			victim.addEffect(new MobEffectInstance(MobEffects.POISON, (int) (r.poisonSeconds * 20), 1));
		}
	}

	private static void reflect(ServerPlayer wearer, DamageSource source, float taken) {
		if (reflecting || !(source.getEntity() instanceof LivingEntity attacker) || attacker == wearer
				|| !active(wearer, FrameEffect.THORNWARD_BROOCH)) {
			return;
		}
		reflecting = true;
		try {
			attacker.hurtServer(wearer.level(), wearer.damageSources().thorns(wearer),
					taken * TidesConfig.get().frames.reflectPercent / 100F);
		} finally {
			reflecting = false;
		}
	}

	/** Extra Art gauge speed from Frames. */
	public static float chargeFactor(Player player) {
		return active(player, FrameEffect.TIDE_TEAR) ? TidesConfig.get().frames.tearPercent / 100F : 1;
	}

	/** Attribute bonuses from Frames, merged into the player's others. */
	public static void bonuses(Player player, List<Ability.Bonus> into) {
		if (active(player, FrameEffect.HOLLOW_BONE)) {
			into.add(new Ability.Bonus(Attributes.MAX_HEALTH, "frame_hollow_bone", TidesConfig.get().frames.boneHearts * 2.0,
					AttributeModifier.Operation.ADD_VALUE));
		}
	}
}
