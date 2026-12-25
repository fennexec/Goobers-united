package dev.grimm.tides.patron.abilities;

import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.ability.Targeting;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilityContext;
import dev.grimm.tides.patron.TotemItem;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;

/**
 * The Drifter, a wanderer with a bit of everything: Second Wind cheats one death, the Grapple Claw
 * pulls enemies in or the Drifter to them, and the Siege Spike is one huge explosive blow.
 */
public final class Drifter {

	private static final double[] REACH = {20, 24, 28, 36};
	private static final float[] SPIKE = {12, 15, 18, 24};
	private static final double[] STEP = {0.01, 0.015, 0.02, 0.03};
	private static final String WIND = "drifter/second_wind";

	public static final Ability SECOND_WIND = Powers.passive(WIND, context -> List.of(
			new Ability.Bonus(Attributes.STEP_HEIGHT, "drifter_stride", 0.4, Operation.ADD_VALUE),
			new Ability.Bonus(Attributes.MOVEMENT_SPEED, "drifter_pace", STEP[context.tier()],
					Operation.ADD_MULTIPLIED_TOTAL)));
	public static final Ability GRAPPLE_CLAW = Powers.skill("drifter/grapple_claw", Drifter::grapple);
	public static final Ability SIEGE_SPIKE = Powers.ultimate("drifter/siege_spike", Drifter::spike);

	public static final TotemItem.Abilities ABILITIES = new TotemItem.Abilities(SECOND_WIND, GRAPPLE_CLAW, SIEGE_SPIKE);

	private Drifter() {}

	/** Players flying on a grapple: when they set off. They take no fall damage until they land. */
	private static final java.util.Map<java.util.UUID, Long> GRAPPLING = new java.util.HashMap<>();

	/** Creatures being dragged to a Drifter: who drags, and until when. Moved directly, so that mobs with no AI follow too. */
	private record Drag(java.util.UUID drifter, long until) {}

	private static final java.util.Map<LivingEntity, Drag> DRAGS = new java.util.HashMap<>();

	private static void tickDrags(net.minecraft.server.MinecraftServer server) {
		for (var entry : java.util.List.copyOf(DRAGS.entrySet())) {
			LivingEntity target = entry.getKey();
			ServerPlayer drifter = server.getPlayerList().getPlayer(entry.getValue().drifter());
			if (drifter == null || !target.isAlive() || target.level() != drifter.level()
					|| target.level().getGameTime() >= entry.getValue().until()) {
				DRAGS.remove(target);
				continue;
			}
			Vec3 to = drifter.position().subtract(target.position());
			double distance = to.length();
			if (distance < 1.6) {
				DRAGS.remove(target);
				continue;
			}
			Vec3 step = to.normalize().scale(Math.min(1.1, distance - 1.2));
			target.move(net.minecraft.world.entity.MoverType.SELF, step.add(0, 0.05, 0));
			target.resetFallDistance();
		}
	}

	public static void init() {
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(Drifter::tickDrags);
		ServerLivingEntityEvents.ALLOW_DEATH.register(Drifter::allowDeath);
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
				!(entity instanceof ServerPlayer player && GRAPPLING.containsKey(player.getUUID())
						&& source.is(DamageTypeTags.IS_FALL)));
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> {
			for (var id : java.util.List.copyOf(GRAPPLING.keySet())) {
				ServerPlayer player = server.getPlayerList().getPlayer(id);
				long since = GRAPPLING.get(id);
				if (player == null || !player.isAlive()) {
					GRAPPLING.remove(id);
					continue;
				}
				player.resetFallDistance();
				long air = Powers.now(player) - since;
				// Landed (the damage of the landing itself is handled earlier in the same tick), swimming,
				// flying on, or too long.
				if ((air > 4 && (player.onGround() || player.isInWater() || player.isFallFlying())) || air > Powers.ticks(TidesConfig.get().classes.grappleImmunitySeconds)) {
					GRAPPLING.remove(id);
				}
			}
		});
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			GRAPPLING.clear();
			DRAGS.clear();
		});
	}

	private static int tier(ServerPlayer player) {
		var equipment = EquipmentService.equipment(player);
		return equipment.avatar() ? 3 : TotemItem.stageOf(equipment.totem()).ordinal();
	}

	/** Second Wind: the first deadly blow in a long while leaves the Drifter standing. */
	private static boolean allowDeath(LivingEntity entity, DamageSource source, float amount) {
		if (!(entity instanceof ServerPlayer player) || !Powers.follows(player, TidesContent.DRIFTER)
				|| source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
			return true;
		}
		if (!AbilityService.unlimited(player) && AbilityService.cooldownRemaining(player, dev.grimm.tides.TidesSMP.id(WIND)) > 0) {
			return true;
		}
		Powers.cooldown(player, WIND, 0, TidesConfig.get().classes.secondWind);
		player.setHealth(Math.min(player.getMaxHealth(), 6 + tier(player) * 2));
		player.removeAllEffects();
		player.clearFire();
		player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, Powers.ticks(TidesConfig.get().classes.secondWindRegenSeconds), 2));
		player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, Powers.ticks(TidesConfig.get().classes.secondWindResistSeconds), 2));
		Powers.sound(player, SoundEvents.TOTEM_USE, 1.0F, 1.2F);
		Powers.show("drifter/wind", player, player);
		return false;
	}

	/** What the Drifter is aiming at: a block, or the nearest creature in the way. */
	record Aim(Vec3 point, LivingEntity entity) {}

	static Aim aim(ServerPlayer player, double reach) {
		ServerLevel level = (ServerLevel) player.level();
		Vec3 eye = player.getEyePosition();
		Vec3 end = eye.add(player.getLookAngle().scale(reach));
		var block = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
		Vec3 stop = block.getType() == HitResult.Type.MISS ? end : block.getLocation();
		LivingEntity nearest = null;
		double best = stop.distanceToSqr(eye);
		AABB box = new AABB(eye, stop).inflate(1.5);
		for (Entity entity : level.getEntities(player, box, e -> e instanceof LivingEntity living && living.isAlive()
				&& !living.isSpectator())) {
			var hit = entity.getBoundingBox().inflate(0.3).clip(eye, stop);
			if (hit.isPresent() && hit.get().distanceToSqr(eye) < best) {
				best = hit.get().distanceToSqr(eye);
				nearest = (LivingEntity) entity;
			}
		}
		return new Aim(nearest != null ? eye.add(player.getLookAngle().scale(Math.sqrt(best))) : stop, nearest);
	}

	// --- Grapple Claw ---

	private static final net.minecraft.tags.TagKey<net.minecraft.world.entity.EntityType<?>> BOSSES =
			net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ENTITY_TYPE,
					net.minecraft.resources.Identifier.parse("c:bosses"));

	/** A creature with a boss bar: the Wither, the Ender Dragon, and anything tagged as a boss. */
	static boolean isBoss(LivingEntity target) {
		return target instanceof net.minecraft.world.entity.boss.wither.WitherBoss
				|| target instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon
				|| target.is(BOSSES);
	}

	private static boolean grapple(AbilityContext context) {
		ServerPlayer player = context.player();
		ServerLevel level = (ServerLevel) player.level();
		Aim aim = aim(player, REACH[context.tier()]);
		boolean noTarget = aim.entity() == null && aim.point().distanceTo(player.getEyePosition()) >= REACH[context.tier()] - 0.5;
		if (noTarget) {
			player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("message.tides.nothing_to_grab"));
			return false;
		}
		Vec3 start = player.getEyePosition().add(0, -0.3, 0);
		Vec3 line = aim.point().subtract(start);
		for (int i = 1; i < line.length(); i++) {
			Vec3 p = start.add(line.normalize().scale(i));
			level.sendParticles(ParticleTypes.CRIT, p.x, p.y, p.z, 1, 0, 0, 0, 0);
		}
		LivingEntity target = aim.entity();
		// Anything is dragged to the Drifter, except a creature with a boss bar: it drags the Drifter to it.
		boolean heavy = target != null && isBoss(target);
		if (target != null && !heavy) {
			Vec3 toPlayer = player.position().subtract(target.position());
			double speed = Math.min(2.4, 0.5 + toPlayer.length() * 0.14);
			if (target instanceof ServerPlayer) {
				Powers.launch(target, toPlayer.normalize().scale(speed).add(0, 0.25, 0));
			} else {
				// Creatures are dragged by moving them, which also works on ones with no AI.
				DRAGS.put(target, new Drag(player.getUUID(), Powers.now(player) + Powers.ticks(TidesConfig.get().classes.dragSeconds)));
				Powers.launch(target, toPlayer.normalize().scale(speed * 0.5).add(0, 0.2, 0));
			}
			target.resetFallDistance();
		} else {
			Vec3 to = aim.point().subtract(player.position());
			double speed = Math.min(2.6, 0.6 + to.length() * 0.12);
			Powers.launch(player, to.normalize().scale(speed).add(0, 0.3, 0));
			player.resetFallDistance();
			GRAPPLING.put(player.getUUID(), Powers.now(player));
		}
		Powers.cooldown(player, "drifter/grapple_claw", 0, Math.max(3.0, TidesConfig.get().classes.grapple - context.tier()));
		Powers.sound(player, SoundEvents.FISHING_BOBBER_RETRIEVE, 1.2F, 0.7F);
		Powers.show("drifter/utility", player, target != null ? target : player);
		return true;
	}

	// --- Siege Spike ---

	private static boolean spike(AbilityContext context) {
		ServerPlayer player = context.player();
		ServerLevel level = (ServerLevel) player.level();
		Aim aim = aim(player, REACH[context.tier()]);
		Vec3 at = aim.point();
		float damage = SPIKE[context.tier()];
		double radius = context.avatar() ? 4.5 : 3.5;
		DamageSource source = Powers.source(player, Powers.damage("siege"));
		for (LivingEntity target : Targeting.harmfulTargets(player, AABB.ofSize(at, radius * 2, radius * 2, radius * 2))) {
			if (target.position().add(0, target.getBbHeight() / 2, 0).distanceTo(at) <= radius) {
				target.hurtServer(level, source, damage);
				Vec3 away = target.position().subtract(at).multiply(1, 0, 1).normalize();
				Powers.launch(target, away.scale(0.9).add(0, 0.35, 0));
				if (context.avatar()) {
					// Awakened: it pins what it hits in place.
					dev.grimm.tides.combat.Stun.apply(target, Powers.ticks(TidesConfig.get().classes.pinSeconds));
				}
			}
		}
		Vec3 line = at.subtract(player.getEyePosition());
		for (int i = 2; i < line.length(); i += 1) {
			Vec3 p = player.getEyePosition().add(line.normalize().scale(i));
			level.sendParticles(ParticleTypes.FIREWORK, p.x, p.y - 0.2, p.z, 1, 0, 0, 0, 0);
		}
		level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, at.x, at.y, at.z, 1, 0, 0, 0, 0);
		Powers.sound(player, SoundEvents.GENERIC_EXPLODE.value(), 1.6F, 0.8F);
		if (!context.avatar()) {
			// Without the Awakened grip the stake kicks back.
			Powers.launch(player, line.normalize().scale(-1.0).add(0, 0.25, 0));
		}
		// The ring marks where the stake lands.
		dev.grimm.tides.vfx.Vfx.playAt(dev.grimm.tides.TidesSMP.id("drifter/active"), level, at, at);
		dev.grimm.tides.vfx.SurfaceMark.mark(level, at, at.subtract(player.getEyePosition()), radius + 0.5, 0x7FBF6A, 30);
		return true;
	}
}
