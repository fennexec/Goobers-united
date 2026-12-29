package dev.grimm.tides.client.vfx;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * A short tremor of the camera for heavy impacts: strongest at the blow, fading with distance and over
 * about half a second. It only tilts the view, never moves the player, and can be turned off with
 * {@code -Dtides.noshake=true}.
 */
public final class CameraShake {

	private static final boolean DISABLED = Boolean.getBoolean("tides.noshake");
	private static final double RANGE = 24;
	private static float strength;
	private static long last;

	private CameraShake() {}

	static void init() {}

	/** Called by the camera mixin after the camera is placed each frame: tilts the view a little. */
	public static void apply(net.minecraft.client.Camera camera, float partialTick) {
		if (strength < 0.01F) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		long now = client.level == null ? 0 : client.level.getGameTime();
		if (now != last) {
			strength *= (float) Math.pow(0.82, now - last);
			last = now;
		}
		float time = (client.level == null ? 0 : client.level.getGameTime() + partialTick) * 1.9F;
		float roll = Mth.sin(time * 1.3F) * strength * 1.4F;
		float pitch = Mth.sin(time * 1.9F + 1) * strength * 0.9F;
		float yaw = Mth.sin(time * 1.6F + 2) * strength * 0.7F;
		((CameraAccess) camera).tides$rotate(camera.getYRot() + yaw, camera.getXRot() + pitch);
		camera.rotation().rotateZ((float) Math.toRadians(roll));
	}

	/** A blow of this strength (1 is a heavy one) at this point. */
	public static void kick(float amount, Vec3 at) {
		Minecraft client = Minecraft.getInstance();
		if (DISABLED || client.player == null || client.level == null) {
			return;
		}
		double distance = client.gameRenderer.getMainCamera().getPosition().distanceTo(at);
		float felt = amount * (float) Math.max(0, 1 - distance / RANGE);
		if (felt > strength) {
			strength = Math.min(felt, 2.0F);
			last = client.level.getGameTime();
		}
	}
}
