package dev.grimm.tides;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Minimal unit test to verify Fabric Loader JUnit is working.
 * Tests basic string operations as a sanity check.
 */
public class TidesUnitTest {

	@Test
	void testStringLength() {
		String expected = "tides";
		String actual = expected.toUpperCase();
		
		assertEquals("TIDES", actual, "String should be converted to uppercase");
	}

	@Test
	void testStringContains() {
		String input = "tides";
		
		assertTrue(input.contains("ide"), "String should contain 'ide'");
		assertTrue(input.startsWith("tid"), "String should start with 'tid'");
	}
}
