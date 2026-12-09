package dev.nextech.mod.content.energy;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import org.jetbrains.annotations.Nullable;

/** Battery block. {@link #CHARGE} mirrors the charge level (0 empty, 1–3 partial, 4 full). */
public final class BatteryBlock extends EnergyDeviceBlock {
	/** Codec required by vanilla block serialization. */
	public static final MapCodec<BatteryBlock> CODEC = simpleCodec(BatteryBlock::new);
	/** Client-visible mirror of the charge level. Display only; the charge itself is never stored here. */
	public static final IntegerProperty CHARGE = IntegerProperty.create("charge", 0, 4);

	public BatteryBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(CHARGE, 0));
	}

	/**
	 * Maps a charge to the displayed level.
	 *
	 * @param stored   stored FE
	 * @param capacity capacity FE
	 * @return 0 when empty, 4 when full, otherwise 1–3
	 */
	public static int level(long stored, long capacity) {
		if (stored <= 0 || capacity <= 0) {
			return 0;
		}
		if (stored >= capacity) {
			return 4;
		}
		return 1 + (int) Math.min(2, stored / Math.max(1, capacity / 3));
	}

	@Override
	protected MapCodec<? extends BatteryBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(CHARGE);
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new BatteryBlockEntity(pos, state);
	}
}
