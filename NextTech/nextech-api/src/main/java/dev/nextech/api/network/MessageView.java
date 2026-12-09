package dev.nextech.api.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;

import java.util.List;
import java.util.Objects;

/**
 * What an {@link AccessPolicy} sees of a message: never the payload.
 *
 * @param source             the sender
 * @param sourceAddress      its address
 * @param destination        the receiver
 * @param destinationAddress its address
 * @param channel            the channel
 * @param size               the payload size in bytes
 * @param routers            the routers on the route, in order (empty within one network)
 */
public record MessageView(DeviceId source, Ipv4Address sourceAddress, DeviceId destination, Ipv4Address destinationAddress,
		NamespacedId channel, int size, List<DeviceId> routers) {

	/**
	 * Validates the view and copies the router list.
	 *
	 * @throws NullPointerException if any component is null
	 */
	public MessageView {
		Objects.requireNonNull(source, "source");
		Objects.requireNonNull(sourceAddress, "sourceAddress");
		Objects.requireNonNull(destination, "destination");
		Objects.requireNonNull(destinationAddress, "destinationAddress");
		Objects.requireNonNull(channel, "channel");
		routers = List.copyOf(routers);
	}
}
