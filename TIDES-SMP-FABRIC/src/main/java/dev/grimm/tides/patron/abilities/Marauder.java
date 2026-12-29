package dev.grimm.tides.patron.abilities;

import dev.grimm.tides.ability.Targeting;
import dev.grimm.tides.combat.Stun;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilityContext;
import dev.grimm.tides.patron.Kit;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Marauder, a brawler who refuses to fall: thick skin, a Counterpunch that cannot be stopped
 * while it winds up, and a Grave Banner that arms its friends and wears down its enemies.
 */
public final class Marauder {

	private static final double HEALTH = 0.20;
	private static final double POISE = 0.3;
	private static final float PUNCH = 14;
	private static final double BANNER_RADIUS = 6;
	private static final ResourceLocation WIND_POISE = dev.grimm.tides.TidesSMP.id("marauder_wind");

	public static final Ability THICK_SKIN = Powers.passive("marauder/thick_skin", context -> List.of(
			new Ability.Bonus(Attributes.MAX_HEALTH, "marauder_hide", HEALTH, Operation.ADD_MULTIPLIED_TOTAL),
			new Ability.Bonus(Attributes.KNOCKBACK_RESISTANCE, "marauder_poise", POISE, Operation.ADD_VALUE)));
	public static final Ability COUNTERPUNCH = Powers.skill("marauder/counterpunch", Marauder::windUp);
	public static final Ability GRAVE_BANNER = Powers.ultimate("marauder/grave_banner", Marauder::banner);

	public static final Kit KIT = new Kit(THICK_SKIN, COUNTERPUNCH, GRAVE_BANNER);

	private record Winding(long until) {}

	private record Banner(ServerLevel level, UUID owner, long until) {}

	private static final Map<UUID, Winding> WINDING = new HashMap<>();
	private static final List<Banner> BANNERS = new ArrayList<>();

	private Marauder() {}

	public static void init() {
		ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
			if (entity instanceof ServerPlayer player && WINDING.containsKey(player.getUUID())
					&& !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
				// Nothing kills the Marauder while the punch winds up: it is left on one heart's worth.
				player.setHealth(1);
				return false;
			}
			return true;
		});
		ServerTickEvents.END_SERVER_TICK.register(Marauder::tick);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			WINDING.clear();
			BANNERS.clear();
		});
	}

	// --- Counterpunch ---

	private static boolean windUp(AbilityContext context) {
		ServerPlayer player = context.player();
		WINDING.put(player.getUUID(), new Winding(Powers.now(player) + Powers.ticks(TidesConfig.get().classes.windUpSeconds)));
		player.getAttribute(Attributes.KNOCKBACK_RESISTANCE).addOrUpdateTransientModifier(
				new AttributeModifier(WIND_POISE, 1.0, Operation.ADD_VALUE));
		player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, Powers.ticks(TidesConfig.get().classes.windUpSeconds), 1, false, false));
		Powers.cooldown(player, "marauder/counterpunch", 0, TidesConfig.get().classes.counterpunch);
		Powers.sound(player, SoundEvents.RAVAGER_ROAR, 0.8F, 1.3F);
		return true;
	}

	/** While winding, the Marauder takes half damage and cannot be moved. */
	public static float windReduction(LivingEntity victim, float amount) {
		return victim instanceof ServerPlayer player && WINDING.containsKey(player.getUUID()) ? amount * 0.5F : amount;
	}

	private static void punch(ServerPlayer player) {
		ServerLevel level = (ServerLevel) player.level();
		player.getAttribute(Attributes.KNOCKBACK_RESISTANCE).removeModifier(WIND_POISE);
		Vec3 look = player.getLookAngle().multiply(1, 0, 1).normalize();
		Vec3 centre = player.position().add(look.scale(2));
		DamageSource source = player.damageSources().playerAttack(player);
		for (LivingEntity target : Targeting.harmfulTargets(player, new AABB(centre, centre).inflate(2.6, 1.5, 2.6))) {
			target.hurt(source, PUNCH);
			Powers.launch(target, look.scale(2.2).add(0, 0.5, 0));
			Stun.apply(target, Powers.ticks(TidesConfig.get().classes.punchStunSeconds));
		}
		level.sendParticles(Powers.veil(Powers.MARAUDER), centre.x, centre.y + 1, centre.z, 2, 0.6, 0.4, 0.6, 0);
		level.sendParticles(Powers.shard(Powers.MARAUDER), centre.x, centre.y + 1, centre.z, 18, 1, 0.5, 1, 0.3);
		Powers.impact(level, new Vec3(centre.x, player.getY(), centre.z), 2.6, 1.0F);
		Powers.sound(player, SoundEvents.MACE_SMASH_GROUND_HEAVY, 1.4F, 0.8F);
		Powers.show("marauder/utility", player, player);
	}

	// --- Grave Banner ---

	private static boolean banner(AbilityContext context) {
		ServerPlayer player = context.player();
		long ticks = Powers.ticks(TidesConfig.get().classes.bannerSeconds);
		BANNERS.add(new Banner((ServerLevel) player.level(), player.getUUID(), Powers.now(player) + ticks));
		Powers.sound(player, SoundEvents.WITHER_SPAWN, 0.8F, 1.4F);
		Powers.show("marauder/active", player, player);
		return true;
	}

	/** Friends of the banner's owner, standing in it, hit harder. */
	public static float bannerBonus(DamageSource source, float amount) {
		if (BANNERS.isEmpty() || !(source.getEntity() instanceof ServerPlayer attacker)) {
			return amount;
		}
		for (Banner banner : BANNERS) {
			if (banner.level() != attacker.level()) {
				continue;
			}
			ServerPlayer owner = attacker.level().getServer().getPlayerList().getPlayer(banner.owner());
			if (owner != null && owner.level() == banner.level() && Targeting.isFriendly(owner, attacker)
					&& Powers.inSphere(attacker, Powers.centreOf(owner), BANNER_RADIUS)) {
				return amount * 1.15F;
			}
		}
		return amount;
	}

	private static void tick(MinecraftServer server) {
		for (Iterator<Map.Entry<UUID, Winding>> it = WINDING.entrySet().iterator(); it.hasNext();) {
			var entry = it.next();
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			if (player == null || !player.isAlive()) {
				it.remove();
				continue;
			}
			if (Powers.now(player) >= entry.getValue().until()) {
				it.remove();
				punch(player);
			} else {
				// Anticipation: the Marauder gathers itself, flames drawn in from all round to its fists.
				ServerLevel level = (ServerLevel) player.level();
				var random = level.getRandom();
				double left = Math.max(0, entry.getValue().until() - Powers.now(player));
				for (int i = 0; i < 2; i++) {
					double angle = random.nextDouble() * Math.PI * 2;
					double reach = 1.2 + left * 0.07;
					level.sendParticles(Powers.wisp(Powers.MARAUDER), player.getX() + Math.cos(angle) * reach, player.getY() + 0.3 + random.nextDouble() * 1.2,
							player.getZ() + Math.sin(angle) * reach, 0, -Math.cos(angle) * 0.1, 0.02, -Math.sin(angle) * 0.1, 1);
				}
			}
		}
		for (Iterator<Banner> it = BANNERS.iterator(); it.hasNext();) {
			Banner banner = it.next();
			ServerPlayer owner = server.getPlayerList().getPlayer(banner.owner());
			long now = banner.level().getGameTime();
			if (owner == null || owner.level() != banner.level() || now >= banner.until()) {
				it.remove();
				continue;
			}
			ServerLevel level = banner.level();
			// The sphere is the Marauder's: it moves with it.
			Vec3 c = Powers.centreOf(owner);
			Powers.sphere(level, c, BANNER_RADIUS, Powers.wisp(Powers.MARAUDER), now, 40);
			if (now % Powers.ticks(TidesConfig.get().classes.bannerTickSeconds) == 0) {
				for (LivingEntity enemy : Targeting.harmfulTargets(owner, AABB.ofSize(c, BANNER_RADIUS * 2, BANNER_RADIUS * 2,
						BANNER_RADIUS * 2))) {
					if (Powers.inSphere(enemy, c, BANNER_RADIUS)) {
						enemy.hurtServer(level, Powers.source(owner, Powers.damage("banner")), 2);
					}
				}
			}
		}
	}
}
