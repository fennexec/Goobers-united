package dev.nextech.mod.content.energy;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.core.capability.SimpleCapabilityContainer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** Host of a cable: exposes one {@code nextech:energy_connector} with its tier's capacity. */
public final class CableBlockEntity extends EnergyDeviceBlockEntity {
	public CableBlockEntity(BlockPos pos, BlockState state) {
		super(EnergyContent.CABLE_BLOCK_ENTITY, pos, state);
	}

	/**
	 * Returns the tier of the hosting block.
	 *
	 * @return the tier
	 */
	public CableTier tier() {
		return getBlockState().getBlock() instanceof CableBlock cable ? cable.tier() : CableTier.COPPER;
	}

	@Override
	public DeviceType deviceType() {
		return tier().deviceType();
	}

	@Override
	protected void buildCapabilities(SimpleCapabilityContainer.Builder builder) {
		builder.add(NexTechCapabilities.ENERGY_CONNECTOR, tier().connector());
	}
}
