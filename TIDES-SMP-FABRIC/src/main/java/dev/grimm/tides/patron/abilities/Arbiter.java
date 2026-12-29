package dev.grimm.tides.patron.abilities;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.ability.AbilityState;
import dev.grimm.tides.ability.Targeting;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilityContext;
import dev.grimm.tides.patron.Kit;
import dev.grimm.tides.patron.Resonance;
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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Arbiter, a master of the counter. Keen Guard: a sword blocks and halves what it meets, a sword
 * raised just before a blow lands parries it outright and stores a charge for a knockback. The Primal
 * Aspect makes every swing a beast's. It has no skill: the parry, part of Keen Guard, takes its place.
 */
public final class Arbiter {

	private static final double KNOCKBACK_RESISTANCE = 0.3;
	private static final double PRIMAL_DAMAGE = 0.50;
	private static final ResourceLocation PRIMAL = TidesSMP.id("arbiter_primal");
	private static final ResourceLocation PRIMAL_SPEED = TidesSMP.id("arbiter_primal_speed");

	public static final Ability KEEN_GUARD = Powers.passive("arbiter/keen_guard", context -> List.of(
			new Ability.Bonus(Attributes.KNOCKBACK_RESISTANCE, "arbiter_poise", KNOCKBACK_RESISTANCE,
					Operation.ADD_VALUE)));
	public static final Ability PRIMAL_ASPECT = Powers.ultimate("arbiter/primal_aspect", Arbiter::primal);

	public static final Kit KIT = new Kit(KEEN_GUARD, null, PRIMAL_ASPECT);

	private static final Map<UUID, Long> RAISED = new HashMap<>();
	private static final Map<UUID, Boolean> WAS_BLOCKING = new HashMap<>();
	private static final Map<UUID, Long> PRIMALS = new HashMap<>();
	private static final Map<UUID, Long> LAST_PARRY = new HashMap<>();
	private static boolean cleaving;

	private Arbiter() {}

	public static void init() {
		ServerLivingEntityEvents.ALLOW_DAMAGE.register(Arbiter::allowDamage);
		ServerLivingEntityEvents.AFTER_DAMAGE.register(Arbiter::afterDamage);
		ServerTickEvents.END_SERVER_TICK.register(Arbiter::tick);
		// Swords block like shields, but only in the Arbiter's hands. Minecraft 1.21.9 fixes what items are made of
		// before it knows any tags, so swords are told by how they are made; who may guard still goes by the tag.
		net.fabricmc.fabric.api.item.v1.DefaultItemComponentEvents.MODIFY.register(context -> context.modify(
				Arbiter::madeAsSword, (builder, item) ->
						builder.set(net.minecraft.core.component.DataComponents.BLOCKS_ATTACKS, SWORD_GUARD)));
		net.fabricmc.fabric.api.event.player.UseItemCallback.EVENT.register((player, level, hand) ->
				SWORD_GUARD.equals(player.getItemInHand(hand).get(net.minecraft.core.component.DataComponents.BLOCKS_ATTACKS))
						&& !canGuard(player, player.getItemInHand(hand))
						? net.minecraft.world.InteractionResult.FAIL : net.minecraft.world.InteractionResult.PASS);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			RAISED.clear();
			WAS_BLOCKING.clear();
			PRIMALS.clear();
			LAST_PARRY.clear();
		});
	}

	/** True if this entity may raise this item as a guard: a sword, held with Keen Guard. Same answer on client and server. */
	public static boolean canGuard(net.minecraft.world.entity.LivingEntity entity, net.minecraft.world.item.ItemStack stack) {
		return stack.is(net.minecraft.tags.ItemTags.SWORDS) && entity instanceof net.minecraft.world.entity.player.Player player
				&& Powers.has(player, KEEN_GUARD);
	}

	/** Holding a sword up as a guard right now. */
	public static boolean guarding(net.minecraft.world.entity.LivingEntity entity) {
		return entity.isUsingItem() && canGuard(entity, entity.getUseItem());
	}

	/** True for anything made with {@code Item.Properties.sword}, which is every vanilla sword and what mods use. */
	private static boolean madeAsSword(net.minecraft.world.item.Item item) {
		var tool = item.components().get(net.minecraft.core.component.DataComponents.TOOL);
		return tool != null && tool.rules().stream().anyMatch(rule -> rule.blocks().unwrapKey()
				.filter(net.minecraft.tags.BlockTags.SWORD_EFFICIENT::equals).isPresent())
				&& !item.components().has(net.minecraft.core.component.DataComponents.BLOCKS_ATTACKS);
	}

	/** What a sword blocks with: half of everything from the front, at no cost to the blade. A parry is more. */
	private static final net.minecraft.world.item.component.BlocksAttacks SWORD_GUARD =
			new net.minecraft.world.item.component.BlocksAttacks(0.0F, 1.0F, java.util.List.of(
				new net.minecraft.world.item.component.BlocksAttacks.DamageReduction(90.0F, java.util.Optional.empty(),
						0.0F, 0.5F)),
				new net.minecraft.world.item.component.BlocksAttacks.ItemDamageFunction(0.0F, 0.0F, 0.0F),
				java.util.Optional.empty(), java.util.Optional.of(SoundEvents.SHIELD_BLOCK),
				java.util.Optional.of(SoundEvents.SHIELD_BREAK));

	public static int charges(ServerPlayer player) {
		return player.getAttachedOrElse(AbilityState.PARRIES, 0);
	}

	private static boolean mine(ServerPlayer player) {
		return Powers.has(player, KEEN_GUARD);
	}

	public static boolean primal(ServerPlayer player) {
		return PRIMALS.getOrDefault(player.getUUID(), 0L) > Powers.now(player);
	}

	private static boolean allowDamage(LivingEntity victim, DamageSource source, float amount) {
		if (!(victim instanceof ServerPlayer player) || amount <= 0 || !mine(player)
				|| source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) || attacker(source) == null) {
			return true;
		}
		// Parry: a sword raised only a moment before the blow lands negates it and gives a charge.
		if (player.isBlocking() && player.getUseItem().is(net.minecraft.tags.ItemTags.SWORDS)
				&& Powers.now(player) - RAISED.getOrDefault(player.getUUID(), -1000L)
						<= Powers.ticks(TidesConfig.get().classes.parryWindow)
				&& facing(player, attacker(source))) {
			int max = TidesConfig.get().classes.parryMax;
			player.setAttached(AbilityState.PARRIES, Math.min(max, charges(player) + 1));
			LAST_PARRY.put(player.getUUID(), Powers.now(player));
			Powers.sound(player, SoundEvents.ANVIL_LAND, 0.8F, 1.0F + 0.15F * charges(player));
			Powers.sound(player, SoundEvents.SHIELD_BLOCK.value(), 1.0F, 1.6F);
			Powers.show("arbiter/parry", player, attacker(source));
			Resonance.gain(player, 6);
			if (attacker(source) instanceof LivingEntity hitter) {
				hitter.knockback(0.5, player.getX() - hitter.getX(), player.getZ() - hitter.getZ());
			}
			return false;
		}
		return true;
	}


	private static boolean facing(ServerPlayer player, net.minecraft.world.entity.Entity attacker) {
		return player.getLookAngle().dot(attacker.position().subtract(player.position()).normalize()) > 0;
	}

	private static final net.minecraft.core.particles.DustParticleOptions GOLD =
			new net.minecraft.core.particles.DustParticleOptions(0xFFC83C, 1.3F);

	/**
	 * A strike with every charge spent: the sweep is drawn in gold, a wide arc in front of the Arbiter, with a
	 * burst where it lands. (The game's own sweep sprite cannot be recoloured, so this replaces it.)
	 */
	private static void goldenStrike(ServerPlayer striker, LivingEntity victim) {
		ServerLevel level = (ServerLevel) striker.level();
		Vec3 look = striker.getLookAngle().multiply(1, 0, 1).normalize();
		double base = Math.atan2(look.z, look.x);
		for (int i = 0; i <= 28; i++) {
			double angle = base + (i / 28.0 - 0.5) * Math.toRadians(170);
			for (double radius : new double[] {1.8, 2.3, 2.8}) {
				level.sendParticles(GOLD, striker.getX() + Math.cos(angle) * radius, striker.getY() + 1.1,
						striker.getZ() + Math.sin(angle) * radius, 1, 0.02, 0.05, 0.02, 0);
			}
		}
		level.sendParticles(GOLD, victim.getX(), victim.getY() + victim.getBbHeight() / 2, victim.getZ(), 40, 0.5, 0.5, 0.5, 0.15);
		level.sendParticles(ParticleTypes.WAX_ON, victim.getX(), victim.getY() + victim.getBbHeight() / 2, victim.getZ(), 12,
				0.5, 0.5, 0.5, 0.3);
		Powers.sound(striker, SoundEvents.PLAYER_ATTACK_CRIT, 1.4F, 0.5F);
	}

	/** Whoever or whatever dealt the blow: the owner if known, else the arrow or other direct cause. */
	private static net.minecraft.world.entity.Entity attacker(DamageSource source) {
		return source.getEntity() != null ? source.getEntity() : source.getDirectEntity();
	}

	// --- Primal Aspect ---

	private static boolean primal(AbilityContext context) {
		ServerPlayer player = context.player();
		int ticks = Powers.ticks(TidesConfig.get().classes.primalSeconds);
		PRIMALS.put(player.getUUID(), Powers.now(player) + ticks);
		apply(player);
		Powers.sound(player, SoundEvents.RAVAGER_ROAR, 1.2F, 0.7F);
		Powers.show("arbiter/active", player, player);
		return true;
	}

	private static void apply(ServerPlayer player) {
		player.getAttribute(Attributes.ATTACK_DAMAGE).addOrUpdateTransientModifier(
				new AttributeModifier(PRIMAL, PRIMAL_DAMAGE, Operation.ADD_MULTIPLIED_TOTAL));
		player.getAttribute(Attributes.ATTACK_SPEED).addOrUpdateTransientModifier(
				new AttributeModifier(PRIMAL_SPEED, 0.2, Operation.ADD_MULTIPLIED_TOTAL));
	}

	private static void clearPrimal(ServerPlayer player) {
		player.getAttribute(Attributes.ATTACK_DAMAGE).removeModifier(PRIMAL);
		player.getAttribute(Attributes.ATTACK_SPEED).removeModifier(PRIMAL_SPEED);
	}

	/** Keen Guard's charged blow, and in the Primal Aspect each blow also cleaves nearby enemies. */
	private static void afterDamage(LivingEntity victim, DamageSource source, float base, float taken,
			boolean blocked) {
		// Keen Guard: the next blow spends the parry charges, throwing its target back.
		if (source.getEntity() instanceof ServerPlayer striker && source.getDirectEntity() == striker && taken > 0
				&& mine(striker) && charges(striker) > 0 && Targeting.canHarm(striker, victim)) {
			int spent = charges(striker);
			striker.setAttached(AbilityState.PARRIES, 0);
			Vec3 away = victim.position().subtract(striker.position()).multiply(1, 0, 1).normalize();
			Powers.launch(victim, away.scale(0.8 + 0.55 * spent).add(0, 0.3 + 0.08 * spent, 0));
			Powers.sound(striker, SoundEvents.MACE_SMASH_GROUND_HEAVY, 0.6F + 0.2F * spent, 0.9F);
			Powers.show("arbiter/strike", striker, victim);
			if (spent >= TidesConfig.get().classes.parryMax) {
				goldenStrike(striker, victim);
			}
		}
		if (cleaving || taken <= 0 || !(source.getEntity() instanceof ServerPlayer player)
				|| source.getDirectEntity() != player || !primal(player)) {
			return;
		}
		cleaving = true;
		try {
			ServerLevel level = (ServerLevel) player.level();
			for (LivingEntity near : level.getEntitiesOfClass(LivingEntity.class,
					victim.getBoundingBox().inflate(2.5), e -> e != victim && Targeting.canHarm(player, e))) {
				near.hurtServer(level, Powers.source(player, Powers.damage("counter")), taken * 0.5F);
			}
			level.sendParticles(ParticleTypes.SWEEP_ATTACK, victim.getX(), victim.getY() + 1, victim.getZ(), 1, 0, 0,
					0, 0);
		} finally {
			cleaving = false;
		}
	}

	private static void tick(MinecraftServer server) {
		long now = server.overworld().getGameTime();
		for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
			UUID id = player.getUUID();
			boolean blocking = player.isBlocking() && player.getUseItem().is(net.minecraft.tags.ItemTags.SWORDS);
			if (blocking && !WAS_BLOCKING.getOrDefault(id, false)) {
				RAISED.put(id, now);
			}
			WAS_BLOCKING.put(id, blocking);
			if (charges(player) > 0 && (!mine(player) || now - LAST_PARRY.getOrDefault(id, 0L)
					> Powers.ticks(TidesConfig.get().classes.parrySeconds))) {
				player.setAttached(AbilityState.PARRIES, 0);
			}
			Long until = PRIMALS.get(id);
			if (until != null && (until <= now || !player.isAlive())) {
				PRIMALS.remove(id);
				clearPrimal(player);
			}
			if (!player.isAlive() || !mine(player)) {
			}
		}
	}
}
