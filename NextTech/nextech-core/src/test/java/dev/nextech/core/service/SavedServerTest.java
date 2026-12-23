package dev.nextech.core.service;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SavedServerTest {
	@Test
	void savedServersAreBoundedAndUnique() {
		List<SavedServer> list = List.of();
		for (int i = 0; i < SavedServer.MAX_SAVED; i++) {
			list = SavedServer.add(list, new SavedServer(new UUID(1, i), "s" + i, i)).orElseThrow();
		}
		assertTrue(SavedServer.add(list, new SavedServer(new UUID(2, 0), "ninth", 9)).isEmpty(), "at most 8");
		assertTrue(SavedServer.add(List.of(new SavedServer(new UUID(1, 0), "a", 1)), new SavedServer(new UUID(1, 0), "again", 2)).isEmpty(),
				"one entry per server");
		List<SavedServer> fewer = SavedServer.remove(list, new UUID(1, 3)).orElseThrow();
		assertEquals(SavedServer.MAX_SAVED - 1, fewer.size());
		assertTrue(SavedServer.remove(fewer, new UUID(1, 3)).isEmpty());
	}

	@Test
	void loadingKeepsTheFirstOfAServerAndTheLimit() {
		List<SavedServer> raw = new ArrayList<>();
		raw.add(new SavedServer(new UUID(1, 0), "first", 1));
		raw.add(new SavedServer(new UUID(1, 0), "repeat", 2));
		for (int i = 1; i < 12; i++) {
			raw.add(new SavedServer(new UUID(1, i), "s", i));
		}
		List<SavedServer> kept = SavedServer.load(raw);
		assertEquals(SavedServer.MAX_SAVED, kept.size());
		assertEquals("first", kept.getFirst().name());
		assertEquals(raw.size() - SavedServer.MAX_SAVED, SavedServer.dropped(raw));
		assertEquals("Base", new SavedServer(new UUID(1, 1), " Ba\nse ", 1).name());
	}
}
