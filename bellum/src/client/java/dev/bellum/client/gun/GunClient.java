package dev.bellum.client.gun;

import com.mojang.blaze3d.platform.InputConstants;
import dev.bellum.Bellum;
import dev.bellum.bench.Bench;
import dev.bellum.client.effect.Effects;
import dev.bellum.gun.Aiming;
import dev.bellum.gun.BellumSounds;
import dev.bellum.gun.Cartridge;
import dev.bellum.gun.Grip;
import dev.bellum.gun.Dirt;
import dev.bellum.gun.GunItem;
import dev.bellum.gun.GunState;
import dev.bellum.gun.Handling;
import dev.bellum.gun.Jam;
import dev.bellum.gun.MagazineItem;
import dev.bellum.net.AimC2S;
import dev.bellum.net.FireC2S;
import dev.bellum.net.HandlingC2S;
import dev.malady.api.Health;
import dev.malady.client.api.Hands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;

/** One's own gun: keys, aiming, and how steadily it is held. */
public final class GunClient {
	/** Blocks within which those near the aim matter. */
	private static final double SEEN = 160;
	private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Bellum.id("bellum"));
	private static final KeyMapping RELOAD = new KeyMapping("key.bellum.reload", InputConstants.KEY_R, CATEGORY);
	private static final KeyMapping CHECK = new KeyMapping("key.bellum.check", InputConstants.KEY_N, CATEGORY);
	private static final KeyMapping SAFETY = new KeyMapping("key.bellum.safety", InputConstants.KEY_Y, CATEGORY);
	/** Holding the reload key for so long pulls the slide. */
	private static final int HOLDS = 7;
	private static final int CHECKED = 38;
	private static final float AIMS_PER_TICK = 0.17f;

	private static int held;
	private static boolean opensSomething;
	private static boolean told;
	private static int ready;
	private static int cooldown;
	private static int slot = -1;
	private static ItemStack gun = ItemStack.EMPTY;
	private static float aim;
	private static float aimBefore;
	private static float low;
	private static float lowBefore;
	private static float prone;
	private static float proneBefore;
	/** How far the other hand hangs down, as it is hurt too badly. */
	private static float drops;
	private static float dropsBefore;
	private static float shakes;
	private static float shakesBefore;

	private GunClient() {
	}

	public static void register() {
		Hands.keep((player, arm) -> holds(player) && arm == player.getMainArm()); // crawls with the gun in its hand
		KeyBindingHelper.registerKeyBinding(RELOAD);
		KeyBindingHelper.registerKeyBinding(CHECK);
		KeyBindingHelper.registerKeyBinding(SAFETY);
		ClientTickEvents.END_CLIENT_TICK.register(GunClient::tick);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(HandlingClient::clear));
		ClientPreAttackCallback.EVENT.register((client, player, clicks) -> {
			if (!holds(player)) {
				return false;
			}
			if (clicks > 0 && !player.isSpectator()) {
				pullTrigger(player);
			}
			return true;
		});
		HudElementRegistry.replaceElement(VanillaHudElements.CROSSHAIR, crosshair -> (graphics, delta) -> {
			Player player = Minecraft.getInstance().player;
			if (player == null || !holds(player)) {
				crosshair.render(graphics, delta);
			}
		});
	}

	public static boolean holds(Player player) {
		return player.getMainHandItem().getItem() instanceof GunItem;
	}

	/** Whether the arm of the trigger finger is free. */
	static boolean free(Player player, float partialTick) {
		return !Hands.busy(player, player.getMainArm(), partialTick);
	}

	static HumanoidArm other(Player player) {
		return player.getMainArm().getOpposite();
	}

	/** Whether the use key does with a gun in the hand what it always does: opens doors and chests, but not while aiming. */
	public static boolean opens(Minecraft client) {
		if (aim > 0.1f || client.level == null || !(client.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK || client.player.isShiftKeyDown()) {
			return false;
		}
		BlockState state = client.level.getBlockState(hit.getBlockPos());
		var block = state.getBlock();
		opensSomething = state.getMenuProvider(client.level, hit.getBlockPos()) != null || block instanceof DoorBlock || block instanceof TrapDoorBlock || block instanceof FenceGateBlock || block instanceof ButtonBlock
				|| block instanceof LeverBlock || block instanceof BedBlock || block instanceof Bench;
		return opensSomething;
	}

	private static void tick(Minecraft client) {
		LocalPlayer player = client.player;
		Effects.tick(client);
		HandlingClient.tick();
		if (player == null || client.isPaused()) {
			return;
		}
		aimBefore = aim;
		lowBefore = low;
		shakesBefore = shakes;
		dropsBefore = drops;
		cooldown = Math.max(0, cooldown - 1);
		ready = Math.max(0, ready - 1);
		ItemStack now = player.getMainHandItem();
		boolean holds = holds(player);
		if (holds && (player.getInventory().getSelectedSlot() != slot || now.getItem() != gun.getItem())) {
			HandlingClient.begin(player, Handling.DRAW, Grip.pace(player)); // only seen, nothing waits for it
			aim = 0;
		}
		slot = player.getInventory().getSelectedSlot();
		gun = now;
		if (!client.options.keyUse.isDown()) {
			opensSomething = false;
		}
		HandlingClient.Now doing = holds ? HandlingClient.now(player, 0) : null;
		boolean able = holds && client.screen == null && !player.isSpectator() && free(player, 1);
		boolean aims = able && client.options.keyUse.isDown() && !opensSomething && (doing == null || doing.handling() == Handling.SAFETY || doing.handling() == Handling.DRAW && doing.ticks() > 5);
		if (aims) {
			ready = 10;
		}
		if ((aims || ready > 0) && player.isSprinting()) {
			player.setSprinting(false);
		}
		aim = Mth.approach(aim, aims ? 1 : 0, AIMS_PER_TICK);
		if (aims != told) {
			told = aims;
			ClientPlayNetworking.send(new AimC2S(aims));
		}
		Hands.Gait gait = Hands.gait(player, 1);
		proneBefore = prone;
		prone = Mth.approach(prone, player.isVisuallyCrawling() ? 1 : 0, 0.15f);
		low = Mth.approach(low, !holds || ready > 0 ? 0 : gait.run() * (0.6f + 0.4f * gait.sprint()), 0.17f);
		shakes += (holds ? shaking(player) - shakes : -shakes) * 0.25f;
		drops = Mth.approach(drops, holds && Grip.oneHanded(player) && (doing == null || doing.handling() == Handling.DRAW || doing.handling() == Handling.SAFETY) ? 1 : 0, 0.14f);
		keys(player, holds && able, doing);
		if (doing != null && doing.handling() == Handling.CHECK && (int) doing.ticks() == CHECKED) {
			GunState state = GunItem.state(now);
			client.gui.setOverlayMessage(Component.translatable("bellum.check", Component.translatable(state.magazine().map(magazine -> "bellum.magazine." + MagazineItem.fullness(magazine)).orElse("bellum.check.none")),
					Component.translatable(state.jam() == Jam.STUCK || state.jam() == Jam.FEED ? "bellum.chamber.blocked" : state.chamber().isPresent() ? "bellum.chamber.loaded" : "bellum.chamber.empty"),
					Component.translatable("bellum.dirt." + Dirt.grade(state.dirt()))), false);
		}
	}

	private static void keys(LocalPlayer player, boolean able, HandlingClient.Now doing) {
		boolean idle = able && (doing == null || doing.handling() == Handling.DRAW);
		boolean tapped = false; // perhaps already let go within this tick
		while (RELOAD.consumeClick()) {
			tapped = true;
		}
		if (RELOAD.isDown()) {
			held++;
			if (held == HOLDS && idle) {
				ask(Handling.RACK);
			}
		} else {
			if ((held > 0 || tapped) && held < HOLDS && idle) {
				ask(player.isShiftKeyDown() ? Handling.UNLOAD : Handling.RELOAD);
			}
			held = 0;
		}
		while (CHECK.consumeClick()) {
			if (idle) {
				ask(Handling.CHECK);
			}
		}
		while (SAFETY.consumeClick()) {
			if (idle) {
				ask(Handling.SAFETY);
				Minecraft.getInstance().gui.setOverlayMessage(Component.translatable(GunItem.state(player.getMainHandItem()).safe() ? "bellum.safety.off" : "bellum.safety.on"), false);
			}
		}
	}

	/** The server begins it and tells everyone, oneself too. */
	private static void ask(Handling handling) {
		ClientPlayNetworking.send(new HandlingC2S(handling));
	}

	// ------------------------------------------------------------------ shooting

	private static void pullTrigger(LocalPlayer player) {
		HandlingClient.Now doing = HandlingClient.now(player, 0);
		if (cooldown > 0 || !free(player, 1) || Health.collapsed(player) || doing != null && (doing.handling() != Handling.DRAW || doing.ticks() < 6)) {
			return;
		}
		ready = 16; // brings the gun up first, if it hangs low
		if (low > 0.45f) {
			return;
		}
		cooldown = GunItem.FASTEST;
		ItemStack stack = player.getMainHandItem();
		GunState state = GunItem.state(stack);
		if (state.jam() != Jam.NONE) { // the trigger is dead, and one looks why
			Minecraft.getInstance().gui.setOverlayMessage(Component.translatable("bellum.jam." + state.jam().getSerializedName(), RELOAD.getTranslatedKeyMessage()), false);
			return;
		}
		if (!state.canFire()) {
			if (!state.open()) {
				hear(player, BellumSounds.DRY, 0.5f);
				GunView.dryFire();
			}
			return;
		}
		Cartridge cartridge = state.chamber().orElseThrow();
		float[] drift = drift(player, 1);
		Vec3 way = Vec3.directionFromRotation(player.getXRot() + drift[1], player.getYRot() + drift[0]);
		ClientPlayNetworking.send(new FireC2S(way, seen(player, way)));
		if (state.clicks()) {
			GunItem.state(stack, state.clicked());
			hear(player, BellumSounds.DRY, 0.5f);
			GunView.dryFire();
			return;
		}
		way = state.strays(way);
		GunState after = state.fired();
		GunItem.state(stack, after); // the server says the same a moment later
		HandlingClient.shot(player);
		GunView.kick(player.getRandom(), aim, (1 + 0.8f * Grip.weakness(player)) * (1 - 0.25f * prone) * (alone(player) ? 1.5f : 1));
		Effects.ownShot(player, cartridge, way, after.jam() == Jam.STUCK);
		hear(player, BellumSounds.SHOT, 1.6f);
	}

	/** Those near the aim, as they stand on this screen. */
	private static List<FireC2S.Seen> seen(LocalPlayer player, Vec3 way) {
		Vec3 eye = player.getEyePosition();
		record Near(Entity entity, double off) {
		}
		return player.level().getEntities(player, new AABB(eye, eye.add(way.scale(SEEN))).inflate(2), entity -> entity instanceof LivingEntity && entity.isPickable()).stream().map(entity -> {
			Vec3 to = entity.getBoundingBox().getCenter().subtract(eye);
			return new Near(entity, to.subtract(way.scale(Math.max(0, to.dot(way)))).length() - entity.getBbHeight() / 2);
		}).filter(near -> near.off < 2).sorted(Comparator.comparingDouble(Near::off)).limit(FireC2S.MOST_SEEN).map(near -> new FireC2S.Seen(near.entity.getId(), near.entity.position())).toList();
	}

	private static void hear(LocalPlayer player, SoundEvent sound, float volume) {
		player.level().playLocalSound(player.getX(), player.getEyeY(), player.getZ(), sound, SoundSource.PLAYERS, volume, 0.96f + 0.08f * player.getRandom().nextFloat(), false);
	}

	// ------------------------------------------------------------------ how it is held

	/** Whether there is no second hand at the gun. */
	private static boolean alone(LocalPlayer player) {
		return Grip.oneHanded(player) || Hands.busy(player, other(player), 1);
	}

	/** Degrees the barrel strays, at most. */
	private static float shaking(LocalPlayer player) {
		double moved = Math.hypot(player.getX() - player.xo, player.getZ() - player.zo);
		float walks = Mth.clamp((float) moved / 0.2f, 0, 1.5f);
		float calm = Mth.lerp(prone, player.isCrouching() ? 0.65f : 1, 0.4f); // the ground carries the arms
		float hip = (0.75f + 0.5f * walks) * calm + (player.onGround() ? 0 : 1.2f);
		float aimed = (0.13f + 0.12f * walks) * calm + (player.onGround() ? 0 : 0.9f);
		if (alone(player)) {
			hip *= 1.7f;
			aimed *= 2.6f;
		}
		return Mth.lerp(aim, hip, aimed) * Grip.unsteady(player);
	}

	/** How far a player is in a walk, in radians: at 0 a foot meets the ground, at half pi the weight is over the other one. */
	static float stride(LocalPlayer player, float partialTick) {
		return player.avatarState().getBackwardsInterpolatedWalkDistance(partialTick) * Mth.PI;
	}

	/** How much of a walk it is: 0 stands still, 1 walks. */
	static float walks(LocalPlayer player, float partialTick) {
		return Mth.clamp(player.avatarState().getInterpolatedBob(partialTick) * 10, 0, 1);
	}

	/** Where the barrel points against the eyes, in degrees: to the right and down. The sights and the bullet both go there. */
	public static float[] drift(LocalPlayer player, float partialTick) {
		float time = (player.tickCount + partialTick) / 20;
		float far = Mth.lerp(partialTick, shakesBefore, shakes);
		// Muscles wander slowly and never twice the same way; only the weak ones tremble
		float x = 0.6f * Mth.sin(time * 0.83f) + 0.4f * Mth.sin(time * 1.93f + 1);
		float y = 0.55f * Mth.sin(time * 1.21f + 2) + 0.45f * Mth.sin(time * 0.67f);
		float trembles = Mth.clamp(far - 0.9f, 0, 2) * 0.09f;
		x += trembles * Mth.sin(time * 21.3f);
		y += trembles * Mth.sin(time * 24.7f + 1);
		// Without blood everything swims, slowly and far
		float faint = Grip.faint(player) * Mth.lerp(aim(partialTick), 0.8f, 0.45f);
		x += faint * Mth.sin(time * 0.41f) / Math.max(far, 0.1f);
		y += faint * 0.7f * Mth.sin(time * 0.53f + 1) / Math.max(far, 0.1f);
		// Each step is felt: from side to side once in two, up and down with every one
		float steps = walks(player, partialTick) * Mth.lerp(aim(partialTick), 0.7f, 0.3f);
		float stride = stride(player, partialTick);
		return new float[] {x * far + steps * Mth.sin(stride), y * far + steps * 0.55f * Mth.cos(2 * stride - 0.4f)};
	}

	/** 0 from the hip, 1 through the sights. */
	public static float aim(float partialTick) {
		return (float) Mth.smoothstep(Mth.lerp(partialTick, aimBefore, aim));
	}

	/** How low the gun hangs while running, 0 to 1. */
	static float low(float partialTick) {
		return (float) Mth.smoothstep(Mth.lerp(partialTick, lowBefore, low));
	}

	/** How far a player is down on the ground, 0 to 1. */
	static float prone(float partialTick) {
		return (float) Mth.smoothstep(Mth.lerp(partialTick, proneBefore, prone));
	}

	/** How far the other hand hangs down beside the body, 0 to 1. Even a badly hurt one has to help with a magazine. */
	static float drops(float partialTick) {
		return (float) Mth.smoothstep(Mth.lerp(partialTick, dropsBefore, drops));
	}

	/** Nobody walks fast with the eyes on the sights. */
	public static float slows(LocalPlayer player) {
		return holds(player) ? 1 - 0.38f * aim : 1;
	}

	/** How much of Minecraft's bobbing is left for the view: the eyes stay with the sights. */
	public static float bobs(Player player) {
		return holds(player) ? 1 - 0.88f * aim : 1;
	}

	public static float zoom(float partialTick) {
		return 1 - 0.14f * aim(partialTick);
	}

	/** Whether a player is seen to aim: the own one at once, others as the server says. */
	public static boolean aims(Player player) {
		return player == Minecraft.getInstance().player ? aim > 0.3f : Aiming.aims(player);
	}
}
