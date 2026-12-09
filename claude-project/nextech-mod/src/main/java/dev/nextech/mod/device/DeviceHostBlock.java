package dev.nextech.mod.device;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Base class for blocks that host a NexTech device through a {@link DeviceHostBlockEntity}.
 * Records the placing player as the owner of a newly created device.
 */
public abstract class DeviceHostBlock extends BaseEntityBlock {
	protected DeviceHostBlock(Properties properties) {
		super(properties);
	}

	@Override
	public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
		super.setPlacedBy(level, pos, state, placer, stack);
		if (!level.isClientSide() && placer instanceof Player player
				&& level.getBlockEntity(pos) instanceof DeviceHostBlockEntity host) {
			host.setPendingOwner(player.getUUID());
		}
	}
}
