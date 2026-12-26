package dev.nextech.mod.content.kit;

import dev.nextech.mod.api.machine.MachineKitBlock;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.api.machine.MachineSize;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Every cell of a machine but its control block. It has no block entity: its state says which cell it is, and so where the
 * control block is, to which it passes on use, redstone, pipes and hoppers. Breaking it breaks the machine.
 */
public final class MachineSpaceBlock extends Block {
	/** Where the machine's front faces. */
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	private static final IntegerProperty X = IntegerProperty.create("x", 0, MachineSize.MAX - 1);
	private static final IntegerProperty Y = IntegerProperty.create("y", 0, MachineSize.MAX - 1);
	private static final IntegerProperty Z = IntegerProperty.create("z", 0, MachineSize.MAX - 1);

	MachineSpaceBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(X, 0).setValue(Y, 0).setValue(Z, 0));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, X, Y, Z);
	}

	/** @return which cell of its machine a space block is */
	public static BlockPos cell(BlockState state) {
		return new BlockPos(state.getValue(X), state.getValue(Y), state.getValue(Z));
	}

	/**
	 * Where the control block of a space block is.
	 *
	 * @param pos   the space block
	 * @param state its state
	 * @return the position
	 */
	public static BlockPos control(BlockPos pos, BlockState state) {
		BlockPos away = MachineSize.place(BlockPos.ZERO, state.getValue(FACING), cell(state));
		return pos.subtract(away);
	}

	/**
	 * The machine a space block belongs to; loads no chunk.
	 *
	 * @param level the level
	 * @param pos   the space block
	 * @param state its state
	 * @return the machine, or {@code null}
	 */
	public static @Nullable MachineKitBlockEntity machine(BlockGetter level, BlockPos pos, BlockState state) {
		BlockPos control = control(pos, state);
		BlockGetter there = level;
		if (level instanceof ServerLevel server) {
			LevelChunk chunk = server.getChunkSource().getChunkNow(control.getX() >> 4, control.getZ() >> 4);
			if (chunk == null) {
				return null;
			}
			there = chunk;
		}
		return there.getBlockEntity(control) instanceof MachineKitBlockEntity machine && !machine.isRemoved() && machine.facing() == state.getValue(FACING) ? machine : null;
	}

	/** Puts space blocks around a new control block, wherever nothing else stands. */
	public static void fill(Level level, BlockPos control, BlockState state, MachineSize size) {
		for (BlockPos cell : size.cells()) {
			BlockPos pos = MachineSize.place(control, state.getValue(FACING), cell);
			if (!cell.equals(BlockPos.ZERO) && level.isInWorldBounds(pos) && level.getBlockState(pos).canBeReplaced()) {
				level.setBlock(pos, of(state.getValue(FACING), cell), UPDATE_ALL);
			}
		}
	}

	/** Takes them away. */
	public static void clear(ServerLevel level, BlockPos control, BlockState state, MachineSize size) {
		for (BlockPos cell : size.cells()) {
			BlockPos pos = MachineSize.place(control, state.getValue(FACING), cell);
			if (!cell.equals(BlockPos.ZERO) && level.getBlockState(pos) == of(state.getValue(FACING), cell)) {
				level.removeBlock(pos, false);
			}
		}
	}

	static BlockState of(Direction facing, BlockPos cell) {
		return KitContent.SPACE.defaultBlockState().setValue(FACING, facing).setValue(X, cell.getX()).setValue(Y, cell.getY()).setValue(Z, cell.getZ());
	}

	/** The machine's whole box as seen from one of its cells, for whoever aims at it; one block for particles and the like. */
	public static VoxelShape whole(CollisionContext context, MachineSize size, Direction facing, BlockPos cell) {
		if (!(context instanceof EntityCollisionContext who) || who.getEntity() == null) {
			return Shapes.block();
		}
		BlockPos here = MachineSize.place(BlockPos.ZERO, facing, cell);
		BlockPos far = MachineSize.place(BlockPos.ZERO, facing, new BlockPos(size.width() - 1, size.height() - 1, size.depth() - 1));
		return Shapes.create(Math.min(0, far.getX()) - here.getX(), -here.getY(), Math.min(0, far.getZ()) - here.getZ(),
				Math.max(0, far.getX()) + 1 - here.getX(), far.getY() + 1 - here.getY(), Math.max(0, far.getZ()) + 1 - here.getZ());
	}

	// ------------------------------------------------------------------ passed on

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return level.getBlockState(control(pos, state)).getBlock() instanceof MachineKitBlock block ? whole(context, block.kit().size(), state.getValue(FACING), cell(state)) : Shapes.block();
	}

	@Override
	protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return Shapes.block();
	}

	@Override
	protected VoxelShape getBlockSupportShape(BlockState state, BlockGetter level, BlockPos pos) {
		return Shapes.block();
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
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		MachineKitBlockEntity machine = machine(level, pos, state);
		return machine == null ? InteractionResult.TRY_WITH_EMPTY_HAND : machine.useItem(stack, player, hand, hit);
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		MachineKitBlockEntity machine = machine(level, pos, state);
		return machine == null ? InteractionResult.PASS : machine.useHand(player, hit);
	}

	@Override
	protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, @Nullable Orientation orientation, boolean movedByPiston) {
		MachineKitBlockEntity machine = level.isClientSide() ? null : machine(level, pos, state);
		if (machine != null) {
			machine.followRedstone();
		}
	}

	@Override
	protected ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state, boolean data) {
		return level.getBlockState(control(pos, state)).getBlock() instanceof MachineKitBlock block ? new ItemStack(block.kit().item()) : ItemStack.EMPTY;
	}

	// ------------------------------------------------------------------ broken

	/** In creative mode the machine goes without a trace. */
	@Override
	public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
		MachineKitBlockEntity machine = player.isCreative() && !level.isClientSide() ? machine(level, pos, state) : null;
		if (machine != null) {
			machine.keepNothing();
			level.removeBlock(machine.getBlockPos(), false);
		}
		return super.playerWillDestroy(level, pos, state, player);
	}

	@Override
	protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
		super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
		BlockPos control = control(pos, state);
		BlockState there = level.getBlockState(control);
		if (there.getBlock() instanceof MachineKitBlock block && there.getValue(FACING) == state.getValue(FACING) && inside(block.kit().size(), cell(state))) {
			level.destroyBlock(control, true);
		}
	}

	private static boolean inside(MachineSize size, BlockPos cell) {
		return cell.getX() < size.width() && cell.getY() < size.height() && cell.getZ() < size.depth();
	}

	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
	}

	@Override
	protected BlockState mirror(BlockState state, Mirror mirror) {
		return state.rotate(mirror.getRotation(state.getValue(FACING)));
	}
}
