package dev.malady.client;

import dev.malady.drinking.DrinkPayload;
import dev.malady.drinking.Drinking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/** Drinking from water on the client: the use key, and how far each player is bent down. */
public final class DrinkingClient {
	private static final float BLEND_PER_TICK = 0.15f;

	/**
	 * How a player is posed.
	 *
	 * @param ticks  into the animation
	 * @param weight of the animation against the normal pose, 0 to 1
	 */
	public record Pose(float ticks, float weight) {
	}

	public static final RenderStateDataKey<Pose> POSE = RenderStateDataKey.create(() -> "malady drinking");

	private static final class Blend {
		long startedAt;
		float before;
		float now;
	}

	private static final Map<Player, Blend> BLENDS = new WeakHashMap<>();
	private static boolean asked;

	private DrinkingClient() {
	}

	/** The use key: drinks if an empty hand points at water. True if Minecraft shall do nothing else. */
	public static boolean use(Minecraft client) {
		LocalPlayer player = client.player;
		if (player == null || !player.getMainHandItem().isEmpty()) {
			return false;
		}
		if (asked || Drinking.startedAt(player) != null) {
			return true;
		}
		BlockPos water = water(client, player);
		if (water == null) {
			return false;
		}
		ClientPlayNetworking.send(new DrinkPayload(Optional.of(water)));
		asked = true;
		return true;
	}

	private static BlockPos water(Minecraft client, LocalPlayer player) {
		if (player.isUnderWater() || player.isPassenger() || player.isSpectator() || client.hitResult == null || client.hitResult.getType() == HitResult.Type.ENTITY) {
			return null;
		}
		// A chest or furnace behind the water is what the player means
		if (client.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
				&& player.level().getBlockState(hit.getBlockPos()).getMenuProvider(player.level(), hit.getBlockPos()) != null) {
			return null;
		}
		Vec3 eye = player.getEyePosition();
		BlockHitResult hit = player.level().clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(Drinking.REACH)),
				ClipContext.Block.OUTLINE, ClipContext.Fluid.SOURCE_ONLY, player));
		return hit.getType() == HitResult.Type.BLOCK && player.level().getFluidState(hit.getBlockPos()).is(FluidTags.WATER) ? hit.getBlockPos() : null;
	}

	/** Once a tick. */
	static void tick(Minecraft client) {
		if (client.level == null || client.player == null) {
			asked = false;
			return;
		}
		if (asked && !client.options.keyUse.isDown()) {
			ClientPlayNetworking.send(new DrinkPayload(Optional.empty()));
			asked = false;
		}
		for (Player player : client.level.players()) {
			Long startedAt = Drinking.startedAt(player);
			Blend blend = BLENDS.get(player);
			if (startedAt == null && blend == null) {
				continue;
			}
			if (blend == null) {
				blend = new Blend();
				BLENDS.put(player, blend);
			}
			if (startedAt != null) {
				blend.startedAt = startedAt;
			}
			blend.before = blend.now;
			blend.now = Mth.clamp(blend.now + (startedAt != null ? BLEND_PER_TICK : -BLEND_PER_TICK), 0, 1);
			if (startedAt == null && blend.before == 0) {
				BLENDS.remove(player);
			}
		}
	}

	/** A player's pose, or null for the normal one. */
	public static Pose pose(Player player, float partialTick) {
		Blend blend = BLENDS.get(player);
		if (blend == null) {
			return null;
		}
		float weight = (float) Mth.smoothstep(Mth.lerp(partialTick, blend.before, blend.now));
		return new Pose(Math.max(0, player.level().getGameTime() - blend.startedAt + partialTick), weight);
	}

	/** How near the hand is to the mouth, 0 to 1. Follows the DRINK animation. */
	public static float atMouth(Pose pose) {
		float seconds = pose.ticks() % Drinking.SIP_TICKS / 20;
		float up = Mth.clamp((seconds - 0.4f) / 0.4f, 0, 1);
		float down = Mth.clamp((1.6f - seconds) / 0.4f, 0, 1);
		return (float) Mth.smoothstep(Math.min(up, down)) * pose.weight();
	}
}
