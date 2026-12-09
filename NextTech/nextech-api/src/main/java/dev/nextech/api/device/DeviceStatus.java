package dev.nextech.api.device;

/** The registry's view of where a registered device is in its lifecycle. */
public enum DeviceStatus {
	/** The host is loaded and bound to this id. Capabilities can be looked up. */
	ACTIVE,
	/** The host's chunk is not loaded. The device still exists; nothing has been lost. */
	DORMANT,
	/**
	 * The registry has a record, but the host was proven missing while its chunk was loaded
	 * (see {@link OrphanReason}). Orphaned records are kept, never deleted silently, until an
	 * administrator purges them or a host claims the id again.
	 */
	ORPHANED
}
