package dev.bellum.client.gun;

import dev.bellum.gun.GunItem;
import dev.bellum.gun.Handling;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.WeakHashMap;

/** What the players in sight are doing with their guns. */
public final class HandlingClient {
	/**
	 * @param ticks  since it began, of the time it takes sound hands
	 * @param loaded whether a magazine was in the gun then
	 */
	public record Now(Handling handling, float ticks, boolean loaded) {
		public float seconds() {
			return ticks / 20;
		}
	}

	private record Began(Handling handling, int tick, float pace, boolean loaded, ItemStack gun) {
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
		BEGAN.put(player, new Began(handling, player.tickCount, Math.max(1, pace), GunItem.state(gun).magazine().isPresent(), gun));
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
		return new Now(began.handling, ticks, began.loaded);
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
