package dev.nextech.api.network;

/**
 * Receives a device's messages on one channel. Called on the server thread during the network
 * phase; it must not block. It may send messages (they are delivered in a later tick). An
 * exception it throws becomes {@link DeliveryResult#HANDLER_FAILED} and does not stop delivery.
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
