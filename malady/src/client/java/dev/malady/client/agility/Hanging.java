package dev.malady.client.agility;

import dev.malady.agility.Agility;
import dev.malady.agility.Hang;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;

/** How players hang on edges, move along them and jump off, as it is seen. */
public final class Hanging {
	/** Ticks from the wall until the legs are normal again. */
	private static final int LEAP = 10;
	private static final float STEP = 0.7f;
	private static final float APART = 0.33f;
	/** Here both hands always find hold. */
	private static final float CLOSE = 0.2f;

	/**
	 * @param weight against the normal pose, 0 to 1
	 * @param caught ticks since the hands took hold
	 * @param sway   how fast it goes to the right, -1 to 1
	 * @param leap   ticks since jumping off, or -1
	 * @param left   where that hand is, in the world
	 */
	public record Pose(float weight, float caught, float sway, float leap, float yaw, Vec3 left, Vec3 right) {
	}

	/** The same with the hands in the model. */
	public record InModel(Pose pose, float age, Vector3f left, Vector3f right) {
	}

	public static final RenderStateDataKey<InModel> KEY = RenderStateDataKey.create(() -> "malady hanging");

	private static final class Look {
		private float weight;
		private float weightBefore;
		private float sway;
		private float swayBefore;
		private int caught;
		private int leap = -1;
		private float yaw;
		private float top;
	}

	private static final Map<Player, Look> LOOKS = new WeakHashMap<>();

	private Hanging() {
	}

	static void clear() {
		LOOKS.clear();
	}

	static void tick(ClientLevel level) {
		for (Player player : level.players()) {
			Agility.Hanging now = player == Minecraft.getInstance().player ? AgilityClient.ownHanging() : Agility.hanging(player);
			Look look = LOOKS.get(player);
			if (look == null) {
				if (now == null || now.leaps()) {
					continue;
				}
				LOOKS.put(player, look = new Look());
			}
			boolean hangs = now != null && !now.leaps();
			if (hangs) {
				if (look.weight == 0 || look.leap >= 0) {
					look.caught = 0;
				}
				look.leap = -1;
				look.yaw = now.yaw();
				look.top = now.top();
			} else if (now != null && look.leap < 0) {
				look.leap = 0;
			} else if (look.leap >= 0 && ++look.leap > LEAP) {
				look.leap = -1;
			}
			look.caught++;
			look.weightBefore = look.weight;
			look.weight = Mth.approach(look.weight, hangs ? 1 : 0, 0.34f);
			float yaw = (look.yaw + 90) * Mth.DEG_TO_RAD;
			double right = -Mth.sin(yaw) * (player.getX() - player.xo) + Mth.cos(yaw) * (player.getZ() - player.zo);
			look.swayBefore = look.sway;
			look.sway = Mth.lerp(0.35f, look.sway, hangs ? (float) Mth.clamp(right / Agility.ALONG, -1, 1) : 0);
			if (look.weight == 0 && look.weightBefore == 0 && look.leap < 0) {
				LOOKS.remove(player);
			}
		}
	}

	/** Null if a player does nothing like it. */
	public static Pose of(Player player, float partialTick) {
		Look look = LOOKS.get(player);
		if (look == null) {
			return null;
		}
		float weight = (float) Mth.smoothstep(Mth.lerp(partialTick, look.weightBefore, look.weight));
		float sway = Mth.lerp(partialTick, look.swayBefore, look.sway);
		Vec3 feet = player.getPosition(partialTick);
		return new Pose(weight, look.caught + partialTick, sway, look.leap < 0 ? -1 : look.leap + partialTick, look.yaw, hand(player, look, feet, -1, sway), hand(player, look, feet, 1, sway));
	}

	/** Hands stay where they are while the body moves on, and then take hold further along, one after the other. */
	private static Vec3 hand(Player player, Look look, Vec3 feet, int side, float sway) {
		float yaw = look.yaw * Mth.DEG_TO_RAD;
		Vec3 ahead = new Vec3(-Mth.sin(yaw), 0, Mth.cos(yaw));
		Vec3 right = new Vec3(-ahead.z, 0, ahead.x);
		double at = feet.dot(right) / STEP + (side < 0 ? 0.5 : 0);
		double held = Math.floor(at);
		float reach = Mth.clamp((float) (at - held - 0.5) * 2, 0, 1);
		double ahand = (held + Mth.smoothstep(reach) - at + 0.25) * STEP;
		float out = side * (float) (side * APART + ahand);
		Hang hang = new Hang(feet, look.yaw, look.top);
		if (out > CLOSE && !hang.hand(player, side * out)) { // the edge ends before that
			float holds = CLOSE;
			for (float half = (out - CLOSE) / 2; half > 0.005f; half /= 2) {
				holds += hang.hand(player, side * (holds + half)) ? half : 0;
			}
			out = holds;
		}
		Vec3 flat = feet.add(ahead.scale(Hang.AHEAD)).add(right.scale(side * out));
		return new Vec3(flat.x, look.top + 0.1 * Mth.sin(reach * Mth.PI) * Math.min(1, 1.5f * Math.abs(sway)), flat.z);
	}
}
