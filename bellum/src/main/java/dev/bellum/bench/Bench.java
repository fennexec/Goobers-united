package dev.bellum.bench;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** The gunsmith's bench, two blocks wide. It faces whoever works at it; its left half, as they see it, knows about the work. */
public final class Bench extends BaseEntityBlock {
	public enum Half implements StringRepresentable {
		LEFT("left"), RIGHT("right");

		private final String name;

		Half(String name) {
			this.name = name;
		}

		@Override
		public String getSerializedName() {
			return name;
		}
	}

	public static final EnumProperty<Direction> FACING = HorizontalDirectionalBlock.FACING;
	public static final EnumProperty<Half> HALF = EnumProperty.create("half", Half.class);
	private static final MapCodec<Bench> CODEC = simpleCodec(Bench::new);
	private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 15, 16);

	public Bench(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(HALF, Half.LEFT));
	}

	@Override
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, HALF);
	}

	/** From one half to the other. */
	private static Direction across(BlockState state) {
		Direction right = state.getValue(FACING).getCounterClockWise();
		return state.getValue(HALF) == Half.LEFT ? right : right.getOpposite();
	}

	/** Of the half that knows about the work. */
	private static BlockPos left(BlockPos pos, BlockState state) {
		return state.getValue(HALF) == Half.LEFT ? pos : pos.relative(across(state));
	}

	@Nullable
	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState state = defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
		for (Half half : Half.values()) {
			BlockPos other = context.getClickedPos().relative(across(state.setValue(HALF, half)));
			if (context.getLevel().getBlockState(other).canBeReplaced(context) && context.getLevel().getWorldBorder().isWithinBounds(other)) {
				return state.setValue(HALF, half);
			}
		}
		return null;
	}

	@Override
	public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
		super.setPlacedBy(level, pos, state, placer, stack);
		if (!level.isClientSide()) {
			level.setBlock(pos.relative(across(state)), state.setValue(HALF, state.getValue(HALF) == Half.LEFT ? Half.RIGHT : Half.LEFT), UPDATE_ALL);
		}
	}

	@Override
	protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction side, BlockPos beside, BlockState now, RandomSource random) {
		if (side == across(state) && !(now.is(this) && now.getValue(HALF) != state.getValue(HALF) && now.getValue(FACING) == state.getValue(FACING))) {
			return Blocks.AIR.defaultBlockState();
		}
		return super.updateShape(state, level, ticks, pos, side, beside, now, random);
	}

	/** The left half drops the bench; in creative mode nothing does. */
	@Override
	public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
		if (!level.isClientSide() && player.preventsBlockDrops() && state.getValue(HALF) == Half.RIGHT) {
			BlockPos left = left(pos, state);
			if (level.getBlockState(left).is(this)) {
				level.setBlock(left, Blocks.AIR.defaultBlockState(), UPDATE_ALL | UPDATE_SUPPRESS_DROPS);
			}
		}
		return super.playerWillDestroy(level, pos, state, player);
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.getBlockEntity(left(pos, state)) instanceof BenchEntity bench) {
			if (player instanceof net.minecraft.server.level.ServerPlayer worker) {
				bench.stepUp(worker);
			}
			return InteractionResult.SUCCESS;
		}
		return InteractionResult.PASS;
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}

	@Override
	protected RenderShape getRenderShape(BlockState state) {
		return RenderShape.MODEL;
	}

	@Override
	protected boolean isPathfindable(BlockState state, PathComputationType type) {
		return false;
	}

	@Nullable
	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return state.getValue(HALF) == Half.LEFT ? new BenchEntity(pos, state) : null;
	}

	@Override
	protected boolean triggerEvent(BlockState state, Level level, BlockPos pos, int id, int value) {
		return level.getBlockEntity(pos) instanceof BenchEntity bench && bench.triggerEvent(id, value);
	}
}
