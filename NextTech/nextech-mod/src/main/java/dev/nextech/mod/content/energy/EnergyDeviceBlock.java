package dev.nextech.mod.content.energy;

import dev.nextech.mod.device.DeviceHostBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Base block of NexTech energy devices. Using it with an empty hand sends the server's view of
 * the device and its grid node to the player ({@link EnergyInspection}); the client only displays it.
 */
public abstract class EnergyDeviceBlock extends DeviceHostBlock implements EnergyBlock {
	protected EnergyDeviceBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (player instanceof ServerPlayer serverPlayer) {
			EnergyInspection.inspect(serverPlayer, level, pos);
		}
		return InteractionResult.SUCCESS_SERVER;
	}
}
