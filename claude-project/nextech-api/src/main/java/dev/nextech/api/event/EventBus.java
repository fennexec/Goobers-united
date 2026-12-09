package dev.nextech.api.event;

import java.util.function.Consumer;

/**
 * A synchronous, typed event bus.
 *
 * <p>Listeners run on the posting thread (the server thread for every NexTech event), in
 * subscription order. That makes dispatch deterministic. An exception from one listener is
 * reported and does not stop the others.
 */
public interface EventBus {

	/**
	 * Subscribes to an event type and all its subtypes.
	 *
	 * @param type     the event type
	 * @param listener the listener
	 * @param <E>      the event type
	 * @return a handle that unsubscribes
	 */
	<E> Subscription subscribe(Class<E> type, Consumer<? super E> listener);

	/**
	 * Delivers an event to all matching listeners.
	 *
	 * @param event the event
	 */
	void post(Object event);

	/** A subscription handle. */
	@FunctionalInterface
	interface Subscription extends AutoCloseable {
		/** Removes the listener. Calling it again has no effect. */
		@Override
		void close();
	}
}
