package dev.nextech.mod.api.machine;

import com.mojang.serialization.MapCodec;
import dev.nextech.mod.content.kit.KitContent;
import dev.nextech.mod.content.kit.MachineSpaceBlock;
import dev.nextech.mod.device.DeviceHostBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The control block of a machine: the only one with a block entity, and the one energy cables connect to. The other cells
 * are filled with NexTech's space block, which passes everything on to it. Made by {@link MachineKit}.
 */
public final class MachineKitBlock extends DeviceHostBlock {
	/** Where its front faces (towards the player who placed it). */
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;

	private final MachineKit<?> kit;

	MachineKitBlock(MachineKit<?> kit, Properties properties) {
		super(properties);
		this.kit = kit;
		registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
	}

	/** @return the kind of machine */
	public MachineKit<?> kit() {
		return kit;
	}

	@Override
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return MapCodec.unit(this);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING);
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return kit.blockEntityType().create(pos, state);
	}

	@Override
	public <E extends BlockEntity> @Nullable BlockEntityTicker<E> getTicker(Level level, BlockState state, BlockEntityType<E> type) {
		return type != kit.blockEntityType() ? null : level.isClientSide()
				? (l, p, s, machine) -> KitContent.clientTick.accept((MachineKitBlockEntity) machine)
				: (l, p, s, machine) -> ((MachineKitBlockEntity) machine).serverTick();
	}

	// ------------------------------------------------------------------ its space

	/** Takes the other cells. */
	@Override
	protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean movedByPiston) {
		super.onPlace(state, level, pos, old, movedByPiston);
		if (!level.isClientSide() && !old.is(this)) {
			MachineSpaceBlock.fill(level, pos, state, kit.size());
		}
	}

	@Override
	protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
		super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
		MachineSpaceBlock.clear(level, pos, state, kit.size());
	}

	@Override
	protected ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state, boolean data) {
		return new ItemStack(kit.item());
	}

	/** Without a loot table of its own it drops its item, or the frames it was built in. */
	@Override
	protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
		List<ItemStack> table = super.getDrops(state, params);
		if (!table.isEmpty()) {
			return table;
		}
		List<ItemStack> out = new ArrayList<>();
		for (int left = kit.size().blocks(); left > 0; left -= 64) {
			out.add(new ItemStack(kit.item(), Math.min(64, left)));
		}
		return out;
	}

	@Override
	public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
		if (player.isCreative() && level.getBlockEntity(pos) instanceof MachineKitBlockEntity machine) {
			machine.keepNothing();
		}
		return super.playerWillDestroy(level, pos, state, player);
	}

	/** Seen and aimed at as one whole; walked into block by block. */
	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return MachineSpaceBlock.whole(context, kit.size(), state.getValue(FACING), BlockPos.ZERO);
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
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
	}

	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
	}

	@Override
	protected BlockState mirror(BlockState state, Mirror mirror) {
		return state.rotate(mirror.getRotation(state.getValue(FACING)));
	}

	// ------------------------------------------------------------------ use

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		return level.getBlockEntity(pos) instanceof MachineKitBlockEntity machine ? machine.useItem(stack, player, hand, hit) : InteractionResult.TRY_WITH_EMPTY_HAND;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		return level.getBlockEntity(pos) instanceof MachineKitBlockEntity machine ? machine.useHand(player, hit) : InteractionResult.PASS;
	}

	@Override
	protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, @Nullable Orientation orientation, boolean movedByPiston) {
		if (!level.isClientSide() && level.getBlockEntity(pos) instanceof MachineKitBlockEntity machine) {
			machine.followRedstone();
		}
	}

	@Override
	protected boolean hasAnalogOutputSignal(BlockState state) {
		return true;
	}

	@Override
	protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos, Direction direction) {
		return level.getBlockEntity(pos) instanceof MachineKitBlockEntity machine ? Math.clamp(machine.signal(), 0, 15) : 0;
	}
}
