package dev.nextech.mod.content.kit;

import dev.nextech.mod.api.machine.BuildPlan;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What a piece of a machine is made of, and what a player carries of it. */
public final class Materials {
	private Materials() {
	}

	/**
	 * How much a player has for each need. An item is counted once only, also where two needs would take it.
	 *
	 * @param from  the player's inventory
	 * @param needs what is needed
	 * @return for each need how many there are, at most as many as it asks for
	 */
	public static int[] count(Inventory from, List<BuildPlan.Need> needs) {
		int[] out = new int[needs.size()];
		walk(from, needs, (slot, need, count) -> out[need] += count);
		return out;
	}

	private interface Taker {
		void take(int slot, int need, int count);
	}

	private static void walk(Inventory from, List<BuildPlan.Need> needs, Taker taker) {
		int[] left = new int[from.getContainerSize()];
		for (int slot = 0; slot < left.length; slot++) {
			left[slot] = from.getItem(slot).getCount();
		}
		for (int i = 0; i < needs.size(); i++) {
			int wanted = needs.get(i).count();
			for (int slot = 0; slot < left.length && wanted > 0; slot++) {
				if (left[slot] > 0 && needs.get(i).item().test(from.getItem(slot))) {
					int some = Math.min(wanted, left[slot]);
					left[slot] -= some;
					wanted -= some;
					taker.take(slot, i, some);
				}
			}
		}
	}

	/**
	 * Takes everything that is needed out of an inventory, or nothing.
	 *
	 * @param from  the player's inventory
	 * @param needs what is needed
	 * @return what was taken; {@code null} if something is missing
	 */
	public static @Nullable List<ItemStack> take(Inventory from, List<BuildPlan.Need> needs) {
		int[] have = count(from, needs);
		for (int i = 0; i < have.length; i++) {
			if (have[i] < needs.get(i).count()) {
				return null;
			}
		}
		record Some(int slot, int count) {
		}
		List<Some> some = new ArrayList<>();
		walk(from, needs, (slot, need, count) -> some.add(new Some(slot, count)));
		return some.stream().map(s -> from.removeItem(s.slot, s.count)).toList();
	}

	/** @return what a player still has to get, in words */
	public static Component missing(Inventory from, List<BuildPlan.Need> needs) {
		int[] have = count(from, needs);
		Map<Component, Integer> lacking = new LinkedHashMap<>(); // several pieces may lack the same
		for (int i = 0; i < have.length; i++) {
			if (have[i] < needs.get(i).count()) {
				lacking.merge(needs.get(i).shown().getHoverName(), needs.get(i).count() - have[i], Integer::sum);
			}
		}
		MutableComponent out = Component.empty();
		lacking.forEach((name, count) -> out.append((out.getSiblings().isEmpty() ? "" : ", ") + count + " more ").append(name));
		return out;
	}
}
