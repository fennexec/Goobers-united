package dev.nextech.api.network;

/**
 * Capability ({@link dev.nextech.api.capability.NexTechCapabilities#NETWORK_SENDER}): the device sends
 * messages (M5.2, docs/NETWORK_SYSTEM.md §17.8). The device must also expose {@link NetworkDevice};
 * declare both in the {@code DeviceType}.
 *
 * <p>A device never names its own source address or id. NexTech gives it a {@link NetworkEndpoint}
 * bound to its identity through {@link #attached}, once per installation, and nothing else can make
 * one for it.
 *
 * <p>Contract:
 * <ul>
 *   <li><b>One object per host.</b> Return a new {@code NetworkSender} from each
 *       {@code buildCapabilities} call. If the same object is exposed by more than one live device,
 *       every one of them is refused an endpoint until only one exposes it.</li>
 *   <li>{@link #attached} runs on the server thread. Store the endpoint and return: it is not usable
 *       while {@code attached} runs ({@link NetworkEndpoint#isValid()} is {@code false} and sends are
 *       refused); it is from the moment {@code attached} returns. An exception it throws fails the
 *       installation (no handlers, no endpoint), which is reported and retried later.</li>
 *   <li>Keep the endpoint private. It stops working when the device's binding ends (unload, removal,
 *       rebind, reconfiguration, server stop); a new installation brings a new endpoint. There is no
 *       detach callback: check {@link NetworkEndpoint#isValid()} or the send result.</li>
 * </ul>
 */
public interface NetworkSender {
	/**
	 * Receives this installation's endpoint.
	 *
	 * @param endpoint the endpoint, bound to this device
	 */
	void attached(NetworkEndpoint endpoint);
}
