package dev.nextech.core.service;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ControlTest {
	static final UUID R = new UUID(8, 8);
	static final UUID P = new UUID(9, 9);

	@Test
	void capabilitiesAcceptOnlyTheirValues() {
		assertTrue(ControlCapability.SWITCH.accepts("on") && ControlCapability.SWITCH.accepts("off"));
		assertFalse(ControlCapability.SWITCH.accepts("ON"));
		assertFalse(ControlCapability.SWITCH.accepts("enable"));
		assertTrue(ControlCapability.BATTERY_MODE.accepts("discharge"));
		assertFalse(ControlCapability.BREAKER.accepts("explode"));
		assertEquals(ControlCapability.REDSTONE, ControlCapability.of("redstone").orElseThrow());
		assertTrue(ControlCapability.of("SWITCH").isEmpty());
	}

	@Test
	void controlPointsAreBoundedAndUniquePerDeviceAndCapability() {
		List<ControlPoint> points = List.of();
		for (int i = 0; i < ControlPoint.MAX_POINTS; i++) {
			points = ControlPoint.add(points, new ControlPoint(new UUID(1, i), new UUID(2, i), ControlCapability.SWITCH, "s")).orElseThrow();
		}
		assertTrue(ControlPoint.add(points, new ControlPoint(new UUID(1, 99), new UUID(3, 0), ControlCapability.SWITCH, "x")).isEmpty(), "at most 16");
		List<ControlPoint> one = List.of(new ControlPoint(new UUID(1, 0), new UUID(2, 0), ControlCapability.SWITCH, "s"));
		assertTrue(ControlPoint.add(one, new ControlPoint(new UUID(1, 1), new UUID(2, 0), ControlCapability.SWITCH, "again")).isEmpty(), "one per device and capability");
		assertTrue(ControlPoint.add(one, new ControlPoint(new UUID(1, 2), new UUID(2, 0), ControlCapability.REDSTONE, "r")).isPresent(), "another capability is fine");
		List<ControlPoint> none = ControlPoint.remove(one, new UUID(1, 0)).orElseThrow();
		assertTrue(none.isEmpty() && ControlPoint.find(none, new UUID(1, 0)).isEmpty(), "removed points are gone");
		assertTrue(ControlPoint.remove(none, new UUID(1, 0)).isEmpty());
	}

	@Test
	void savedPointsAreRepaired() {
		List<ControlPoint> raw = new ArrayList<>();
		raw.add(new ControlPoint(new UUID(1, 0), new UUID(2, 0), ControlCapability.GENERATOR, "g"));
		raw.add(new ControlPoint(new UUID(1, 0), new UUID(2, 1), ControlCapability.GENERATOR, "same id"));
		raw.add(new ControlPoint(new UUID(1, 1), new UUID(2, 0), ControlCapability.GENERATOR, "same pair"));
		for (int i = 2; i < 30; i++) {
			raw.add(new ControlPoint(new UUID(1, i), new UUID(2, i), ControlCapability.BREAKER, "b"));
		}
		List<ControlPoint> kept = ControlPoint.load(raw);
		assertEquals(ControlPoint.MAX_POINTS, kept.size());
		assertEquals("g", kept.getFirst().name());
		assertEquals(raw.size() - ControlPoint.MAX_POINTS, ControlPoint.dropped(raw));
	}

	@Test
	void grantLevelsChangeOnlyForGrantedLaptops() {
		UUID a = new UUID(5, 5);
		ServiceAccess t = ServiceAccess.EMPTY.ask(a, "desk", false, 1).access().approve(a, AccessLevel.CONTROL).orElseThrow();
		assertEquals(AccessLevel.CONTROL, t.level(a, false));
		ServiceAccess down = t.setLevel(a, AccessLevel.VIEW).orElseThrow();
		assertEquals(AccessLevel.VIEW, down.level(a, false));
		assertEquals(AccessLevel.VIEW, down.level(a, true), "the owner's laptops get VIEW, never CONTROL, without a grant");
		assertEquals(AccessLevel.VIEW, ServiceAccess.EMPTY.level(a, true));
		assertTrue(t.setLevel(new UUID(6, 6), AccessLevel.CONTROL).isEmpty(), "no grant, nothing to change");
		assertTrue(t.setLevel(a, AccessLevel.NONE).isEmpty(), "revoke removes; NONE is no level");
		assertTrue(AccessLevel.CONTROL.allows(AccessLevel.VIEW), "CONTROL includes VIEW");
		assertEquals(AccessLevel.NONE, t.revoke(a).orElseThrow().level(a, false));
	}

	@Test
	void controlRequestsAreStrict() {
		ServiceWire.Request r = ServiceWire.parseRequest(ServiceWire.control(R, P, "on")).request().orElseThrow();
		assertEquals(ServiceWire.Operation.CONTROL, r.operation());
		assertEquals(P, r.point().orElseThrow());
		assertEquals("on", r.value());
		assertEquals(ServiceWire.Operation.CONTROLS, ServiceWire.parseRequest(ServiceWire.request(R, ServiceWire.Operation.CONTROLS, 0)).request().orElseThrow()
				.operation());
		String base = "s1\n" + R + "\ncontrol\n";
		for (String bad : List.of(base + P, base + P + " ", base + P + " ON", base + P + " on off", base + "not-a-uuid on", base + P + " o-n",
				base + P + " " + "x".repeat(ServiceWire.MAX_VALUE + 1), "s1\n" + R + "\ncontrol", base + P + " on\nextra")) {
			ServiceWire.ParsedRequest p = ServiceWire.parseRequest(bad);
			assertTrue(p.request().isEmpty(), bad);
			assertEquals(R, p.id().orElseThrow(), "the id is kept to answer: " + bad);
		}
		assertTrue(ServiceWire.control(R, P, "off_when_powered").getBytes(StandardCharsets.UTF_8).length <= ServiceWire.MAX_REQUEST_BYTES);
	}

	@Test
	void controlListsRoundTripAndFitOneMessage() {
		List<ServiceWire.ControlState> points = new ArrayList<>();
		for (int i = 0; i < ControlPoint.MAX_POINTS; i++) {
			points.add(new ServiceWire.ControlState(new UUID(4, i), ControlCapability.REDSTONE, "€".repeat(40), "€".repeat(40), "€".repeat(60),
					ServiceWire.Availability.UNAVAILABLE));
		}
		String message = ServiceWire.controls(R, points);
		assertTrue(message.getBytes(StandardCharsets.UTF_8).length <= ServiceWire.MAX_REPLY_BYTES);
		ServiceWire.Reply reply = ServiceWire.parseReply(message).orElseThrow();
		assertEquals(points, ServiceWire.parseControls(reply.body()).orElseThrow());
		assertEquals(List.of(), ServiceWire.parseControls("0").orElseThrow());
		for (String bad : List.of("", "1", "2\nc\t" + P + "\tswitch\tn\tw\ts\ta", "1\nc\t" + P + "\tlaser\tn\tw\ts\ta", "1\nc\t" + P + "\tswitch\tn\tw\ts\tz",
				"1\nd\t" + P + "\tswitch\tn\tw\ts\ta", "1\nc\tbad\tswitch\tn\tw\ts\ta", "17", "-1")) {
			assertTrue(ServiceWire.parseControls(bad).isEmpty(), bad);
		}
		assertEquals(ServiceWire.Code.RATE_LIMITED, ServiceWire.parseReply(ServiceWire.reply(R, ServiceWire.Code.RATE_LIMITED, "")).orElseThrow().code());
		assertEquals("target_invalid", ServiceWire.Code.TARGET_INVALID.wire());
	}

	@Test
	void controlLimitsAndRepeatedRequests() {
		ControlLimiter l = new ControlLimiter();
		UUID a = new UUID(7, 1);
		assertTrue(l.admit(a, 100));
		assertFalse(l.admit(a, 100 + ControlLimiter.SOURCE_INTERVAL - 1), "20 ticks between one laptop's operations");
		assertTrue(l.admit(a, 100 + ControlLimiter.SOURCE_INTERVAL));
		assertTrue(l.admit(new UUID(7, 2), 500) && l.admit(new UUID(7, 3), 500));
		assertFalse(l.admit(new UUID(7, 4), 500), "two operations per server per tick");
		for (long t = 1000; t < 3000; t++) {
			for (int i = 0; i < 10; i++) {
				l.admit(UUID.randomUUID(), t);
			}
		}
		assertTrue(l.tracked() <= ControlLimiter.MAX_TRACKED, "a flood never grows its memory");
		UUID req = new UUID(9, 1);
		assertTrue(l.repeated(a, req).isEmpty());
		l.answered(a, req, "reply");
		assertEquals("reply", l.repeated(a, req).orElseThrow());
		assertTrue(l.repeated(new UUID(7, 9), req).isEmpty(), "the same id from another laptop is another request");
		for (int i = 0; i < ControlLimiter.MAX_REPLIES + 5; i++) {
			l.answered(a, UUID.randomUUID(), "r");
		}
		assertTrue(l.repeated(a, req).isEmpty(), "the oldest replies are forgotten");
	}

	@Test
	void deviceFeaturesAreControlsWithTheirOwnValues() {
		List<String> values = List.of("a".repeat(12), "b".repeat(12), "c".repeat(12), "d".repeat(12));
		ControlCapability big = ControlCapability.feature("f".repeat(20), values);
		List<ServiceWire.ControlState> points = new ArrayList<>();
		for (int i = 0; i < ControlPoint.MAX_POINTS; i++) {
			points.add(new ServiceWire.ControlState(new UUID(4, i), big, "€".repeat(40), "€".repeat(40), "€".repeat(60), ServiceWire.Availability.UNAVAILABLE));
		}
		String message = ServiceWire.controls(R, points);
		assertTrue(message.getBytes(StandardCharsets.UTF_8).length <= ServiceWire.MAX_REPLY_BYTES, "the largest list fits");
		List<ServiceWire.ControlState> back = ServiceWire.parseControls(ServiceWire.parseReply(message).orElseThrow().body()).orElseThrow();
		assertEquals(values, back.getFirst().capability().options());
		ControlCapability saved = ControlCapability.of("f:door_lock").orElseThrow();
		assertEquals("Door lock", saved.label());
		assertFalse(saved.accepts("open"), "a saved one does not know its values");
		assertEquals(saved, ControlCapability.feature("door_lock", List.of("open")), "the same control");
		for (String bad : List.of("f:", "f:Lock", "f:a:b:c", "f:a:B", "f:a:b,,c", "f:a:1,2,3,4,5", "f:a b")) {
			assertTrue(ControlCapability.of(bad).isEmpty(), bad);
		}
		ControlPoint one = new ControlPoint(new UUID(1, 0), new UUID(2, 0), saved, "s");
		assertTrue(ControlPoint.add(List.of(one), new ControlPoint(new UUID(1, 1), new UUID(2, 0), ControlCapability.feature("door_lock", List.of("open")), "x")).isEmpty());
	}
}
