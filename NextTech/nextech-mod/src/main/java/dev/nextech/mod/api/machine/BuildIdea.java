package dev.nextech.mod.api.machine;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Something worth building from ordinary blocks, shown in the build menu beside the machines: the data file
 * {@code data/<mod>/nextech/build_idea/<name>.json} (docs/MACHINE_KIT.md §3). Only shown to players; nothing in the game depends on it.
 *
 * @param title what it is called
 * @param text  what it is good for, in a line; may be empty
 * @param steps the blocks, in the order they are placed
 * @param notes what to know when it is finished
 */
public record BuildIdea(Component title, Component text, List<Step> steps, List<BuildPlan.Note> notes) {
	/** Most blocks along each side. */
	public static final int MAX_SIZE = 9;
	/** The registry of all ideas. */
	public static final ResourceKey<Registry<BuildIdea>> KEY = ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath("nextech", "build_idea"));

	/**
	 * Blocks of one kind.
	 *
	 * @param state the block, with the properties it has when all is built: the guide draws it like this
	 * @param at    where they go, counted from 0; the front of the whole is to the north
	 */
	public record Placed(BlockState state, List<BlockPos> at) {
		static final Codec<Placed> CODEC = RecordCodecBuilder.create(i -> i.group(
				BlockState.CODEC.fieldOf("state").forGetter(Placed::state),
				BlockPos.CODEC.listOf(1, 256).fieldOf("at").forGetter(Placed::at)
		).apply(i, Placed::new));
	}

	/**
	 * One step.
	 *
	 * @param title  what is done
	 * @param text   more about it; may be empty
	 * @param blocks what is placed
	 */
	public record Step(Component title, Component text, List<Placed> blocks) {
		static final Codec<Step> CODEC = RecordCodecBuilder.create(i -> i.group(
				ComponentSerialization.CODEC.fieldOf("title").forGetter(Step::title),
				ComponentSerialization.CODEC.optionalFieldOf("text", Component.empty()).forGetter(Step::text),
				Placed.CODEC.listOf(1, 32).fieldOf("blocks").forGetter(Step::blocks)
		).apply(i, Step::new));
	}

	/** How an idea is written. */
	public static final Codec<BuildIdea> CODEC = RecordCodecBuilder.<BuildIdea>create(i -> i.group(
			ComponentSerialization.CODEC.fieldOf("title").forGetter(BuildIdea::title),
			ComponentSerialization.CODEC.optionalFieldOf("text", Component.empty()).forGetter(BuildIdea::text),
			Step.CODEC.listOf(1, BuildPlan.MAX_STEPS).fieldOf("steps").forGetter(BuildIdea::steps),
			BuildPlan.Note.CODEC.listOf(0, 8).optionalFieldOf("notes", List.of()).forGetter(BuildIdea::notes)
	).apply(i, BuildIdea::new)).validate(BuildIdea::check);

	private static DataResult<BuildIdea> check(BuildIdea idea) {
		Set<BlockPos> seen = new HashSet<>();
		for (Step step : idea.steps) {
			for (Placed placed : step.blocks) {
				for (BlockPos at : placed.at) {
					if (Math.min(at.getX(), Math.min(at.getY(), at.getZ())) < 0 || Math.max(at.getX(), Math.max(at.getY(), at.getZ())) >= MAX_SIZE) {
						return DataResult.error(() -> at.toShortString() + " is outside 0.." + (MAX_SIZE - 1));
					}
					if (!seen.add(at)) {
						return DataResult.error(() -> "two blocks at " + at.toShortString());
					}
				}
			}
		}
		return DataResult.success(idea);
	}

	/** @return blocks along each axis */
	public BlockPos size() {
		int x = 0;
		int y = 0;
		int z = 0;
		for (Step step : steps) {
			for (Placed placed : step.blocks) {
				for (BlockPos at : placed.at) {
					x = Math.max(x, at.getX() + 1);
					y = Math.max(y, at.getY() + 1);
					z = Math.max(z, at.getZ() + 1);
				}
			}
		}
		return new BlockPos(x, y, z);
	}
}
