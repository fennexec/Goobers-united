package dev.nextech.api.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;

/**
 * A device's sending interface, bound to one installation of that device (M5.2,
 * docs/NETWORK_SYSTEM.md §17.8). Only NexTech creates working endpoints, and only for the device that
 * receives it through {@link NetworkSender#attached}: there is no way to send as another device.
 *
 * <p>All methods must be called on the server thread ({@link IllegalStateException} otherwise).
 * Sends follow the M4 message rules: checked at once, delivered in a later network phase, one final
 * {@link DeliveryResult} per accepted message, no retries.
 *
 * <p>When the endpoint is not usable, {@code send} refuses with {@link SendResult#SOURCE_UNAVAILABLE}
 * and queues nothing: while {@link NetworkSender#attached} runs, after the device's binding ended, while
 * its sender object is shared with another live device, and for a moment while NexTech checks newly
 * bound devices. After the server stopped, {@code send} throws {@link IllegalStateException}.
 */
public interface NetworkEndpoint {
	/**
	 * Returns the device this endpoint sends as.
	 *
	 * @return the device id
	 */
	DeviceId device();

	/**
	 * Returns whether a send could be accepted now (the endpoint is usable). Free of side effects.
	 *
	 * @return {@code true} if usable; {@code false} after the server stopped
	 */
	boolean isValid();

	/**
	 * Sends a message to a device.
	 *
	 * @param destination the receiving device
	 * @param channel     the channel
	 * @param payload     the payload
	 * @return the receipt
	 */
	SendReceipt send(DeviceId destination, NamespacedId channel, MessagePayload payload);

	/**
	 * Sends a message to a device and asks for its final result.
	 *
	 * @param destination the receiving device
	 * @param channel     the channel
	 * @param payload     the payload
	 * @param callback    called once with the final result, on the server thread in the network phase,
	 *                    if the message is accepted and this installation is still live then; may be null
	 * @return the receipt
	 */
	SendReceipt send(DeviceId destination, NamespacedId channel, MessagePayload payload, DeliveryCallback callback);

	/**
	 * Sends a message to an address (see {@code NetworkEngine} address rules).
	 *
	 * @param destination the address
	 * @param channel     the channel
	 * @param payload     the payload
	 * @return the receipt
	 */
	SendReceipt send(Ipv4Address destination, NamespacedId channel, MessagePayload payload);

	/**
	 * Sends a message to an address and asks for its final result.
	 *
	 * @param destination the address
	 * @param channel     the channel
	 * @param payload     the payload
	 * @param callback    as for {@link #send(DeviceId, NamespacedId, MessagePayload, DeliveryCallback)}
	 * @return the receipt
	 */
	SendReceipt send(Ipv4Address destination, NamespacedId channel, MessagePayload payload, DeliveryCallback callback);
}
