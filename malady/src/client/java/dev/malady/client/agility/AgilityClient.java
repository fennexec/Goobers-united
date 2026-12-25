package dev.malady.client.agility;

import com.mojang.blaze3d.platform.InputConstants;
import dev.malady.agility.Agility;
import dev.malady.agility.BargePayload;
import dev.malady.agility.CrawlPayload;
import dev.malady.agility.Doors;
import dev.malady.agility.Hang;
import dev.malady.agility.HangPayload;
import dev.malady.agility.Move;
import dev.malady.agility.Pace;
import dev.malady.agility.MovePayload;
import dev.malady.agility.SlidePayload;
import dev.malady.client.TreatingClient;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** Vaulting, climbing and crawling on the client: moves its own player, and knows how everyone moves. */
public final class AgilityClient {
	private static final KeyMapping KEY = new KeyMapping("key.malady.crawl", InputConstants.KEY_Z, TreatingClient.CATEGORY);
	private static final KeyMapping HOLD = new KeyMapping("key.malady.hold", InputConstants.KEY_RETURN, TreatingClient.CATEGORY);
	/** Ticks in which an edge is still caught after the key was only pressed. */
	private static final int PRESSED = 14;
	/** Whoever falls faster tears themselves off. */
	private static final float TOO_FAST = -0.9f;
	/** Ticks to turn around in. */
	private static final float TURN = 6;
	/** Players are seen where they were about so many ticks ago. */
	private static final float SEEN_LATE = 2;
	/** Ticks in which one falls back into the normal pose. */
	private static final float FADE = 4;
	/** Whoever has just run into it still has the speed. */
	private static final int REMEMBER_RUNNING = 5;

	/**
	 * How a player goes over something.
	 *
	 * @param weight against the normal pose, 0 to 1
	 * @param right  whether the main hand is the right one
	 */
	public record Over(Move move, float ticks, float weight, boolean right) {
	}

	/**
	 * How a player crawls.
	 *
	 * @param weight how far they are down, 0 to 1
	 * @param phase  of the two strokes, 1 is both
	 * @param moves  0 to 1
	 */
	public record Crawl(float weight, float phase, float moves) {
	}

	public static final RenderStateDataKey<AgilityPose.Hold> OVER = RenderStateDataKey.create(() -> "malady over");
	public static final RenderStateDataKey<Crawl> CRAWL = RenderStateDataKey.create(() -> "malady crawl");

	private static Move move;
	private static int ticks;
	private static boolean moving;
	private static int running;
	private static int sprinting;
	/** After going over something, the key has to be let go before one jumps again. */
	private static boolean held;
	private static Hang hang;
	/** What others would see of it. */
	private static Agility.Hanging ownHanging;
	private static int pressed;
	/** After letting go, the key has to be pressed again. */
	private static boolean mayCatch = true;
	/** Whether the key was let go since the edge was caught: one jumps at it with both of them down. */
	private static boolean mayPull;
	private static boolean mayLeap;
	/** Since jumping off, or -1. */
	private static int leap = -1;
	private static float turn;
	private static float turned;
	/** A slide out of a sprint and out of a jog: blocks in the first tick, and how much of it is left in the next. */
	private static final float FAST = 0.46f;
	private static final float FAST_KEEPS = 0.925f;
	private static final float SLOW = 0.33f;
	private static final float SLOW_KEEPS = 0.9f;
	/** Ticks before landing in which one may already ask for a slide. */
	private static final int EARLY = 8;
	private static boolean sneakBefore;
	/** The door one runs through, for some ticks. */
	private static BlockPos aside;
	private static int asideTicks;
	private static int asked;
	private static boolean askedFast;
	private static int slideRest;
	private static int slideTicks;
	private static float slideSpeed;
	private static float slideYaw;
	/** Who was last seen crawling, not swimming. */
	private static final Set<Player> CRAWLED = Collections.newSetFromMap(new WeakHashMap<>());

	private AgilityClient() {
	}

	public static void register() {
		KeyBindingHelper.registerKeyBinding(KEY);
		KeyBindingHelper.registerKeyBinding(HOLD);
		Keys.register();
		ClientTickEvents.END_CLIENT_TICK.register(AgilityClient::tick);
	}

	private static void tick(Minecraft client) {
		if (client.level == null || client.player == null) {
			move = null;
			moving = false;
			hang = null;
			ownHanging = null;
			leap = -1;
			Hanging.clear();
			Running.clear();
			CRAWLED.clear();
			DoorSwings.clear();
			return;
		}
		if (client.isPaused()) {
			return;
		}
		while (KEY.consumeClick()) {
			if (!moving && hang == null) {
				ClientPlayNetworking.send(new CrawlPayload(!Agility.crawls(client.player)));
			}
		}
		pressed = Math.max(0, pressed - 1);
		while (HOLD.consumeClick()) {
			pressed = PRESSED;
		}
		mayCatch |= !HOLD.isDown();
		if (leap >= 0 && ++leap > 12) {
			leap = -1;
			ownHanging = hang == null ? null : ownHanging;
		}
		Hanging.tick(client.level);
		Running.tick(client.level);
		HandSwing.tick(client.player);
		DoorSwings.tick(client);
		Doors.tick(client.player);
		var keys = client.player.input.keyPresses;
		sneakBefore = keys.shift();
		slideRest = Math.max(0, slideRest - 1);
		sprinting = Pace.sprints(client.player) ? REMEMBER_RUNNING : Math.max(0, sprinting - 1);
		running = client.player.isSprinting() ? REMEMBER_RUNNING : Math.max(0, running - 1);
		held &= client.player.input.keyPresses.jump();
		if (move != null && ++ticks > move.ticks() + FADE) {
			move = null;
		}
		for (Player player : client.level.players()) {
			if (Running.slid(player)) {
				CRAWLED.remove(player);
			} else if (player.isVisuallyCrawling()) {
				CRAWLED.add(player);
			} else if (player.isVisuallySwimming() || player.getSwimAmount(1) == 0) {
				CRAWLED.remove(player);
			}
		}
	}

	// ------------------------------------------------------------------ one's own player

	/** Instead of a jump. True if it is none. */
	public static boolean jump(LocalPlayer player) {
		if (Agility.crawls(player)) {
			ClientPlayNetworking.send(new CrawlPayload(false));
			return true;
		}
		if (moving || held) {
			return true;
		}
		if (Agility.sliding(player) != null) { // jumps out of it, if there is room to stand
			if (!player.level().noCollision(player, player.getDimensions(net.minecraft.world.entity.Pose.STANDING).makeBoundingBox(player.position()).deflate(1e-3))) {
				return true;
			}
			endSlide(player);
			return false;
		}
		if (!player.input.hasForwardImpulse() || !player.onGround()) {
			return false;
		}
		Move found = Move.find(player, running > 0, sprinting > 0);
		if (found == null) {
			return false;
		}
		if (!Agility.able(player, found.kind())) {
			if (found.kind() == Move.Kind.CLIMB && !player.getAbilities().invulnerable) {
				player.displayClientMessage(Component.translatable(Agility.armsTooBad(player) ? "malady.climb.arm" : "malady.climb.tired"), true);
			}
			return false;
		}
		move = found;
		ticks = 0;
		moving = true;
		held = true;
		ClientPlayNetworking.send(new MovePayload(found));
		return true;
	}

	/** Instead of walking, as long as it takes. True if it did. */
	public static boolean travel(LocalPlayer player) {
		Pace.update(player, player.input.keyPresses.sprint());
		if (Agility.sliding(player) != null) {
			return slide(player);
		}
		if (!moving) {
			if (hang(player) || startSlide(player) && slide(player)) {
				return true;
			}
			barge(player);
			return false;
		}
		if (move == null || !player.isAlive() || player.isPassenger() || player.getAbilities().flying || player.position().distanceToSqr(move.at(ticks)) > 0.1) { // pushed or teleported away
			moving = false;
			return false;
		}
		Vec3 to = move.at(ticks + 1);
		player.setDeltaMovement(to.subtract(player.position()));
		player.move(MoverType.SELF, player.getDeltaMovement());
		player.resetFallDistance();
		if (ticks + 1 >= move.ticks()) {
			moving = false;
			player.setDeltaMovement(move.after());
			player.setSprinting(move.kind() == Move.Kind.VAULT && player.input.hasForwardImpulse() && Keys.faster(player));
		}
		return true;
	}

	/** Runs through closed doors, and a little to the side if the open leaf would be in the way. */
	private static void barge(LocalPlayer player) {
		Vec3 way = player.getDeltaMovement().multiply(1, 0, 1);
		if (player.input.hasForwardImpulse() && way.length() > 0.12) {
			var doors = Doors.ahead(player, way.scale(2));
			for (BlockPos door : doors) {
				ClientPlayNetworking.send(new BargePayload(door)); // before the steps that lead through it
				Doors.burst(player, door);
			}
			if (!doors.isEmpty()) {
				aside = doors.size() == 1 ? doors.getFirst() : null;
				asideTicks = 5;
			}
		}
		if (aside == null || asideTicks-- <= 0) {
			aside = null;
			return;
		}
		BlockState door = player.level().getBlockState(aside);
		if (!(door.getBlock() instanceof DoorBlock) || !door.getValue(DoorBlock.OPEN)) {
			aside = null;
			return;
		}
		var leaf = door.getShape(player.level(), aside).bounds();
		boolean alongX = door.getValue(DoorBlock.FACING).getAxis() == Direction.Axis.Z;
		double from = alongX ? leaf.minX : leaf.minZ;
		double to = alongX ? leaf.maxX : leaf.maxZ;
		double half = player.getBbWidth() / 2 + 0.01;
		double at = alongX ? player.getX() - aside.getX() : player.getZ() - aside.getZ();
		double free = from < 0.1 ? Mth.clamp(at, to + half, 1 - half) : Mth.clamp(at, half, from - half);
		double step = Mth.clamp(free - at, -0.12, 0.12);
		if (step != 0) {
			player.move(MoverType.SELF, alongX ? new Vec3(step, 0, 0) : new Vec3(0, 0, step));
		}
	}

	/** Sneaking while running is sliding. It can be asked for shortly before landing. */
	private static boolean startSlide(LocalPlayer player) {
		var keys = player.input.keyPresses;
		asked = Math.max(0, asked - 1);
		if (keys.shift() && !sneakBefore) {
			askedFast = sprinting > 0;
			asked = keys.forward() && running > 0 ? EARLY : 0;
		}
		if (asked == 0 || slideRest > 0 || !player.onGround() || !Agility.canSlide(player)) {
			return false;
		}
		asked = 0;
		slideTicks = 0;
		slideSpeed = askedFast ? FAST : SLOW;
		slideYaw = player.getYRot();
		Agility.setSliding(player, new Agility.Sliding(slideYaw, askedFast, player.level().getGameTime()));
		ClientPlayNetworking.send(new SlidePayload(true, slideYaw, askedFast));
		return true;
	}

	private static void endSlide(LocalPlayer player) {
		Agility.setSliding(player, null);
		ClientPlayNetworking.send(new SlidePayload(false, slideYaw, askedFast));
		slideRest = 12;
		if (Keys.faster(player) && player.input.hasForwardImpulse() && !player.input.keyPresses.shift()) {
			player.setSprinting(true);
		}
	}

	private static boolean slide(LocalPlayer player) {
		if (!player.isAlive() || player.isInWater() || player.isPassenger() || player.getAbilities().flying || Agility.crawls(player) || player.input.keyPresses.backward() || slideTicks++ > Agility.SLIDE_TICKS) {
			endSlide(player);
			return false;
		}
		slideYaw = Mth.approachDegrees(slideYaw, player.getYRot(), 1.2f); // one can only lean a little
		Vec3 before = player.position();
		double down = (player.onGround() ? 0 : player.getDeltaMovement().y) - 0.08;
		player.setDeltaMovement(-Mth.sin(slideYaw * Mth.DEG_TO_RAD) * slideSpeed, down, Mth.cos(slideYaw * Mth.DEG_TO_RAD) * slideSpeed);
		player.move(MoverType.SELF, player.getDeltaMovement());
		float ice = player.level().getBlockState(player.getOnPos()).getBlock().getFriction() - 0.6f;
		slideSpeed *= Math.min(0.99f, (askedFast ? FAST_KEEPS : SLOW_KEEPS) + 0.2f * Math.max(0, ice));
		boolean held = player.position().subtract(before).horizontalDistance() < 0.5 * player.getDeltaMovement().horizontalDistance(); // by an edge: the rest of the speed must not go over it
		if (slideSpeed < 0.09f || player.horizontalCollision || held) {
			endSlide(player);
			if (held) {
				player.setDeltaMovement(0, player.getDeltaMovement().y, 0);
			}
		}
		return true;
	}

	/** Holds on, or takes hold if there is an edge. True if it does. */
	private static boolean hang(LocalPlayer player) {
		if (hang == null) {
			if (player.onGround() || pressed == 0 && !(HOLD.isDown() && mayCatch) || player.getDeltaMovement().y < TOO_FAST || leap >= 0 && leap < 5 || !Agility.canHang(player, false)) {
				return false;
			}
			hang = Hang.find(player);
			if (hang == null) {
				return false;
			}
			pressed = 0;
			mayPull = false;
			mayLeap = false;
			leap = -1;
			ownHanging = new Agility.Hanging(hang.yaw(), hang.top(), false, 0);
			player.setSprinting(false);
			ClientPlayNetworking.send(new HangPayload(HangPayload.Action.CATCH, hang.yaw(), hang.top()));
		}
		var keys = player.input.keyPresses;
		mayPull |= !keys.forward();
		mayLeap |= !keys.jump();
		if (keys.backward() || !Agility.canHang(player, true) || player.position().distanceToSqr(hang.feet()) > 1.5 || hang.along(player, 0) == null) { // the edge may be gone
			letGo(HangPayload.Action.DROP);
			return false;
		}
		if (keys.jump() && mayLeap) {
			boolean able = Agility.canLeap(player);
			float back = hang.yaw() + 180;
			letGo(able ? HangPayload.Action.LEAP : HangPayload.Action.DROP);
			if (able) {
				leap = 0;
				turned = 0;
				turn = Mth.wrapDegrees(back - player.getYRot());
				player.setDeltaMovement(-Mth.sin(back * Mth.DEG_TO_RAD) * 0.36, 0.42, Mth.cos(back * Mth.DEG_TO_RAD) * 0.36);
			}
			return false;
		}
		boolean there = player.position().distanceToSqr(hang.feet()) < 0.003;
		if (keys.forward() && mayPull && there) {
			mayPull = false;
			Move up = Move.pull(player, hang);
			if (up == null || !Agility.able(player, Move.Kind.PULL)) {
				player.displayClientMessage(Component.translatable(up == null ? "malady.hang.room" : "malady.climb.tired"), true);
			} else {
				move = up;
				ticks = 0;
				moving = true;
				hang = null;
				ownHanging = null;
				mayCatch = false;
				ClientPlayNetworking.send(new MovePayload(up));
				return travel(player);
			}
		}
		if (keys.left() != keys.right()) {
			Hang further = hang.along(player, keys.right() ? Agility.ALONG : -Agility.ALONG);
			hang = further == null ? hang : further;
		}
		Vec3 way = hang.feet().subtract(player.position());
		player.setDeltaMovement(way.length() > 0.3 ? way.normalize().scale(0.3) : way);
		player.move(MoverType.SELF, player.getDeltaMovement());
		player.setDeltaMovement(Vec3.ZERO);
		player.resetFallDistance();
		return true;
	}

	private static void letGo(HangPayload.Action how) {
		ClientPlayNetworking.send(new HangPayload(how, hang.yaw(), hang.top()));
		ownHanging = how == HangPayload.Action.LEAP ? new Agility.Hanging(hang.yaw(), hang.top(), true, 0) : null;
		hang = null;
		mayCatch = false;
	}

	/** Called for every picture: turns around while jumping off. */
	public static void turnAround(LocalPlayer player, float partialTick) {
		if (leap < 0) {
			return;
		}
		float now = (float) Mth.smoothstep(Mth.clamp((leap + partialTick) / TURN, 0, 1));
		if (now > turned) {
			float by = (now - turned) * turn;
			player.setYRot(player.getYRot() + by);
			player.yRotO += by;
			turned = now;
		}
	}

	static Agility.Hanging ownHanging() {
		return ownHanging;
	}

	/** Whether both hands are needed to hold on. */
	public static boolean handsHold() {
		return hang != null || moving && move != null && move.kind() != Move.Kind.VAULT;
	}

	// ------------------------------------------------------------------ how it looks

	/** Null if a player goes over nothing. */
	public static Over over(Player player, float partialTick) {
		Move way;
		float time;
		if (player == Minecraft.getInstance().player) {
			way = move;
			time = ticks - 1 + partialTick;
		} else {
			Agility.Doing doing = Agility.of(player);
			way = doing == null ? null : doing.move();
			time = doing == null ? 0 : player.level().getGameTime() - doing.since() + partialTick - SEEN_LATE;
		}
		if (way == null || time <= 0 || time >= way.ticks() + FADE) {
			return null;
		}
		float weight = Math.min(time / 2.5f, (way.ticks() + FADE - time) / FADE);
		return new Over(way, Math.min(time, way.ticks()), (float) Mth.smoothstep(Mth.clamp(weight, 0, 1)), player.getMainArm() == HumanoidArm.RIGHT);
	}

	/** Null if a player does not crawl. */
	public static Crawl crawl(Player player, float partialTick) {
		float down = player.getSwimAmount(partialTick);
		if (down == 0 || !CRAWLED.contains(player)) {
			return null;
		}
		float moves = Mth.clamp(player.walkAnimation.speed(partialTick) * 5, 0, 1);
		Running.Pose after = Running.of(player, partialTick); // a slide
		return new Crawl((float) Mth.smoothstep(down) * (after == null ? 1 : 1 - after.slide()), Mth.positiveModulo(player.walkAnimation.position(partialTick) * 0.23f, 1), moves);
	}
}
