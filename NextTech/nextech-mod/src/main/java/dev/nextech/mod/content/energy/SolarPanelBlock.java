package dev.nextech.mod.content.energy;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PipeBlock;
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
 * Solar panel: a low block that turns daylight into energy ({@link SolarPanelBlockEntity}). It
 * needs open sky above it. Panels side by side show one surface: a side is true where a panel lies beside it (look only).
 *  {@link #ACTIVE} mirrors whether it has daylight to give.
 */
public final class SolarPanelBlock extends EnergyDeviceBlock {
	/** Codec required by vanilla block serialization. */
	public static final MapCodec<SolarPanelBlock> CODEC = simpleCodec(SolarPanelBlock::new);
	/** Client-visible mirror: producing (has daylight). */
	public static final BooleanProperty ACTIVE = BooleanProperty.create("active");
	private static final java.util.Map<Direction, BooleanProperty> SIDES = java.util.Map.of(Direction.NORTH, PipeBlock.NORTH, Direction.EAST, PipeBlock.EAST,
			Direction.SOUTH, PipeBlock.SOUTH, Direction.WEST, PipeBlock.WEST);
	private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 5, 16);

	public SolarPanelBlock(Properties properties) {
		super(properties);
		BlockState state = stateDefinition.any().setValue(ACTIVE, false);
		for (BooleanProperty side : SIDES.values()) {
			state = state.setValue(side, false);
		}
		registerDefaultState(state);
	}

	@Override
	protected MapCodec<? extends SolarPanelBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(ACTIVE, PipeBlock.NORTH, PipeBlock.EAST, PipeBlock.SOUTH, PipeBlock.WEST);
	}

	/**
	 * The state with its sides as the panels around it are; an unloaded neighbour leaves its side as it is.
	 *
	 * @param state the panel's state
	 * @param level the level
	 * @param pos   where it is
	 * @return the state to show
	 */
	static BlockState joined(BlockState state, Level level, BlockPos pos) {
		for (var side : SIDES.entrySet()) {
			BlockPos beside = pos.relative(side.getKey());
			if (level.isLoaded(beside)) {
				state = state.setValue(side.getValue(), level.getBlockState(beside).getBlock() instanceof SolarPanelBlock);
			}
		}
		return state;
	}

	@Override
	public BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext context) {
		return joined(defaultBlockState(), context.getLevel(), context.getClickedPos());
	}

	@Override
	protected BlockState updateShape(BlockState state, net.minecraft.world.level.LevelReader level, net.minecraft.world.level.ScheduledTickAccess ticks,
			BlockPos pos, Direction direction, BlockPos neighbourPos, BlockState neighbour, net.minecraft.util.RandomSource random) {
		return SIDES.containsKey(direction) ? state.setValue(SIDES.get(direction), neighbour.getBlock() instanceof SolarPanelBlock) : state;
	}

	@Override
	protected BlockState rotate(BlockState state, net.minecraft.world.level.block.Rotation rotation) {
		return turned(state, rotation::rotate);
	}

	@Override
	protected BlockState mirror(BlockState state, net.minecraft.world.level.block.Mirror mirror) {
		return turned(state, mirror::mirror);
	}

	private static BlockState turned(BlockState state, java.util.function.UnaryOperator<Direction> turn) {
		BlockState out = state;
		for (var side : SIDES.entrySet()) {
			out = out.setValue(SIDES.get(turn.apply(side.getKey())), state.getValue(side.getValue()));
		}
		return out;
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new SolarPanelBlockEntity(pos, state);
	}

	@Override
	public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
		return level.isClientSide() ? null
				: createTickerHelper(type, EnergyContent.SOLAR_PANEL_BLOCK_ENTITY, (l, pos, s, panel) -> panel.serverTick((ServerLevel) l));
	}
}
