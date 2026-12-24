package dev.malady.client;

import dev.malady.injury.BodyPart;
import dev.malady.injury.Trauma;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

/**
 * How injuries show on a player.
 *
 * @param fallen ticks since the collapse, or -1
 * @param limp   the leg that hurts, or null
 */
public record TraumaPose(float fallen, BodyPart limp) {
	public static final TraumaPose NONE = new TraumaPose(-1, null);
	public static final RenderStateDataKey<TraumaPose> KEY = RenderStateDataKey.create(() -> "malady trauma");

	public static TraumaPose of(Player player, float partialTick) {
		if (Trauma.collapsed(player)) {
			return new TraumaPose(TraumaClient.fallen(player) + partialTick, null);
		}
		BodyPart limp = player.onGround() ? Trauma.limp(player) : null;
		return limp == null ? NONE : new TraumaPose(-1, limp);
	}

	/** How far the view sinks now, in blocks: with each step on the bad leg. */
	public static float limpDip(Player player, float partialTick) {
		BodyPart limp = player.onGround() && !Trauma.collapsed(player) ? Trauma.limp(player) : null;
		if (limp == null) {
			return 0;
		}
		float phase = player.walkAnimation.position(partialTick) * 0.6662f;
		float onBadLeg = Math.max(0, limp == BodyPart.RIGHT_LEG ? -Mth.sin(phase) : Mth.sin(phase));
		return -0.12f * onBadLeg * Math.min(1, player.walkAnimation.speed(partialTick) * 2);
	}
}
