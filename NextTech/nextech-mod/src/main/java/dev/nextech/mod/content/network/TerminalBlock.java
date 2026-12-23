package dev.nextech.mod.content.network;

import dev.nextech.mod.device.DeviceMounting;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.item.context.BlockPlaceContext;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * The terminal: use it to see its address and ping every other terminal it can reach; sneak-use to
 * change its redstone channel. A redstone pulse into it pulses every reachable terminal on the same
 * channel; it lights up and gives a redstone pulse whenever it receives a message.
 */
public final class TerminalBlock extends NetworkBlock {
	/** Lit (and giving a redstone signal) for a moment after receiving a message. */
	public static final BooleanProperty LIT = BlockStateProperties.LIT;
	/** Receiving redstone power (for edge detection). */
	public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
	/** Fully powered and so on the network (server mirror; the screen is dark without it). */
	public static final BooleanProperty ONLINE = BooleanProperty.create("online");
	/** Longest pulse a signal may ask for, ticks (10 seconds). */
	public static final int MAX_PULSE_TICKS = 200;
	/** How long a received message lights the terminal, ticks (and the default signal pulse). */
	public static final int PULSE_TICKS = 10;

	/** Floor, wall mounting (H3); shapes in pixels, facing north. */
	static final DeviceMounting MOUNTING = new DeviceMounting(DeviceMounting.FLOOR_OR_WALL,
			new double[][] {{2, 0, 5, 14, 12, 11}}, new double[][] {{2, 2, 10, 14, 14, 16}});

	public TerminalBlock(Properties properties) {
		super(NetworkKind.TERMINAL, properties);
		registerDefaultState(MOUNTING.defaults(stateDefinition.any().setValue(LIT, false).setValue(POWERED, false).setValue(ONLINE, false)));
	}

	@Override
	protected MapCodec<? extends NetworkBlock> codec() {
		return NetworkContent.TERMINAL_CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(LIT, POWERED, ONLINE);
		MOUNTING.addProperties(builder);
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new TerminalBlockEntity(pos, state);
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (player instanceof ServerPlayer serverPlayer && level.getBlockEntity(pos) instanceof TerminalBlockEntity terminal) {
			if (player.isShiftKeyDown()) {
				terminal.cycleChannel(serverPlayer); // settings work without power: they are kept for when it returns
			} else if (!terminal.hasPower()) {
				terminal.showStatus(serverPlayer);
				serverPlayer.displayClientMessage(net.minecraft.network.chat.Component.literal("No power: this terminal needs "
						+ NetworkKind.TERMINAL.consumption() + " FE/t from a generator, solar panel, battery or energy cable touching it")
						.withStyle(net.minecraft.ChatFormatting.RED), true);
			} else {
				terminal.showStatus(serverPlayer);
				terminal.pingAll(serverPlayer);
			}
			return InteractionResult.SUCCESS_SERVER;
		}
		return InteractionResult.PASS;
	}

	@Override
	protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbor, @Nullable Orientation orientation, boolean moved) {
		if (level.isClientSide()) {
			return;
		}
		boolean powered = level.hasNeighborSignal(pos);
		if (powered == state.getValue(POWERED)) {
			return;
		}
		level.setBlock(pos, state.setValue(POWERED, powered), Block.UPDATE_CLIENTS);
		if (powered && !state.getValue(LIT) && level.getBlockEntity(pos) instanceof TerminalBlockEntity terminal) {
			terminal.sendSignal();
		}
	}

	/**
	 * Lights the terminal and gives a redstone pulse.
	 *
	 * @param level the level
	 * @param pos   the terminal
	 */
	void pulse(ServerLevel level, BlockPos pos) {
		pulse(level, pos, PULSE_TICKS);
	}

	/**
	 * Lights the terminal and gives a redstone pulse of a number of ticks. A pulse that arrives while
	 * the terminal is already lit is merged into the running one (not extended): the output goes off
	 * when the first pulse ends. The end is a vanilla scheduled block tick, saved with the chunk, so
	 * an output cannot stay on across unloads or restarts.
	 *
	 * @param level the level
	 * @param pos   the terminal
	 * @param ticks 1 to {@link #MAX_PULSE_TICKS}
	 */
	void pulse(ServerLevel level, BlockPos pos, int ticks) {
		BlockState state = level.getBlockState(pos);
		if (!state.is(this)) {
			return;
		}
		if (state.getValue(LIT) && level.getBlockTicks().hasScheduledTick(pos, this)) {
			return; // merged into the running pulse
		}
		if (!state.getValue(LIT)) {
			level.setBlock(pos, state.setValue(LIT, true), Block.UPDATE_ALL);
		}
		level.scheduleTick(pos, this, Math.max(1, Math.min(MAX_PULSE_TICKS, ticks)));
	}

	/**
	 * Makes sure a lit terminal goes off: a terminal found lit with no end scheduled (data from an
	 * older version, or an edited world) gets the default pulse end.
	 *
	 * @param level the level
	 * @param pos   the terminal
	 */
	void recoverPulse(ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (state.is(this) && state.getValue(LIT) && !level.getBlockTicks().hasScheduledTick(pos, this)) {
			level.scheduleTick(pos, this, PULSE_TICKS);
		}
	}

	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		if (state.getValue(LIT)) {
			level.setBlock(pos, state.setValue(LIT, false), Block.UPDATE_ALL);
		}
	}

	@Override
	protected boolean isSignalSource(BlockState state) {
		return true;
	}

	@Override
	protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
		return state.getValue(LIT) ? 15 : 0;
	}

	@Override
	public DeviceMounting mounting() {
		return MOUNTING;
	}
}
