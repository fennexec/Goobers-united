package dev.nextech.mod.content.energy;

import dev.nextech.mod.device.DeviceMounting;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.item.context.BlockPlaceContext;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Presence sensor: a small powered sensor that detects players nearby ({@link PresenceSensorBlockEntity}).
 * It gives a redstone signal of 15 on every side while someone is present ({@link #PRESENT}), none
 * otherwise and none while unpowered. {@link #ACTIVE}: powered and reading.
 */
public final class PresenceSensorBlock extends EnergyDeviceBlock implements DeviceMounting.MountedDevice {
	/** Codec required by vanilla block serialization. */
	public static final MapCodec<PresenceSensorBlock> CODEC = simpleCodec(PresenceSensorBlock::new);
	/** Powered and reading. */
	public static final BooleanProperty ACTIVE = BooleanProperty.create("active");
	/** Someone present (only while active): the redstone output. */
	public static final BooleanProperty PRESENT = BooleanProperty.create("present");
	/** Redstone output while someone is present. */
	public static final int SIGNAL = 15;

	/** Floor, wall, ceiling mounting (H3); shapes in pixels, facing north. */
	static final DeviceMounting MOUNTING = new DeviceMounting(DeviceMounting.ALL_MOUNTS,
			new double[][] {{4, 0, 4, 12, 7, 12}}, new double[][] {{4, 4, 9, 12, 12, 16}});

	public PresenceSensorBlock(Properties properties) {
		super(properties);
		registerDefaultState(MOUNTING.defaults(stateDefinition.any().setValue(ACTIVE, false).setValue(PRESENT, false)));
	}

	@Override
	protected MapCodec<? extends PresenceSensorBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(ACTIVE, PRESENT);
		MOUNTING.addProperties(builder);
	}


	@Override
	protected boolean isSignalSource(BlockState state) {
		return true;
	}

	@Override
	protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
		return state.getValue(PRESENT) ? SIGNAL : 0;
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new PresenceSensorBlockEntity(pos, state);
	}

	@Override
	public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
		return level.isClientSide() ? null
				: createTickerHelper(type, EnergyContent.PRESENCE_SENSOR_BLOCK_ENTITY, (l, pos, s, sensor) -> sensor.serverTick((ServerLevel) l));
	}

	@Override
	public DeviceMounting mounting() {
		return MOUNTING;
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return MOUNTING.placement(defaultBlockState(), context);
	}

	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		return MOUNTING.rotate(state, rotation);
	}

	@Override
	protected BlockState mirror(BlockState state, Mirror mirror) {
		return MOUNTING.mirror(state, mirror);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return MOUNTING.shape(state);
	}
}
