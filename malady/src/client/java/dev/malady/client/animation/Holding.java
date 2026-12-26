package dev.malady.client.animation;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.MapCodec;
import dev.malady.Malady;
import dev.malady.client.TreatingClient;
import dev.malady.food.MaladyItems;
import dev.malady.herbs.Herbs;
import dev.malady.injury.Trauma;
import dev.malady.treatment.CareItem;
import dev.malady.treatment.Kept;
import dev.malady.treatment.Medicine;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.numeric.RangeSelectItemModelProperties;
import net.minecraft.client.renderer.item.properties.numeric.RangeSelectItemModelProperty;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;

/** How players hold Malady's items: raised before them, now and then playing with them, and up to the mouth to swallow. The same in first person and for others. */
public final class Holding {
	private static final int RAISE_TICKS = 6;
	/** How far the models are over the palm for others, see tools/item_models.py. */
	private static final float LIFT = 1.5f / 16;
	/** From taking it in the hand to the first time one plays with it, and from one time to the next. */
	private static final int FIRST = 14;
	private static final int EVERY = 190;

	private enum Kind {
		BANDAGE(46, true), RAG(40, false), DISINFECTANT(50, false), TWEEZERS(30, false), SUTURE_KIT(60, false), SPLINT(44, true), BURN_SALVE(24, false),
		SCALPEL(60, false), CLAMP(30, false),
		PAINKILLERS(28, false), ANTIBIOTICS(50, false), WATER(50, false),
		BLOOD_BAG(40, false), COLD_PACK(40, false),
		/** In a leaf: smelled at now and then, unfolded and eaten. */
		REMEDY(46, false);

		/** How long one plays with it. */
		final int ticks;
		final boolean bothHands;

		Kind(int ticks, boolean bothHands) {
			this.ticks = ticks;
			this.bothHands = bothHands;
		}

		/** Nothing is spilled: these are kept upright. */
		boolean vessel() {
			return this == DISINFECTANT || this == BURN_SALVE || this == PAINKILLERS || this == WATER || this == REMEDY;
		}
	}

	private static final Map<Item, Kind> KINDS = Map.ofEntries(Map.entry(MaladyItems.BANDAGE, Kind.BANDAGE), Map.entry(MaladyItems.RAG, Kind.RAG),
			Map.entry(MaladyItems.DIRTY_RAG, Kind.RAG), Map.entry(MaladyItems.DISINFECTANT, Kind.DISINFECTANT), Map.entry(MaladyItems.TWEEZERS, Kind.TWEEZERS),
			Map.entry(MaladyItems.SUTURE_KIT, Kind.SUTURE_KIT), Map.entry(MaladyItems.SCALPEL, Kind.SCALPEL), Map.entry(MaladyItems.CLAMP, Kind.CLAMP), Map.entry(MaladyItems.WATER_FILTER, Kind.SUTURE_KIT), Map.entry(MaladyItems.SPLINT, Kind.SPLINT), Map.entry(MaladyItems.BURN_SALVE, Kind.BURN_SALVE),
			Map.entry(MaladyItems.PAINKILLERS, Kind.PAINKILLERS), Map.entry(MaladyItems.ANTIBIOTICS, Kind.ANTIBIOTICS), Map.entry(MaladyItems.CLEAN_WATER_BOTTLE, Kind.WATER),
			Map.entry(MaladyItems.WATERSKIN, Kind.WATER), Map.entry(MaladyItems.CANTEEN, Kind.WATER), Map.entry(MaladyItems.CLEAN_WATER_BUCKET, Kind.WATER),
			Map.entry(MaladyItems.EMPTY_BLOOD_BAG, Kind.BLOOD_BAG), Map.entry(MaladyItems.BLOOD_BAG, Kind.BLOOD_BAG), Map.entry(MaladyItems.COLD_PACK, Kind.COLD_PACK),
			Map.entry(Herbs.FEVERFEW_PASTE, Kind.REMEDY), Map.entry(Herbs.THYME_PASTE, Kind.REMEDY), Map.entry(Herbs.YARROW_POULTICE, Kind.REMEDY), Map.entry(Herbs.CALENDULA_SALVE, Kind.REMEDY));

	/**
	 * What the hands do at a moment.
	 *
	 * @param hand  moves by this, in blocks as one sees it oneself; x to the side of the hand
	 * @param turn  of the item: x tips its top to the face, y turns it around, z tips it to the other hand
	 * @param throwUp how high the item is over the hand
	 * @param mouth how far the hand is at the mouth, 0 to 1
	 * @param pull  how far the other hand is away, 0 to 1
	 * @param frame of the model
	 */
	private record Move(Vector3f hand, Vector3f turn, float throwUp, float mouth, float pull, int frame, Pill pill) {
	}

	/**
	 * Taking a pill with the other hand.
	 *
	 * @param palm  how far that hand is raised to catch it, 0 to 1
	 * @param mouth how far it is at the mouth, 0 to 1
	 * @param head  how far the head is tipped back, 0 to 1
	 * @param over  how high the pill is over the palm while it falls, 0 to 1
	 * @param seen  whether it is out of the pack and not yet swallowed
	 */
	private record Pill(float palm, float mouth, float head, float over, boolean seen) {
	}

	/** An item in the main hand; to be asked for with {@link #pose}. */
	public record Pose(Kind kind, Move move, float weight, boolean right, boolean both) {
		/** Whether the other hand has to be drawn too. */
		public boolean bothArms() {
			return both || move.pill != null;
		}

		/** What the other hand holds: a pill, or nothing. */
		public ItemStack pill() {
			return move.pill == null || !move.pill.seen ? ItemStack.EMPTY : kind == Kind.PAINKILLERS ? PAINKILLER : ANTIBIOTIC;
		}
	}

	private static final ItemStack PAINKILLER = pill(MaladyItems.PAINKILLERS, "painkiller_pill");
	private static final ItemStack ANTIBIOTIC = pill(MaladyItems.ANTIBIOTICS, "antibiotics_pill");

	private static ItemStack pill(Item item, String look) {
		ItemStack stack = new ItemStack(item);
		stack.set(DataComponents.ITEM_MODEL, Malady.id(look));
		return stack;
	}

	private static final class Held {
		Item item;
		long since;
	}

	public static final RenderStateDataKey<Pose> KEY = RenderStateDataKey.create(() -> "malady holding");
	private static final Map<Player, Held> HELD = new WeakHashMap<>();

	private Holding() {
	}

	public static void register() {
		RangeSelectItemModelProperties.ID_MAPPER.put(Malady.id("frame"), Frame.CODEC);
	}

	/** Once a tick. */
	public static void tick(Minecraft client) {
		if (client.level == null) {
			return;
		}
		for (Player player : client.level.players()) {
			Item item = player.getMainHandItem().getItem();
			Held held = HELD.computeIfAbsent(player, each -> new Held());
			if (held.item != item) {
				held.item = item;
				held.since = client.level.getGameTime();
			}
		}
	}

	/** What a player does with the item in the main hand, or null if it is none of Malady's or the hands do something else. */
	public static Pose pose(Player player, ItemStack stack, float partialTick) {
		Kind kind = KINDS.get(stack.getItem());
		if (kind == null || Trauma.onBack(player) || TreatingClient.pose(player, partialTick) != null) {
			return null;
		}
		Held held = HELD.get(player);
		float ticks = held == null || held.item != stack.getItem() ? 0 : player.level().getGameTime() - held.since + partialTick;
		float use = -1;
		if (player.isUsingItem() && player.getUseItem().is(stack.getItem()) && player.getUsedItemHand() == net.minecraft.world.InteractionHand.MAIN_HAND) {
			int all = stack.getUseDuration(player);
			use = Mth.clamp((all - player.getUseItemRemainingTicks() + partialTick) / all, 0, 1);
		}
		float phase = ticks < FIRST ? 0 : Math.min(1, (ticks - FIRST) % EVERY / kind.ticks);
		boolean both = kind.bothHands && player.getOffhandItem().isEmpty();
		if (use >= 0 && (kind == Kind.BLOOD_BAG || kind == Kind.COLD_PACK)) {
			return new Pose(kind, care(kind, use, CareItem.patient(player) != player), 1, player.getMainArm() == HumanoidArm.RIGHT, false);
		}
		return new Pose(kind, use >= 0 ? kind == Kind.REMEDY ? eat(use) : kind != Kind.WATER && player.getOffhandItem().isEmpty() ? takePill(kind, use) : swallow(kind, use) : play(kind, phase, ticks, both), smooth(0, RAISE_TICKS, ticks), player.getMainArm() == HumanoidArm.RIGHT, both);
	}

	private static float smooth(float from, float to, float at) {
		return (float) Mth.smoothstep(Mth.clamp((at - from) / (to - from), 0, 1));
	}

	private static float wave(float turns) {
		return Mth.sin(turns * Mth.TWO_PI);
	}

	/** @param p how far it is, 0 to 1; both ends are the quiet pose */
	private static Move play(Kind kind, float p, float ticks, boolean both) {
		Vector3f hand = new Vector3f(0, 0.006f * wave(ticks / 70), 0); // breath
		Vector3f turn = new Vector3f();
		float in = smooth(0, 0.25f, p) * (1 - smooth(0.75f, 1, p)); // there, and back at the end
		float throwUp = 0;
		float pull = 0;
		int frame = 0;
		switch (kind) {
			case BANDAGE -> {
				pull = both ? smooth(0, 0.35f, p) * (1 - smooth(0.6f, 1, p)) : 0;
				frame = Math.round(pull * 3);
			}
			case SPLINT -> {
				turn.z = 9 * in * wave(p * 2);
				hand.y += 0.03f * in * wave(p * 2);
			}
			case RAG -> {
				turn.x = 16 * in * wave(p * 3);
				hand.y += 0.04f * in * Math.abs(wave(p * 1.5f));
			}
			case DISINFECTANT, WATER -> { // swirls it
				turn.x = 13 * in * wave(p * 3);
				turn.z = 13 * in * wave(p * 3 + 0.25f);
				hand.y += 0.05f * in;
			}
			case TWEEZERS -> {
				hand.add(-0.06f * in, 0.05f * in, 0);
				float closed = in * wave(p * 3 - 0.25f);
				frame = closed > 0.5f ? 2 : closed > 0 ? 1 : 0;
			}
			case CLAMP -> { // snaps it shut and open
				hand.add(-0.06f * in, 0.05f * in, 0);
				frame = in * wave(p * 3 - 0.25f) > 0 ? 1 : 0;
			}
			case SUTURE_KIT, SCALPEL -> { // looks at it from all sides
				hand.add(-0.06f * in, 0.05f * in, 0);
				turn.y = 360 * smooth(0.1f, 0.9f, p);
			}
			case BURN_SALVE -> { // throws it up and catches it
				throwUp = 1.1f * p * (1 - p);
				turn.x = -360 * smooth(0, 1, p);
				hand.y += p == 0 || p == 1 ? 0 : 0.05f * Mth.cos(p * Mth.TWO_PI) - 0.05f;
			}
			case PAINKILLERS -> { // rattles
				turn.z = 14 * in * wave(p * 5);
				hand.y += 0.025f * in * wave(p * 5 + 0.25f);
			}
			case ANTIBIOTICS -> turn.y = 180 * in;
			case BLOOD_BAG -> turn.z = 10 * in * wave(p * 2); // dangles
			case REMEDY -> { // smells at it
				hand.add(-0.12f * in, 0.09f * in + 0.008f * in * wave(p * 4), 0.1f * in);
				turn.x = 22 * in;
			}
			case COLD_PACK -> { // kneads it
				turn.x = 20 * in * wave(p * 3);
				hand.y += 0.02f * in * wave(p * 3);
			}
		}
		return new Move(hand, turn, throwUp, 0, pull, frame, null);
	}

	/** Holds blood up so that it runs, or an empty bag low; presses a cold pack to the forehead, or to someone else. */
	private static Move care(Kind kind, float u, boolean other) {
		float in = smooth(0, 0.2f, u) * (1 - smooth(0.88f, 1, u));
		Vector3f hand = new Vector3f(other ? -0.12f * in : 0, 0, other ? -0.22f * in : 0);
		Vector3f turn = new Vector3f();
		if (kind == Kind.BLOOD_BAG) {
			hand.y = 0.14f * in;
			turn.z = 5 * in * wave(u * 3);
			return new Move(hand, turn, 0, 0, 0, 0, null);
		}
		turn.x = 15 * in;
		hand.y = (other ? 0.1f : 0.06f) * in + 0.012f * in * wave(u * 3);
		return new Move(hand, turn, 0, other ? 0 : in, 0, 0, null);
	}

	/** Unfolds the leaf, licks up the paste, and crumples what is left. */
	private static Move eat(float u) {
		float opens = smooth(0.04f, 0.16f, u) * (1 - smooth(0.16f, 0.26f, u));
		float mouth = smooth(0.3f, 0.46f, u) * (1 - smooth(0.8f, 0.96f, u));
		float chews = smooth(0.46f, 0.52f, u) * (1 - smooth(0.74f, 0.8f, u));
		Vector3f hand = new Vector3f(-0.05f * opens, 0.03f * opens + 0.012f * chews * wave(u * 14), 0);
		Vector3f turn = new Vector3f(12 * opens + 58 * mouth, 0, 7 * opens * wave(u * 12));
		return new Move(hand, turn, 0, mouth, 0, u < 0.13f ? 0 : u < 0.62f ? 1 : 2, null);
	}

	private static Move swallow(Kind kind, float u) {
		boolean water = kind == Kind.WATER;
		float mouth = smooth(water ? 0.08f : 0.42f, water ? 0.28f : 0.58f, u) * (1 - smooth(0.88f, 1, u));
		Vector3f hand = new Vector3f();
		Vector3f turn = new Vector3f();
		int frame = 0;
		if (water) {
			float drunk = Mth.clamp((u - 0.28f) / 0.6f, 0, 1);
			turn.x = mouth * (62 + 50 * drunk);
			hand.y = 0.012f * mouth * wave(u * 6);
			frame = u < 0.08f ? 0 : 1 + Math.min(3, (int) (drunk * 4));
		} else {
			float shakes = smooth(0, 0.08f, u) * (1 - smooth(0.2f, 0.3f, u));
			if (kind == Kind.PAINKILLERS) {
				turn.z = 16 * shakes * wave(u * 14);
				hand.y = 0.03f * shakes * wave(u * 14 + 0.25f);
				turn.x = 105 * mouth;
				frame = u > 0.3f && u < 0.92f ? 1 : 0;
			} else { // presses one out
				hand.z = -0.05f * shakes;
				turn.y = 25 * shakes;
				turn.x = 40 * mouth;
				frame = u > 0.22f ? 1 : 0;
			}
		}
		return new Move(hand, turn, 0, mouth, 0, frame, null);
	}

	/** Shakes one out into the other hand, or presses it out; and that hand takes it to the mouth. */
	private static Move takePill(Kind kind, float u) {
		boolean jar = kind == Kind.PAINKILLERS;
		float palm = smooth(0.02f, 0.16f, u) * (1 - smooth(0.88f, 1, u));
		float mouth = smooth(0.5f, 0.64f, u) * (1 - smooth(0.76f, 0.9f, u));
		float head = smooth(0.62f, 0.72f, u) * (1 - smooth(0.82f, 0.96f, u));
		float give = smooth(0.17f, 0.28f, u) * (1 - smooth(0.42f, 0.54f, u));
		Vector3f hand = new Vector3f(-0.21f * give, 0, 0);
		Vector3f turn = new Vector3f();
		if (jar) {
			float shakes = smooth(0, 0.04f, u) * (1 - smooth(0.12f, 0.18f, u));
			float knock = u > 0.27f && u < 0.42f ? 0.015f * wave(u * 14) : 0; // until one comes
			turn.z = 16 * shakes * wave(u * 14) + 118 * give;
			hand.y = 0.03f * shakes * wave(u * 14 + 0.25f) + 0.15f * give + knock;
		} else {
			turn.y = 20 * give;
			hand.z = 0.04f * give;
			hand.y = -0.03f * give * (u > 0.29f && u < 0.36f ? 1 : 0); // it gives way
		}
		float over = jar ? 1 - Mth.clamp((u - 0.32f) / 0.06f, 0, 1) : 0;
		int frame = jar ? u > 0.15f && u < 0.92f ? 1 : 0 : u > 0.32f ? 1 : 0;
		return new Move(hand, turn, 0, 0, 0, frame, new Pill(palm, mouth, head, over * over, u > 0.32f && u < 0.68f));
	}

	private static Quaternionf turn(Vector3f degrees, boolean right) {
		float side = right ? 1 : -1;
		return new Quaternionf().rotateZ(side * degrees.z * Mth.DEG_TO_RAD).rotateX(degrees.x * Mth.DEG_TO_RAD).rotateY(side * degrees.y * Mth.DEG_TO_RAD);
	}

	/** Held with both hands, a splint lies across, and the strip of a bandage has to go to the other hand. */
	private static void lay(PoseStack poses, Pose pose) {
		if (pose.kind == Kind.SPLINT && pose.both) {
			poses.mulPose(new Quaternionf().rotateZ(Mth.HALF_PI));
		} else if (pose.kind == Kind.BANDAGE && !pose.right) {
			poses.mulPose(new Quaternionf().rotateZ(Mth.PI));
		}
	}

	// ---------------------------------------------------------------- first person

	private static final Quaternionf BEFORE = FirstPersonArm.turn(-0.3f, 0.32f, -0.85f, 40);
	private static final Quaternionf TO_MOUTH = FirstPersonArm.turn(-0.75f, 0.5f, -0.1f, 40);
	private static final Quaternionf INWARD = FirstPersonArm.turn(-0.42f, 0.25f, -0.85f, 40);

	/** Where the hand is, x to the side of the arm. */
	private static Vector3f hand(Pose pose, boolean main, float equip, float swing) {
		Move move = pose.move;
		Vector3f hand = pose.both ? new Vector3f(pose.kind == Kind.SPLINT ? 0.27f : 0.16f, -0.36f, -0.78f) : new Vector3f(0.4f, -0.34f, -0.78f);
		if (pose.both && pose.kind == Kind.BANDAGE && !main) {
			hand.add(0.02f + 0.24f * move.pull, 0.02f, 0);
		}
		Pill pill = move.pill;
		if (pill != null && !main) {
			hand.set(pose.kind == Kind.PAINKILLERS ? 0.12f : 0.06f, -0.36f, -0.74f).lerp(new Vector3f(0.04f, -0.2f, -0.48f), pill.mouth);
			return hand.add(0, -0.6f * (1 - pill.palm) - 0.7f * equip, 0);
		}
		if (main) {
			hand.lerp(new Vector3f(0.05f, -0.27f, -0.5f), move.mouth);
		}
		float root = Mth.sqrt(swing);
		hand.add(move.hand).add(0, -0.7f * equip, 0);
		return hand.add(-0.2f * Mth.sin(root * Mth.PI), 0.1f * Mth.sin(root * Mth.TWO_PI), -0.2f * Mth.sin(swing * Mth.PI));
	}

	/** Moves the arm that Minecraft is about to draw. */
	public static void placeArm(PoseStack poses, Pose pose, boolean main, float equip, float swing) {
		Quaternionf turn = pose.both ? INWARD : !main ? INWARD.slerp(TO_MOUTH, pose.move.pill.mouth, new Quaternionf())
				: BEFORE.slerp(TO_MOUTH, pose.move.mouth, new Quaternionf());
		FirstPersonArm.place(poses, hand(pose, main, equip, swing), turn, main == pose.right);
	}

	/** Moves the item that is about to be drawn without a transformation of its own. */
	public static void placeItem(PoseStack poses, Pose pose, float equip, float swing) {
		Vector3f hand = hand(pose, true, equip, swing);
		float side = pose.right ? 1 : -1;
		boolean across = pose.both && pose.kind == Kind.SPLINT;
		poses.translate(across ? 0 : side * (hand.x - 0.06f), hand.y + (across ? 0.07f : 0.09f) + pose.move.throwUp, hand.z - 0.03f);
		poses.mulPose(turn(pose.move.turn, pose.right));
		poses.mulPose(new Quaternionf().rotateY(side * (across ? 0 : pose.both ? -6 : -18) * Mth.DEG_TO_RAD).rotateX(8 * Mth.DEG_TO_RAD));
		float scale = across ? 0.36f : 0.3f;
		poses.translate(0, across ? 0 : 0.06f, 0);
		lay(poses, pose);
		poses.scale(scale, scale, scale);
	}

	/** Moves the pill in the other hand. */
	public static void placePill(PoseStack poses, Pose pose, float equip) {
		Vector3f hand = hand(pose, false, equip, 0);
		float side = pose.right ? -1 : 1;
		Pill pill = pose.move.pill;
		poses.translate(side * (hand.x - 0.03f), hand.y + 0.125f - 0.06f * pill.mouth + 0.1f * pill.over, hand.z + 0.04f);
		poses.mulPose(new Quaternionf().rotateY(0.6f * side).rotateZ(2.5f * pill.over));
		poses.scale(0.09f, 0.09f, 0.09f);
	}

	// ---------------------------------------------------------------- as others see it

	/** Raises the arms of a player. The places are in pixels from the shoulder. */
	public static void hold(HumanoidModel<?> model, Pose pose, float weight) {
		Move move = pose.move;
		int side = pose.right ? -1 : 1;
		ModelPart arm = pose.right ? model.rightArm : model.leftArm;
		ModelPart other = pose.right ? model.leftArm : model.rightArm;
		float up = -20 * move.hand.y;
		Vector3f hand = pose.both ? new Vector3f(-side * (pose.kind == Kind.SPLINT ? 1.8f : 2.5f), 5 + up, -8) : new Vector3f(-side * (1 - 8 * move.hand.x), 6.5f + up, -7.5f);
		if (move.mouth > 0) {
			model.head.xRot -= 0.3f * move.mouth * weight;
			Vector3f mouth = new Vector3f(model.head.x + side * 1.5f, model.head.y + 0.5f, model.head.z - 7.5f).sub(arm.x, arm.y, arm.z);
			hand.lerp(mouth, move.mouth);
		}
		Pill pill = move.pill;
		if (pill != null) {
			model.head.xRot += (0.15f * (pill.palm - pill.head) - 0.4f * pill.head) * weight; // looks at it, then swallows
			Vector3f palm = new Vector3f(side * 4, pose.kind == Kind.PAINKILLERS ? 7 : 5.5f, -8);
			palm.lerp(new Vector3f(model.head.x - side, model.head.y + 0.5f, model.head.z - 6).sub(other.x, other.y, other.z), pill.mouth);
			Reaching.aim(other, palm.add(other.x, other.y, other.z), weight * pill.palm);
		}
		if (pose.both) {
			Vector3f free = pose.kind == Kind.SPLINT ? new Vector3f(side * 1.8f, 5 - up, -8) : new Vector3f(side * (3 - 2 * move.pull), 5, -8);
			Reaching.aim(other, free.add(other.x, other.y, other.z), weight);
		}
		Reaching.aim(arm, hand.add(arm.x, arm.y, arm.z), weight);
	}

	/** Moves an item in the palm of an arm; there y is ahead of the arm. */
	public static void moveItem(PoseStack poses, Pose pose, ModelPart arm) {
		float upright = (90 + arm.xRot * Mth.RAD_TO_DEG) * (pose.kind.vessel() || pose.both ? 1 : 0.6f) * (1 - pose.move.mouth);
		float side = pose.right ? 1 : -1;
		if (pose.both) { // turned back to the front
			poses.mulPose(new Quaternionf().rotateY(arm.yRot));
		}
		poses.mulPose(new Quaternionf().rotateX(upright * pose.weight * Mth.DEG_TO_RAD));
		if (pose.both && pose.kind == Kind.SPLINT) {
			poses.translate(-side * 0.2f * pose.weight, 0, 0);
		}
		poses.translate(0, pose.move.throwUp, 0);
		poses.mulPose(turn(pose.move.turn, pose.right));
		if (pose.kind == Kind.SPLINT && pose.both) {
			poses.translate(LIFT, LIFT, 0); // around the hand, not the middle of the model
		}
		lay(poses, pose);
		if (pose.kind == Kind.BANDAGE && !pose.right) {
			poses.translate(0, -2 * LIFT, 0);
		}
	}

	// ---------------------------------------------------------------- at a wound

	/** Whether it is long and thin, and the hand has to stay behind it so that it is seen. */
	public static boolean instrument(ItemStack stack) {
		Kind kind = KINDS.get(stack.getItem());
		return kind == Kind.SCALPEL || kind == Kind.CLAMP;
	}

	/** Bottles pour, and points go to the wound. */
	public static Quaternionf atWork(ItemStack stack, boolean right) {
		Kind kind = KINDS.get(stack.getItem());
		float side = right ? 1 : -1;
		return kind == null ? new Quaternionf() : switch (kind) {
			case DISINFECTANT, WATER -> new Quaternionf().rotateZ(side * 1.9f);
			case TWEEZERS, SUTURE_KIT -> new Quaternionf().rotateX(-1.7f);
			case SCALPEL, CLAMP -> new Quaternionf().rotateZ(side * 0.75f).rotateX(-1.05f);
			case BURN_SALVE, REMEDY -> new Quaternionf().rotateX(0.5f);
			default -> new Quaternionf();
		};
	}

	private static int frame(ItemStack stack, ItemOwner owner) {
		Kind kind = KINDS.get(stack.getItem());
		Minecraft client = Minecraft.getInstance();
		if (kind == Kind.COLD_PACK) {
			return client.level != null && Kept.left(stack, client.level.getGameTime()) > 0 ? 1 : 0;
		}
		int gone = kind == Kind.ANTIBIOTICS ? Medicine.PILLS - Medicine.left(stack) : 0;
		if (kind == null || owner == null || !(owner.asLivingEntity() instanceof Player player)) {
			return gone;
		}
		float partialTick = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
		TreatingClient.Pose tending = TreatingClient.pose(player, partialTick);
		if (tending != null) {
			if (tending.item() != stack) {
				return 0;
			}
			return switch (kind) {
				case BANDAGE, DISINFECTANT, SUTURE_KIT, BURN_SALVE, WATER, REMEDY -> 1;
				case CLAMP -> tending.work() == null || tending.work().off() < 0.5f ? 1 : 0;
				case TWEEZERS -> tending.work() == null ? 1 : tending.work().off() < 0.5f ? 2 : 0;
				default -> 0;
			};
		}
		Pose pose = stack == player.getMainHandItem() ? pose(player, stack, partialTick) : null;
		return gone + (pose == null ? 0 : pose.move.frame);
	}

	/** For the item models: which of them is seen, see tools/item_models.py. */
	private record Frame() implements RangeSelectItemModelProperty {
		static final MapCodec<Frame> CODEC = MapCodec.unit(new Frame());

		@Override
		public float get(ItemStack stack, ClientLevel level, ItemOwner owner, int seed) {
			return frame(stack, owner);
		}

		@Override
		public MapCodec<Frame> type() {
			return CODEC;
		}
	}
}
