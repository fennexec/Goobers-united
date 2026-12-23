package dev.nextech.mod.content.machine;

import dev.nextech.api.machine.RedstoneMode;
import dev.nextech.mod.content.energy.EnergyDeviceBlock;
import dev.nextech.mod.content.energy.RedstoneControl;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Base block of the machines (docs/POWER_SYSTEM.md §14.1): a front, a working light, and redstone control as on the
 * generator. A plain use opens what the machine offers, sneak-use with an empty hand changes the redstone mode.
 */
public abstract class MachineBlock extends EnergyDeviceBlock {
	/** Where its front faces (towards the player who placed it). */
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	/** Client-visible mirror: it is working. */
	public static final BooleanProperty ACTIVE = BooleanProperty.create("active");
	/** Whether its redstone input was on at the last check. */
	public static final BooleanProperty POWERED = BlockStateProperties.POWERED;

	@SuppressWarnings("this-escape") // vanilla's default-state pattern
	protected MachineBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(ACTIVE, false).setValue(POWERED, false)
				.setValue(RedstoneControl.PROPERTY, RedstoneControl.IGNORE));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, ACTIVE, POWERED, RedstoneControl.PROPERTY);
	}

	/** A plain use of the machine (server side). */
	protected abstract void open(Player player, MachineBlockEntity machine);

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (!(level.getBlockEntity(pos) instanceof MachineBlockEntity machine)) {
			return InteractionResult.PASS;
		}
		if (!player.isShiftKeyDown()) {
			open(player, machine);
			return InteractionResult.SUCCESS_SERVER;
		}
		RedstoneControl next = state.getValue(RedstoneControl.PROPERTY).next();
		setRedstone(level, pos, next);
		level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.3f, 0.7f);
		player.displayClientMessage(getName().copy().append(": redstone " + next.label()), true);
		return InteractionResult.SUCCESS_SERVER;
	}

	/**
	 * Sets how a machine follows redstone; the current input applies at once.
	 *
	 * @param level the level (server)
	 * @param pos   the machine
	 * @param mode  the mode
	 * @return whether it changed
	 */
	static boolean setRedstone(Level level, BlockPos pos, RedstoneControl mode) {
		BlockState state = level.getBlockState(pos);
		if (!(state.getBlock() instanceof MachineBlock) || state.getValue(RedstoneControl.PROPERTY) == mode) {
			return false;
		}
		boolean powered = level.hasNeighborSignal(pos);
		level.setBlock(pos, state.setValue(RedstoneControl.PROPERTY, mode).setValue(POWERED, powered), Block.UPDATE_ALL);
		if (mode != RedstoneControl.IGNORE && level.getBlockEntity(pos) instanceof MachineBlockEntity machine) {
			machine.setEnabled(mode.wants(powered));
		}
		return true;
	}

	static RedstoneMode mode(BlockState state) {
		return RedstoneMode.values()[state.getValue(RedstoneControl.PROPERTY).ordinal()];
	}

	static RedstoneControl control(RedstoneMode mode) {
		return RedstoneControl.values()[mode.ordinal()];
	}

	private static void follow(BlockState state, Level level, BlockPos pos) {
		if (!(state.getBlock() instanceof MachineBlock)) {
			return;
		}
		boolean powered = level.hasNeighborSignal(pos);
		if (powered == state.getValue(POWERED)) {
			return;
		}
		level.setBlock(pos, state.setValue(POWERED, powered), Block.UPDATE_CLIENTS);
		RedstoneControl mode = state.getValue(RedstoneControl.PROPERTY);
		if (mode != RedstoneControl.IGNORE && level.getBlockEntity(pos) instanceof MachineBlockEntity machine) {
			machine.setEnabled(mode.wants(powered));
		}
	}

	@Override
	protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, @Nullable Orientation orientation, boolean movedByPiston) {
		if (!level.isClientSide()) {
			follow(state, level, pos);
		}
	}

	/** Placed: checks its input next tick, when it may change its state. */
	@Override
	protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean movedByPiston) {
		super.onPlace(state, level, pos, old, movedByPiston);
		if (!level.isClientSide() && !old.is(this)) {
			level.scheduleTick(pos, this, 1);
		}
	}

	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		follow(state, level, pos);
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

	@Override
	protected boolean hasAnalogOutputSignal(BlockState state) {
		return true;
	}

	@Override
	protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos, Direction direction) {
		return level.getBlockEntity(pos) instanceof MachineBlockEntity machine ? machine.signal() : 0;
	}

	/** Tells a player something above the hotbar. */
	static void tell(Player player, Component text) {
		player.displayClientMessage(text, true);
	}
}
