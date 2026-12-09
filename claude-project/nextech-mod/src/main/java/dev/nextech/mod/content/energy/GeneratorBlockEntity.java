package dev.nextech.mod.content.energy;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.energy.EnergyProducer;
import dev.nextech.core.capability.SimpleCapabilityContainer;
import dev.nextech.core.energy.NodeStatus;
import dev.nextech.mod.energy.EnergyMirrorHost;
import dev.nextech.mod.energy.EnergyWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Host of the generator: a constant producer of {@link #OUTPUT} FE/t. It needs no fuel in M3.
 * Offered energy that the grid does not take is never created (docs/POWER_SYSTEM.md §5.2).
 */
public final class GeneratorBlockEntity extends EnergyDeviceBlockEntity implements EnergyMirrorHost {
	/** Output in FE/t. */
	public static final long OUTPUT = 128;

	public GeneratorBlockEntity(BlockPos pos, BlockState state) {
		super(EnergyContent.GENERATOR_BLOCK_ENTITY, pos, state);
	}

	@Override
	public DeviceType deviceType() {
		return EnergyDeviceTypes.GENERATOR;
	}

	@Override
	protected void buildCapabilities(SimpleCapabilityContainer.Builder builder) {
		builder.add(NexTechCapabilities.ENERGY_PRODUCER, new EnergyProducer() {
			@Override
			public long maxProduction() {
				return OUTPUT;
			}

			@Override
			public long offer() {
				return OUTPUT;
			}

			@Override
			public void onProduced(long accepted) {
			}
		});
	}

	@Override
	public BlockState mirror(BlockState current, NodeStatus status, EnergyWorld world) {
		return current.setValue(GeneratorBlock.ACTIVE, status.produced() > 0);
	}
}
