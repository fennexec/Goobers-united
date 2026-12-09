package dev.nextech.mod.content.energy;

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
 */
public final class PowerSwitchBlock extends EnergyDeviceBlock {
	/** Codec required by vanilla block serialization. */
	public static final MapCodec<PowerSwitchBlock> CODEC = simpleCodec(PowerSwitchBlock::new);
	/** Switch state: {@code true} = closed (conducting). */
	public static final BooleanProperty CLOSED = BooleanProperty.create("closed");

	public PowerSwitchBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(CLOSED, false));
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
			return InteractionResult.SUCCESS;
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
		builder.add(CLOSED);
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new PowerSwitchBlockEntity(pos, state);
	}
}
