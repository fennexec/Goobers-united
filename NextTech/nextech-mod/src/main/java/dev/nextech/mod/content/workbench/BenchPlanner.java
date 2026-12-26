package dev.nextech.mod.content.workbench;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.mod.api.machine.BuildPlan;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Predicate;

/**
 * Works out how something is made of what there is: what is missing is made first, if the workbench can make it. The screen uses it to show
 * what is possible, the workbench to do it, so both say the same.
 */
public final class BenchPlanner {
	private static final int DEEP = 8;
	private static final int MAX_STAGES = 64;

	/**
	 * Some work to do.
	 *
	 * @param recipe what is made, by the recipe's name
	 * @param runs   how many times
	 * @param out    whether it was asked for; else it is used up in what comes later
	 */
	public record Stage(ResourceLocation recipe, int runs, boolean out) {
		static final Codec<Stage> CODEC = RecordCodecBuilder.create(i -> i.group(
				ResourceLocation.CODEC.fieldOf("recipe").forGetter(Stage::recipe),
				Codec.INT.fieldOf("runs").forGetter(Stage::runs),
				Codec.BOOL.fieldOf("out").forGetter(Stage::out)
		).apply(i, Stage::new));
	}

	/**
	 * How it is made.
	 *
	 * @param stages  the work, in order
	 * @param taken   what has to be there at the start
	 * @param missing what is not
	 */
	public record Plan(List<Stage> stages, List<ItemStack> taken, List<ItemStack> missing) {
		/** @return whether it can be done */
		public boolean possible() {
			return missing.isEmpty() && !stages.isEmpty() && stages.size() <= MAX_STAGES;
		}
	}

	private final List<BenchRecipe.Entry> recipes;
	private final Predicate<String> equipped;
	private final List<ItemStack> there = new ArrayList<>();
	private final List<ItemStack> made = new ArrayList<>();
	private final List<ItemStack> taken = new ArrayList<>();
	private final List<ItemStack> missing = new ArrayList<>();
	private final List<Stage> stages = new ArrayList<>();
	private final Deque<BenchRecipe.Entry> within = new ArrayDeque<>();

	private BenchPlanner(List<BenchRecipe.Entry> recipes, Predicate<String> equipped, List<ItemStack> have) {
		this.recipes = recipes;
		this.equipped = equipped;
		have.stream().filter(s -> !s.isEmpty()).forEach(s -> there.add(s.copy()));
	}

	/**
	 * Works it out.
	 *
	 * @param recipes  what the workbench can make
	 * @param equipped which upgrades it has
	 * @param have     what there is; it is not changed
	 * @param wanted   what to make
	 * @param runs     how many times
	 * @return the plan, also if something is missing
	 */
	public static Plan plan(List<BenchRecipe.Entry> recipes, Predicate<String> equipped, List<ItemStack> have, BenchRecipe.Entry wanted, int runs) {
		BenchPlanner planner = new BenchPlanner(recipes, equipped, have);
		if (runs > 0 && planner.can(wanted)) {
			planner.make(wanted, runs, true);
		}
		return new Plan(List.copyOf(planner.stages), List.copyOf(planner.taken), List.copyOf(planner.missing));
	}

	private boolean can(BenchRecipe.Entry entry) {
		return !entry.recipe().required() || equipped.test(entry.recipe().station());
	}

	private void make(BenchRecipe.Entry entry, int runs, boolean out) {
		within.push(entry);
		for (BuildPlan.Need need : entry.recipe().needs()) {
			get(need, need.count() * runs);
		}
		within.pop();
		stages.add(new Stage(entry.id(), runs, out));
	}

	private void get(BuildPlan.Need need, int count) {
		int left = from(made, need.item(), count, null);
		left = from(there, need.item(), left, taken);
		if (left <= 0) {
			return;
		}
		BenchRecipe.Entry source = within.size() >= DEEP ? null
				: recipes.stream().filter(e -> need.item().test(e.recipe().result()) && !within.contains(e) && can(e)).findFirst().orElse(null);
		if (source == null) {
			ItemStack lacks = need.shown();
			if (!lacks.isEmpty()) {
				put(missing, lacks, left);
			} else {
				missing.add(ItemStack.EMPTY); // nothing in the world is good for it
			}
			return;
		}
		int each = source.recipe().result().getCount();
		int runs = Math.ceilDiv(left, each);
		make(source, runs, false);
		if (runs * each > left) {
			put(made, source.recipe().result(), runs * each - left);
		}
	}

	/** Takes some out of a list; what was taken is noted. Returns how many are still wanted. */
	private static int from(List<ItemStack> list, Ingredient item, int count, @Nullable List<ItemStack> note) {
		for (ItemStack stack : list) {
			if (count <= 0) {
				return 0;
			}
			if (!stack.isEmpty() && item.test(stack)) {
				int some = Math.min(count, stack.getCount());
				if (note != null) {
					put(note, stack, some);
				}
				stack.shrink(some);
				count -= some;
			}
		}
		return count;
	}

	/** Puts some of an item into a list, with others of its kind. The stacks may be larger than those of an inventory. */
	static void put(List<ItemStack> list, ItemStack item, int count) {
		for (ItemStack stack : list) {
			if (ItemStack.isSameItemSameComponents(stack, item)) {
				stack.grow(count);
				return;
			}
		}
		list.add(item.copyWithCount(count));
	}

	/**
	 * Takes what a piece of work needs out of a list, or nothing.
	 *
	 * @param list  what there is
	 * @param needs what is needed
	 * @param times how many times
	 * @return whether all of it was there
	 */
	static boolean use(List<ItemStack> list, List<BuildPlan.Need> needs, int times) {
		List<ItemStack> after = new ArrayList<>(list.stream().map(ItemStack::copy).toList());
		for (BuildPlan.Need need : needs) {
			if (from(after, need.item(), need.count() * times, null) > 0) {
				return false;
			}
		}
		list.clear();
		after.stream().filter(s -> !s.isEmpty()).forEach(list::add);
		return true;
	}
}
