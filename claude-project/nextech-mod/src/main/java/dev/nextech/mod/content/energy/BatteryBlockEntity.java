package dev.nextech.mod.content.energy;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.core.capability.SimpleCapabilityContainer;
import dev.nextech.core.energy.NodeStatus;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.device.state.DeviceStateSpec;
import dev.nextech.mod.energy.EnergyMirrorHost;
import dev.nextech.mod.energy.EnergyStorageState;
import dev.nextech.mod.energy.EnergyWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Host of the battery. Its {@link SimpleEnergyStorage} is owned by the energy world, keyed by the
 * device UUID, and persisted through the device state store under {@link #STATE}. The block entity
 * stores nothing but the id: the charge is never written to block-entity NBT.
 */
public final class BatteryBlockEntity extends EnergyDeviceBlockEntity implements EnergyMirrorHost {
	/** Capacity in FE. */
	public static final long CAPACITY = 100_000;
	/** Charge and discharge rate in FE/t (network side). */
	public static final long RATE = 512;
	/** Persistent state spec (stored energy and charge remainder). */
	public static final DeviceStateSpec<EnergyStorageState> STATE = EnergyStorageState.spec(EnergyDeviceTypes.BATTERY.id());

	public BatteryBlockEntity(BlockPos pos, BlockState state) {
		super(EnergyContent.BATTERY_BLOCK_ENTITY, pos, state);
	}

	@Override
	public DeviceType deviceType() {
		return EnergyDeviceTypes.BATTERY;
	}

	@Override
	protected void buildCapabilities(SimpleCapabilityContainer.Builder builder) {
		NexTechRuntime.energy().ifPresent(world -> deviceId().ifPresent(id ->
				builder.add(NexTechCapabilities.ENERGY_STORAGE, world.storage(id, STATE, () -> new SimpleEnergyStorage(CAPACITY, RATE, RATE)))));
	}

	@Override
	public BlockState mirror(BlockState current, NodeStatus status, EnergyWorld world) {
		return capabilities().get(NexTechCapabilities.ENERGY_STORAGE)
				.map(s -> current.setValue(BatteryBlock.CHARGE, BatteryBlock.level(s.stored(), s.capacity())))
				.orElse(current);
	}
}
