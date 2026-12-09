package dev.nextech.api.device;

/** Why a device record became {@link DeviceStatus#ORPHANED}. */
public enum OrphanReason {
	/** The host's chunk loaded, but no host block entity claimed the id. */
	HOST_MISSING,
	/** Another device's host now occupies the recorded location. */
	REPLACED,
	/** A loaded host disappeared without a removal notification (detected by the liveness sweep). */
	HOST_LOST,
	/** A conflict was found while loading persisted data (for example two records at one location). */
	REGISTRY_CONFLICT
}
