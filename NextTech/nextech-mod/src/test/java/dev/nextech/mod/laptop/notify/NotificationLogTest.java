package dev.nextech.mod.laptop.notify;

import dev.nextech.mod.laptop.notify.Notification.Severity;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotificationLogTest {
	static final UUID A = new UUID(1, 1);
	static final UUID B = new UUID(2, 2);

	private static List<Integer> ids(NotificationLog log, UUID player) {
		return log.view(player).stream().map(e -> e.notification().id()).toList();
	}

	@Test
	void notificationsAreCreatedUnreadNewestFirst() {
		NotificationLog log = new NotificationLog();
		Notification first = log.add(Notification.MESSAGES, "Message from a", "hi", Severity.NORMAL, 10);
		Notification second = log.add("power", "Low power", "battery 5%", Severity.IMPORTANT, 20);
		assertTrue(second.id() > first.id(), "ids increase");
		assertEquals(List.of(second.id(), first.id()), ids(log, A), "newest first");
		NotificationLog.Entry top = log.view(A).getFirst();
		assertEquals("power", top.notification().app());
		assertEquals("Low power", top.notification().title());
		assertEquals(Severity.IMPORTANT, top.notification().severity());
		assertEquals(20, top.notification().time());
		assertFalse(top.read());
		assertEquals(2, log.unread(A));
	}

	@Test
	void readTransitions() {
		NotificationLog log = new NotificationLog();
		Notification m = log.add(Notification.MESSAGES, "t", "b", Severity.NORMAL, 0);
		Notification p = log.add("power", "t", "b", Severity.NORMAL, 0);
		assertTrue(log.markRead(A, m.id()));
		assertEquals(1, log.unread(A));
		assertFalse(log.markRead(A, 999), "an unknown id changes nothing");
		assertEquals(0, log.markAllRead(A, Notification.MESSAGES), "already read");
		assertEquals(1, log.markAllRead(A, null));
		assertEquals(0, log.unread(A));
		assertTrue(log.view(A).stream().allMatch(NotificationLog.Entry::read));
		assertEquals(p.id(), log.view(A).getFirst().notification().id(), "reading keeps the notification");
	}

	@Test
	void markAllReadForOneApplication() {
		NotificationLog log = new NotificationLog();
		log.add(Notification.MESSAGES, "m1", "", Severity.NORMAL, 0);
		log.add("power", "p", "", Severity.NORMAL, 0);
		log.add(Notification.MESSAGES, "m2", "", Severity.NORMAL, 0);
		assertEquals(2, log.markAllRead(A, Notification.MESSAGES));
		assertEquals(1, log.unread(A));
		assertEquals("power", log.view(A).stream().filter(e -> !e.read()).findFirst().orElseThrow().notification().app());
	}

	@Test
	void dismissingAndClearingHideFromOnePlayerOnly() {
		NotificationLog log = new NotificationLog();
		Notification n1 = log.add(Notification.MESSAGES, "1", "", Severity.NORMAL, 0);
		Notification n2 = log.add(Notification.MESSAGES, "2", "", Severity.NORMAL, 0);
		assertTrue(log.dismiss(A, n1.id()));
		assertEquals(List.of(n2.id()), ids(log, A));
		assertEquals(List.of(n2.id(), n1.id()), ids(log, B), "B still sees both");
		log.clear(A);
		assertTrue(log.view(A).isEmpty());
		assertEquals(0, log.unread(A));
		assertEquals(2, log.unread(B));
		Notification n3 = log.add(Notification.MESSAGES, "3", "", Severity.NORMAL, 0);
		assertEquals(List.of(n3.id()), ids(log, A), "clearing does not hide later notifications");
	}

	@Test
	void playersHaveTheirOwnReadState() {
		NotificationLog log = new NotificationLog();
		Notification n = log.add(Notification.MESSAGES, "t", "", Severity.NORMAL, 0);
		log.markRead(A, n.id());
		assertTrue(log.view(A).getFirst().read());
		assertFalse(log.view(B).getFirst().read());
	}

	@Test
	void theLogIsBounded() {
		NotificationLog log = new NotificationLog();
		Notification first = log.add(Notification.MESSAGES, "first", "", Severity.NORMAL, 0);
		log.markRead(A, first.id());
		for (int i = 0; i < NotificationLog.CAPACITY + 4; i++) {
			log.add(Notification.MESSAGES, "n" + i, "", Severity.NORMAL, i);
		}
		assertEquals(NotificationLog.CAPACITY, log.size());
		assertEquals(NotificationLog.CAPACITY, log.view(A).size());
		assertFalse(ids(log, A).contains(first.id()), "the oldest dropped out");
		assertEquals("n" + (NotificationLog.CAPACITY + 3), log.view(A).getFirst().notification().title());
		assertFalse(log.markRead(A, first.id()), "a dropped notification is gone");
	}

	@Test
	void playerStateIsBounded() {
		NotificationLog log = new NotificationLog();
		Notification n = log.add(Notification.MESSAGES, "t", "", Severity.NORMAL, 0);
		for (int i = 0; i < NotificationLog.VIEWERS + 10; i++) {
			log.markRead(new UUID(100, i), n.id());
		}
		assertEquals(NotificationLog.VIEWERS, log.viewers());
		assertFalse(log.view(new UUID(100, 0)).getFirst().read(), "the least recent player's state dropped: unread again, never wrong");
		assertTrue(log.view(new UUID(100, NotificationLog.VIEWERS + 9)).getFirst().read());
	}

	@Test
	void resetEmptiesButIdsKeepIncreasing() {
		NotificationLog log = new NotificationLog();
		Notification before = log.add(Notification.MESSAGES, "t", "", Severity.NORMAL, 0);
		log.markRead(A, before.id());
		log.reset();
		assertEquals(0, log.size());
		assertEquals(0, log.viewers());
		Notification after = log.add(Notification.MESSAGES, "t", "", Severity.NORMAL, 0);
		assertTrue(after.id() > before.id(), "a screen that saw the old ids never mistakes a new one for an old one");
	}

	@Test
	void malformedValuesAreTamed() {
		Notification n = new Notification(1, null, "x".repeat(500), null, null, 0);
		assertEquals("", n.app());
		assertEquals(Notification.MAX_TITLE, n.title().length());
		assertEquals("", n.body());
		assertEquals(Severity.NORMAL, n.severity());
		assertEquals(Severity.NORMAL, Severity.of(77));
		assertEquals(Severity.IMPORTANT, Severity.of(1));
	}
}
