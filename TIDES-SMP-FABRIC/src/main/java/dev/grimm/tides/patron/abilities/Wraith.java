package dev.grimm.tides.patron.abilities;

import dev.grimm.tides.ability.AbilityState;
import dev.grimm.tides.ability.Targeting;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilityContext;
import dev.grimm.tides.patron.Kit;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Wraith, a vengeful summoner. Necromancy: the slain sometimes rise to fight for it. Call the
 * Fallen: creatures marked with the capture key and then killed come back to fight. The Immortal
 * March lets it and its friends survive what should kill them.
 */
public final class Wraith {

	private static final double RISE = 0.35;
	private static final double GUARD = 0.12;
	private static final double MARCH_RADIUS = 16;
	/** How many fallen creatures Summon Spirit remembers and calls back. */
	private static final int SPIRITS = 5;

	public static final Ability NECROMANCY = Powers.passive("wraith/necromancy", context -> List.of(
			new Ability.Bonus(Attributes.KNOCKBACK_RESISTANCE, "wraith_veil", GUARD, Operation.ADD_VALUE)));
	public static final Ability SUMMON_SPIRIT = Powers.skill("wraith/summon_spirit", Wraith::summon, Wraith::hasSpirits);
	public static final Ability IMMORTAL_MARCH = Powers.ultimate("wraith/immortal_march", Wraith::march);

	public static final Kit KIT = new Kit(NECROMANCY, SUMMON_SPIRIT, IMMORTAL_MARCH);

	/** A creature fighting for a Wraith: whose it is, until when, and whether it is the spirit. */
	private record Servant(UUID owner, long until, boolean spirit) {}

	/** A creature the Wraith killed: what it was, and what it held and wore (main hand, off hand, head, chest, legs, feet). */
	public record Fallen(String type, List<net.minecraft.world.item.ItemStack> gear) {
		public static final com.mojang.serialization.Codec<Fallen> CODEC =
				com.mojang.serialization.codecs.RecordCodecBuilder.create(i -> i.group(
						com.mojang.serialization.Codec.STRING.fieldOf("type").forGetter(Fallen::type),
						net.minecraft.world.item.ItemStack.OPTIONAL_CODEC.listOf().fieldOf("gear").forGetter(Fallen::gear)
				).apply(i, Fallen::new));
	}

	private static final List<net.minecraft.world.entity.EquipmentSlot> GEAR_SLOTS = List.of(
			net.minecraft.world.entity.EquipmentSlot.MAINHAND, net.minecraft.world.entity.EquipmentSlot.OFFHAND,
			net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.entity.EquipmentSlot.CHEST,
			net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET);

	/** What a creature carried at the moment of its death: its gear is dropped as it dies. */
	private static final Map<Mob, List<net.minecraft.world.item.ItemStack>> LAST_GEAR = new HashMap<>();

	private static List<net.minecraft.world.item.ItemStack> gearOf(Mob mob) {
		return GEAR_SLOTS.stream().map(slot -> mob.getItemBySlot(slot).copy()).toList();
	}

	private static void dress(Mob mob, List<net.minecraft.world.item.ItemStack> gear) {
		for (int i = 0; i < GEAR_SLOTS.size() && i < gear.size(); i++) {
			if (!gear.get(i).isEmpty()) {
				mob.setItemSlot(GEAR_SLOTS.get(i), gear.get(i).copy());
			}
		}
	}

	/** A creature marked for capture: whose pool it will join if it dies, and until when. */
	private record Capture(UUID owner, long until) {}

	private static final Map<Mob, Capture> CAPTURES = new HashMap<>();
	private static final Map<Mob, Servant> SERVANTS = new HashMap<>();
	private static final Map<UUID, Long> IMMORTAL = new HashMap<>();

	private Wraith() {}

	public static void init() {
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (!(entity instanceof Mob victim) || !(victim instanceof Enemy) || SERVANTS.containsKey(victim)
					|| victim.getType().is(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ENTITY_TYPE,
							net.minecraft.resources.ResourceLocation.parse("c:bosses")))) {
				return;
			}
			Capture capture = CAPTURES.remove(victim);
			if (capture != null) {
				// A marked creature that dies joins its Wraith's pool, in place of the oldest.
				ServerPlayer taker = victim.level().getServer().getPlayerList().getPlayer(capture.owner());
				List<net.minecraft.world.item.ItemStack> held = LAST_GEAR.remove(victim);
				if (taker != null && Powers.has(taker, SUMMON_SPIRIT)) {
					remember(taker, victim, held != null ? held : gearOf(victim));
					taker.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.tides.captured",
							victim.getType().getDescription()), true);
					Powers.sound(taker, SoundEvents.SOUL_ESCAPE.value(), 1.2F, 1.3F);
					((ServerLevel) victim.level()).sendParticles(Powers.wisp(Powers.WRAITH), victim.getX(),
							victim.getY() + 1, victim.getZ(), 30, 0.4, 0.8, 0.4, 0.08);
				}
				return;
			}
			ServerPlayer owner = null;
			if (source.getEntity() instanceof ServerPlayer player) {
				owner = player;
			} else if (source.getEntity() instanceof Mob killer && SERVANTS.containsKey(killer)) {
				owner = victim.level().getServer().getPlayerList().getPlayer(SERVANTS.get(killer).owner());
			}
			List<net.minecraft.world.item.ItemStack> gear = LAST_GEAR.remove(victim);
			if (gear == null) {
				gear = gearOf(victim);
			}
			if (owner != null) {
				// Call the Fallen may take every kill into its pool; Necromancy may raise it at once.
				if (TidesConfig.get().classes.autoRecordKills && Powers.has(owner, SUMMON_SPIRIT)) {
					remember(owner, victim, gear);
				}
				if (Powers.has(owner, NECROMANCY) && owner.getRandom().nextDouble() < RISE) {
					raise(owner, victim, gear);
				}
			}
		});
		// A servant that dies leaves nothing behind.
		// Servants and their owner's side never hurt each other, whatever their own AI says.
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
				!(source.getEntity() instanceof LivingEntity dealer && (protects(dealer, entity)
						|| protects(entity, dealer))));
		ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
			// Remember what a hostile creature carries before its death drops it.
			if (entity instanceof Mob victim && victim instanceof Enemy && !SERVANTS.containsKey(victim)
					&& (source.getEntity() instanceof ServerPlayer || source.getEntity() instanceof Mob
							|| CAPTURES.containsKey(victim))) {
				LAST_GEAR.put(victim, gearOf(victim));
			}
			if (entity instanceof Mob mob && SERVANTS.containsKey(mob) && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
				dismiss(mob);
				return false;
			}
			if (entity instanceof ServerPlayer player && IMMORTAL.getOrDefault(player.getUUID(), 0L) > player.level().getGameTime()
					&& !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
				player.setHealth(1);
				return false;
			}
			return true;
		});
		// Whatever the Wraith strikes, its servants turn on at once.
		ServerLivingEntityEvents.AFTER_DAMAGE.register((victim, source, base, taken, blocked) -> {
			if (taken > 0 && !SERVANTS.isEmpty() && source.getEntity() instanceof ServerPlayer owner
					&& !SERVANTS.containsKey(victim) && Targeting.canHarm(owner, victim) && victim != owner) {
				for (var entry : SERVANTS.entrySet()) {
					Mob servant = entry.getKey();
					if (entry.getValue().owner().equals(owner.getUUID()) && servant.level() == victim.level()
							&& servant.distanceTo(victim) <= 48) {
						servant.setTarget(victim);
					}
				}
			}
		});
		ServerTickEvents.END_SERVER_TICK.register(Wraith::tick);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			SERVANTS.clear();
			CAPTURES.clear();
			IMMORTAL.clear();
			LAST_GEAR.clear();
		});
	}

	/**
	 * True if this creature is a Wraith's servant and the target is that Wraith, its friends or another of
	 * its servants: the servant must never aim at, or hurt, them.
	 */
	public static boolean protects(LivingEntity servant, LivingEntity target) {
		if (SERVANTS.isEmpty() || !(servant instanceof Mob mob) || !SERVANTS.containsKey(mob)) {
			return false;
		}
		if (target instanceof Mob other && SERVANTS.containsKey(other)
				&& SERVANTS.get(other).owner().equals(SERVANTS.get(mob).owner())) {
			return true;
		}
		return servant.level().getServer().getPlayerList().getPlayer(SERVANTS.get(mob).owner()) instanceof ServerPlayer owner
				&& Targeting.isFriendly(owner, target);
	}

	/** How many of this player's servants are out. */
	public static int servantCount(UUID owner) {
		return (int) SERVANTS.values().stream().filter(s -> s.owner().equals(owner)).count();
	}

	public static boolean isServant(Mob mob) {
		return SERVANTS.containsKey(mob);
	}

	public static boolean marked(Mob mob) {
		return CAPTURES.containsKey(mob);
	}

	/** The capture key, part of Call the Fallen: mark the hostile creature being looked at. */
	public static boolean capture(ServerPlayer player) {
		if (!Powers.has(player, SUMMON_SPIRIT)) {
			player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.tides.capture_needs_call"), true);
			return false;
		}
		Drifter.Aim aim = Drifter.aim(player, 24);
		if (!(aim.entity() instanceof Mob mob)) {
			player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.tides.capture_nothing"), true);
			return false;
		}
		return mark(player, mob);
	}

	/** Mark a hostile creature for capture, in place of any other the Wraith had marked. */
	public static boolean mark(ServerPlayer owner, Mob target) {
		if (!(target instanceof Enemy) || SERVANTS.containsKey(target) || target.getType().is(net.minecraft.tags.TagKey.create(
				net.minecraft.core.registries.Registries.ENTITY_TYPE, net.minecraft.resources.ResourceLocation.parse("c:bosses")))) {
			owner.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.tides.capture_nothing"), true);
			return false;
		}
		CAPTURES.entrySet().removeIf(entry -> {
			if (entry.getValue().owner().equals(owner.getUUID())) {
				entry.getKey().removeEffect(MobEffects.GLOWING);
				return true;
			}
			return false;
		});
		int ticks = Powers.ticks(TidesConfig.get().classes.captureMarkSeconds);
		CAPTURES.put(target, new Capture(owner.getUUID(), Powers.now(owner) + ticks));
		target.addEffect(new MobEffectInstance(MobEffects.GLOWING, ticks, 0, false, false));
		((ServerLevel) target.level()).sendParticles(Powers.mote(Powers.WRAITH), target.getX(), target.getY() + 1, target.getZ(), 20,
				0.4, 0.6, 0.4, 0.05);
		Powers.sound(owner, SoundEvents.SOUL_ESCAPE.value(), 0.8F, 1.6F);
		owner.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.tides.capture_marked",
				target.getType().getDescription()), true);
		return true;
	}

	// --- Necromancy and the spirit ---

	private static void raise(ServerPlayer owner, Mob victim, List<net.minecraft.world.item.ItemStack> gear) {
		ServerLevel level = (ServerLevel) victim.level();
		if (!(victim.getType().create(level, EntitySpawnReason.MOB_SUMMONED) instanceof Mob raised)) {
			return;
		}
		raised.snapTo(victim.getX(), victim.getY(), victim.getZ(), victim.getYRot(), 0);
		dress(raised, gear);
		raised.setPersistenceRequired();
		raised.addEffect(new MobEffectInstance(MobEffects.GLOWING, Powers.ticks(TidesConfig.get().classes.riseSeconds), 0, false, false));
		raised.setHealth(Math.max(4, raised.getMaxHealth() * 0.6F));
		level.addFreshEntity(raised);
		SERVANTS.put(raised, new Servant(owner.getUUID(), level.getGameTime() + Powers.ticks(TidesConfig.get().classes.riseSeconds), false));
		level.sendParticles(Powers.mote(Powers.WRAITH), raised.getX(), raised.getY() + 1, raised.getZ(), 20, 0.4, 0.6, 0.4, 0.05);
		Powers.sound(owner, SoundEvents.SOUL_ESCAPE.value(), 1.0F, 0.8F);
	}

	/** The last hostile creatures this Wraith killed, as entity type ids, oldest first. */
	public static List<Fallen> recent(ServerPlayer player) {
		return player.getAttachedOrElse(AbilityState.KILLS, List.of());
	}

	private static void remember(ServerPlayer owner, Mob victim, List<net.minecraft.world.item.ItemStack> gear) {
		List<Fallen> kills = new java.util.ArrayList<>(recent(owner));
		kills.add(new Fallen(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(victim.getType()).toString(),
				List.copyOf(gear)));
		while (kills.size() > SPIRITS) {
			kills.removeFirst();
		}
		owner.setAttached(AbilityState.KILLS, List.copyOf(kills));
	}

	/** Summon Spirit calls back the last five hostile creatures it killed, for two minutes. */
	private static boolean hasSpirits(ServerPlayer player) {
		return SERVANTS.entrySet().stream().anyMatch(e -> e.getValue().spirit() && e.getValue().owner().equals(player.getUUID()));
	}

	private static boolean summon(AbilityContext context) {
		ServerPlayer player = context.player();
		ServerLevel level = (ServerLevel) player.level();
		// Pressing again while the host is out recalls it, whatever the cooldown says.
		if (hasSpirits(player)) {
			SERVANTS.entrySet().stream().filter(e -> e.getValue().spirit() && e.getValue().owner().equals(player.getUUID()))
					.map(Map.Entry::getKey).toList().forEach(Wraith::dismiss);
			player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.tides.recalled"), true);
			Powers.sound(player, SoundEvents.SOUL_ESCAPE.value(), 1.0F, 0.6F);
			// A recall starts no cooldown of its own.
			return true;
		}
		List<Fallen> kills = recent(player);
		if (kills.isEmpty()) {
			player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.tides.no_fallen"), true);
			return false;
		}
		// The previous host is sent away first.
		SERVANTS.entrySet().stream().filter(e -> e.getValue().spirit() && e.getValue().owner().equals(player.getUUID()))
				.map(Map.Entry::getKey).toList().forEach(Wraith::dismiss);
		long ticks = Powers.ticks(TidesConfig.get().classes.callSeconds);
		int called = 0;
		for (Fallen fallen : kills) {
			var type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE
					.getOptional(net.minecraft.resources.ResourceLocation.parse(fallen.type())).orElse(null);
			if (type == null || !(type.create(level, EntitySpawnReason.MOB_SUMMONED) instanceof Mob spirit)) {
				continue;
			}
			double angle = called * (Math.PI * 2 / Math.max(1, kills.size()));
			spirit.snapTo(player.getX() + Math.cos(angle) * 2.5, player.getY(), player.getZ() + Math.sin(angle) * 2.5,
					player.getYRot(), 0);
			dress(spirit, fallen.gear());
			spirit.setPersistenceRequired();
			spirit.addEffect(new MobEffectInstance(MobEffects.GLOWING, (int) ticks, 0, false, false));
			level.addFreshEntity(spirit);
			SERVANTS.put(spirit, new Servant(player.getUUID(), level.getGameTime() + ticks, true));
			level.sendParticles(Powers.mote(Powers.WRAITH), spirit.getX(), spirit.getY() + 1, spirit.getZ(), 20, 0.3, 0.5, 0.3, 0.05);
			called++;
		}
		if (called == 0) {
			return false;
		}
		Powers.cooldown(player, "wraith/summon_spirit", 0, TidesConfig.get().classes.spirit);
		Powers.sound(player, SoundEvents.VEX_CHARGE, 1.2F, 0.7F);
		Powers.show("wraith/utility", player, player);
		return true;
	}

	/**
	 * A Warden left undisturbed digs back into the ground and is gone, and it chooses whom to attack
	 * by its own anger. A called Warden stays until its time is up and is never angry at its owner or
	 * the owner's friends.
	 */
	static void keepWarden(net.minecraft.world.entity.monster.warden.Warden warden, ServerPlayer owner) {
		warden.getBrain().setMemoryWithExpiry(net.minecraft.world.entity.ai.memory.MemoryModuleType.DIG_COOLDOWN,
				net.minecraft.util.Unit.INSTANCE, 1200L);
		warden.getEntityAngryAt().ifPresent(angry -> {
			if (angry == owner || angry instanceof LivingEntity living && Targeting.isFriendly(owner, living)) {
				warden.clearAnger(angry);
			}
		});
	}

	private static void dismiss(Mob mob) {
		SERVANTS.remove(mob);
		if (mob.level() instanceof ServerLevel level) {
			level.sendParticles(Powers.mote(Powers.WRAITH), mob.getX(), mob.getY() + 1, mob.getZ(), 15, 0.3, 0.5, 0.3, 0.05);
		}
		mob.discard();
	}

	// --- Immortal March ---

	private static boolean march(AbilityContext context) {
		ServerPlayer player = context.player();
		long ticks = Powers.ticks(TidesConfig.get().classes.marchSeconds);
		for (LivingEntity friend : Targeting.beneficialTargets(player, player.getBoundingBox().inflate(MARCH_RADIUS))) {
			if (friend instanceof ServerPlayer ally && ally.distanceTo(player) <= MARCH_RADIUS) {
				IMMORTAL.put(ally.getUUID(), Powers.now(player) + ticks);
				ally.addEffect(new MobEffectInstance(MobEffects.GLOWING, (int) ticks, 0, false, false));
			}
		}
		Powers.sound(player, SoundEvents.TOTEM_USE, 1.2F, 0.6F);
		dev.grimm.tides.vfx.Vfx.playAt(dev.grimm.tides.TidesSMP.id("wraith/active"), (ServerLevel) player.level(),
				player.position(), player.position());
		return true;
	}

	// --- Upkeep ---

	private static void tick(MinecraftServer server) {
		long now = server.overworld().getGameTime();
		IMMORTAL.entrySet().removeIf(e -> e.getValue() <= now);
		CAPTURES.entrySet().removeIf(e -> {
			boolean over = e.getKey().isRemoved() || !e.getKey().isAlive() || e.getKey().level().getGameTime() >= e.getValue().until();
			if (over && e.getKey().isAlive()) {
				e.getKey().removeEffect(MobEffects.GLOWING);
			}
			return over;
		});
		for (Iterator<Map.Entry<Mob, Servant>> it = SERVANTS.entrySet().iterator(); it.hasNext();) {
			var entry = it.next();
			Mob mob = entry.getKey();
			ServerPlayer owner = server.getPlayerList().getPlayer(entry.getValue().owner());
			if (mob.isRemoved() || !mob.isAlive()) {
				it.remove();
				continue;
			}
			if (owner == null || mob.level().getGameTime() >= entry.getValue().until()) {
				it.remove();
				if (mob.level() instanceof ServerLevel level) {
					level.sendParticles(Powers.mote(Powers.WRAITH), mob.getX(), mob.getY() + 1, mob.getZ(), 15, 0.3, 0.5, 0.3, 0.05);
				}
				mob.discard();
				continue;
			}
			if (mob instanceof net.minecraft.world.entity.monster.warden.Warden warden) {
				keepWarden(warden, owner);
			}
			// They fight the owner's enemies, never the owner or its friends.
			if (now % 10 == 0) {
				LivingEntity target = mob.getTarget();
				if (target == null || Targeting.isFriendly(owner, target) || !target.isAlive()) {
					LivingEntity best = null;
					double bestDistance = 20 * 20;
					for (LivingEntity candidate : mob.level().getEntitiesOfClass(LivingEntity.class,
							mob.getBoundingBox().inflate(20), e -> e != mob && !SERVANTS.containsKey(e)
									&& Targeting.canHarm(owner, e) && (e instanceof Enemy || e instanceof Player))) {
						double distance = candidate.distanceToSqr(mob);
						if (distance < bestDistance) {
							bestDistance = distance;
							best = candidate;
						}
					}
					if (mob instanceof net.minecraft.world.entity.monster.warden.Warden warden) {
						// A Warden chooses by anger, not by target.
						if (best != null) {
							warden.increaseAngerAt(best,
									net.minecraft.world.entity.monster.warden.AngerLevel.ANGRY.getMinimumAnger() + 20, false);
						}
					} else {
						mob.setTarget(best);
					}
				}
			}
		}
		if (now % 20 == 0) {
			for (UUID id : IMMORTAL.keySet()) {
				ServerPlayer player = server.getPlayerList().getPlayer(id);
				if (player != null) {
					((ServerLevel) player.level()).sendParticles(Powers.wisp(Powers.WRAITH), player.getX(),
							player.getY() + 1, player.getZ(), 6, 0.4, 0.8, 0.4, 0.02);
				}
			}
		}
	}
}
