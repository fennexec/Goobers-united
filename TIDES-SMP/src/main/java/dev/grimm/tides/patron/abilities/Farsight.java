package dev.grimm.tides.patron.abilities;

import dev.grimm.tides.ability.Targeting;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilityContext;
import dev.grimm.tides.patron.TotemItem;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The Farsight, an archer and hunter: arrows hit harder, a Mark Dash cuts through enemies and marks
 * them for everyone, and the Piercing Shot passes through whatever stands in a line.
 */
public final class Farsight {

	private static final double[] KEEN = {0.08, 0.12, 0.16, 0.25};
	private static final float[] SHOT = {20, 24, 28, 36};

	public static final Ability KEEN_EYE = Powers.passive("farsight/keen_eye", context -> List.of());
	public static final Ability MARK_DASH = Powers.skill("farsight/mark_dash", Farsight::dash);
	public static final Ability PIERCING_SHOT = Powers.ultimate("farsight/piercing_shot", Farsight::shoot);

	public static final TotemItem.Abilities ABILITIES = new TotemItem.Abilities(KEEN_EYE, MARK_DASH, PIERCING_SHOT);

	private static final Map<LivingEntity, Long> MARKED = new HashMap<>();

	private Farsight() {}

	public static void init() {
		ServerTickEvents.END_SERVER_TICK.register(server -> MARKED.entrySet().removeIf(e -> e.getKey().isRemoved()
				|| !e.getKey().isAlive() || e.getKey().level().getGameTime() >= e.getValue()));
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> MARKED.clear());
	}

	private static int tier(ServerPlayer player) {
		var equipment = EquipmentService.equipment(player);
		return equipment.avatar() ? 3 : TotemItem.stageOf(equipment.totem()).ordinal();
	}

	public static boolean marked(LivingEntity entity) {
		return MARKED.containsKey(entity);
	}

	/** How much faster a Farsight draws a bow or charges a crossbow, by stage: 1 for everyone else. */
	private static final double[] DRAW = {1.25, 1.5, 1.8, 2.5};

	/** Works on both sides: the client needs it for the pull animation. */
	public static double drawSpeed(LivingEntity entity) {
		if (entity instanceof net.minecraft.world.entity.player.Player player
				&& EquipmentService.equipment(player).totem().getItem() instanceof TotemItem totem
				&& totem.patron().equals(TidesContent.FARSIGHT)) {
			var equipment = EquipmentService.equipment(player);
			return DRAW[equipment.avatar() ? 3 : TotemItem.stageOf(equipment.totem()).ordinal()];
		}
		return 1;
	}

	/** Arrows and other projectiles of a Farsight hit harder. */
	public static float projectileBonus(DamageSource source, float amount) {
		if (source.getDirectEntity() instanceof Projectile projectile && projectile.getOwner() instanceof ServerPlayer owner
				&& Powers.follows(owner, TidesContent.FARSIGHT)) {
			return amount * (1 + (float) KEEN[tier(owner)]);
		}
		return amount;
	}

	/** Anything marked takes a tenth more from everyone. */
	public static float markedBonus(LivingEntity victim, float amount) {
		return MARKED.containsKey(victim) ? amount * 1.1F : amount;
	}

	// --- Mark Dash ---

	private static boolean dash(AbilityContext context) {
		ServerPlayer player = context.player();
		ServerLevel level = (ServerLevel) player.level();
		Vec3 look = player.getLookAngle().multiply(1, 0, 1).normalize();
		Vec3 from = player.position();
		Vec3 to = from.add(look.scale(7));
		for (LivingEntity target : Targeting.harmfulTargets(player, new AABB(from, to).inflate(1.5, 1, 1.5))) {
			// Close to the line of the dash.
			Vec3 along = target.position().subtract(from);
			double t = along.dot(look);
			if (t < 0 || t > 8 || along.subtract(look.scale(t)).length() > 1.7) {
				continue;
			}
			target.hurtServer(level, player.damageSources().playerAttack(player), 3 + context.tier());
			MARKED.put(target, level.getGameTime() + Powers.ticks(TidesConfig.get().classes.markSeconds));
			target.addEffect(new MobEffectInstance(MobEffects.GLOWING, Powers.ticks(TidesConfig.get().classes.markSeconds), 0, false, false));
			level.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 1, target.getZ(), 12, 0.3, 0.5, 0.3, 0.3);
		}
		Powers.launch(player, look.scale(1.8).add(0, 0.2, 0));
		Powers.cooldown(player, "farsight/mark_dash", 0, TidesConfig.get().classes.markDash);
		Powers.sound(player, SoundEvents.PLAYER_ATTACK_SWEEP, 1.2F, 0.7F);
		Powers.show("farsight/utility", player, player);
		return true;
	}

	// --- Piercing Shot ---

	private static boolean shoot(AbilityContext context) {
		ServerPlayer player = context.player();
		ServerLevel level = (ServerLevel) player.level();
		double reach = context.avatar() ? 64 : 48;
		Vec3 eye = player.getEyePosition();
		Vec3 look = player.getLookAngle();
		Vec3 end = eye.add(look.scale(reach));
		if (!context.avatar()) {
			// Blocks stop the shot, except in the Awakened form.
			var block = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
			if (block.getType() != HitResult.Type.MISS) {
				end = block.getLocation();
			}
		}
		// The shot is wide: everything within half the configured width of its line is hit.
		double half = TidesConfig.get().classes.shotWidth / 2;
		Vec3 line = end.subtract(eye);
		List<LivingEntity> hit = new ArrayList<>();
		for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, new AABB(eye, end).inflate(half + 1),
				e -> Targeting.canHarm(player, e))) {
			Vec3 centre = target.getBoundingBox().getCenter().subtract(eye);
			double along = Math.clamp(centre.dot(line) / line.lengthSqr(), 0, 1);
			double off = centre.subtract(line.scale(along)).length();
			// A tall or broad creature counts from its edge, not its middle.
			if (off - Math.max(target.getBbWidth() / 2, 0.3) <= half) {
				hit.add(target);
			}
		}
		hit.sort(Comparator.comparingDouble(e -> e.distanceToSqr(player)));
		for (LivingEntity target : hit) {
			target.hurtServer(level, Powers.source(player, Powers.damage("piercing")), SHOT[context.tier()]);
		}
		Vec3 dir = line.normalize();
		Vec3 side = new Vec3(-dir.z, 0, dir.x).normalize();
		for (double d = 1.5; d < line.length(); d += 0.6) {
			Vec3 p = eye.add(dir.scale(d));
			level.sendParticles(ParticleTypes.END_ROD, p.x, p.y - 0.15, p.z, 1, 0, 0, 0, 0);
			// The edges of the band, so the width can be seen.
			if (((int) (d / 0.6)) % 3 == 0) {
				level.sendParticles(ParticleTypes.CRIT, p.x + side.x * half, p.y - 0.15, p.z + side.z * half, 1, 0, 0, 0, 0);
				level.sendParticles(ParticleTypes.CRIT, p.x - side.x * half, p.y - 0.15, p.z - side.z * half, 1, 0, 0, 0, 0);
			}
		}
		Powers.sound(player, SoundEvents.CROSSBOW_SHOOT, 1.6F, 0.5F);
		Powers.sound(player, SoundEvents.LIGHTNING_BOLT_THUNDER, 0.8F, 2.0F);
		// The ring marks where the shot ends: at the last creature it passed through, or where it stopped.
		Vec3 landing = hit.isEmpty() ? end : hit.getLast().position();
		dev.grimm.tides.vfx.Vfx.playAt(dev.grimm.tides.TidesSMP.id("farsight/active"), level, landing, landing);
		dev.grimm.tides.vfx.SurfaceMark.mark(level, landing, dir, half + 0.5, 0x4FB8B0, 30);
		return true;
	}
}
