package dev.nextech.core.service;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServiceAccessTest {
	static final UUID A = new UUID(1, 1);
	static final UUID B = new UUID(2, 2);

	@Test
	void accessIsDeniedByDefaultAndTheOwnersLaptopsOnlyView() {
		ServiceAccess t = ServiceAccess.EMPTY;
		assertEquals(AccessLevel.NONE, t.level(A, false));
		assertEquals(AccessLevel.VIEW, t.level(A, true));
		assertTrue(AccessLevel.VIEW.allows(AccessLevel.VIEW) && !AccessLevel.VIEW.allows(AccessLevel.CONTROL));
	}

	@Test
	void aRequestIsApprovedOrDeniedByTheOwner() {
		ServiceAccess.Change<ServiceAccess.RequestResult> c = ServiceAccess.EMPTY.ask(A, "desk", false, 100);
		assertEquals(ServiceAccess.RequestResult.RECORDED, c.result());
		assertEquals(ServiceAccess.RequestResult.ALREADY_PENDING, c.access().ask(A, "desk", false, 110).result());
		assertEquals(AccessLevel.NONE, c.access().level(A, false), "a request gives nothing");
		ServiceAccess granted = c.access().approve(A, AccessLevel.VIEW).orElseThrow();
		assertEquals(AccessLevel.VIEW, granted.level(A, false));
		assertTrue(granted.requests().isEmpty());
		assertEquals("desk", granted.grant(A).orElseThrow().name());
		assertEquals(ServiceAccess.RequestResult.ALREADY_GRANTED, granted.ask(A, "desk", false, 120).result());
		assertTrue(granted.approve(A, AccessLevel.VIEW).isEmpty(), "only a waiting request can be approved");
		assertTrue(granted.approve(B, AccessLevel.VIEW).isEmpty());
		ServiceAccess denied = c.access().deny(A).orElseThrow();
		assertEquals(AccessLevel.NONE, denied.level(A, false));
		assertTrue(denied.requests().isEmpty() && denied.grants().isEmpty());
		assertTrue(denied.deny(A).isEmpty());
		ServiceAccess revoked = granted.revoke(A).orElseThrow();
		assertEquals(AccessLevel.NONE, revoked.level(A, false));
		assertTrue(revoked.revoke(A).isEmpty());
		assertEquals(ServiceAccess.RequestResult.ALREADY_GRANTED, ServiceAccess.EMPTY.ask(A, "own", true, 1).result(), "the owner's laptops need no request");
		assertTrue(c.access().approve(A, AccessLevel.NONE).isEmpty());
	}

	@Test
	void requestsAreBoundedAndExpire() {
		ServiceAccess t = ServiceAccess.EMPTY;
		for (int i = 0; i < ServiceAccess.MAX_REQUESTS; i++) {
			t = t.ask(new UUID(9, i), "l" + i, false, 1000 + i).access();
		}
		assertEquals(ServiceAccess.MAX_REQUESTS, t.requests().size());
		ServiceAccess.Change<ServiceAccess.RequestResult> full = t.ask(A, "late", false, 2000);
		assertEquals(ServiceAccess.RequestResult.FULL, full.result());
		assertEquals(t, full.access(), "nothing is evicted by a newcomer");
		// the first ones expire
		ServiceAccess later = t.expire(1000 + ServiceAccess.REQUEST_LIFETIME);
		assertEquals(ServiceAccess.MAX_REQUESTS - 1, later.requests().size());
		assertEquals(ServiceAccess.RequestResult.RECORDED, t.ask(A, "late", false, 1000 + ServiceAccess.REQUEST_LIFETIME).result());
		assertEquals(t, t.expire(500), "a clock going back expires nothing");
	}

	@Test
	void grantsAreBounded() {
		ServiceAccess t = ServiceAccess.EMPTY;
		for (int i = 0; i < ServiceAccess.MAX_GRANTS; i++) {
			UUID l = new UUID(5, i);
			t = t.ask(l, "l", false, 1).access().approve(l, AccessLevel.VIEW).orElseThrow();
		}
		t = t.ask(A, "a", false, 1).access();
		assertTrue(t.approve(A, AccessLevel.VIEW).isEmpty(), "no 17th grant");
		assertTrue(t.request(A).isPresent(), "the request still waits");
	}

	@Test
	void savedTablesAreRepairedNotRejected() {
		List<ServiceAccess.Grant> grants = new ArrayList<>();
		for (int i = 0; i < ServiceAccess.MAX_GRANTS + 3; i++) {
			grants.add(new ServiceAccess.Grant(new UUID(3, i), "g", AccessLevel.VIEW));
		}
		grants.add(1, new ServiceAccess.Grant(new UUID(3, 0), "again", AccessLevel.CONTROL));
		List<ServiceAccess.AccessRequest> requests = List.of(new ServiceAccess.AccessRequest(new UUID(3, 0), "granted", 1),
				new ServiceAccess.AccessRequest(B, "b", 1), new ServiceAccess.AccessRequest(B, "b2", 2));
		ServiceAccess t = ServiceAccess.load(grants, requests);
		assertEquals(ServiceAccess.MAX_GRANTS, t.grants().size());
		assertEquals(AccessLevel.VIEW, t.level(new UUID(3, 0), false), "the first grant of a laptop wins");
		assertEquals(List.of(B), t.requests().stream().map(ServiceAccess.AccessRequest::laptop).toList());
		assertEquals(grants.size() + requests.size() - ServiceAccess.MAX_GRANTS - 1, ServiceAccess.dropped(grants, requests));
		assertThrows(IllegalArgumentException.class, () -> new ServiceAccess(List.of(new ServiceAccess.Grant(A, "x", AccessLevel.VIEW)),
				List.of(new ServiceAccess.AccessRequest(A, "x", 1))));
		assertThrows(IllegalArgumentException.class, () -> new ServiceAccess.Grant(A, "x", AccessLevel.NONE));
	}

	@Test
	void namesAreCleanedForDisplay() {
		assertEquals("desk", new ServiceAccess.Grant(A, " d\u0000esk\n", AccessLevel.VIEW).name());
		assertEquals(ServiceAccess.MAX_NAME, new ServiceAccess.AccessRequest(A, "x".repeat(100), 1).name().length());
	}
}
