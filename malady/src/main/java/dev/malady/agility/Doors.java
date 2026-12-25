package dev.malady.agility;

import dev.malady.Malady;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Trauma;
import dev.malady.needs.Needs;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Opening doors by hand, and running through closed ones with a shoulder ahead. */
public final class Doors {
	private static final float STAMINA = 4;
	/** How likely a bruise is, and how bad: from the first number to both together. */
	private static final float SPRINT_BRUISES = 0.3f;
	private static final float JOG_BRUISES = 0.12f;
	private static final float SPRINT_BRUISE = 10;
	private static final float JOG_BRUISE = 5;
	private static final float WORSE = 8;
	/** Whoever has an arm as bad as that takes the other one. */
	private static final float ARM_TOO_BAD = 0.6f;
	private static final double REACH = 2.5;
	/** By hand: from the body to the leaf, as it stands. */
	private static final double HAND_REACH = 1;
	/** The second leaf of a double door is no second blow. */
	private static final int SAME_BLOW = 6;
	private static final int REMEMBERED = 20;

	/**
	 * A hand or a shoulder at a door.
	 *
	 * @param door   its lower half
	 * @param barges with the shoulder
	 * @param right  whether it is the right arm
	 * @param since  in game time
	 */
	public record Touch(BlockPos door, boolean barges, boolean right, long since) {
		static final StreamCodec<RegistryFriendlyByteBuf, Touch> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Touch::door, ByteBufCodecs.BOOL, Touch::barges, ByteBufCodecs.BOOL, Touch::right,
				ByteBufCodecs.VAR_LONG, Touch::since, Touch::new);
	}

	private static final AttachmentType<Touch> TOUCH = AttachmentRegistry.create(Malady.id("door"), builder -> builder.syncWith(Touch.CODEC, AttachmentSyncPredicate.allButTarget()));

	private Doors() {
	}

	/** What a player did with a door just now, or null. A client knows it of its own player at once. */
	@Nullable
	public static Touch of(Player player) {
		return player.getAttached(TOUCH);
	}

	/** The arm that holds nothing, unless it is badly hurt. */
	private static boolean rightArm(Player player) {
		boolean right = player.getMainArm() == HumanoidArm.RIGHT == player.getMainHandItem().isEmpty();
		return Trauma.injuries(player).impairment(right ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM) < ARM_TOO_BAD ? right : !right;
	}

	private static BlockPos lower(BlockPos pos, BlockState door) {
		return door.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER ? pos.immutable() : pos.below();
	}

	/** Whether a hand gets to it; says so if not. Known on both sides. */
	public static boolean near(Player player, BlockPos pos, BlockState door) {
		var leaf = door.getShape(player.level(), pos);
		if (leaf.isEmpty() || leaf.bounds().move(lower(pos, door)).expandTowards(0, 1, 0).distanceToSqr(player.getBoundingBox()) <= HAND_REACH * HAND_REACH) {
			return true;
		}
		if (player instanceof ServerPlayer) {
			player.displayClientMessage(Component.translatable("malady.door.closer"), true);
		}
		return false;
	}

	/** A player has just opened or closed one by hand; called on both sides. */
	public static void used(Player player, BlockPos pos) {
		BlockState door = player.level().getBlockState(pos);
		if (door.getBlock() instanceof DoorBlock) {
			player.setAttached(TOUCH, new Touch(lower(pos, door), false, rightArm(player), player.level().getGameTime()));
		}
	}

	// ------------------------------------------------------------------ barging in

	/** Whether running is enough to open it: not for iron doors. */
	private static boolean gives(BlockState state) {
		return state.getBlock() instanceof DoorBlock door && !state.getValue(DoorBlock.OPEN) && door.type().canOpenByHand();
	}

	private static boolean able(Player player) {
		return Agility.free(player) && player.isSprinting() && !player.isVisuallyCrawling() && Agility.sliding(player) == null;
	}

	/** The closed doors a running player is about to hit, their lower halves. */
	public static List<BlockPos> ahead(Player player, Vec3 way) {
		List<BlockPos> doors = new ArrayList<>();
		Vec3 flat = way.multiply(1, 0, 1);
		if (!able(player) || flat.lengthSqr() < 0.01) {
			return doors;
		}
		Vec3 direction = flat.normalize();
		AABB swept = player.getBoundingBox().expandTowards(flat).deflate(1e-3);
		int y = Mth.floor(player.getY() + 0.1);
		for (BlockPos pos : BlockPos.betweenClosed(Mth.floor(swept.minX), y, Mth.floor(swept.minZ), Mth.floor(swept.maxX), y, Mth.floor(swept.maxZ))) {
			BlockState state = player.level().getBlockState(pos);
			if (!gives(state)) {
				continue;
			}
			Direction facing = state.getValue(DoorBlock.FACING);
			boolean straight = Math.abs(direction.x * facing.getStepX() + direction.z * facing.getStepZ()) > 0.7;
			if (straight && state.getCollisionShape(player.level(), pos).toAabbs().stream().anyMatch(box -> box.move(pos).intersects(swept))) {
				doors.add(lower(pos, state));
			}
		}
		return doors;
	}

	/** Opens it and remembers how. For a client's own player, and for the server. */
	public static void burst(Player player, BlockPos pos) {
		Level level = player.level();
		BlockState state = level.getBlockState(pos);
		((DoorBlock) state.getBlock()).setOpen(player, level, state, pos, true);
		Touch before = of(player);
		if (before == null || !before.barges || level.getGameTime() - before.since > SAME_BLOW) {
			player.setAttached(TOUCH, new Touch(pos, true, rightArm(player), level.getGameTime()));
		}
	}

	static boolean barge(ServerPlayer player, BlockPos pos) {
		ServerLevel level = player.level();
		if (!level.isLoaded(pos) || !pos.closerToCenterThan(player.position(), REACH)) {
			return false;
		}
		BlockState state = level.getBlockState(pos);
		if (!gives(state) || state.getValue(DoorBlock.HALF) != DoubleBlockHalf.LOWER || !able(player) || !level.mayInteract(player, pos)) {
			player.connection.send(new ClientboundBlockUpdatePacket(level, pos)); // it is open there already
			player.connection.send(new ClientboundBlockUpdatePacket(level, pos.above()));
			return false;
		}
		Touch before = of(player);
		burst(player, pos);
		level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state), pos.getX() + 0.5, pos.getY() + 1.2, pos.getZ() + 0.5, 14, 0.25, 0.4, 0.25, 0.05);
		if (of(player) == before) {
			return true;
		}
		level.playSound(null, pos, SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR, SoundSource.PLAYERS, 0.35f, 1.1f + 0.2f * level.random.nextFloat());
		Needs.strain(player, STAMINA);
		boolean fast = Pace.sprints(player);
		if (!player.getAbilities().invulnerable && level.random.nextFloat() < (fast ? SPRINT_BRUISES : JOG_BRUISES)) {
			float severity = (fast ? SPRINT_BRUISE : JOG_BRUISE) + WORSE * level.random.nextFloat();
			Trauma.injure(player, Injury.fresh(InjuryType.BRUISE, of(player).right ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM, severity));
		}
		return true;
	}

	/** Every tick, on the server and for a client's own player. */
	public static void tick(Player player) {
		Touch touch = of(player);
		if (touch != null && player.level().getGameTime() - touch.since > REMEMBERED) {
			forget(player);
		}
	}

	static void forget(Player player) {
		player.removeAttached(TOUCH);
	}
}
