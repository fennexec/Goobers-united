package dev.grimm.tides.patron.abilities;

import dev.grimm.tides.ability.Targeting;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilityContext;
import dev.grimm.tides.patron.TotemItem;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Bulwark, an armoured bird of a guardian: a blocked blow hardens it, wings throw enemies and
 * arrows back, and the Sanctuary Dive crashes down to shield everyone near.
 */
public final class Bulwark {

	private static final double[] KNOCKBACK_RESISTANCE = {0.2, 0.3, 0.4, 0.6};
	private static final double[] TOUGHNESS = {0, 1, 2, 4};
	private static final float[] SLAM = {8, 10, 12, 16};

	public static final Ability IRON_STANCE = Powers.passive("bulwark/iron_stance", context -> List.of(
			new Ability.Bonus(Attributes.KNOCKBACK_RESISTANCE, "bulwark_poise", KNOCKBACK_RESISTANCE[context.tier()],
					Operation.ADD_VALUE),
			new Ability.Bonus(Attributes.ARMOR_TOUGHNESS, "bulwark_plate", TOUGHNESS[context.tier()],
					Operation.ADD_VALUE)));
	public static final Ability WINDBURST = Powers.skill("bulwark/windburst", Bulwark::windburst);
	public static final Ability SANCTUARY_DIVE = Powers.ultimate("bulwark/sanctuary_dive", Bulwark::dive, Bulwark::released);

	public static final TotemItem.Abilities ABILITIES = new TotemItem.Abilities(IRON_STANCE, WINDBURST, SANCTUARY_DIVE);

	/** Players mid-dive: when they left the ground, and whether this is the Awakened form. */
	private static final class Dive {
		final long since;
		final boolean awakened;
		boolean held = true;

		Dive(long since, boolean awakened) {
			this.since = since;
			this.awakened = awakened;
		}
	}

	private static final Map<UUID, Dive> DIVES = new HashMap<>();

	private Bulwark() {}

	public static void init() {
		ServerLivingEntityEvents.AFTER_DAMAGE.register(Bulwark::afterDamage);
		ServerTickEvents.END_SERVER_TICK.register(Bulwark::tick);
		ServerTickEvents.END_SERVER_TICK.register(Bulwark::tickGales);
		ServerTickEvents.END_SERVER_TICK.register(Bulwark::tickSanctuaries);
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
				source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY) || !sheltered(entity));
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			DIVES.clear();
			GALES.clear();
			SANCTUARIES.clear();
		});
	}

	private static int tier(ServerPlayer player) {
		var equipment = EquipmentService.equipment(player);
		return equipment.avatar() ? 3 : TotemItem.stageOf(equipment.totem()).ordinal();
	}

	public static boolean diving(ServerPlayer player) {
		return DIVES.containsKey(player.getUUID());
	}

	/** A blocked blow hardens the Bulwark for a few seconds, at the price of speed. */
	private static void afterDamage(LivingEntity victim, DamageSource source, float base, float taken,
			boolean blocked) {
		if (blocked && victim instanceof ServerPlayer player && Powers.follows(player, TidesContent.BULWARK)) {
			int tier = tier(player);
			player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, Powers.ticks(TidesConfig.get().classes.ironStanceSeconds), tier >= 2 ? 2 : 1, false, true));
			player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, Powers.ticks(TidesConfig.get().classes.ironStanceSeconds), 0, false, false));
			Powers.sound(player, SoundEvents.ANVIL_LAND, 0.5F, 1.4F);
		}
	}

	// --- Windburst ---

	/** A gale: a sphere that stays where it was thrown, dragging everything inside to its middle and hurting it. */
	private record Gale(ServerLevel level, UUID owner, Vec3 centre, double radius, long until, float damage) {}

	private static final java.util.List<Gale> GALES = new java.util.ArrayList<>();
	private static final double[] GALE_RADIUS = {3.5, 4.0, 4.5, 5.5};
	private static final float[] GALE_DAMAGE = {1.0F, 1.0F, 1.5F, 2.0F};

	private static boolean windburst(AbilityContext context) {
		ServerPlayer player = context.player();
		// It lands where the Bulwark looks (up to 10 blocks), or four blocks ahead if that is closer than 1.5.
		Drifter.Aim aim = Drifter.aim(player, 10);
		Vec3 ground = aim.entity() != null ? aim.entity().position() : aim.point();
		if (aim.entity() == null && aim.point().distanceTo(player.getEyePosition()) < 1.5) {
			ground = player.position().add(player.getLookAngle().multiply(1, 0, 1).normalize().scale(4));
		}
		// The sphere is centred a body-height above the spot, so that it holds whatever stands there.
		Vec3 centre = ground.add(0, 1, 0);
		double radius = GALE_RADIUS[context.tier()] * (context.inDomain() ? 1.25 : 1);
		GALES.add(new Gale((ServerLevel) player.level(), player.getUUID(), centre, radius,
				Powers.now(player) + Powers.ticks(TidesConfig.get().classes.galeSeconds), GALE_DAMAGE[context.tier()]));
		Powers.cooldown(player, "bulwark/windburst", 0, TidesConfig.get().classes.windburst);
		Powers.sound(player, SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 1.4F, 0.8F);
		dev.grimm.tides.vfx.Vfx.playAt(dev.grimm.tides.TidesSMP.id("bulwark/utility"), (ServerLevel) player.level(), ground,
				ground);
		return true;
	}

	private static void tickGales(MinecraftServer server) {
		for (java.util.Iterator<Gale> it = GALES.iterator(); it.hasNext();) {
			Gale gale = it.next();
			ServerPlayer owner = server.getPlayerList().getPlayer(gale.owner());
			long now = gale.level().getGameTime();
			if (owner == null || owner.level() != gale.level() || now >= gale.until()) {
				it.remove();
				continue;
			}
			ServerLevel level = gale.level();
			Vec3 c = gale.centre();
			Powers.sphere(level, c, gale.radius(), ParticleTypes.END_ROD, now, (int) Math.max(48, gale.radius() * gale.radius() * 3));
			for (int i = 0; i < 3; i++) {
				double angle = now * 0.5 + i * (Math.PI * 2 / 3);
				double r = gale.radius() * (0.2 + 0.7 * ((now + i * 3) % 20) / 20.0);
				level.sendParticles(ParticleTypes.CLOUD, c.x + Math.cos(angle) * r, c.y - 1 + ((now + i * 5) % 20) * 0.1,
						c.z + Math.sin(angle) * r, 1, 0, 0, 0, 0);
			}
			AABB box = AABB.ofSize(c, gale.radius() * 2, gale.radius() * 2, gale.radius() * 2);
			for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, box,
					e -> Targeting.canHarm(owner, e) && Powers.inSphere(e, c, gale.radius()))) {
				// Dragged to the middle and held there: nearer the middle, the gentler.
				Vec3 to = c.subtract(Powers.centreOf(target));
				Vec3 pull = to.length() < 0.8 ? Vec3.ZERO : to.normalize().scale(Math.min(0.45, 0.12 + to.length() * 0.2));
				if (target instanceof ServerPlayer) {
					Powers.launch(target, pull.add(0, 0.02, 0));
				} else {
					// Moved directly, so that creatures with no AI are held in the gale too.
					target.move(net.minecraft.world.entity.MoverType.SELF, pull);
					target.setDeltaMovement(0, Math.min(target.getDeltaMovement().y, 0), 0);
				}
				if (now % Powers.ticks(TidesConfig.get().classes.galeDamageInterval) == 0) {
					target.hurtServer(level, Powers.source(owner, Powers.damage("gust")), gale.damage());
				}
			}
			for (net.minecraft.world.entity.Entity e : level.getEntities((net.minecraft.world.entity.Entity) null, box,
					e -> e instanceof Projectile && Powers.inSphere(e, c, gale.radius()))) {
				// Arrows and fireballs that enter are swept to the middle too.
				e.setDeltaMovement(c.subtract(e.position()).normalize().scale(0.3));
			}
		}
	}

	// --- Sanctuary Dive ---

	private static boolean dive(AbilityContext context) {
		ServerPlayer player = context.player();
		Vec3 look = player.getLookAngle();
		Powers.launch(player, new Vec3(look.x * 0.6, 1.5, look.z * 0.6));
		DIVES.put(player.getUUID(), new Dive(Powers.now(player), context.avatar()));
		Powers.sound(player, SoundEvents.ENDER_DRAGON_FLAP, 1.5F, 0.9F);
		Powers.show("bulwark/active", player, player);
		return true;
	}

	private static void tick(MinecraftServer server) {
		for (UUID id : List.copyOf(DIVES.keySet())) {
			ServerPlayer player = server.getPlayerList().getPlayer(id);
			Dive dive = DIVES.get(id);
			if (player == null || !player.isAlive()) {
				DIVES.remove(id);
				continue;
			}
			player.resetFallDistance();
			long air = Powers.now(player) - dive.since;
			Vec3 motion = player.getDeltaMovement();
			// Past the top of the leap the wings fold and it drops like a stone.
			if (air > 8 && motion.y < 0.2 && motion.y > -1.4) {
				Powers.launch(player, new Vec3(motion.x, -1.4, motion.z));
			}
			if (air > 5 && (player.onGround() || air > 80)) {
				DIVES.remove(id);
				land(player, dive);
			}
		}
	}

	/** The key was let go: before landing it makes the dive a smash, after landing it ends the Sanctuary. */
	private static void released(ServerPlayer player) {
		Dive dive = DIVES.get(player.getUUID());
		if (dive != null) {
			dive.held = false;
		}
		SANCTUARIES.removeIf(zone -> zone.owner.equals(player.getUUID()));
	}

	private static void land(ServerPlayer player, Dive dive) {
		if (dive.held) {
			sanctuary(player, dive.awakened);
		} else {
			smash(player, dive.awakened);
		}
	}

	/** Tapped: the landing does massive damage and throws everything around it. */
	private static void smash(ServerPlayer player, boolean awakened) {
		ServerLevel level = (ServerLevel) player.level();
		int tier = tier(player);
		double radius = awakened ? 8 : 5.5;
		var source = player.damageSources().playerAttack(player);
		for (LivingEntity target : Targeting.harmfulTargets(player, player.getBoundingBox().inflate(radius))) {
			if (target.distanceTo(player) <= radius) {
				target.hurtServer(level, source, SLAM[tier] * 2.5F);
				Vec3 away = target.position().subtract(player.position()).multiply(1, 0, 1).normalize();
				Powers.launch(target, away.scale(1.4).add(0, 0.7, 0));
				if (awakened) {
					dev.grimm.tides.combat.Stun.apply(target, Powers.ticks(TidesConfig.get().classes.awakenedStunSeconds));
				}
			}
		}
		level.sendParticles(ParticleTypes.EXPLOSION, player.getX(), player.getY() + 0.2, player.getZ(), 8, radius / 3,
				0.2, radius / 3, 0);
		level.sendParticles(ParticleTypes.CRIT, player.getX(), player.getY() + 0.5, player.getZ(), 80, radius / 2, 0.8,
				radius / 2, 0.4);
		Powers.sound(player, SoundEvents.GENERIC_EXPLODE.value(), 1.6F, 0.6F);
		Powers.show("bulwark/slam", player, player);
	}

	/** A held landing: a sphere that follows the Bulwark; for as long as the key stays down, nobody inside can be hurt. */
	private record Sanctuary(ServerLevel level, UUID owner, double radius, long until) {}

	private static final List<Sanctuary> SANCTUARIES = new java.util.ArrayList<>();

	private static void sanctuary(ServerPlayer player, boolean awakened) {
		double radius = awakened ? 8 : 5.5;
		long ticks = Powers.lengthTicks(TidesConfig.get().classes.sanctuarySeconds, awakened);
		SANCTUARIES.add(new Sanctuary((ServerLevel) player.level(), player.getUUID(), radius, Powers.now(player) + ticks));
		Powers.sound(player, SoundEvents.BEACON_ACTIVATE, 1.4F, 0.8F);
		Powers.show("bulwark/sanctuary", player, player);
	}

	/** True if this creature is inside a Sanctuary: nothing can hurt it. */
	public static boolean sheltered(LivingEntity entity) {
		for (Sanctuary zone : SANCTUARIES) {
			if (zone.level() == entity.level() && zone.level().getServer().getPlayerList().getPlayer(zone.owner())
					instanceof ServerPlayer owner && owner.level() == zone.level()
					&& Powers.inSphere(entity, Powers.centreOf(owner), zone.radius())) {
				return true;
			}
		}
		return false;
	}

	private static void tickSanctuaries(MinecraftServer server) {
		for (java.util.Iterator<Sanctuary> it = SANCTUARIES.iterator(); it.hasNext();) {
			Sanctuary zone = it.next();
			ServerPlayer owner = server.getPlayerList().getPlayer(zone.owner());
			long now = zone.level().getGameTime();
			if (owner == null || !owner.isAlive() || owner.level() != zone.level() || now >= zone.until()) {
				it.remove();
				continue;
			}
			ServerLevel level = zone.level();
			Vec3 c = Powers.centreOf(owner);
			Powers.sphere(level, c, zone.radius(), ParticleTypes.END_ROD, now, (int) Math.max(60, zone.radius() * zone.radius() * 4));
			Powers.sphere(level, c, zone.radius() * 0.97, ParticleTypes.GLOW, now + 40, 30);
			if (now % 20 == 0) {
				for (LivingEntity friend : Targeting.beneficialTargets(owner, AABB.ofSize(c, zone.radius() * 2,
						zone.radius() * 2, zone.radius() * 2))) {
					if (Powers.inSphere(friend, c, zone.radius())) {
						friend.heal(1);
					}
				}
			}
		}
	}
}
