package dev.nextech.mod;

import dev.nextech.api.device.DeviceStatus;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.fluid.FluidWorld;
import dev.nextech.mod.network.NetworkWorld;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/**
 * Holds the per-server runtime state (currently the {@link DeviceManager}). Exactly one server
 * runs at a time in a JVM (dedicated or integrated), and all access happens on its thread.
 */
public final class NexTechRuntime {
	@Nullable
	private static DeviceManager devices;
	@Nullable
	private static EnergyWorld energy;
	@Nullable
	private static NetworkWorld network;
	@Nullable
	private static FluidWorld fluids;

	private NexTechRuntime() {
	}

	static void start(DeviceManager manager, EnergyWorld energyWorld, NetworkWorld networkWorld) {
		if (devices != null) {
			NexTechLog.MAIN.error("A device manager was already active; replacing it");
			stop();
		}
		devices = manager;
		energy = energyWorld;
		network = networkWorld;
		fluids = new FluidWorld();
	}

	static void stop() {
		if (network != null) {
			network.close();
		}
		devices = null;
		energy = null;
		network = null;
		fluids = null;
	}

	/**
	 * Returns the network world of the running server.
	 *
	 * @return the network world, or empty if no server is running
	 */
	public static Optional<NetworkWorld> network() {
		return Optional.ofNullable(network);
	}

	/**
	 * Returns the pipes and tanks of the running server.
	 *
	 * @return the fluid world, or empty if no server is running
	 */
	public static Optional<FluidWorld> fluids() {
		return Optional.ofNullable(fluids);
	}

	/**
	 * Returns the energy world of the running server.
	 *
	 * @return the energy world, or empty if no server is running (always empty on a client-only JVM state)
	 */
	public static Optional<EnergyWorld> energy() {
		return Optional.ofNullable(energy);
	}

	/**
	 * Returns the device manager of the running server.
	 *
	 * @return the manager, or empty if no server is running
	 */
	public static Optional<DeviceManager> devices() {
		return Optional.ofNullable(devices);
	}

	/**
	 * Queues a host for identity reconciliation.
	 *
	 * @param host the host
	 */
	public static void queueHost(DeviceHostBlockEntity host) {
		if (devices != null) {
			devices.queueHost(host);
		} else {
			NexTechLog.DEVICES.warn("Device host at {} entered a level before the device manager started; it will be bound when its chunk reloads",
					host.getBlockPos());
		}
	}

	/**
	 * Reports that a host's block is being removed.
	 *
	 * @param host the host
	 */
	public static void hostRemoved(DeviceHostBlockEntity host) {
		if (devices != null) {
			devices.hostRemoved(host);
		}
	}

	/**
	 * Returns the registry status of a host's device.
	 *
	 * @param host the host
	 * @return the status, or empty on the client or before binding
	 */
	public static Optional<DeviceStatus> status(DeviceHostBlockEntity host) {
		return devices == null ? Optional.empty() : devices.status(host);
	}
}
