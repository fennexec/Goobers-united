package dev.nextech.api.network;

/**
 * A global access check added by a mod, run after the device and router rules (docs/NETWORK_SYSTEM.md
 * §8). It must be quick and free of side effects; it is called when a message is sent and again when
 * it is delivered. An exception counts as a deny.
 */
@FunctionalInterface
public interface AccessPolicy {
	/**
	 * Decides a message.
	 *
	 * @param message what is known about the message
	 * @return {@code false} to deny it
	 */
	boolean permits(MessageView message);
}
