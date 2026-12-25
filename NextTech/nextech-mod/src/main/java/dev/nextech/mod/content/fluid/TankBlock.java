package dev.nextech.mod.content.fluid;

import com.mojang.serialization.MapCodec;
import dev.nextech.mod.device.DeviceHostBlock;
import dev.nextech.mod.fluid.FluidData;
import dev.nextech.mod.fluid.TankBanks;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorageUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** A tank: holds one fluid; tanks that touch are one ({@link TankBanks}). Buckets fill and empty it. */
public final class TankBlock extends DeviceHostBlock {
	private static final MapCodec<TankBlock> CODEC = simpleCodec(TankBlock::new);

	public TankBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return CODEC;
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new TankBlockEntity(pos, state);
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		if (net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext.withConstant(stack).find(net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage.ITEM) == null) {
			return stack.isEmpty() ? InteractionResult.TRY_WITH_EMPTY_HAND : InteractionResult.PASS; // pipes and blocks go beside it without sneaking
		}
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (level.getBlockEntity(pos) instanceof TankBlockEntity tank && tank.storage() instanceof TankBanks.Bank bank) {
			FluidStorageUtil.interactWithFluidStorage(bank, player, hand);
			tell(player, tank);
		}
		return InteractionResult.SUCCESS_SERVER; // also when nothing fits: the bucket is not poured out beside the tank
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (!level.isClientSide() && level.getBlockEntity(pos) instanceof TankBlockEntity tank) {
			tell(player, tank);
		}
		return InteractionResult.SUCCESS;
	}

	private static void tell(Player player, TankBlockEntity tank) {
		if (tank.storage() instanceof TankBanks.Bank bank) {
			player.displayClientMessage(Component.literal(FluidData.text(bank.variant, bank.amount, bank.getCapacity())
					+ (bank.tanks().size() > 1 ? " in " + bank.tanks().size() + " tanks" : "")), true);
		}
	}

	@Override
	protected boolean hasAnalogOutputSignal(BlockState state) {
		return true;
	}

	@Override
	protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos, Direction direction) {
		return level.getBlockEntity(pos) instanceof TankBlockEntity tank ? tank.signal() : 0;
	}

	/** No walls between tanks that touch. */
	@Override
	protected boolean skipRendering(BlockState state, BlockState beside, Direction side) {
		return beside.is(this) || super.skipRendering(state, beside, side);
	}

	@Override
	protected float getShadeBrightness(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos) {
		return 1;
	}

	@Override
	protected boolean propagatesSkylightDown(BlockState state) {
		return true;
	}
}
