package dev.malady.agility;

import dev.malady.Malady;
import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import dev.malady.hearth.Work;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Trauma;
import dev.malady.mixin.FloatingAccessor;
import dev.malady.needs.Needs;
import dev.malady.treatment.Treating;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Vaulting over low things, climbing onto high ones, and crawling. As all movement of players, it is their own computer that moves them; the server tells the others. */
public final class Agility {
	private static final float VAULT_STAMINA = 5;
	private static final float CLIMB_STAMINA = 12;
	private static final float PULL_STAMINA = 9;
	private static final float LEAP_STAMINA = 5;
	/** For every tick on an edge, so that fresh arms hold for about 40 seconds. */
	private static final float HANG_STAMINA = 0.12f;
	private static final int LEAP_TICKS = 12;
	private static final float SLIDE_STAMINA = 3;
	/** On top of what any jump takes: two or three of them, and one is out of breath. */
	private static final float SPRINT_JUMP_STAMINA = 35;
	/** No slide is longer. */
	public static final int SLIDE_TICKS = 30;
	/** How far one moves along an edge in a tick. */
	public static final float ALONG = 0.055f;
	/** An arm that is hurt as badly holds nobody. */
	private static final float ARM_TOO_BAD = 0.6f;

	/** @param since in game time */
	public record Doing(Move move, long since) {
		static final StreamCodec<RegistryFriendlyByteBuf, Doing> CODEC = StreamCodec.composite(Move.CODEC, Doing::move, ByteBufCodecs.VAR_LONG, Doing::since, Doing::new);
	}

	/**
	 * On an edge.
	 *
	 * @param top   how high the edge is, in the world
	 * @param leaps just jumped off
	 * @param since in game time
	 */
	public record Hanging(float yaw, float top, boolean leaps, long since) {
		static final StreamCodec<RegistryFriendlyByteBuf, Hanging> CODEC = StreamCodec.composite(ByteBufCodecs.FLOAT, Hanging::yaw, ByteBufCodecs.FLOAT, Hanging::top, ByteBufCodecs.BOOL, Hanging::leaps,
				ByteBufCodecs.VAR_LONG, Hanging::since, Hanging::new);
	}

	private static final AttachmentType<Hanging> HANGING = AttachmentRegistry.create(Malady.id("hanging"), builder -> builder.syncWith(Hanging.CODEC, AttachmentSyncPredicate.allButTarget()));
	/**
	 * Over the ground.
	 *
	 * @param fast  out of a sprint, not a jog
	 * @param since in game time
	 */
	public record Sliding(float yaw, boolean fast, long since) {
		static final StreamCodec<RegistryFriendlyByteBuf, Sliding> CODEC = StreamCodec.composite(ByteBufCodecs.FLOAT, Sliding::yaw, ByteBufCodecs.BOOL, Sliding::fast, ByteBufCodecs.VAR_LONG, Sliding::since,
				Sliding::new);
	}

	private static final AttachmentType<Sliding> SLIDING = AttachmentRegistry.create(Malady.id("sliding"), builder -> builder.syncWith(Sliding.CODEC, AttachmentSyncPredicate.allButTarget()));
	private static final AttachmentType<Doing> DOING = AttachmentRegistry.create(Malady.id("move"), builder -> builder.syncWith(Doing.CODEC, AttachmentSyncPredicate.allButTarget()));
	private static final AttachmentType<Boolean> CRAWLS = AttachmentRegistry.create(Malady.id("crawls"), builder -> builder.syncWith(ByteBufCodecs.BOOL.cast(), AttachmentSyncPredicate.all()));

	private Agility() {
	}

	public static void register() {
		PayloadTypeRegistry.playC2S().register(MovePayload.TYPE, MovePayload.CODEC);
		PayloadTypeRegistry.playC2S().register(HangPayload.TYPE, HangPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(HangPayload.TYPE, (payload, context) -> hang(context.player(), payload));
		PayloadTypeRegistry.playC2S().register(SlidePayload.TYPE, SlidePayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(SlidePayload.TYPE, (payload, context) -> slide(context.player(), payload));
		PayloadTypeRegistry.playC2S().register(BargePayload.TYPE, BargePayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(BargePayload.TYPE, (payload, context) -> Doors.barge(context.player(), payload.door()));
		PayloadTypeRegistry.playC2S().register(CrawlPayload.TYPE, CrawlPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(MovePayload.TYPE, (payload, context) -> start(context.player(), payload.move()));
		ServerPlayNetworking.registerGlobalReceiver(CrawlPayload.TYPE, (payload, context) -> crawl(context.player(), payload.down()));
	}

	/** What another player does, or null. */
	@Nullable
	public static Doing of(Player player) {
		return player.getAttached(DOING);
	}

	/** How another player hangs, or null. */
	@Nullable
	public static Hanging hanging(Player player) {
		return player.getAttached(HANGING);
	}

	/** How a player slides, or null. A client knows it of its own player at once. */
	@Nullable
	public static Sliding sliding(Player player) {
		return player.getAttached(SLIDING);
	}

	/** Lays a player down for it, or lets them get up. For the server, and for a client's own player. */
	public static void setSliding(Player player, @Nullable Sliding sliding) {
		if (sliding == null) {
			player.removeAttached(SLIDING);
		} else {
			player.setAttached(SLIDING, sliding);
			player.setPose(Pose.SWIMMING); // now, as the next step may go under something
		}
	}

	public static boolean canSlide(Player player) {
		return handsFree(player) && player.onGround() && (player.getAbilities().invulnerable || Bodies.get(player).get(BodyStat.STAMINA) >= SLIDE_STAMINA && Trauma.canRun(player));
	}

	/** Whether a player wants to be on the floor. Who only has no room to stand crawls as well. */
	public static boolean crawls(Player player) {
		return player.hasAttached(CRAWLS) || Trauma.legless(player);
	}

	static boolean free(Player player) {
		return player.isAlive() && !Trauma.collapsed(player) && !player.isSpectator() && !player.isSleeping() && !player.isPassenger() && !player.isFallFlying() && !player.getAbilities().flying
				&& !player.isInWater();
	}

	/** Whether a player is able to do it at all, known on both sides. */
	public static boolean able(Player player, Move.Kind kind) {
		return handsFree(player) && (player.getAbilities().invulnerable || Bodies.get(player).get(BodyStat.STAMINA) >= stamina(kind) && (kind == Move.Kind.PULL || Trauma.canRun(player))
				&& !(kind != Move.Kind.VAULT && armsTooBad(player)));
	}

	private static boolean handsFree(Player player) {
		return free(player) && !player.isVisuallyCrawling() && !player.onClimbable() && Work.of(player) == null && Treating.active(player) == null;
	}

	/** Whether a player can hold on to an edge, or can still do it. */
	public static boolean canHang(Player player, boolean already) {
		return handsFree(player) && (player.getAbilities().invulnerable || Bodies.get(player).get(BodyStat.STAMINA) > (already ? 0.5f : 3) && !armsTooBad(player));
	}

	/** Whether a player can jump off an edge; else they only let go. */
	public static boolean canLeap(Player player) {
		return player.getAbilities().invulnerable || Bodies.get(player).get(BodyStat.STAMINA) >= LEAP_STAMINA && Trauma.canRun(player);
	}

	/** One cannot pull oneself up with a broken arm. */
	public static boolean armsTooBad(Player player) {
		return Math.max(Trauma.injuries(player).impairment(BodyPart.LEFT_ARM), Trauma.injuries(player).impairment(BodyPart.RIGHT_ARM)) >= ARM_TOO_BAD;
	}

	private static float stamina(Move.Kind kind) {
		return switch (kind) {
			case VAULT -> VAULT_STAMINA;
			case CLIMB -> CLIMB_STAMINA;
			case PULL -> PULL_STAMINA;
		};
	}

	/** The next one may begin as soon as the last is over; it may seem a little shorter here than there. */
	private static boolean busy(ServerPlayer player) {
		Doing doing = of(player);
		return doing != null && player.level().getGameTime() - doing.since < doing.move.ticks() - 3;
	}

	static boolean start(ServerPlayer player, Move move) {
		if (!move.sound() || !able(player, move.kind()) || busy(player) || !move.from().closerThan(player.position(), 2) || move.kind() == Move.Kind.PULL && !hangs(player)) {
			return false;
		}
		player.removeAttached(HANGING);
		player.setAttached(DOING, new Doing(move, player.level().getGameTime()));
		Needs.strain(player, stamina(move.kind()));
		sounds(player, move.edge(0), move.kind() == Move.Kind.VAULT ? 1.2f : 0.9f);
		return true;
	}

	/** Hands on a block, and clothes. */
	private static void sounds(ServerPlayer player, Vec3 edge, float pitch) {
		SoundType sound = player.level().getBlockState(BlockPos.containing(edge.subtract(0, 0.1, 0))).getSoundType();
		player.level().playSound(null, edge.x, edge.y, edge.z, sound.getHitSound(), SoundSource.PLAYERS, 0.5f * sound.getVolume(), 0.8f * sound.getPitch());
		player.level().playSound(null, player.getX(), player.getY() + 1, player.getZ(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 0.5f, pitch);
	}

	private static boolean hangs(Player player) {
		Hanging hanging = hanging(player);
		return hanging != null && !hanging.leaps;
	}

	static void hang(ServerPlayer player, HangPayload payload) {
		long now = player.level().getGameTime();
		switch (payload.action()) {
			case CATCH -> {
				double above = payload.top() - player.getY();
				if (Float.isFinite(payload.yaw()) && above > 0.8 && above < 3 && canHang(player, false) && !busy(player)) {
					player.setAttached(HANGING, new Hanging(payload.yaw(), payload.top(), false, now));
					Needs.strain(player, 2);
					sounds(player, new Hang(new Vec3(player.getX(), payload.top(), player.getZ()), payload.yaw(), payload.top()).edge(), 1);
				}
			}
			case DROP -> player.removeAttached(HANGING);
			case LEAP -> {
				if (hangs(player) && canLeap(player)) {
					Hanging hanging = hanging(player);
					player.setAttached(HANGING, new Hanging(hanging.yaw, hanging.top, true, now));
					Needs.strain(player, LEAP_STAMINA);
					sounds(player, player.position().add(0, 1, 0), 1.3f);
				} else {
					player.removeAttached(HANGING);
				}
			}
		}
	}

	static void slide(ServerPlayer player, SlidePayload payload) {
		if (!payload.slides()) {
			setSliding(player, null);
		} else if (Float.isFinite(payload.yaw()) && sliding(player) == null && canSlide(player) && !busy(player) && hanging(player) == null) {
			setSliding(player, new Sliding(payload.yaw(), payload.fast(), player.level().getGameTime()));
			Needs.strain(player, SLIDE_STAMINA);
			player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 0.5f, 0.8f);
		}
	}

	/** The server takes every way up from the ground for a jump, also vaulting and being thrown by a blow. */
	public static void jumped(ServerPlayer player) {
		if (Pace.sprints(player) && !busy(player) && player.hurtTime == 0) {
			Needs.strain(player, SPRINT_JUMP_STAMINA);
		}
	}

	static void crawl(ServerPlayer player, boolean down) {
		Trauma.letGo(player);
		if (down && free(player) && !busy(player)) {
			player.setAttached(CRAWLS, true);
		} else {
			player.removeAttached(CRAWLS);
		}
	}

	/** Called every tick for every player. */
	public static void tick(ServerPlayer player) {
		Pace.update(player, player.getLastClientInput().sprint());
		Doors.tick(player);
		Doing doing = of(player);
		if (doing != null && player.level().getGameTime() - doing.since > doing.move.ticks() + 6) {
			player.removeAttached(DOING);
		}
		Sliding sliding = sliding(player);
		if (sliding != null) {
			long time = player.level().getGameTime() - sliding.since;
			if (time > SLIDE_TICKS + 5 || !free(player)) {
				setSliding(player, null);
			} else if (time % 3 == 0 && player.onGround()) {
				SoundType ground = player.level().getBlockState(player.getOnPos()).getSoundType();
				player.level().playSound(null, player.getX(), player.getY(), player.getZ(), ground.getStepSound(), SoundSource.PLAYERS, 0.35f * ground.getVolume(), 0.7f * ground.getPitch());
			}
		}
		Hanging hanging = hanging(player);
		if (hanging != null) {
			long time = player.level().getGameTime() - hanging.since;
			if (hanging.leaps ? time > LEAP_TICKS : !canHang(player, true) || time > 15 && Math.abs(hanging.top - Hang.LENGTH - player.getY()) > 0.5) {
				player.removeAttached(HANGING);
			} else if (!hanging.leaps) {
				Needs.strain(player, HANG_STAMINA);
				player.resetFallDistance();
				((FloatingAccessor) player.connection).malady$setAboveGround(0);
			}
		}
		if (crawls(player) && !free(player)) {
			player.removeAttached(CRAWLS);
		}
	}
}
