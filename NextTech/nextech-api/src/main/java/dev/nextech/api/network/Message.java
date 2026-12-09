package dev.nextech.api.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;

import java.util.Objects;

/**
 * A message as its receiver sees it.
 *
 * @param id                 the engine-wide message number, in submission order (from 1)
 * @param source             the sending device
 * @param sourceAddress      the sender's address when it was sent
 * @param destination        the receiving device
 * @param destinationAddress the receiver's address when it was sent
 * @param channel            what the message is about, for example {@code mymod:ping}
 * @param payload            the bytes
 * @param sentTick           the engine tick count when it was sent
 */
public record Message(long id, DeviceId source, Ipv4Address sourceAddress, DeviceId destination, Ipv4Address destinationAddress,
		NamespacedId channel, MessagePayload payload, long sentTick) {

	/**
	 * Validates the message.
	 *
	 * @throws NullPointerException if any component is null
	 */
	public Message {
		Objects.requireNonNull(source, "source");
		Objects.requireNonNull(sourceAddress, "sourceAddress");
		Objects.requireNonNull(destination, "destination");
		Objects.requireNonNull(destinationAddress, "destinationAddress");
		Objects.requireNonNull(channel, "channel");
		Objects.requireNonNull(payload, "payload");
	}
}
