package dev.nextech.api.id;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NamespacedIdTest {
	@Test
	void parsesAndFormats() {
		NamespacedId id = NamespacedId.parse("nextech:diagnostic_device");
		assertEquals("nextech", id.namespace());
		assertEquals("diagnostic_device", id.path());
		assertEquals("nextech:diagnostic_device", id.toString());
		assertEquals(id, NamespacedId.parse(id.toString()));
		assertEquals("a/b.c-d", NamespacedId.parse("x:a/b.c-d").path());
	}

	@Test
	void rejectsInvalidInput() {
		for (String bad : new String[] {"nocolon", ":path", "ns:", "Upper:path", "ns:Path", "a:b:c", "ns/x:path", "ns:sp ace"}) {
			assertThrows(IllegalArgumentException.class, () -> NamespacedId.parse(bad), bad);
		}
	}
}
