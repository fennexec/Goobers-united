package dev.nextech.mod.device;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SwingTest {
	@Test
	void aPartSeenForTheFirstTimeIsWhereItBelongs() {
		assertEquals(1, new Swing().update(true, 100, 3, 10));
		assertEquals(0, new Swing().update(false, 100, 3, 10));
	}

	@Test
	void aChangeWaitsThenMovesEvenly() {
		Swing s = new Swing();
		s.update(false, 0, 0, 10);
		assertEquals(0, s.update(true, 1, 3, 10)); // the change starts now
		assertEquals(0, s.update(true, 3, 0, 10), 1e-6);
		assertEquals(0.1, s.update(true, 4, 0, 10), 1e-6);
		assertEquals(0.5, s.update(true, 8, 0, 10), 1e-6);
		assertEquals(0.4, s.update(false, 9, 0, 10), 1e-6); // turned back halfway
		assertEquals(0, s.update(false, 13.9, 0, 10), 1e-6);
	}

	@Test
	void aChangeNobodySawIsNotPlayedLater() {
		Swing s = new Swing();
		s.update(false, 0, 0, 10);
		assertEquals(1, s.update(true, 50, 0, 10));
		assertEquals(0, s.update(false, 20, 0, 10)); // time went back: another world
	}
}
