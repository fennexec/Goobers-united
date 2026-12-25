package dev.nextech.mod.content.fluid;

import com.mojang.serialization.MapCodec;
import dev.nextech.core.fluid.PipeGrid;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.fluid.FluidData;
import dev.nextech.mod.fluid.LevelFluids;
import dev.nextech.mod.fluid.Pipe;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Map;
import java.util.function.Function;

/**
 * A visible pipe, of glass or of metal; they join each other. Using a full block on it puts that block in its place, and the pipe goes on hidden inside; sneaking places
 * the block beside it as usual. Sneak-use of a block with a pipe in it, with an empty hand or a pipe, takes the pipe out.
 * What a pipe is joined to and holds is decided by {@link LevelFluids}; the block states only show it.
 */
public final class PipeBlock extends Block implements SimpleWaterloggedBlock {
	/** Whether an arm reaches to a side. */
	public static final Map<Direction, BooleanProperty> SIDES = net.minecraft.world.level.block.PipeBlock.PROPERTY_BY_DIRECTION;
	private static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
	private static final double WIDTH = 6;

	private final boolean metal;
	private final MapCodec<PipeBlock> codec;
	private final Function<BlockState, VoxelShape> shapes;

	@SuppressWarnings("this-escape") // vanilla's default-state pattern
	public PipeBlock(boolean metal, Properties properties) {
		super(properties);
		this.metal = metal;
		this.codec = simpleCodec(p -> new PipeBlock(metal, p));
		BlockState state = stateDefinition.any().setValue(WATERLOGGED, false);
		for (BooleanProperty side : SIDES.values()) {
			state = state.setValue(side, false);
		}
		registerDefaultState(state);
		VoxelShape core = Block.cube(WIDTH);
		Map<Direction, VoxelShape> arms = Shapes.rotateAll(Block.boxZ(WIDTH, 0, 8));
		shapes = getShapeForEachState(s -> {
			VoxelShape shape = core;
			for (Map.Entry<Direction, BooleanProperty> side : SIDES.entrySet()) {
				if (s.getValue(side.getValue())) {
					shape = Shapes.or(shape, arms.get(side.getKey()));
				}
			}
			return shape;
		}, WATERLOGGED);
	}

	@Override
	protected MapCodec<PipeBlock> codec() {
		return codec;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		SIDES.values().forEach(builder::add);
		builder.add(WATERLOGGED);
	}

	/** @return whether it is of metal, not glass */
	public boolean metal() {
		return metal;
	}

	/**
	 * The block of a kind of pipe.
	 *
	 * @param metal whether of metal, not glass
	 * @return the block
	 */
	public static PipeBlock of(boolean metal) {
		return metal ? FluidContent.METAL_PIPE : FluidContent.GLASS_PIPE;
	}

	/**
	 * Whether an item is a pipe.
	 *
	 * @param stack the item
	 * @return whether it is one, of any kind
	 */
	public static boolean isPipe(ItemStack stack) {
		return stack.getItem() instanceof BlockItem item && item.getBlock() instanceof PipeBlock;
	}

	/**
	 * Whether a pipe can be hidden in a block: a full one that is no machine or container.
	 *
	 * @param state the block
	 * @return whether it covers a pipe
	 */
	public static boolean covers(BlockState state) {
		return !(state.getBlock() instanceof EntityBlock) && Block.isShapeFullBlock(state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
	}

	@Override
	protected boolean canBeReplaced(BlockState state, BlockPlaceContext context) {
		return !context.isSecondaryUseActive() && context.getItemInHand().getItem() instanceof BlockItem item && covers(item.getBlock().defaultBlockState());
	}

	@Override
	protected boolean canBeReplaced(BlockState state, Fluid fluid) {
		return false;
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().setValue(WATERLOGGED, context.getLevel().getFluidState(context.getClickedPos()).is(Fluids.WATER));
	}

	@Override
	protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction side, BlockPos besidePos,
			BlockState beside, RandomSource random) {
		if (state.getValue(WATERLOGGED)) {
			ticks.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
		}
		return super.updateShape(state, level, ticks, pos, side, besidePos, beside, random);
	}

	@Override
	protected FluidState getFluidState(BlockState state) {
		return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return shapes.apply(state);
	}

	@Override
	protected boolean propagatesSkylightDown(BlockState state) {
		return !state.getValue(WATERLOGGED);
	}

	@Override
	protected boolean isPathfindable(BlockState state, PathComputationType type) {
		return false;
	}

	/** With something in hand it is used as on any block, so that pipes and blocks go beside it without sneaking, or into its place. */
	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		return stack.isEmpty() ? InteractionResult.TRY_WITH_EMPTY_HAND : InteractionResult.PASS;
	}

	/** Tells what is in it. */
	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level instanceof ServerLevel server) {
			Pipe pipe = NexTechRuntime.fluids().map(f -> f.of(server).pipe(pos)).orElse(null);
			if (pipe != null) {
				player.displayClientMessage(Component.literal(FluidData.text(pipe.fluid(), pipe.amount(), PipeGrid.CAPACITY)), true);
			}
		}
		return InteractionResult.SUCCESS;
	}

	/** Registers the sneak-use that takes a hidden pipe out of a block. */
	static void registerHook() {
		UseBlockCallback.EVENT.register(PipeBlock::takeOut);
	}

	private static InteractionResult takeOut(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
		ItemStack held = player.getItemInHand(hand);
		if (!(level instanceof ServerLevel server) || hand != InteractionHand.MAIN_HAND || !player.isShiftKeyDown() || player.isSpectator()
				|| !held.isEmpty() && !isPipe(held)) {
			return InteractionResult.PASS;
		}
		BlockPos pos = hit.getBlockPos();
		LevelFluids fluids = NexTechRuntime.fluids().map(f -> f.of(server)).orElse(null);
		Pipe pipe = fluids == null ? null : fluids.pipe(pos);
		if (pipe == null || !pipe.hidden()) {
			return InteractionResult.PASS;
		}
		if (!player.mayBuild() || !server.mayInteract(player, pos)) {
			player.displayClientMessage(Component.literal("You cannot take pipes out here"), true);
			return InteractionResult.FAIL;
		}
		if (!fluids.takeHidden(pos)) {
			return InteractionResult.PASS;
		}
		if (!player.hasInfiniteMaterials()) {
			popResourceFromFace(server, pos, hit.getDirection(), new ItemStack(of(pipe.metal())));
		}
		server.playSound(null, pos, SoundEvents.COPPER_BREAK, SoundSource.BLOCKS, 0.8f, 1.1f);
		player.displayClientMessage(Component.literal("Pipe taken out"), true);
		return InteractionResult.SUCCESS_SERVER;
	}
}
