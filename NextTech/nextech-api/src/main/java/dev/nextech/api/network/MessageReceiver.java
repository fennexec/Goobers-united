package dev.nextech.api.network;

import dev.nextech.api.id.NamespacedId;

import java.util.Map;

/**
 * Capability ({@link dev.nextech.api.capability.NexTechCapabilities#MESSAGE_RECEIVER}): the message
 * handlers of a network device (M5.2, docs/NETWORK_SYSTEM.md §17.8). The device must also expose
 * {@link NetworkDevice}; declare both in the {@code DeviceType}.
 *
 * <p>NexTech installs the handlers itself when the device is admitted and online, and removes them on
 * every path that takes it offline (chunk unload, removal, rebind, reconfiguration, server stop).
 * There is no way to register a handler by hand: register nothing on bind, just expose this.
 *
 * <p>Contract:
 * <ul>
 *   <li>{@link #handlers()} is called on the server thread, once per installation; it must be cheap
 *       and free of side effects and return the same handlers for the lifetime of this capability
 *       object. A changed declaration takes effect when the host is bound again or reconfigured.</li>
 *   <li>At most {@link NetworkLimits#MAX_HANDLERS_PER_DEVICE} entries, no {@code null} keys or values.
 *       An invalid declaration, or one that throws, installs <em>no</em> handler; the device stays
 *       online and the problem is reported.</li>
 *   <li>Routers cannot receive messages: a router exposing this is reported and installs nothing.</li>
 *   <li>Handlers run on the server thread in the network phase, must not block and must not load
 *       chunks. Messages they send are delivered in a later tick.</li>
 * </ul>
 */
public interface MessageReceiver {
	/**
	 * Returns the handlers by channel.
	 *
	 * @return the handlers; installed in channel order
	 */
	Map<NamespacedId, MessageHandler> handlers();
}
