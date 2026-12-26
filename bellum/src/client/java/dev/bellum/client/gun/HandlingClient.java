package dev.bellum.client.gun;

import dev.bellum.client.effect.Effects;
import dev.bellum.gun.GunItem;
import dev.bellum.gun.Handling;
import dev.bellum.gun.Jam;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.WeakHashMap;

/** What the players in sight are doing with their guns. */
public final class HandlingClient {
	/**
	 * @param ticks  since it began, of the time it takes sound hands
	 * @param loaded whether a magazine was in the gun then
	 * @param jam    what was wrong with it then
	 */
	public record Now(Handling handling, float ticks, boolean loaded, Jam jam) {
		public float seconds() {
			return ticks / 20;
		}
	}

	private record Began(Handling handling, int tick, float pace, boolean loaded, Jam jam, ItemStack gun) {
	}

	private static final Map<Player, Began> BEGAN = new WeakHashMap<>();
	/** The tick of the last shot. */
	private static final Map<Player, Integer> SHOTS = new WeakHashMap<>();

	private HandlingClient() {
	}

	static void clear() {
		BEGAN.clear();
		SHOTS.clear();
	}

	public static void begin(Player player, Handling handling, float pace) {
		ItemStack gun = player.getMainHandItem();
		BEGAN.put(player, new Began(handling, player.tickCount, Math.max(1, pace), GunItem.state(gun).magazine().isPresent(), GunItem.state(gun).jam(), gun));
	}

	static void stop(Player player) {
		BEGAN.remove(player);
	}

	/** Null if nothing, or if something else is in the hand by now. */
	public static Now now(Player player, float partialTick) {
		Began began = BEGAN.get(player);
		if (began == null) {
			return null;
		}
		float ticks = (player.tickCount - began.tick + partialTick) / began.pace;
		if (ticks < 0 || ticks >= began.handling.ticks() || player.getMainHandItem().getItem() != began.gun.getItem()) {
			return null;
		}
		return new Now(began.handling, ticks, began.loaded, began.jam);
	}

	/** What is wrong with the gun, as one sees it: until the slide goes back, whatever the server has said by now. */
	static Jam jam(Player player, float partialTick) {
		Now now = now(player, partialTick);
		if (now != null && now.handling.slideBack() >= 0) {
			return now.ticks < now.handling.slideBack() ? now.jam : Jam.NONE;
		}
		return GunItem.state(player.getMainHandItem()).jam();
	}

	/** Stuck cases that fall out in this tick. */
	static void tick() {
		for (Player player : BEGAN.keySet()) {
			Now now = now(player, 0);
			if (now != null && now.jam == Jam.STUCK && now.handling == Handling.CLEAR_STUCK && now.ticks >= now.handling.slideBack() && now.ticks - 1 / BEGAN.get(player).pace < now.handling.slideBack()) {
				Effects.caseOut(player);
			}
		}
	}

	public static void shot(Player player) {
		SHOTS.put(player, player.tickCount);
	}

	/** Ticks since the last shot, a large number if there was none. */
	public static float sinceShot(Player player, float partialTick) {
		Integer tick = SHOTS.get(player);
		return tick == null || player.tickCount < tick ? 10000 : player.tickCount - tick + partialTick;
	}
}
