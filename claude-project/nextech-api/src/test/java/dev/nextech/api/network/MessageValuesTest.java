package dev.nextech.api.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageValuesTest {
	static final DeviceId A = new DeviceId(new UUID(1, 1));
	static final DeviceId B = new DeviceId(new UUID(1, 2));
	static final Ipv4Address IA = Ipv4Address.parse("192.168.1.2");
	static final Ipv4Address IB = Ipv4Address.parse("10.0.0.2");
	static final NamespacedId PING = NamespacedId.of("test", "ping");

	@Test
	void payloadsAreImmutableAndBounded() {
		byte[] bytes = {1, 2, 3};
		MessagePayload payload = MessagePayload.of(bytes);
		bytes[0] = 9;
		assertEquals(1, payload.byteAt(0), "copied in");
		payload.toByteArray()[1] = 9;
		assertEquals(2, payload.byteAt(1), "copied out");
		assertArrayEquals(new byte[] {1, 2, 3}, payload.toByteArray());
		assertEquals(MessagePayload.of(new byte[] {1, 2, 3}), payload);
		assertEquals(MessagePayload.of(new byte[] {1, 2, 3}).hashCode(), payload.hashCode());
		assertNotEquals(MessagePayload.of(new byte[] {1, 2}), payload);
		assertSame(MessagePayload.EMPTY, MessagePayload.of(new byte[0]));
		assertEquals("héllo", MessagePayload.ofUtf8("héllo").asUtf8());
		assertEquals(6, MessagePayload.ofUtf8("héllo").size());
		assertEquals(NetworkLimits.MAX_PAYLOAD_BYTES, MessagePayload.of(new byte[NetworkLimits.MAX_PAYLOAD_BYTES]).size());
		assertThrows(IllegalArgumentException.class, () -> MessagePayload.of(new byte[NetworkLimits.MAX_PAYLOAD_BYTES + 1]));
		assertThrows(NullPointerException.class, () -> MessagePayload.of(null));
	}

	@Test
	void receiptsAndResultsAreConsistent() {
		assertTrue(new SendReceipt(5, SendResult.ACCEPTED).accepted());
		assertEquals(new SendReceipt(0, SendResult.NO_ROUTE), SendReceipt.refused(SendResult.NO_ROUTE));
		assertThrows(IllegalArgumentException.class, () -> new SendReceipt(0, SendResult.ACCEPTED));
		assertThrows(IllegalArgumentException.class, () -> new SendReceipt(3, SendResult.QUEUE_FULL));
		assertThrows(IllegalArgumentException.class, () -> SendReceipt.refused(SendResult.ACCEPTED));
		assertTrue(DeliveryResult.DELIVERED.reachedHandler());
		assertTrue(DeliveryResult.HANDLER_FAILED.reachedHandler());
		assertFalse(DeliveryResult.NO_HANDLER.reachedHandler());
		assertFalse(DeliveryResult.EXPIRED.reachedHandler());
		assertThrows(IllegalArgumentException.class, () -> new MessageFault(1, MessageFault.Kind.HANDLER, A, Optional.of(PING), "x"));
		assertThrows(IllegalArgumentException.class, () -> new MessageFault(1, MessageFault.Kind.POLICY, A, Optional.empty(), "x"));
		assertThrows(NullPointerException.class, () -> new Message(1, A, IA, B, IB, PING, null, 0));
	}

	@Test
	void selectorsMatchDevicesAndSubnets() {
		assertTrue(AccessSelector.ANY.matches(A, IA));
		assertTrue(AccessSelector.device(A).matches(A, IB));
		assertFalse(AccessSelector.device(A).matches(B, IA));
		assertTrue(AccessSelector.subnet(Ipv4Subnet.parse("192.168.1.0/24")).matches(B, IA));
		assertFalse(AccessSelector.subnet(Ipv4Subnet.parse("192.168.1.0/24")).matches(A, IB));
		AccessRule rule = new AccessRule(AccessAction.DENY, AccessSelector.device(A), AccessSelector.device(B), Optional.of(PING));
		assertTrue(rule.matches(A, IA, B, IB, PING));
		assertFalse(rule.matches(B, IB, A, IA, PING), "direction matters");
		assertFalse(rule.matches(A, IA, B, IB, NamespacedId.of("test", "other")));
	}

	@Test
	void anyDenyWinsAndOrderDoesNotMatter() {
		AccessRule allowA = AccessRule.from(AccessAction.ALLOW, AccessSelector.device(A));
		AccessRule denyNet = AccessRule.from(AccessAction.DENY, AccessSelector.subnet(Ipv4Subnet.parse("192.168.0.0/16")));
		for (List<AccessRule> rules : List.of(List.of(allowA, denyNet), List.of(denyNet, allowA))) {
			AccessList list = new AccessList(AccessAction.ALLOW, rules);
			assertEquals(AccessAction.DENY, list.decide(A, IA, B, IB, PING));
			assertEquals(AccessAction.ALLOW, list.decide(A, IB, B, IB, PING), "outside the denied subnet");
		}
		AccessList allowOnly = new AccessList(AccessAction.DENY, List.of(allowA));
		assertEquals(AccessAction.ALLOW, allowOnly.decide(A, IB, B, IB, PING));
		assertEquals(AccessAction.DENY, allowOnly.decide(B, IB, A, IB, PING), "the default");
		assertEquals(AccessAction.ALLOW, AccessList.ALLOW_ALL.decide(B, IB, A, IA, PING));
		assertThrows(IllegalArgumentException.class, () -> new AccessList(AccessAction.ALLOW,
				java.util.Collections.nCopies(NetworkLimits.MAX_ACCESS_RULES + 1, allowA)));
	}

	@Test
	void limitsValidate() {
		assertEquals(new MessageLimits(4096, 64, 65_536, 10_000, 200), MessageLimits.DEFAULT);
		new MessageLimits(NetworkLimits.MAX_PAYLOAD_BYTES, 1, NetworkLimits.MAX_QUEUED_MESSAGES, NetworkLimits.MAX_QUEUED_MESSAGES,
				NetworkLimits.MAX_EXPIRY_TICKS);
		assertThrows(IllegalArgumentException.class, () -> new MessageLimits(1, 0, 1, 1, 1));
		assertThrows(IllegalArgumentException.class, () -> new MessageLimits(1, 1, NetworkLimits.MAX_QUEUED_MESSAGES + 1, 1, 1));
		assertThrows(IllegalArgumentException.class, () -> new MessageLimits(1, 1, 1, 1, 0));
	}
}
