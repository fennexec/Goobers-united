package dev.nextech.core.event;

import dev.nextech.api.event.EventBus;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Deterministic synchronous {@link EventBus}. Listeners are called in subscription order.
 * The listener list is copy-on-write, so subscribing or unsubscribing from inside a listener
 * is safe and takes effect on the next post.
 */
public final class SimpleEventBus implements EventBus {
	private final List<Entry<?>> listeners = new CopyOnWriteArrayList<>();
	private final BiConsumer<Object, RuntimeException> errorHandler;

	/**
	 * Creates a bus.
	 *
	 * @param errorHandler called with {@code (event, exception)} when a listener throws
	 */
	public SimpleEventBus(BiConsumer<Object, RuntimeException> errorHandler) {
		this.errorHandler = Objects.requireNonNull(errorHandler, "errorHandler");
	}

	@Override
	public <E> Subscription subscribe(Class<E> type, Consumer<? super E> listener) {
		Entry<E> entry = new Entry<>(Objects.requireNonNull(type, "type"), Objects.requireNonNull(listener, "listener"));
		listeners.add(entry);
		return () -> listeners.remove(entry);
	}

	@Override
	public void post(Object event) {
		Objects.requireNonNull(event, "event");
		for (Entry<?> entry : listeners) {
			try {
				entry.deliver(event);
			} catch (RuntimeException e) {
				errorHandler.accept(event, e);
			}
		}
	}

	/**
	 * Returns the number of listeners.
	 *
	 * @return the listener count
	 */
	public int listenerCount() {
		return listeners.size();
	}

	private record Entry<E>(Class<E> type, Consumer<? super E> listener) {
		void deliver(Object event) {
			if (type.isInstance(event)) {
				listener.accept(type.cast(event));
			}
		}
	}
}
