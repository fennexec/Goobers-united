package dev.malady.device;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Shows how full its two tanks are. */
public final class WaterPurifierBlock extends DeviceBlock {
	public static final IntegerProperty RAW = IntegerProperty.create("raw", 0, WaterPurifier.TANK);
	public static final IntegerProperty CLEAN = IntegerProperty.create("clean", 0, WaterPurifier.TANK);

	WaterPurifierBlock(Properties properties, VoxelShape shape) {
		super(properties, shape, false, WaterPurifier::new);
		registerDefaultState(defaultBlockState().setValue(RAW, 0).setValue(CLEAN, 0));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		super.createBlockStateDefinition(builder);
		builder.add(RAW, CLEAN);
	}
}
