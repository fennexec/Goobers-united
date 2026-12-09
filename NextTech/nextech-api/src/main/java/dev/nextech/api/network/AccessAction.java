package dev.nextech.api.network;

/** What an access rule does. */
public enum AccessAction {
	/** Lets matching messages through, unless a deny rule also matches. */
	ALLOW,
	/** Stops matching messages; deny always wins. */
	DENY
}
