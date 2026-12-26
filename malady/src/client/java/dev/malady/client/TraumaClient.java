package dev.malady.client;

import dev.malady.Malady;
import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import dev.malady.client.mixin.GameRendererAccessor;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Trauma;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Player;

import java.util.Map;
import java.util.WeakHashMap;

/** Injuries on the client: who has just collapsed, blurred sight and the heartbeat. */
public final class TraumaClient {
	private static final ResourceLocation CONCUSSION = Malady.id("concussion");
	/** Who already lies there and is about to be operated only sinks back: the animation without its beginning. */
	private static final int TURNS_AROUND = 15;
	private static final Map<Player, Integer> FALLEN_AT = new WeakHashMap<>();

	private TraumaClient() {
	}

	/** Ticks since a player collapsed, as seen here. Long ago for one who already lay there. */
	static int fallen(Player player) {
		return player.tickCount - FALLEN_AT.getOrDefault(player, player.tickCount);
	}

	static void tick(Minecraft client) {
		if (client.level == null || client.player == null) {
			return;
		}
		for (Player player : client.level.players()) {
			if (!Trauma.onBack(player)) {
				FALLEN_AT.remove(player);
			} else if (!FALLEN_AT.containsKey(player)) {
				FALLEN_AT.put(player, player.tickCount - (!Trauma.collapsed(player) ? TURNS_AROUND : Trauma.collapse(player).seconds() > 2 ? 100 : 0));
			}
		}
		blur(client);
		float vitality = Bodies.get(client.player).get(BodyStat.VITALITY);
		if (vitality < 30 && !client.isPaused() && client.player.isAlive() && client.player.tickCount % (vitality < 15 ? 20 : 30) == 0) {
			client.player.playSound(SoundEvents.WARDEN_HEARTBEAT, 0.6f, 1);
		}
	}

	/** A hurt head sees clearly only now and then: the worse, the less. */
	private static void blur(Minecraft client) {
		float head = Trauma.injuries(client.player).impairment(BodyPart.HEAD);
		boolean blurred = head > 0.15f && !client.player.getAbilities().invulnerable && client.player.tickCount % 160 < 160 * Math.min(0.9f, head + 0.1f);
		ResourceLocation now = client.gameRenderer.currentPostEffect();
		if (blurred && now == null) {
			((GameRendererAccessor) client.gameRenderer).malady$setPostEffect(CONCUSSION);
		} else if (!blurred && CONCUSSION.equals(now)) {
			client.gameRenderer.clearPostEffect();
		}
	}
}
