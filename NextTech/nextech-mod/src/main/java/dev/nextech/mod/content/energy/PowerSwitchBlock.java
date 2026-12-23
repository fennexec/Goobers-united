package dev.nextech.mod.content.energy;

import dev.nextech.mod.device.DeviceMounting;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.item.context.BlockPlaceContext;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Power switch. Using it toggles {@link #CLOSED}. The block state <b>is</b> the switch state (it is
 * world data, synchronised to clients by vanilla); an open switch carries nothing and is removed
 * from the energy topology in the next TOPOLOGY phase. Placed open, like a lever.
 *
 * <p>Redstone ({@link RedstoneControl}, off by default): sneak-use with an empty hand chooses whether a
 * signal closes it, opens it, or does nothing. {@link #POWERED} remembers the last input.
 */
public final class PowerSwitchBlock extends EnergyDeviceBlock implements DeviceMounting.MountedDevice {
	/** Codec required by vanilla block serialization. */
	public static final MapCodec<PowerSwitchBlock> CODEC = simpleCodec(PowerSwitchBlock::new);
	/** Switch state: {@code true} = closed (conducting). */
	public static final BooleanProperty CLOSED = BooleanProperty.create("closed");
	/** Whether its redstone input was on at the last check (vanilla's trapdoor rule). */
	public static final BooleanProperty POWERED = net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED;

	/** Floor, wall mounting (H3); shapes in pixels, facing north. */
	static final DeviceMounting MOUNTING = new DeviceMounting(DeviceMounting.FLOOR_OR_WALL,
			new double[][] {{2, 0, 6, 14, 12, 10}}, new double[][] {{2, 2, 12, 14, 14, 16}});

	public PowerSwitchBlock(Properties properties) {
		super(properties);
		registerDefaultState(MOUNTING.defaults(stateDefinition.any().setValue(CLOSED, false).setValue(POWERED, false)
				.setValue(RedstoneControl.PROPERTY, RedstoneControl.IGNORE)));
	}

	/** A change of the redstone input: remembered; acted on unless redstone is ignored. */
	private static void follow(BlockState state, Level level, BlockPos pos) {
		if (!(state.getBlock() instanceof PowerSwitchBlock)) {
			return;
		}
		boolean powered = level.hasNeighborSignal(pos);
		if (powered == state.getValue(POWERED)) {
			return;
		}
		level.setBlock(pos, state.setValue(POWERED, powered), Block.UPDATE_CLIENTS);
		RedstoneControl mode = state.getValue(RedstoneControl.PROPERTY);
		if (mode != RedstoneControl.IGNORE) {
			setClosed(level, pos, mode.wants(powered));
		}
	}

	/**
	 * Sets how it follows redstone; the current input applies at once.
	 *
	 * @param level the level (server)
	 * @param pos   the switch
	 * @param mode  the mode
	 * @return whether it changed
	 */
	public static boolean setRedstone(Level level, BlockPos pos, RedstoneControl mode) {
		BlockState state = level.getBlockState(pos);
		if (!(state.getBlock() instanceof PowerSwitchBlock) || state.getValue(RedstoneControl.PROPERTY) == mode) {
			return false;
		}
		boolean powered = level.hasNeighborSignal(pos);
		level.setBlock(pos, state.setValue(RedstoneControl.PROPERTY, mode).setValue(POWERED, powered), Block.UPDATE_ALL);
		if (mode != RedstoneControl.IGNORE) {
			setClosed(level, pos, mode.wants(powered));
		}
		return true;
	}

	/** Called when a neighbour changes: follows a change of the redstone input. */
	@Override
	protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, @Nullable net.minecraft.world.level.redstone.Orientation orientation,
			boolean movedByPiston) {
		if (!level.isClientSide()) {
			follow(state, level, pos);
		}
	}

	/** Placed (by hand, command or structure): checks its input next tick, when it may change its state. */
	@Override
	protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean movedByPiston) {
		super.onPlace(state, level, pos, old, movedByPiston);
		if (!level.isClientSide() && !old.is(this)) {
			level.scheduleTick(pos, this, 1);
		}
	}

	@Override
	protected void tick(BlockState state, net.minecraft.server.level.ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource random) {
		follow(state, level, pos);
	}


	/**
	 * Sets a switch. The same path serves players and {@code /nextech energy switch}.
	 *
	 * @param level  the level (server)
	 * @param pos    the switch position
	 * @param closed the new state
	 * @return {@code false} if there is no switch there or it already had that state
	 */
	public static boolean setClosed(Level level, BlockPos pos, boolean closed) {
		BlockState state = level.getBlockState(pos);
		if (!(state.getBlock() instanceof PowerSwitchBlock) || state.getValue(CLOSED) == closed) {
			return false;
		}
		level.setBlock(pos, state.setValue(CLOSED, closed), Block.UPDATE_ALL);
		level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.3f, closed ? 0.6f : 0.5f);
		return true;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide()) {
			if (!player.isShiftKeyDown()) {
				dev.nextech.mod.device.DeviceTouch.listener.touched(pos);
			}
			return InteractionResult.SUCCESS;
		}
		if (player.isShiftKeyDown()) {
			// sneak-use: how it follows redstone
			RedstoneControl next = state.getValue(RedstoneControl.PROPERTY).next();
			setRedstone(level, pos, next);
			player.displayClientMessage(Component.literal("Switch: redstone " + next.label()), true);
			return InteractionResult.SUCCESS_SERVER;
		}
		boolean closed = !state.getValue(CLOSED);
		setClosed(level, pos, closed);
		player.displayClientMessage(Component.literal("Switch " + (closed ? "closed" : "open")), true);
		return InteractionResult.SUCCESS_SERVER;
	}

	@Override
	protected MapCodec<? extends PowerSwitchBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(CLOSED, POWERED, RedstoneControl.PROPERTY);
		MOUNTING.addProperties(builder);
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new PowerSwitchBlockEntity(pos, state);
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
