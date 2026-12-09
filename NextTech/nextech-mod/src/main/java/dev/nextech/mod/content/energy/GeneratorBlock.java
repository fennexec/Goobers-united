package dev.nextech.mod.content.energy;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import org.jetbrains.annotations.Nullable;

/** Generator block. {@link #ACTIVE} mirrors whether the grid took energy from it last tick. */
public final class GeneratorBlock extends EnergyDeviceBlock {
	/** Codec required by vanilla block serialization. */
	public static final MapCodec<GeneratorBlock> CODEC = simpleCodec(GeneratorBlock::new);
	/** Client-visible mirror: energy was taken last tick. */
	public static final BooleanProperty ACTIVE = BooleanProperty.create("active");

	public GeneratorBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(ACTIVE, false));
	}

	@Override
	protected MapCodec<? extends GeneratorBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(ACTIVE);
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new GeneratorBlockEntity(pos, state);
	}
}
