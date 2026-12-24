package dev.malady.device;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Locale;

/** Carries air from a central unit to vents. It joins by itself, and fills the hole when it goes straight through a wall. No air gets past it. */
public final class AirDuct extends PipeBlock {
	/** The way it goes through a wall, a floor or a ceiling. */
	public enum Through implements StringRepresentable {
		NONE, X, Y, Z;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	public static final EnumProperty<Through> THROUGH = EnumProperty.create("through", Through.class);

	AirDuct(Properties properties) {
		super(10, properties);
		BlockState state = defaultBlockState().setValue(THROUGH, Through.NONE);
		for (Direction side : Direction.values()) {
			state = state.setValue(PROPERTY_BY_DIRECTION.get(side), false);
		}
		registerDefaultState(state);
	}

	@Override
	protected MapCodec<? extends PipeBlock> codec() {
		return MapCodec.unit(this);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(NORTH, EAST, SOUTH, WEST, UP, DOWN, THROUGH);
	}

	/** Whether a block has an opening for ducts on one of its sides, or a hidden duct inside. */
	public static boolean opens(LevelReader level, BlockPos pos, Direction side) {
		BlockState state = level.getBlockState(pos);
		return state.is(Devices.AIR_DUCT) || state.is(Devices.AIR_VENT) && state.getValue(AirVent.FACING) == side.getOpposite()
				|| state.is(Devices.AIR_CONDITIONER) && state.getValue(DeviceBlock.FACING) == side.getOpposite()
				|| state.is(Devices.CENTRAL_AIR) && state.getValue(DeviceBlock.FACING) != side || HiddenDucts.hides(state) && HiddenDucts.at(level, pos);
	}

	/** As it is at some place. */
	BlockState joined(LevelReader level, BlockPos pos) {
		return joined(defaultBlockState(), level, pos);
	}

	private BlockState joined(BlockState state, LevelReader level, BlockPos pos) {
		int joints = 0;
		for (Direction side : Direction.values()) {
			boolean joins = opens(level, pos.relative(side), side.getOpposite());
			state = state.setValue(PROPERTY_BY_DIRECTION.get(side), joins);
			joints += joins ? 1 : 0;
		}
		Through through = Through.NONE;
		for (Direction.Axis axis : Direction.Axis.values()) {
			Direction ahead = Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE);
			if (joints == 2 && state.getValue(PROPERTY_BY_DIRECTION.get(ahead)) && state.getValue(PROPERTY_BY_DIRECTION.get(ahead.getOpposite()))) {
				int walls = 0;
				for (Direction side : Direction.values()) {
					BlockPos beside = pos.relative(side);
					if (side.getAxis() != axis && level.getBlockState(beside).isFaceSturdy(level, beside, side.getOpposite())) {
						walls++;
					}
				}
				through = walls >= 3 ? Through.values()[1 + axis.ordinal()] : Through.NONE;
			}
		}
		return state.setValue(THROUGH, through);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return joined(context.getLevel(), context.getClickedPos());
	}

	/** Sneaking, one builds a full block around it. */
	@Override
	protected boolean canBeReplaced(BlockState state, BlockPlaceContext context) {
		return context.isSecondaryUseActive() && context.getItemInHand().getItem() instanceof BlockItem item && HiddenDucts.hides(item.getBlock().defaultBlockState());
	}

	@Override
	protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction side, BlockPos beside, BlockState other, RandomSource random) {
		return joined(state, level, pos);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return state.getValue(THROUGH) != Through.NONE ? Shapes.block() : super.getShape(state, level, pos, context);
	}

	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		BlockState turned = state;
		for (Direction side : Direction.values()) {
			turned = turned.setValue(PROPERTY_BY_DIRECTION.get(rotation.rotate(side)), state.getValue(PROPERTY_BY_DIRECTION.get(side)));
		}
		Through through = state.getValue(THROUGH);
		boolean quarter = rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90;
		return turned.setValue(THROUGH, quarter && through == Through.X ? Through.Z : quarter && through == Through.Z ? Through.X : through);
	}

	@Override
	protected BlockState mirror(BlockState state, Mirror mirror) {
		BlockState turned = state;
		for (Direction side : Direction.values()) {
			turned = turned.setValue(PROPERTY_BY_DIRECTION.get(mirror.mirror(side)), state.getValue(PROPERTY_BY_DIRECTION.get(side)));
		}
		return turned;
	}
}
