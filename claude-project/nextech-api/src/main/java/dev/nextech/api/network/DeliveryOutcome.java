package dev.nextech.api.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;

import java.util.Objects;

/**
 * The final result of one message, as listed in a {@link MessageTickReport}.
 *
 * @param messageId   the message id
 * @param source      the sender
 * @param destination the receiver resolved when the message was sent
 * @param channel     the channel
 * @param result      the final result
 */
public record DeliveryOutcome(long messageId, DeviceId source, DeviceId destination, NamespacedId channel, DeliveryResult result) {

	/**
	 * Validates the outcome.
	 *
	 * @throws NullPointerException if any component is null
	 */
	public DeliveryOutcome {
		Objects.requireNonNull(source, "source");
		Objects.requireNonNull(destination, "destination");
		Objects.requireNonNull(channel, "channel");
		Objects.requireNonNull(result, "result");
	}
}
