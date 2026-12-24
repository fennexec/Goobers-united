package dev.malady.hearth;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Which log a piece of wood is from. It is named by the block of the log with its bark. */
public final class Woods {
	private Woods() {
	}

	public static ResourceLocation of(BlockState log) {
		ResourceLocation id = BuiltInRegistries.BLOCK.getKey(log.getBlock());
		String path = id.getPath().startsWith("stripped_") ? id.getPath().substring(9) : id.getPath();
		if (path.endsWith("_wood")) {
			path = path.substring(0, path.length() - 5) + "_log";
		}
		ResourceLocation whole = id.withPath(path);
		return BuiltInRegistries.BLOCK.containsKey(whole) ? whole : id;
	}

	public static Block log(ResourceLocation wood) {
		return BuiltInRegistries.BLOCK.getOptional(wood).orElse(Blocks.OAK_LOG);
	}

	/** Without its bark, or the log itself if there is no such block. */
	public static Block inside(Block log) {
		ResourceLocation id = BuiltInRegistries.BLOCK.getKey(log);
		return id.getPath().startsWith("stripped_") ? log : BuiltInRegistries.BLOCK.getOptional(id.withPrefix("stripped_")).orElse(log);
	}
}
