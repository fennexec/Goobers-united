package dev.grimm.tides.platform;

import java.util.function.Function;

/** Creates {@link Event}s. */
public final class EventFactory {

	private EventFactory() {}

	/** {@code invokerFactory} turns the current listeners into one listener that calls them all. */
	public static <T> Event<T> createArrayBacked(Class<T> type, Function<T[], T> invokerFactory) {
		return new Event<>(type, invokerFactory);
	}
}
