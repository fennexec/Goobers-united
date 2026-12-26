package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.nextech.mod.api.machine.BuildIdea;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** How a building idea is built: blocks, step by step. */
final class IdeaGuide extends Guide {
	private final BuildIdea idea;
	private final List<ItemStack> needed = new ArrayList<>();

	IdeaGuide(BuildIdea idea) {
		super(idea.size());
		this.idea = idea;
		for (BuildIdea.Step step : idea.steps()) {
			for (BuildIdea.Placed placed : step.blocks()) {
				ItemStack item = new ItemStack(placed.state().getBlock(), placed.at().size());
				ItemStack same = needed.stream().filter(i -> ItemStack.isSameItem(i, item)).findFirst().orElse(null);
				if (same != null) {
					same.grow(item.getCount());
				} else if (!item.isEmpty()) {
					needed.add(item);
				}
			}
		}
		for (int i = 0; i < idea.steps().size(); i++) {
			BuildIdea.Step step = idea.steps().get(i);
			int blocks = count(step);
			add(blocks * each(blocks) + DROP + REST + step.text().getString().length() / 2, item(step), step.title(), step.text(), i, null, false);
		}
		Component finished = Component.empty().append(idea.title()).append(" is finished");
		idea.notes().forEach(note -> add(NOTE, ItemStack.EMPTY, finished, note.text(), idea.steps().size(), note.cell().orElse(null), false));
		if (idea.notes().isEmpty()) {
			add(NOTE, ItemStack.EMPTY, finished, Component.empty(), idea.steps().size(), null, false);
		}
	}

	/** What a step is shown with: its first block of a mod, else its first. */
	private static ItemStack item(BuildIdea.Step step) {
		return new ItemStack(step.blocks().stream().map(p -> p.state().getBlock()).filter(b -> !BuiltInRegistries.BLOCK.getKey(b).getNamespace().equals("minecraft")).findFirst()
				.orElse(step.blocks().getFirst().state().getBlock()));
	}

	private static int count(BuildIdea.Step step) {
		return step.blocks().stream().mapToInt(p -> p.at().size()).sum();
	}

	private static int each(int blocks) {
		return Math.clamp(BLOCKS / blocks, 1, DROP);
	}

	@Override
	int finished() {
		return idea.steps().size();
	}

	@Override
	Component name() {
		return idea.title();
	}

	@Override
	Component text() {
		return idea.text();
	}

	@Override
	Component detail() {
		int blocks = idea.steps().stream().mapToInt(IdeaGuide::count).sum();
		return Component.literal(blocks + " blocks");
	}

	@Override
	boolean uses(ItemStack stack) {
		return needed.stream().anyMatch(i -> ItemStack.isSameItem(i, stack));
	}

	@Override
	List<ItemStack> needed() {
		return needed;
	}

	@Override
	void scene(int building, float in, float runs, PoseStack pose, SubmitNodeCollector out) {
		for (int i = 0; i < idea.steps().size() && i <= building; i++) {
			BuildIdea.Step step = idea.steps().get(i);
			int each = each(count(step));
			int number = 0;
			for (BuildIdea.Placed placed : step.blocks()) {
				for (BlockPos at : placed.at()) {
					float since = i < building ? DROP : in - number++ * each;
					if (since < 0) {
						return; // the rest comes later
					}
					pose.pushPose();
					pose.translate(at.getX(), at.getY() + 0.9f * square(1 - Math.min(1, since / DROP)), at.getZ());
					block(placed.state(), pose, out);
					pose.popPose();
				}
			}
		}
	}
}
