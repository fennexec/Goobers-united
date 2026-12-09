package dev.nextech.mod.energy;

/**
 * A connector host that is a switch: while open it carries nothing and is removed from the
 * topology (docs/POWER_SYSTEM.md §8). Its host must also expose an
 * {@link dev.nextech.api.energy.EnergyConnector} capability for its transfer limit.
 *
 * <p>The switch state is owned by the host (NexTech's switch keeps it in its block state). When it
 * changes, the host calls {@link EnergyWorld#markDirty(dev.nextech.api.device.DeviceId)}.
 */
public interface EnergySwitchHost extends EnergyNodeHost {
	/**
	 * Current switch state.
	 *
	 * @return {@code true} if closed (conducting)
	 */
	boolean switchClosed();
}
