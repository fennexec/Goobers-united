package dev.nextech.core.event;

import dev.nextech.api.event.EventBus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SimpleEventBusTest {
	@Test
	void deliversInSubscriptionOrderToMatchingTypesAndIsolatesFailures() {
		List<String> log = new ArrayList<>();
		List<RuntimeException> errors = new ArrayList<>();
		SimpleEventBus bus = new SimpleEventBus((event, e) -> errors.add(e));
		bus.subscribe(CharSequence.class, s -> log.add("cs:" + s));
		bus.subscribe(String.class, s -> {
			throw new IllegalStateException("boom");
		});
		EventBus.Subscription sub = bus.subscribe(String.class, s -> log.add("str:" + s));
		bus.subscribe(Integer.class, i -> log.add("int:" + i));

		bus.post("a");
		assertEquals(List.of("cs:a", "str:a"), log);
		assertEquals(1, errors.size());

		sub.close();
		sub.close();
		bus.post("b");
		assertEquals(List.of("cs:a", "str:a", "cs:b"), log);
		assertEquals(3, bus.listenerCount());
	}
}
