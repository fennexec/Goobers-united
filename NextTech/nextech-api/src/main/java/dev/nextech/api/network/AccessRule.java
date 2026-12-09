package dev.nextech.api.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;

import java.util.Objects;
import java.util.Optional;

/**
 * One allow or deny rule (docs/NETWORK_SYSTEM.md §8). On a destination device it decides who may
 * message it; on a router, what may cross it.
 *
 * @param action      allow or deny
 * @param source      which senders it matches
 * @param destination which receivers it matches
 * @param channel     the channel it matches, or empty for every channel
 */
public record AccessRule(AccessAction action, AccessSelector source, AccessSelector destination, Optional<NamespacedId> channel) {

	/**
	 * Validates the rule.
	 *
	 * @throws NullPointerException if any component is null
	 */
	public AccessRule {
		Objects.requireNonNull(action, "action");
		Objects.requireNonNull(source, "source");
		Objects.requireNonNull(destination, "destination");
		Objects.requireNonNull(channel, "channel");
	}

	/**
	 * A rule for messages from some senders on every channel, to any receiver.
	 *
	 * @param action allow or deny
	 * @param source which senders it matches
	 * @return the rule
	 */
	public static AccessRule from(AccessAction action, AccessSelector source) {
		return new AccessRule(action, source, AccessSelector.ANY, Optional.empty());
	}

	/**
	 * Tests a message.
	 *
	 * @param sourceDevice       the sender
	 * @param sourceAddress      its address
	 * @param destinationDevice  the receiver
	 * @param destinationAddress its address
	 * @param messageChannel     the channel
	 * @return whether the rule applies
	 */
	public boolean matches(DeviceId sourceDevice, Ipv4Address sourceAddress, DeviceId destinationDevice, Ipv4Address destinationAddress,
			NamespacedId messageChannel) {
		return source.matches(sourceDevice, sourceAddress) && destination.matches(destinationDevice, destinationAddress)
				&& (channel.isEmpty() || channel.get().equals(messageChannel));
	}
}
