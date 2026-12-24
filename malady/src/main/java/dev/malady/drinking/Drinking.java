package dev.malady.drinking;

import dev.malady.Malady;
import dev.malady.api.HealthEvents;
import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import dev.malady.food.Meals;
import dev.malady.injury.Trauma;
import dev.malady.needs.Needs;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Drinking straight from water: bent down, one sip after another from the hand, while the player holds the use key. */
public final class Drinking {
	/** A sip, in ticks: the length of the DRINK animation. */
	public static final int SIP_TICKS = 32;
	/** How far away the water may be. */
	public static final double REACH = 3.5;
	/** The hand scoops, and is at the mouth, this many ticks into a sip. */
	private static final int SCOOP_AT = 8;
	private static final int SWALLOW_AT = 20;
	private static final float WATER_PER_SIP = 8;
	private static final float SALT_PER_SIP = -6;
	private static final float RISK_PER_SIP = 0.04f;

	/** When a player began to drink, in game time. Known to everyone near, for the animation. */
	private static final AttachmentType<Long> STARTED = AttachmentRegistry.create(Malady.id("drinking"), builder -> builder
			.syncWith(ByteBufCodecs.VAR_LONG, AttachmentSyncPredicate.all()));
	private static final AttachmentType<Session> SESSION = AttachmentRegistry.create(Malady.id("drinking_session"));

	private record Session(BlockPos water, Vec3 from, boolean stopping) {
	}

	private Drinking() {
	}

	public static void register() {
		PayloadTypeRegistry.playC2S().register(DrinkPayload.TYPE, DrinkPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(DrinkPayload.TYPE, (payload, context) ->
				payload.water().ifPresentOrElse(water -> start(context.player(), water), () -> finishSip(context.player())));
	}

	/** When a player began to drink, in game time, or null; on either side. */
	public static Long startedAt(Player player) {
		return player.getAttached(STARTED);
	}

	/** Begins to drink, if the player can. */
	public static void start(ServerPlayer player, BlockPos water) {
		if (startedAt(player) == null && canDrink(player, water)) {
			player.setAttached(SESSION, new Session(water.immutable(), player.position(), false));
			player.setAttached(STARTED, player.level().getGameTime());
			var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
			if (speed != null) {
				speed.addOrUpdateTransientModifier(new AttributeModifier(Malady.id("drinking"), -0.95, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
			}
		}
	}

	/** Stops after the sip that is being taken. */
	private static void finishSip(ServerPlayer player) {
		Session session = player.getAttached(SESSION);
		if (session != null) {
			player.setAttached(SESSION, new Session(session.water, session.from, true));
		}
	}

	private static void stop(ServerPlayer player) {
		player.removeAttached(SESSION);
		player.removeAttached(STARTED);
		var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
		if (speed != null) {
			speed.removeModifier(Malady.id("drinking"));
		}
	}

	private static boolean canDrink(ServerPlayer player, BlockPos water) {
		return player.isAlive() && !Trauma.collapsed(player) && !player.isSpectator() && !player.isSleeping() && !player.isPassenger() && !player.isUnderWater()
				&& player.getMainHandItem().isEmpty()
				&& player.getEyePosition().closerThan(Vec3.atCenterOf(water), REACH + 1)
				&& player.level().isLoaded(water) && player.level().getFluidState(water).is(FluidTags.WATER);
	}

	/** Called every tick for every player. */
	public static void tick(ServerPlayer player) {
		Session session = player.getAttached(SESSION);
		if (session == null) {
			return;
		}
		if (!canDrink(player, session.water) || !player.position().closerThan(session.from, 0.75)) {
			stop(player);
			return;
		}
		int time = (int) (player.level().getGameTime() - startedAt(player));
		int inSip = time % SIP_TICKS;
		ServerLevel level = player.level();
		if (inSip == 0 && time > 0 && session.stopping) {
			stop(player);
		} else if (inSip == SCOOP_AT) {
			level.playSound(null, session.water, SoundEvents.PLAYER_SWIM, SoundSource.PLAYERS, 0.3f, 1.4f);
			level.sendParticles(ParticleTypes.SPLASH, session.water.getX() + 0.5, session.water.getY() + 0.95, session.water.getZ() + 0.5, 6, 0.15, 0, 0.15, 0);
		} else if (inSip == SWALLOW_AT) {
			level.playSound(null, player.blockPosition(), SoundEvents.GENERIC_DRINK.value(), SoundSource.PLAYERS, 0.5f, 1);
			boolean salty = level.getBiome(session.water).is(BiomeTags.IS_OCEAN);
			swallow(player, salty);
			if (Needs.active(player)) {
				HealthEvents.DRANK_FROM_WATER.invoker().drank(player, session.water, salty);
			}
		}
	}

	private static void swallow(ServerPlayer player, boolean salty) {
		Bodies.update(player, body -> body.add(BodyStat.HYDRATION, salty ? SALT_PER_SIP : WATER_PER_SIP));
		if (!player.getAbilities().invulnerable) {
			Meals.risk(player, salty ? 2 * RISK_PER_SIP : RISK_PER_SIP);
		}
	}
}
