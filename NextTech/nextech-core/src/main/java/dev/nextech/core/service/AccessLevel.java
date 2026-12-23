package dev.nextech.core.service;

/** What a laptop may do with a server's services (M11), in increasing order. */
public enum AccessLevel {
	/** Nothing (the default for every laptop). */
	NONE,
	/** Read the Status service (and save its reports). */
	VIEW,
	/** VIEW, and invoke the control points the owner exposes (M11.3). */
	CONTROL;

	/**
	 * Whether this level includes another.
	 *
	 * @param needed the level an operation needs
	 * @return whether it is allowed
	 */
	public boolean allows(AccessLevel needed) {
		return compareTo(needed) >= 0;
	}
}
