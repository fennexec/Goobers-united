package dev.malady.client.hearth;

import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.function.Predicate;

/**
 * A block that looks like others, drawn by what its block entity tells.
 *
 * @param base     from its file, for all that asks without a place
 * @param material whose particles it has, from what the block entity tells; or null
 */
record HearthModel<T>(BlockStateModel base, Class<T> look, Drawing<T> drawing, java.util.function.Function<T, BlockState> material) implements BlockStateModel {
	interface Drawing<T> {
		void draw(QuadEmitter out, BlockState state, T look, BlockAndTintGetter level, BlockPos pos);
	}

	@Override
	public void emitQuads(QuadEmitter out, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, Predicate<Direction> cull) {
		Object data = level.getBlockEntityRenderData(pos);
		if (look.isInstance(data)) {
			drawing.draw(out, state, look.cast(data), level, pos);
		}
	}

	@Override
	public Object createGeometryKey(BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random) {
		return null; // nothing is remembered
	}

	@Override
	public TextureAtlasSprite particleSprite(BlockAndTintGetter level, BlockPos pos, BlockState state) {
		Object data = level.getBlockEntityRenderData(pos);
		BlockState like = look.isInstance(data) ? material.apply(look.cast(data)) : null;
		return like == null ? base.particleIcon() : Minecraft.getInstance().getBlockRenderer().getBlockModel(like).particleIcon();
	}

	@Override
	public void collectParts(RandomSource random, List<BlockModelPart> parts) {
		base.collectParts(random, parts);
	}

	@Override
	public TextureAtlasSprite particleIcon() {
		return base.particleIcon();
	}
}
