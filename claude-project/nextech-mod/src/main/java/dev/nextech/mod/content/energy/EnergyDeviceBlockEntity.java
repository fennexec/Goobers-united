package dev.nextech.mod.content.energy;

import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/** Base block entity of NexTech energy devices. Stores nothing but the device id (inherited). */
public abstract class EnergyDeviceBlockEntity extends DeviceHostBlockEntity {
	protected EnergyDeviceBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
		super(type, pos, state);
	}

	/** Asks the energy world to re-evaluate this device in the next TOPOLOGY phase (server only). */
	protected void markEnergyDirty() {
		if (level != null && !level.isClientSide()) {
			NexTechRuntime.energy().ifPresent(world -> deviceId().ifPresent(world::markDirty));
		}
	}
}
