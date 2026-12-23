package dev.nextech.mod.laptop.desktop;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ToastQueueTest {
	private static List<String> shown(ToastQueue<String> q) {
		return q.shown().stream().map(ToastQueue.Toast::item).toList();
	}

	@Test
	void atMostThreeShownInArrivalOrder() {
		ToastQueue<String> q = new ToastQueue<>();
		for (String s : List.of("a", "b", "c", "d", "e")) {
			q.offer(s, 10);
		}
		assertEquals(List.of("a", "b", "c"), shown(q));
		assertEquals(2, q.waiting());
	}

	@Test
	void expiredToastsMakeRoomForWaitingOnes() {
		ToastQueue<String> q = new ToastQueue<>();
		q.offer("short", 2);
		q.offer("long", 10);
		q.offer("x", 10);
		q.offer("next", 10);
		q.tick();
		assertEquals(List.of("short", "long", "x"), shown(q));
		q.tick();
		assertEquals(List.of("long", "x", "next"), shown(q), "the expired one goes, the waiting one moves up");
	}

	@Test
	void waitingIsBounded() {
		ToastQueue<String> q = new ToastQueue<>();
		for (int i = 0; i < ToastQueue.VISIBLE + ToastQueue.WAITING + 5; i++) {
			q.offer("t" + i, 10);
		}
		assertEquals(ToastQueue.VISIBLE, q.shown().size());
		assertEquals(ToastQueue.WAITING, q.waiting());
		q.remove(s -> true);
		assertEquals(0, q.shown().size());
		assertEquals(0, q.waiting());
	}

	@Test
	void removingAShownToastLetsTheNextIn() {
		ToastQueue<String> q = new ToastQueue<>();
		for (String s : List.of("a", "b", "c", "d")) {
			q.offer(s, 10);
		}
		q.remove("b"::equals);
		assertEquals(List.of("a", "c", "d"), shown(q));
		q.clear();
		assertEquals(List.of(), shown(q));
	}
}
