package dev.grimm.tides.patron.abilities;

import dev.grimm.tides.ability.AbilityState;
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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Hermit, a frail caster: spells leave residue on whoever is hurt nearby, the Cocktail spends
 * it in one mixed bolt, and the Threaded Pages bind enemies together so that pain is shared.
 */
public final class Hermit {

	private static final double[] WARD = {0.05, 0.08, 0.12, 0.2};
	private static final float[] BOLT = {4, 5, 6, 8};
	private static final double RESIDUE_RANGE = 16;
	private static final double THREAD_RADIUS = 16;

	public static final Ability RESIDUE = Powers.passive("hermit/residue", context -> List.of(
			new Ability.Bonus(Attributes.MOVEMENT_SPEED, "hermit_light", WARD[context.tier()],
					Operation.ADD_MULTIPLIED_TOTAL)));
	public static final Ability COCKTAIL = Powers.skill("hermit/cocktail", Hermit::cast);
	public static final Ability THREADED_PAGES = Powers.ultimate("hermit/threaded_pages", Hermit::thread);

	public static final TotemItem.Abilities ABILITIES = new TotemItem.Abilities(RESIDUE, COCKTAIL, THREADED_PAGES);

	/** A creature bound by the pages: whose they are, until when, and whether it is a friend. */
	private record Thread(UUID singer, long until, boolean friend) {}

	private static final Map<LivingEntity, Thread> THREADS = new HashMap<>();
	/** Shared pain is not shared again. */
	private static boolean sharing;
	private static final Map<UUID, Long> LAST_RESIDUE = new HashMap<>();

	private Hermit() {}

	public static void init() {
		ServerLivingEntityEvents.AFTER_DAMAGE.register(Hermit::afterDamage);
		ServerTickEvents.END_SERVER_TICK.register(Hermit::tickThreads);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			THREADS.clear();
			LAST_RESIDUE.clear();
		});
	}

	private static int tier(ServerPlayer player) {
		var equipment = EquipmentService.equipment(player);
		return equipment.avatar() ? 3 : TotemItem.stageOf(equipment.totem()).ordinal();
	}

	public static int residues(ServerPlayer player) {
		return player.getAttachedOrElse(AbilityState.RESIDUES, 0);
	}

	/** A Hermit gathers residue when an enemy near it is hurt by it or by its friends. */
	private static void afterDamage(LivingEntity victim, DamageSource source, float base, float taken, boolean blocked) {
		if (taken > 0 && !sharing) {
			shareThreads(victim, source, taken);
		}
		if (taken <= 0 || !(source.getEntity() instanceof ServerPlayer attacker)) {
			return;
		}
		for (ServerPlayer hermit : attacker.level().getServer().getPlayerList().getPlayers()) {
			if (hermit.level() == victim.level() && Powers.follows(hermit, TidesContent.HERMIT)
					&& Targeting.isFriendly(hermit, attacker) && Targeting.canHarm(hermit, victim)
					&& victim.distanceTo(hermit) <= RESIDUE_RANGE
					&& Powers.now(hermit) - LAST_RESIDUE.getOrDefault(hermit.getUUID(), -100L) >= Powers.ticks(TidesConfig.get().classes.residueCooldownSeconds)
					&& residues(hermit) < 3) {
				LAST_RESIDUE.put(hermit.getUUID(), Powers.now(hermit));
				hermit.setAttached(AbilityState.RESIDUES, residues(hermit) + 1);
				Powers.sound(hermit, SoundEvents.AMETHYST_BLOCK_CHIME, 0.8F, 0.8F + 0.3F * residues(hermit));
			}
		}
	}

	// --- Cocktail ---

	private static boolean cast(AbilityContext context) {
		ServerPlayer player = context.player();
		ServerLevel level = (ServerLevel) player.level();
		int residue = residues(player);
		Drifter.Aim aim = Drifter.aim(player, 32);
		Vec3 at = aim.entity() != null ? aim.entity().position().add(0, aim.entity().getBbHeight() / 2, 0) : aim.point();
		float damage = BOLT[context.tier()] + 4 * residue;
		double radius = residue == 3 ? 4 : 2;
		var source = Powers.source(player, Powers.damage("spell"));
		LivingEntity first = null;
		for (LivingEntity target : Targeting.harmfulTargets(player, AABB.ofSize(at, radius * 2, radius * 2, radius * 2))) {
			if (target.position().add(0, target.getBbHeight() / 2, 0).distanceTo(at) > radius + 0.5) {
				continue;
			}
			first = first == null ? target : first;
			target.hurtServer(level, source, damage);
			// Each number of residues leaves its own debuff: 1 burns, 2 chills and slows, 3 shocks.
			switch (residue) {
				case 1 -> target.igniteForSeconds((float) TidesConfig.get().classes.igniteSeconds);
				case 2 -> {
					target.setTicksFrozen(target.getTicksRequiredToFreeze() + Powers.ticks(TidesConfig.get().classes.frostSeconds));
					target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, Powers.ticks(TidesConfig.get().classes.frostSeconds), 2));
				}
				case 3 -> {
					target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, Powers.ticks(TidesConfig.get().classes.shockSeconds), 1));
					dev.grimm.tides.combat.Stun.apply(target, 10);
				}
				default -> { }
			}
		}
		if (residue == 3) {
			// The full cocktail: lightning jumps on to three more.
			var bolt = EntityTypes.LIGHTNING_BOLT.create(level, EntitySpawnReason.COMMAND);
			bolt.snapTo(at.x, at.y, at.z);
			bolt.setVisualOnly(true);
			level.addFreshEntity(bolt);
			for (LivingEntity target : Targeting.harmfulTargets(player, AABB.ofSize(at, 20, 10, 20)).stream()
					.filter(t -> t.position().distanceTo(at) > radius + 0.5)
					.sorted(java.util.Comparator.comparingDouble(t -> t.position().distanceToSqr(at))).limit(3).toList()) {
				target.hurtServer(level, source, damage * 0.6F);
			}
		}
		Vec3 line = at.subtract(player.getEyePosition());
		for (double d = 1.2; d < line.length(); d += 0.5) {
			Vec3 p = player.getEyePosition().add(line.normalize().scale(d));
			level.sendParticles(residue == 2 ? ParticleTypes.SNOWFLAKE : residue == 1 ? ParticleTypes.FLAME
					: residue == 3 ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.ENCHANT, p.x, p.y - 0.2, p.z, 1, 0.05, 0.05, 0.05, 0);
		}
		level.sendParticles(ParticleTypes.EXPLOSION, at.x, at.y, at.z, 1, 0, 0, 0, 0);
		player.setAttached(AbilityState.RESIDUES, 0);
		Powers.cooldown(player, "hermit/cocktail", 0, TidesConfig.get().classes.cocktail);
		Powers.sound(player, SoundEvents.EVOKER_CAST_SPELL, 1.2F, 0.9F);
		// The ring marks where the spell lands, not where the Hermit stands.
		dev.grimm.tides.vfx.Vfx.playAt(dev.grimm.tides.TidesSMP.id("hermit/utility"), level, at, at);
		dev.grimm.tides.vfx.SurfaceMark.mark(level, at, at.subtract(player.getEyePosition()), radius + 1, 0x6A78E0, 30);
		return true;
	}

	// --- Threaded Pages ---

	private static boolean thread(AbilityContext context) {
		ServerPlayer player = context.player();
		ServerLevel level = (ServerLevel) player.level();
		long ticks = Powers.lengthTicks(TidesConfig.get().classes.threadSeconds, context.avatar());
		long until = Powers.now(player) + ticks;
		AABB area = player.getBoundingBox().inflate(THREAD_RADIUS);
		for (LivingEntity enemy : Targeting.harmfulTargets(player, area)) {
			if (enemy.distanceTo(player) <= THREAD_RADIUS) {
				THREADS.put(enemy, new Thread(player.getUUID(), until, false));
				enemy.addEffect(new MobEffectInstance(MobEffects.GLOWING, (int) ticks, 0, false, false));
			}
		}
		for (LivingEntity friend : Targeting.beneficialTargets(player, area)) {
			if (friend.distanceTo(player) <= THREAD_RADIUS) {
				THREADS.put(friend, new Thread(player.getUUID(), until, true));
			}
		}
		// The pages scatter outward from the Hermit.
		level.sendParticles(ParticleTypes.ENCHANT, player.getX(), player.getY() + 1.5, player.getZ(), 120, 6, 1.5, 6, 0.6);
		Powers.sound(player, SoundEvents.ENCHANTMENT_TABLE_USE, 1.4F, 0.7F);
		dev.grimm.tides.vfx.Vfx.playAt(dev.grimm.tides.TidesSMP.id("hermit/active"), level, player.position(),
				player.position());
		return true;
	}

	/**
	 * Pain is shared along the thread: a threaded enemy's wound is half-felt by every other threaded enemy,
	 * threaded friends are healed by it, and a threaded enemy that hurts a threaded friend feels half of it.
	 */
	private static void shareThreads(LivingEntity victim, DamageSource source, float taken) {
		Thread own = THREADS.get(victim);
		if (own == null || victim.level().getGameTime() >= own.until()) {
			return;
		}
		ServerLevel level = (ServerLevel) victim.level();
		var spell = source.getEntity() instanceof ServerPlayer owner ? Powers.source(owner, Powers.damage("spell")) : null;
		sharing = true;
		try {
			if (!own.friend()) {
				for (var entry : List.copyOf(THREADS.entrySet())) {
					LivingEntity other = entry.getKey();
					Thread thread = entry.getValue();
					if (other == victim || !other.isAlive() || other.level() != level || thread.until() <= level.getGameTime()
							|| !thread.singer().equals(own.singer())) {
						continue;
					}
					if (!thread.friend()) {
						other.hurtServer(level, spell != null ? spell : level.damageSources().magic(), taken * 0.5F);
					} else {
						other.heal(taken * 0.3F);
					}
				}
			} else if (source.getEntity() instanceof LivingEntity attacker && THREADS.containsKey(attacker)
					&& !THREADS.get(attacker).friend()) {
				// A threaded enemy struck a threaded friend: it takes half of that blow back.
				attacker.hurtServer(level, level.damageSources().magic(), taken * 0.5F);
			}
		} finally {
			sharing = false;
		}
	}

	private static void tickThreads(net.minecraft.server.MinecraftServer server) {
		THREADS.entrySet().removeIf(e -> e.getKey().isRemoved() || !e.getKey().isAlive()
				|| e.getKey().level().getGameTime() >= e.getValue().until());
		// Lines of light from each Hermit to everything it has threaded.
		for (var entry : THREADS.entrySet()) {
			LivingEntity bound = entry.getKey();
			ServerPlayer singer = server.getPlayerList().getPlayer(entry.getValue().singer());
			if (singer == null || bound == singer || !(bound.level() instanceof ServerLevel level)
					|| level.getGameTime() % 6 != 0) {
				continue;
			}
			Vec3 from = singer.position().add(0, 1.2, 0);
			Vec3 to = bound.position().add(0, bound.getBbHeight() / 2, 0);
			Vec3 line = to.subtract(from);
			for (double d = 0; d < line.length(); d += 1.2) {
				Vec3 p = from.add(line.normalize().scale(d));
				level.sendParticles(entry.getValue().friend() ? ParticleTypes.HAPPY_VILLAGER : ParticleTypes.ENCHANTED_HIT,
						p.x, p.y, p.z, 1, 0, 0, 0, 0);
			}
		}
	}
}
