package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.nextech.mod.api.machine.BuildIdea;
import dev.nextech.mod.api.machine.MachineKit;
import dev.nextech.mod.content.kit.FrameSite;
import dev.nextech.mod.content.workbench.WorkbenchContent;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The film of how something is built. What it shows follows from the time only: it can be stopped, wound back and watched from any side.
 * It is made from data files alone, so every machine and idea of every mod has one.
 */
abstract class Guide {
	/** Ticks a block takes to its place, and at most all of a step together. */
	static final int DROP = 8;
	static final int BLOCKS = 70;
	static final int REST = 34;
	static final int NOTE = 90;
	static final int LIGHT = 0xF000F0;

	/**
	 * A part of the film.
	 *
	 * @param start  its first tick
	 * @param length its ticks
	 * @param item   the item it is about, or empty
	 * @param title  what is done
	 * @param text   more about it, or empty
	 * @param step   the step that is built; the number of steps when all is finished
	 * @param cell   a block to point out
	 * @param behind whether it is best seen from behind
	 */
	record Chapter(int start, int length, ItemStack item, Component title, Component text, int step, @Nullable BlockPos cell, boolean behind) {
	}

	private final List<Chapter> chapters = new ArrayList<>();
	private final BlockPos size;

	/** @param size blocks along each axis */
	Guide(BlockPos size) {
		this.size = size;
	}

	/** Adds a chapter at the end. */
	final void add(int length, ItemStack item, Component title, Component text, int step, @Nullable BlockPos cell, boolean behind) {
		chapters.add(new Chapter(length(), length, item, title, text, step, cell, behind || cell != null && cell.getZ() > 0 && cell.getZ() == size.getZ() - 1));
	}

	/** @return the guides to all machines and ideas, machines first */
	static List<Guide> all(Level level) {
		List<Guide> out = new ArrayList<>();
		MachineKit.all().stream().filter(k -> !FrameSite.plan(level, k).steps().isEmpty()).sorted(Comparator.<MachineKit<?>, Boolean>comparing(k -> k != WorkbenchContent.WORKBENCH).thenComparing(k -> k.id().toString())) // it comes first: the others need its parts
				.forEach(k -> out.add(new MachineGuide(k, FrameSite.plan(level, k))));
		level.registryAccess().lookup(BuildIdea.KEY).ifPresent(r -> r.entrySet().stream().sorted(Comparator.comparing(e -> e.getKey().location().toString()))
				.forEach(e -> out.add(new IdeaGuide(e.getValue()))));
		return out;
	}

	/** @return the guides an item has to do with; everyday things of the game itself are part of too much */
	static List<Guide> about(Level level, ItemStack stack) {
		return stack.isEmpty() || BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace().equals("minecraft") ? List.of()
				: all(level).stream().filter(g -> g.uses(stack)).toList();
	}

	/** @return the step at which it is finished; one more is for what can be added to it */
	abstract int finished();

	/** @return what is built */
	abstract Component name();

	/** @return a line or two about it, or empty */
	abstract Component text();

	/** @return its size and what it takes, in a few words */
	abstract Component detail();

	/** Whether an item is needed for it. */
	abstract boolean uses(ItemStack stack);

	/** @return the machine that is built, or {@code null} */
	@Nullable MachineKit<?> kit() {
		return null;
	}

	/** Whether an item of {@link #needed} is used in a chapter. */
	boolean uses(Chapter chapter, ItemStack item) {
		return ItemStack.isSameItem(item, chapter.item());
	}

	/** @return everything the simplest version takes */
	abstract List<ItemStack> needed();

	/**
	 * Draws what stands there.
	 *
	 * @param step how many steps are done
	 * @param in   ticks since the next one began
	 * @param runs ticks since it was finished
	 */
	abstract void scene(int step, float in, float runs, PoseStack pose, SubmitNodeCollector out);

	final List<Chapter> chapters() {
		return chapters;
	}

	/** @return ticks of the whole film */
	final int length() {
		return chapters.isEmpty() ? 0 : chapters.getLast().start + chapters.getLast().length;
	}

	/** @return the number of the chapter at a time */
	final int chapter(float time) {
		int i = chapters.size() - 1;
		while (i > 0 && chapters.get(i).start > time) {
			i--;
		}
		return i;
	}

	/** @return blocks from the middle to the farthest corner */
	final float radius() {
		return Mth.sqrt(size.getX() * size.getX() + size.getY() * size.getY() + size.getZ() * size.getZ()) / 2 + 0.7f;
	}

	/** Draws the film at a time, the middle at the origin, the front to the north. */
	final void draw(float time, PoseStack pose, SubmitNodeCollector out) {
		pose.pushPose();
		pose.translate(-size.getX() / 2f, -size.getY() / 2f, -size.getZ() / 2f);
		for (int x = -1; x <= size.getX(); x++) {
			for (int z = -1; z <= size.getZ(); z++) {
				pose.pushPose();
				pose.translate(x, -0.25f, z);
				pose.scale(1, 0.25f, 1);
				block(((x + z) & 1) == 0 ? Blocks.POLISHED_ANDESITE.defaultBlockState() : Blocks.SMOOTH_STONE.defaultBlockState(), pose, out);
				pose.popPose();
			}
		}
		Chapter now = chapters.get(chapter(time));
		float runs = now.step >= finished() ? time - chapters.stream().filter(c -> c.step >= finished()).findFirst().orElseThrow().start : 0;
		scene(now.step, time - now.start, runs, pose, out);
		if (now.cell != null) {
			float glow = 0.5f + 0.2f * Mth.sin((time - now.start) * 0.25f);
			pose.pushPose();
			pose.translate(now.cell.getX() - 0.01f, now.cell.getY() - 0.01f, now.cell.getZ() - 0.01f);
			pose.scale(1.02f, 1.02f, 1.02f);
			KitModels.ghost(KitModels.shape(Blocks.GOLD_BLOCK.defaultBlockState()), pose, out, 1, 0.75f, 0.3f, glow);
			pose.popPose();
		}
		pose.popPose();
	}

	/** Draws it finished and running, the middle at the origin. */
	final void picture(float ticks, PoseStack pose, SubmitNodeCollector out) {
		pose.pushPose();
		pose.translate(-size.getX() / 2f, -size.getY() / 2f, -size.getZ() / 2f);
		scene(finished(), 0, ticks, pose, out);
		pose.popPose();
	}

	static void block(BlockState state, PoseStack pose, SubmitNodeCollector out) {
		KitModels.draw(KitModels.shape(state), pose, out, LIGHT);
	}

	static float square(float v) {
		return v * v;
	}
}
