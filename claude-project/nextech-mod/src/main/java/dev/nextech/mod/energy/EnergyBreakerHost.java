package dev.nextech.mod.energy;

import dev.nextech.core.energy.BreakerSettings;
import dev.nextech.mod.device.state.DeviceStateSpec;

/**
 * A connector host that is a circuit breaker. Its host must also expose an
 * {@link dev.nextech.api.energy.EnergyConnector} capability: its capacity is the breaker's hard
 * transfer limit.
 *
 * <p>The breaker's trip state is owned by {@link EnergyWorld} and stored in the device state store
 * under {@link #breakerStateSpec()}, keyed by device UUID (never in block-entity NBT).
 */
public interface EnergyBreakerHost extends EnergyNodeHost {
	/**
	 * Trip settings, read when the breaker node is created.
	 *
	 * @return the settings
	 */
	BreakerSettings breakerSettings();

	/**
	 * State spec under which the trip state of this breaker type is persisted.
	 *
	 * @return the spec
	 */
	DeviceStateSpec<BreakerState> breakerStateSpec();
}
