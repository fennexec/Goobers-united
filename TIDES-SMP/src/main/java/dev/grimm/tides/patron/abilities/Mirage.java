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
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Mirage, quick and hard to pin down: Twin Step slips out of the first blows, Echo replays the
 * damage just dealt, and the Vanishing Act hides the Mirage and its friends from every eye.
 */
public final class Mirage {

	private static final double[] SPEED = {0.06, 0.09, 0.12, 0.20};
	private static final int[] CHARGES = {1, 1, 2, 2};
	private static final double VANISH_RADIUS = 10;

	public static final Ability TWIN_STEP = Powers.passive("mirage/twin_step", context -> List.of(
			new Ability.Bonus(Attributes.MOVEMENT_SPEED, "mirage_pace", SPEED[context.tier()],
					Operation.ADD_MULTIPLIED_TOTAL)));
	public static final Ability ECHO_SKILL = Powers.skill("mirage/echo", Mirage::echo);
	public static final Ability VANISHING_ACT = Powers.ultimate("mirage/vanishing_act", Mirage::vanish);

	public static final TotemItem.Abilities ABILITIES = new TotemItem.Abilities(TWIN_STEP, ECHO_SKILL, VANISHING_ACT);

	private record Hit(UUID victim, float amount, long when) {}

	/** Evades spent and when each returns. */
	private static final Map<UUID, List<Long>> SPENT = new HashMap<>();
	private static final Map<UUID, List<Hit>> HITS = new HashMap<>();
	/** Awakened: until when the next blow strikes from the shadows. */
	private static final Map<UUID, Long> AMBUSH = new HashMap<>();

	/** Who is vanished: whose Vanishing Act hides them, and until when. */
	private record Hidden(UUID owner, long until) {}

	private static final Map<UUID, Hidden> HIDDEN = new HashMap<>();

	/** True while this player is hidden by a Vanishing Act: no creature can aggro on them. */
	public static boolean hidden(LivingEntity entity) {
		Hidden hidden = entity instanceof ServerPlayer player ? HIDDEN.get(player.getUUID()) : null;
		return hidden != null && hidden.until() > entity.level().getGameTime();
	}

	/**
	 * True if this viewer must not be sent the hidden player at all, as with a vanish plugin: everyone
	 * but the one who vanished, the one's allies and spectators.
	 */
	public static boolean hiddenFrom(ServerPlayer target, ServerPlayer viewer) {
		Hidden hidden = HIDDEN.get(target.getUUID());
		if (hidden == null || hidden.until() <= target.level().getGameTime() || viewer == target || viewer.isSpectator()) {
			return false;
		}
		ServerPlayer owner = target.level().getServer().getPlayerList().getPlayer(hidden.owner());
		return owner == null || !Targeting.isFriendly(owner, viewer);
	}

	private static final net.minecraft.resources.ResourceKey<net.minecraft.world.damagesource.DamageType> ECHO_TYPE =
			Powers.damage("echo");

	private Mirage() {}

	public static void init() {
		ServerLivingEntityEvents.ALLOW_DAMAGE.register(Mirage::allowDamage);
		ServerLivingEntityEvents.AFTER_DAMAGE.register(Mirage::afterDamage);
		ServerTickEvents.END_SERVER_TICK.register(Mirage::tick);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			SPENT.clear();
			HIDDEN.clear();
			HITS.clear();
			AMBUSH.clear();
		});
	}

	private static int tier(ServerPlayer player) {
		var equipment = EquipmentService.equipment(player);
		return equipment.avatar() ? 3 : TotemItem.stageOf(equipment.totem()).ordinal();
	}

	public static int evades(ServerPlayer player) {
		return Powers.follows(player, TidesContent.MIRAGE)
				? CHARGES[tier(player)] - SPENT.getOrDefault(player.getUUID(), List.of()).size() : 0;
	}

	/** Twin Step: a blow from a creature is slipped, and the Mirage steps aside. */
	private static boolean allowDamage(LivingEntity victim, DamageSource source, float amount) {
		if (!(victim instanceof ServerPlayer player) || amount <= 0
				|| (source.getEntity() == null && source.getDirectEntity() == null)
				|| source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) || evades(player) <= 0) {
			return true;
		}
		SPENT.computeIfAbsent(player.getUUID(), id -> new ArrayList<>()).add(Powers.now(player)
				+ Powers.ticks(Math.max(2, TidesConfig.get().classes.evadeRecharge - tier(player))));
		var from = source.getEntity() != null ? source.getEntity() : source.getDirectEntity();
		Vec3 away = player.position().subtract(from.position()).multiply(1, 0, 1).normalize();
		Vec3 side = new Vec3(-away.z, 0, away.x).scale(player.getRandom().nextBoolean() ? 1 : -1);
		Powers.launch(player, side.scale(0.9).add(away.scale(0.3)).add(0, 0.1, 0));
		Powers.sound(player, SoundEvents.PLAYER_ATTACK_SWEEP, 1.0F, 1.6F);
		((ServerLevel) player.level()).sendParticles(ParticleTypes.CLOUD, player.getX(), player.getY() + 0.5,
				player.getZ(), 10, 0.3, 0.4, 0.3, 0.05);
		Powers.show("mirage/dodge", player, player);
		return false;
	}

	private static void afterDamage(LivingEntity victim, DamageSource source, float base, float taken,
			boolean blocked) {
		if (taken <= 0 || !(source.getEntity() instanceof ServerPlayer player) || source.is(
				net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)
				|| source.is(ECHO_TYPE) || !Powers.follows(player, TidesContent.MIRAGE)
				|| !Targeting.canHarm(player, victim)) {
			return;
		}
		HITS.computeIfAbsent(player.getUUID(), id -> new ArrayList<>()).add(new Hit(victim.getUUID(), taken,
				Powers.now(player)));
	}

	/** Called from the damage mixin: Awakened, the first blow from hiding hits half again as hard. */
	public static float ambush(DamageSource source, float amount) {
		if (source.getEntity() instanceof ServerPlayer player && AMBUSH.getOrDefault(player.getUUID(), 0L)
				> Powers.now(player) && source.getDirectEntity() == player) {
			AMBUSH.remove(player.getUUID());
			Powers.show("mirage/strike", player, player);
			return amount * 1.5F;
		}
		return amount;
	}

	// --- Echo ---

	private static boolean echo(AbilityContext context) {
		ServerPlayer player = context.player();
		ServerLevel level = (ServerLevel) player.level();
		long now = Powers.now(player);
		Map<UUID, Float> totals = new HashMap<>();
		for (Hit hit : HITS.getOrDefault(player.getUUID(), List.of())) {
			if (now - hit.when() <= Powers.ticks(TidesConfig.get().classes.echoWindowSeconds)) {
				totals.merge(hit.victim(), hit.amount(), Float::sum);
			}
		}
		boolean any = false;
		for (var entry : totals.entrySet()) {
			if (level.getEntity(entry.getKey()) instanceof LivingEntity target && target.isAlive()
					&& Targeting.canHarm(player, target) && target.distanceTo(player) <= 32) {
				target.hurtServer(level, Powers.source(player, Powers.damage("echo")),
						entry.getValue());
				Powers.show("mirage/utility", player, target);
				any = true;
			}
		}
		if (!any) {
			player.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("message.tides.nothing_to_echo"));
			return false;
		}
		HITS.remove(player.getUUID());
		Powers.cooldown(player, "mirage/echo", 0, TidesConfig.get().classes.echo);
		Powers.sound(player, SoundEvents.AMETHYST_BLOCK_RESONATE, 1.4F, 0.6F);
		return true;
	}

	// --- Vanishing Act ---

	private static boolean vanish(AbilityContext context) {
		ServerPlayer player = context.player();
		int ticks = Powers.lengthTicks(TidesConfig.get().classes.vanishSeconds, context.avatar());
		for (LivingEntity friend : Targeting.beneficialTargets(player, player.getBoundingBox().inflate(VANISH_RADIUS))) {
			if (friend.distanceTo(player) <= VANISH_RADIUS) {
				friend.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, ticks, 0, false, false));
				if (friend instanceof ServerPlayer hidden) {
					// Not just invisible: unseen by other players, and no creature can aggro on them.
					HIDDEN.put(hidden.getUUID(), new Hidden(player.getUUID(), Powers.now(player) + ticks));
					for (net.minecraft.world.entity.Mob mob : player.level().getEntitiesOfClass(
							net.minecraft.world.entity.Mob.class, hidden.getBoundingBox().inflate(48),
							m -> m.getTarget() == hidden)) {
						mob.setTarget(null);
					}
				}
			}
		}
		player.addEffect(new MobEffectInstance(MobEffects.SPEED, ticks, 0, false, false));
		if (context.avatar()) {
			AMBUSH.put(player.getUUID(), Powers.now(player) + ticks);
		}
		((ServerLevel) player.level()).sendParticles(ParticleTypes.LARGE_SMOKE, player.getX(), player.getY() + 1,
				player.getZ(), 40, 1.5, 0.8, 1.5, 0.05);
		Powers.sound(player, SoundEvents.ENDERMAN_TELEPORT, 1.2F, 0.5F);
		Powers.show("mirage/active", player, player);
		return true;
	}

	private static void tick(MinecraftServer server) {
		long now = server.overworld().getGameTime();
		SPENT.values().forEach(list -> list.removeIf(back -> back <= now));
		HIDDEN.entrySet().removeIf(e -> e.getValue().until() <= now);
		for (var list : HITS.values()) {
			list.removeIf(hit -> now - hit.when() > Powers.ticks(TidesConfig.get().classes.echoWindowSeconds));
		}
	}
}
