package dev.nextech.api.network;

/** The state of one cable or wireless association, as reported by {@link NetworkEvent.ConnectionChanged}. */
public enum ConnectionState {
	/** No such connection is configured. */
	NONE,
	/** Configured, but carrying nothing now (an end is offline or disabled, the cable is disabled, the key changed, out of range). */
	DOWN,
	/** Configured and joining its two interfaces now. */
	UP
}
