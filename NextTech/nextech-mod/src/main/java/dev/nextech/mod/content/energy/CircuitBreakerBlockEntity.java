package dev.nextech.mod.content.energy;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.energy.EnergyConnector;
import dev.nextech.core.capability.SimpleCapabilityContainer;
import dev.nextech.core.energy.BreakerSettings;
import dev.nextech.core.energy.NodeStatus;
import dev.nextech.mod.config.NexTechConfig;
import dev.nextech.mod.device.state.DeviceStateSpec;
import dev.nextech.mod.energy.BreakerState;
import dev.nextech.mod.energy.EnergyBreakerHost;
import dev.nextech.mod.energy.EnergyMirrorHost;
import dev.nextech.mod.energy.EnergyWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Host of the circuit breaker. Capacity and trip time come from the config ({@code energy.breaker*});
 * the threshold is the breaker's own setting kept in its {@link BreakerState} (server default when
 * unset), applied by {@code EnergyWorld}. The trip state and settings live in the device state store
 * under {@link #STATE}.
 */
public final class CircuitBreakerBlockEntity extends EnergyDeviceBlockEntity implements EnergyBreakerHost, EnergyMirrorHost, dev.nextech.mod.device.MovingPartHost {
	private final dev.nextech.mod.device.Swing swing = new dev.nextech.mod.device.Swing();

	@Override
	public dev.nextech.mod.device.Swing swing() {
		return swing;
	}

	/** Persistent trip state spec. */
	public static final DeviceStateSpec<BreakerState> STATE = BreakerState.spec(EnergyDeviceTypes.CIRCUIT_BREAKER.id());

	private BreakerSettings settings = settingsFromConfig();

	public CircuitBreakerBlockEntity(BlockPos pos, BlockState state) {
		super(EnergyContent.CIRCUIT_BREAKER_BLOCK_ENTITY, pos, state);
	}

	private static BreakerSettings settingsFromConfig() {
		return new BreakerSettings(NexTechConfig.get(NexTechConfig.BREAKER_TRIP_THRESHOLD), NexTechConfig.get(NexTechConfig.BREAKER_TRIP_TICKS), true);
	}

	@Override
	public DeviceType deviceType() {
		return EnergyDeviceTypes.CIRCUIT_BREAKER;
	}

	@Override
	protected void buildCapabilities(SimpleCapabilityContainer.Builder builder) {
		settings = settingsFromConfig();
		long capacity = NexTechConfig.get(NexTechConfig.BREAKER_CAPACITY);
		EnergyConnector connector = () -> capacity;
		builder.add(NexTechCapabilities.ENERGY_CONNECTOR, connector);
	}

	@Override
	public BreakerSettings breakerSettings() {
		return settings;
	}

	@Override
	public DeviceStateSpec<BreakerState> breakerStateSpec() {
		return STATE;
	}

	@Override
	public BlockState mirror(BlockState current, NodeStatus status, EnergyWorld world) {
		return deviceId().map(id -> current.setValue(CircuitBreakerBlock.TRIPPED, world.breakerState(id, STATE).tripped())).orElse(current);
	}
}
