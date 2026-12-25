package dev.malady.agility;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * A way over something: where the feet are in every tick of it. It is only taken if there is room for a standing player all along.
 *
 * @param from    the feet at the beginning
 * @param yaw     where it goes
 * @param contact how far the player can go before they touch the obstacle
 * @param lift    how high one has to be to get over it
 * @param top     how high it looks: fences are higher than that
 * @param end     how far it goes until nothing is under the player any more
 * @param land    how high the ground behind it is, or as high as lift if it does not go down there
 * @param fast    out of a sprint, not a jog: vaulting keeps that speed
 */
public record Move(Kind kind, Vec3 from, float yaw, float contact, float lift, float top, float end, float land, boolean fast) {
	public enum Kind {
		VAULT, CLIMB,
		/** Up from where one hangs. */
		PULL
	}

	static final StreamCodec<RegistryFriendlyByteBuf, Move> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT.map(i -> Kind.values()[Math.floorMod(i, 3)], Kind::ordinal), Move::kind,
			Vec3.STREAM_CODEC, Move::from, ByteBufCodecs.FLOAT, Move::yaw, ByteBufCodecs.FLOAT, Move::contact, ByteBufCodecs.FLOAT, Move::lift, ByteBufCodecs.FLOAT, Move::top, ByteBufCodecs.FLOAT, Move::end, ByteBufCodecs.FLOAT, Move::land, ByteBufCodecs.BOOL, Move::fast, Move::new);

	/** Without a way down, and not fast. */
	Move(Kind kind, Vec3 from, float yaw, float contact, float lift, float top, float end) {
		this(kind, from, yaw, contact, lift, top, end, lift, false);
	}

	/** What a step takes is no obstacle. */
	private static final float STEP = 0.6f;
	/** Fences and walls. */
	private static final float HIGHEST_VAULT = 1.57f;
	/** Ticks from the ground up. */
	private static final int LEAP = 5;
	/** Ticks down to the ground behind it, and how far it goes meanwhile. */
	private static final int DOWN = 4;
	private static final int FAST_DOWN = 3;
	private static final float DOWN_AHEAD = 0.48f;
	private static final float VAULT_REACH = 1.9f;
	/** About as many steps before it as in a jog: a jump too early would be a costly one. */
	private static final float FAST_VAULT_REACH = 2.5f;
	/** Blocks that are thicker are climbed or jumped onto. */
	private static final float VAULT_ACROSS = 2.3f;
	/** Anything lower can be jumped onto. */
	private static final float LOWEST_CLIMB = 1.26f;
	private static final float HIGHEST_CLIMB = 2.57f;
	private static final float CLIMB_REACH = 0.75f;
	private static final float ONTO = 0.5f;
	/** A little above what is climbed over. */
	private static final float ABOVE = 0.03f;

	/** What a player can do from where they stand, or null. */
	@Nullable
	public static Move find(Player player, boolean running) {
		return find(player, running, false);
	}

	/** @param sprinting not only jogging */
	@Nullable
	public static Move find(Player player, boolean running, boolean sprinting) {
		Move move = running ? vault(player, sprinting) : null;
		return move == null ? climb(player) : move;
	}

	@Nullable
	private static Move vault(Player player, boolean fast) {
		Vec3 from = player.position();
		float yaw = Mth.wrapDegrees(player.getYRot());
		float contact = contact(player, from, yaw, fast ? FAST_VAULT_REACH : VAULT_REACH);
		float lift = contact < 0 ? -1 : lift(player, from, yaw, contact, HIGHEST_VAULT);
		if (lift < 0) {
			return null;
		}
		for (float end = contact + 0.4f; end <= contact + VAULT_ACROSS; end += 0.1f) {
			if (free(player, at(from, yaw, end, STEP))) {
				float top = top(player, from, yaw, contact, lift);
				for (float land = 0; land < lift - 0.4f; land += 0.0625f) { // to the feet, if there is ground
					if (free(player, at(from, yaw, end + DOWN_AHEAD, land))) {
						Move down = possible(player, new Move(Kind.VAULT, from, yaw, contact, lift, top, end, land, fast));
						if (down != null) {
							return down;
						}
						break;
					}
				}
				return possible(player, new Move(Kind.VAULT, from, yaw, contact, lift, top, end, lift, fast));
			}
		}
		return null;
	}

	@Nullable
	private static Move climb(Player player) {
		float yaw = Direction.fromYRot(player.getYRot()).toYRot();
		if (Math.abs(Mth.degreesDifference(yaw, player.getYRot())) > 40) {
			return null;
		}
		Vec3 from = player.position();
		float contact = contact(player, from, yaw, CLIMB_REACH);
		float lift = contact < 0 ? -1 : lift(player, from, yaw, contact, HIGHEST_CLIMB);
		if (lift < LOWEST_CLIMB || free(player, at(from, yaw, contact + ONTO, lift - 0.1f))) { // nothing to stand on
			return null;
		}
		return possible(player, new Move(Kind.CLIMB, from, yaw, contact, lift, top(player, from, yaw, contact, lift), contact + ONTO));
	}

	/** Up from an edge, or null if there is no room to stand. */
	@Nullable
	public static Move pull(Player player, Hang hang) {
		float lift = (float) (hang.top() - player.getY());
		return possible(player, new Move(Kind.PULL, player.position(), hang.yaw(), 0.02f, lift, lift, 0.02f + ONTO));
	}

	/** How far one can go until something is in the way, or -1. */
	private static float contact(Player player, Vec3 from, float yaw, float reach) {
		for (float far = 0.05f; far <= reach; far += 0.05f) {
			if (!free(player, at(from, yaw, far, STEP + 0.01f))) {
				return far - 0.05f;
			}
		}
		return -1;
	}

	/** How high one has to be to get over it, or -1. */
	private static float lift(Player player, Vec3 from, float yaw, float contact, float highest) {
		for (float lift = STEP + 0.025f; lift <= highest; lift += 0.0625f) {
			if (free(player, at(from, yaw, contact + 0.1f, lift))) {
				return lift;
			}
		}
		return -1;
	}

	/** The highest that is seen of it, a little way in. */
	private static float top(Player player, Vec3 from, float yaw, float contact, float lift) {
		float top = 0;
		for (float in = 0.35f; in < 0.9f; in += 0.1f) {
			Vec3 place = at(from, yaw, contact + in, lift - 0.05f);
			for (BlockPos pos = BlockPos.containing(place); pos.getY() + 1 > from.y; pos = pos.below()) {
				VoxelShape shape = player.level().getBlockState(pos).getShape(player.level(), pos);
				if (!shape.isEmpty()) {
					top = Math.max(top, (float) (pos.getY() + shape.max(Direction.Axis.Y) - from.y));
					break;
				}
			}
		}
		return top <= 0.3f || top > lift ? lift : top;
	}

	@Nullable
	private static Move possible(Player player, Move move) {
		for (int tick = 1; tick <= move.ticks(); tick++) {
			if (!free(player, move.at(tick))) {
				return null;
			}
		}
		return move;
	}

	static boolean free(Player player, Vec3 at) {
		return player.level().noCollision(player, player.getDimensions(Pose.STANDING).makeBoundingBox(at).deflate(1e-3));
	}

	static Vec3 at(Vec3 from, float yaw, double ahead, double up) {
		return from.add(-Mth.sin(yaw * Mth.DEG_TO_RAD) * ahead, up, Mth.cos(yaw * Mth.DEG_TO_RAD) * ahead);
	}

	/** Whether numbers from another computer make sense. */
	boolean sound() {
		return Float.isFinite(yaw) && contact >= 0 && contact <= 2.6f && lift > 0 && lift < 3 && top > 0 && top <= lift && land >= 0 && land <= lift && end > contact && end < 5.1f;
	}

	// ------------------------------------------------------------------ over time

	/** Until one is as high as the obstacle; for climbing, until the hands hold it. */
	public int rise() {
		return kind == Kind.CLIMB ? 4 : kind == Kind.PULL ? 1 : fast ? Math.clamp((int) Math.ceil(contact / 0.36f), 3, 7) : Math.clamp((int) Math.ceil(contact / 0.27f), 4, 8);
	}

	/** For climbing: pulling up. */
	public int pull() {
		return kind == Kind.VAULT ? 0 : Math.round((kind == Kind.PULL ? 8.5f : 6) * lift);
	}

	/** Over it. */
	public int cross() {
		return kind == Kind.VAULT ? (int) Math.ceil((end - contact) / (fast ? 0.29f : 0.2f)) : 6;
	}

	public int ticks() {
		return rise() + pull() + cross() + down();
	}

	/** After vaulting: down, with the hand still on it. */
	public int down() {
		return land < lift ? fast ? FAST_DOWN : DOWN : 0;
	}

	/** Where the feet are. */
	public Vec3 at(float tick) {
		float close = Math.max(0, contact - 0.02f);
		float rise = Mth.clamp(tick / rise(), 0, 1);
		float cross = Mth.clamp((tick - rise() - pull()) / cross(), 0, 1);
		if (kind == Kind.VAULT) {
			float off = Mth.clamp((tick - Math.max(0, rise() - LEAP)) / Math.min(LEAP, rise()), 0, 1); // the steps before that are on the ground
			if (down() > 0 && tick > rise() + cross()) {
				float down = Math.min((tick - rise() - cross()) / down(), 1);
				return at(from, yaw, end + DOWN_AHEAD * down, Mth.lerp(down * down, lift + ABOVE, land));
			}
			return at(from, yaw, close * rise + (end - close) * cross, (lift + ABOVE) * Mth.sin(off * Mth.HALF_PI) + 0.06f * Mth.sin(cross * Mth.PI));
		}
		float pull = (float) Mth.smoothstep(Mth.clamp((tick - rise()) / pull(), 0, 1));
		return at(from, yaw, close * rise + (end - close) * Mth.smoothstep(cross), Mth.lerp(pull, kind == Kind.PULL ? 0 : 0.1f * rise, lift + ABOVE));
	}

	/** How one goes on after it. */
	public Vec3 after() {
		return kind == Kind.VAULT ? at(Vec3.ZERO, yaw, fast ? 0.35 : 0.26, -0.1) : at(Vec3.ZERO, yaw, 0.05, -0.05);
	}

	/** Where a hand is. In vaulting it stays on top of the obstacle and slides along, as far as that goes, until the feet are down. */
	public Vec3 hand(float tick, float toTheRight) {
		if (kind != Kind.VAULT) {
			return edge(toTheRight);
		}
		float near = contact + 0.38f;
		double body = at(tick).subtract(from).horizontalDistance();
		double along = Mth.clamp(body + 0.12, near, Math.max(near, end - 0.38));
		return at(at(from, yaw, along, top), yaw + 90, toTheRight, 0);
	}

	/** On the edge, where a hand takes hold. */
	public Vec3 edge(float toTheRight) {
		Vec3 ahead = at(from, yaw, contact + 0.38f, top);
		return at(ahead, yaw + 90, toTheRight, 0);
	}
}
