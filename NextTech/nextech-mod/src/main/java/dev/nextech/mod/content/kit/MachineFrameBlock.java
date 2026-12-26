package dev.nextech.mod.content.kit;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * The machine frame: a box of them is what every machine of more than one block is built in. Frames that touch look like one.
 * What a box of them becomes is chosen in the menu it opens ({@link FrameSite}).
 */
public final class MachineFrameBlock extends Block {
	MachineFrameBlock(Properties properties) {
		super(properties);
		BlockState state = stateDefinition.any();
		for (Direction side : Direction.values()) {
			state = state.setValue(joined(side), false);
		}
		registerDefaultState(state);
	}

	/** @return the property that says whether another frame is on a side */
	private static BooleanProperty joined(Direction side) {
		return PipeBlock.PROPERTY_BY_DIRECTION.get(side);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(PipeBlock.NORTH, PipeBlock.EAST, PipeBlock.SOUTH, PipeBlock.WEST, PipeBlock.UP, PipeBlock.DOWN);
	}

	/**
	 * How a frame looks between others.
	 *
	 * @param level the level
	 * @param pos   where it is
	 * @return its state
	 */
	public BlockState at(BlockGetter level, BlockPos pos) {
		BlockState state = defaultBlockState();
		for (Direction side : Direction.values()) {
			state = state.setValue(joined(side), level.getBlockState(pos.relative(side)).is(this));
		}
		return state;
	}

	/** @return the state of a frame that has others on some sides, for pictures of it */
	public BlockState joined(java.util.function.Predicate<Direction> others) {
		BlockState state = defaultBlockState();
		for (Direction side : Direction.values()) {
			state = state.setValue(joined(side), others.test(side));
		}
		return state;
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return at(context.getLevel(), context.getClickedPos());
	}

	@Override
	protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction side, BlockPos next, BlockState beside, RandomSource random) {
		return state.setValue(joined(side), beside.is(this));
	}

	/** Blocks are placed beside it; with a material or with empty hands the menu opens. */
	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		return stack.getItem() instanceof BlockItem ? InteractionResult.PASS : InteractionResult.TRY_WITH_EMPTY_HAND;
	}

	/** The menu of what can be built here. */
	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		boolean free = player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty();
		if (!free && !FrameSite.isMaterial(level, player.getMainHandItem())) {
			return InteractionResult.PASS;
		}
		if (level.isClientSide()) {
			KitContent.clientMenu.accept(pos);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
		return 1;
	}

	@Override
	protected boolean propagatesSkylightDown(BlockState state) {
		return true;
	}

	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		BlockState out = state;
		for (Direction side : Direction.values()) {
			out = out.setValue(joined(rotation.rotate(side)), state.getValue(joined(side)));
		}
		return out;
	}

	@Override
	protected BlockState mirror(BlockState state, Mirror mirror) {
		BlockState out = state;
		for (Direction side : Direction.values()) {
			out = out.setValue(joined(mirror.mirror(side)), state.getValue(joined(side)));
		}
		return out;
	}
}
