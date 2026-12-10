package dev.nextech.api.network;

/**
 * Receives a device's messages on one channel. Called on the server thread during the network
 * phase; it must not block. It may send messages (they are delivered in a later tick). An
 * exception it throws becomes {@link DeliveryResult#HANDLER_FAILED} and does not stop delivery.
 *
 * <p>Devices declare their handlers through {@link MessageReceiver} (M5.2): NexTech installs them while
 * the device is admitted and online and removes them whenever it goes offline or is bound again, so a
 * handler is never called for a host that is no longer live. Handlers are never saved.
 */
@FunctionalInterface
public interface MessageHandler {
	/**
	 * Handles one message.
	 *
	 * @param message the message
	 */
	void receive(Message message);
}
