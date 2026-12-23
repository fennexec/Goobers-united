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

	/**
	 * A comparator's reading of a fill level, as vanilla containers do: 0 only when empty, 15 only
	 * when full, 1 to 14 in between.
	 *
	 * @param have what it holds
	 * @param max  what it can hold
	 * @return 0 to 15
	 */
	public static int comparatorSignal(long have, long max) {
		if (have <= 0 || max <= 0) {
			return 0;
		}
		if (have >= max) {
			return 15;
		}
		return 1 + (int) Math.min(13, have * 14 / max);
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
