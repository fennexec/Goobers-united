package dev.nextech.mod.content.energy;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.energy.EnergyConnector;
import dev.nextech.core.capability.SimpleCapabilityContainer;
import dev.nextech.mod.energy.EnergySwitchHost;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** Host of the power switch: a connector of {@link #CAPACITY} FE/t whose state is its block state. */
public final class PowerSwitchBlockEntity extends EnergyDeviceBlockEntity implements EnergySwitchHost, dev.nextech.mod.device.MovingPartHost {
	private final dev.nextech.mod.device.Swing swing = new dev.nextech.mod.device.Swing();

	@Override
	public dev.nextech.mod.device.Swing swing() {
		return swing;
	}

	/** Transfer capacity in FE/t while closed. */
	public static final long CAPACITY = 4096;

	public PowerSwitchBlockEntity(BlockPos pos, BlockState state) {
		super(EnergyContent.POWER_SWITCH_BLOCK_ENTITY, pos, state);
	}

	@Override
	public DeviceType deviceType() {
		return EnergyDeviceTypes.POWER_SWITCH;
	}

	@Override
	protected void buildCapabilities(SimpleCapabilityContainer.Builder builder) {
		EnergyConnector connector = () -> CAPACITY;
		builder.add(NexTechCapabilities.ENERGY_CONNECTOR, connector);
	}

	@Override
	public boolean switchClosed() {
		BlockState state = getBlockState();
		return state.hasProperty(PowerSwitchBlock.CLOSED) && state.getValue(PowerSwitchBlock.CLOSED);
	}
}
