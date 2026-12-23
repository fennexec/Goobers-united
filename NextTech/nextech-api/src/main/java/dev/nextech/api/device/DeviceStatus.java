package dev.nextech.api.device;

/** The registry's view of where a registered device is in its lifecycle. */
public enum DeviceStatus {
	/** The host is loaded and bound to this id. Capabilities can be looked up. */
	ACTIVE,
	/** The host's chunk is not loaded. The device still exists; nothing has been lost. */
	DORMANT,
	/**
	 * Picked up and carried as an item: the device exists, keeps its data and owner, and is nowhere in the
	 * world. {@link DeviceInfo#location()} is where it was picked up. Placing its item makes it ACTIVE there.
	 */
	STOWED,
	/**
	 * The registry has a record, but the host was proven missing while its chunk was loaded
	 * (see {@link OrphanReason}). Orphaned records are kept, never deleted silently, until an
	 * administrator purges them or a host claims the id again.
	 */
	ORPHANED
}
