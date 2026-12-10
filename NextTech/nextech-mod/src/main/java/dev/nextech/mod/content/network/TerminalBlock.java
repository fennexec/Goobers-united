package dev.nextech.mod.content.network;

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
	/** How long a received message lights the terminal, ticks. */
	public static final int PULSE_TICKS = 10;

	public TerminalBlock(Properties properties) {
		super(NetworkKind.TERMINAL, properties);
		registerDefaultState(stateDefinition.any().setValue(LIT, false).setValue(POWERED, false));
	}

	@Override
	protected MapCodec<? extends NetworkBlock> codec() {
		return NetworkContent.TERMINAL_CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(LIT, POWERED);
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
				terminal.cycleChannel(serverPlayer);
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
		BlockState state = level.getBlockState(pos);
		if (!state.is(this)) {
			return;
		}
		if (!state.getValue(LIT)) {
			level.setBlock(pos, state.setValue(LIT, true), Block.UPDATE_ALL);
		}
		level.scheduleTick(pos, this, PULSE_TICKS);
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
}
