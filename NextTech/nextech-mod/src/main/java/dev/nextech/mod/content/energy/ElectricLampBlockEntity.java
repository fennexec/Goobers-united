package dev.nextech.mod.content.energy;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.energy.EnergyConsumer;
import dev.nextech.core.capability.SimpleCapabilityContainer;
import dev.nextech.core.energy.NodeStatus;
import dev.nextech.mod.energy.EnergyMirrorHost;
import dev.nextech.mod.energy.EnergyWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** Host of the electric lamp: requests {@link #CONSUMPTION} FE/t every tick; lit only when fully served. */
public final class ElectricLampBlockEntity extends EnergyDeviceBlockEntity implements EnergyMirrorHost {
	/** Demand in FE/t. */
	public static final long CONSUMPTION = 32;

	public ElectricLampBlockEntity(BlockPos pos, BlockState state) {
		super(EnergyContent.ELECTRIC_LAMP_BLOCK_ENTITY, pos, state);
	}

	@Override
	public DeviceType deviceType() {
		return EnergyDeviceTypes.ELECTRIC_LAMP;
	}

	@Override
	protected void buildCapabilities(SimpleCapabilityContainer.Builder builder) {
		builder.add(NexTechCapabilities.ENERGY_CONSUMER, new EnergyConsumer() {
			@Override
			public long maxConsumption() {
				return CONSUMPTION;
			}

			@Override
			public long request() {
				return CONSUMPTION;
			}

			@Override
			public void onReceived(long received, long requested) {
			}
		});
	}

	@Override
	public BlockState mirror(BlockState current, NodeStatus status, EnergyWorld world) {
		return current.setValue(ElectricLampBlock.LIT, status.requested() > 0 && status.received() >= status.requested());
	}
}
