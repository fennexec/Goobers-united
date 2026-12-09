package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.NetworkRole;

import java.util.List;
import java.util.Objects;

/**
 * What {@link NetworkEngine#planReconfigure} worked out for a device whose declared role or
 * interfaces changed (docs/NETWORK_SYSTEM.md §17.3 S2). Planning changes nothing. The plan names
 * every setting the change would set aside ({@link #quarantine()}), so the caller can reserve room
 * to keep them <em>before</em> {@link NetworkEngine#commitReconfigure} changes anything.
 *
 * <p>A plan is valid only for the engine that made it, and only until that engine changes: a commit
 * of an outdated plan is refused ({@link ReconfigureResult.Status#STALE_PLAN}) and changes nothing.
 */
public final class ReconfigurePlan {

	/** The planning outcome. */
	public enum Status {
		/** The declaration differs from the stored one; {@link #quarantine()} lists what would be set aside. */
		CHANGE,
		/** The declaration equals the stored one; nothing to do. */
		UNCHANGED,
		/** The device is not registered. */
		UNKNOWN_DEVICE,
		/** The declaration is invalid (same rules as {@link NetworkEngine#register(DeviceId, NetworkRole, List)}). */
		INVALID_INTERFACES
	}

	private final NetworkEngine engine;
	private final Status status;
	private final DeviceId device;
	private final NetworkRole fromRole;
	private final List<InterfaceSpec> fromInterfaces;
	private final NetworkRole toRole;
	private final List<InterfaceSpec> toInterfaces;
	private final List<QuarantinedSetting> quarantine;
	private final long stamp;
	/** For each new interface index: whether the interface at that index is kept. */
	private final boolean[] kept;

	ReconfigurePlan(NetworkEngine engine, Status status, DeviceId device, NetworkRole fromRole, List<InterfaceSpec> fromInterfaces,
			NetworkRole toRole, List<InterfaceSpec> toInterfaces, List<QuarantinedSetting> quarantine, long stamp, boolean[] kept) {
		this.engine = Objects.requireNonNull(engine, "engine");
		this.status = Objects.requireNonNull(status, "status");
		this.device = Objects.requireNonNull(device, "device");
		this.fromRole = fromRole;
		this.fromInterfaces = fromInterfaces == null ? List.of() : List.copyOf(fromInterfaces);
		this.toRole = toRole;
		this.toInterfaces = toInterfaces == null ? List.of() : List.copyOf(toInterfaces);
		this.quarantine = List.copyOf(quarantine);
		this.stamp = stamp;
		this.kept = kept == null ? new boolean[0] : kept.clone();
	}

	/**
	 * Returns the planning outcome.
	 *
	 * @return the status
	 */
	public Status status() {
		return status;
	}

	/**
	 * Returns the device.
	 *
	 * @return the device id
	 */
	public DeviceId device() {
		return device;
	}

	/**
	 * Returns the stored role, or {@code null} if the device is unknown.
	 *
	 * @return the role before the change
	 */
	public NetworkRole fromRole() {
		return fromRole;
	}

	/**
	 * Returns the stored interfaces (empty if the device is unknown).
	 *
	 * @return the interfaces before the change
	 */
	public List<InterfaceSpec> fromInterfaces() {
		return fromInterfaces;
	}

	/**
	 * Returns the declared role.
	 *
	 * @return the role after the change
	 */
	public NetworkRole toRole() {
		return toRole;
	}

	/**
	 * Returns the declared interfaces.
	 *
	 * @return the interfaces after the change
	 */
	public List<InterfaceSpec> toInterfaces() {
		return toInterfaces;
	}

	/**
	 * Returns every setting the change would set aside, in a fixed order (addressing, LAN groups,
	 * interfaces, cables, associations; each by index). Empty unless {@link Status#CHANGE}.
	 *
	 * @return the settings
	 */
	public List<QuarantinedSetting> quarantine() {
		return quarantine;
	}

	NetworkEngine engine() {
		return engine;
	}

	long stamp() {
		return stamp;
	}

	boolean kept(int newIndex) {
		return newIndex < kept.length && kept[newIndex];
	}
}
