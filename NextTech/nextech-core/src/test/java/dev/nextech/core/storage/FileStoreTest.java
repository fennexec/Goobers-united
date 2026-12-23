package dev.nextech.core.storage;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileStoreTest {
	private static UUID id(int n) {
		return new UUID(42, n);
	}

	@Test
	void createReadAndInspect() {
		FileStore s = FileStore.empty();
		FileStore.Result r = s.createText(id(1), "  notes.txt  ", "hello\r\nworld\tx", 10);
		assertTrue(r.done());
		StoredFile f = r.file().orElseThrow();
		assertEquals("notes.txt", f.name(), "trimmed");
		assertEquals("hello\nworld x", f.text(), "line breaks and tabs normalised");
		assertEquals(FileFormat.TEXT, f.format());
		assertEquals(10, f.created());
		assertEquals(10, f.modified());
		assertEquals(1, f.revision());
		assertEquals(13, f.size());
		assertEquals(f, s.get(id(1)).orElseThrow());
		assertEquals(f, s.byName("NOTES.TXT").orElseThrow(), "found by name ignoring case");
		assertEquals(13, s.used());
		assertEquals(FileStore.CAPACITY - 13, s.free());
		assertEquals(1, s.count());
	}

	@Test
	void identityIsStableAndNotTheName() {
		FileStore s = FileStore.empty();
		s.createText(id(1), "a", "x", 1);
		StoredFile renamed = s.rename(id(1), "b", 5).file().orElseThrow();
		assertEquals(id(1), renamed.id(), "renaming keeps the id");
		assertEquals(1, renamed.revision(), "and the revision: the content did not change");
		assertEquals(5, renamed.modified());
		assertFalse(s.createText(id(1), "c", "y", 6).done(), "an id cannot be used twice");
		assertTrue(s.createText(id(2), "a", "z", 6).done(), "the old name is free again, under another id");
		assertNotEquals(s.byName("a").orElseThrow().id(), s.byName("b").orElseThrow().id());
	}

	@Test
	void writeIsAllOrNothing() {
		FileStore s = FileStore.empty();
		s.createText(id(1), "a", "first", 1);
		StoredFile next = s.write(id(1), "second", 3).file().orElseThrow();
		assertEquals("second", next.text());
		assertEquals(2, next.revision(), "a content change is a new revision");
		FileStore.Result big = s.write(id(1), "x".repeat(StoredFile.MAX_BYTES + 1), 4);
		assertFalse(big.done());
		assertTrue(big.refusal().contains("2048 bytes"), big.refusal());
		assertEquals("second", s.get(id(1)).orElseThrow().text(), "a refused edit leaves the old text");
		assertEquals("nothing changed", s.write(id(1), "second", 5).refusal());
		assertTrue(s.write(id(1), "a\u0007b", 5).done(), "typed control characters (a bell) are removed, not refused");
		assertEquals("ab", s.get(id(1)).orElseThrow().text());
		assertFalse(s.write(id(9), "x", 5).done(), "no such file");
		assertFalse(s.write(id(1), "\n".repeat(StoredFile.MAX_LINES), 6).done(), "too many lines");
	}

	@Test
	void deleteFreesTheNameAndTheSpace() {
		FileStore s = FileStore.empty();
		s.createText(id(1), "a", "12345", 1);
		assertTrue(s.delete(id(1)));
		assertFalse(s.delete(id(1)), "gone");
		assertEquals(0, s.used());
		assertTrue(s.createText(id(2), "a", "", 2).done(), "an empty text file is fine");
	}

	@Test
	void duplicateNamesAreRefusedIgnoringCase() {
		FileStore s = FileStore.empty();
		s.createText(id(1), "Report", "x", 1);
		s.createText(id(2), "other", "x", 1);
		assertTrue(s.createText(id(3), "report", "y", 2).refusal().contains("already exists"));
		assertTrue(s.rename(id(2), " REPORT ", 2).refusal().contains("already exists"));
		assertEquals("the name did not change", s.rename(id(1), "Report", 2).refusal());
		assertTrue(s.rename(id(1), "report", 2).done(), "a file may change the case of its own name");
		assertEquals("report", s.byName("REPORT").orElseThrow().name());
		assertEquals("other-2", s.freeName("other"));
		assertEquals("x".repeat(StoredFile.MAX_NAME - 2) + "-2", fullName(s));
	}

	private static String fullName(FileStore s) {
		String base = "x".repeat(StoredFile.MAX_NAME);
		s.createText(id(7), base, "", 1);
		return s.freeName(base);
	}

	@Test
	void invalidNamesAreRefused() {
		FileStore s = FileStore.empty();
		for (String bad : List.of("", "   ", "a/b", "..", ".hidden", "a\\b", "c:d", "e*", "f?", "g\"", "h<", "i>", "j|", "k\u0000", "tab\tname",
				"x".repeat(StoredFile.MAX_NAME + 1))) {
			FileStore.Result r = s.createText(UUID.randomUUID(), bad, "x", 1);
			assertFalse(r.done(), "refused: [" + bad + "]");
			assertFalse(r.refusal().isEmpty());
		}
		assertEquals(0, s.count());
		assertTrue(s.createText(id(1), "x".repeat(StoredFile.MAX_NAME), "", 1).done(), "the longest name");
		assertTrue(s.createText(id(2), "plans v2 (final).txt", "", 1).done(), "spaces, dots and brackets are fine");
		assertThrows(IllegalArgumentException.class, () -> new StoredFile(id(3), "../x", FileFormat.TEXT, "", List.of(), 1, 1, 1));
	}

	@Test
	void capacityAndCountAreEnforced() {
		FileStore s = FileStore.empty();
		int perFile = StoredFile.MAX_BYTES;
		int fit = FileStore.CAPACITY / perFile;
		for (int i = 0; i < fit; i++) {
			assertTrue(s.createText(id(i), "f" + i, "x".repeat(perFile), 1).done());
		}
		assertEquals(FileStore.CAPACITY, s.used());
		FileStore.Result full = s.createText(id(100), "more", "x", 2);
		assertTrue(full.refusal().contains("not enough storage"), full.refusal());
		assertEquals(fit, s.count(), "nothing evicted");
		s.write(id(0), "x".repeat(perFile - 10), 3);
		assertTrue(s.write(id(1), "x".repeat(perFile), 3).refusal().contains("nothing changed"));
		assertTrue(s.createText(id(101), "small", "x".repeat(10), 3).done(), "freed space is usable");
		assertFalse(s.write(id(101), "x".repeat(11), 4).done(), "growing past the capacity is refused");
		assertEquals(10, s.get(id(101)).orElseThrow().size(), "the old content stays");

		FileStore many = FileStore.empty();
		for (int i = 0; i < FileStore.MAX_FILES; i++) {
			assertTrue(many.createText(id(i), "n" + i, "", 1).done());
		}
		assertTrue(many.createText(id(99), "one more", "", 1).refusal().contains("24 files"));
	}

	@Test
	void sizesCountBytesNotCharacters() {
		FileStore s = FileStore.empty();
		String euro = "€".repeat(StoredFile.MAX_BYTES / 3);
		assertTrue(s.createText(id(1), "eu", euro, 1).done());
		assertEquals(StoredFile.MAX_BYTES / 3 * 3, s.used());
		assertFalse(s.createText(id(2), "eu2", euro + "€", 1).done(), "one more three-byte character is too large");
	}

	@Test
	void recordsAreBoundedAndCheckedFields() {
		FileStore s = FileStore.empty();
		List<StoredFile.Field> fields = List.of(new StoredFile.Field("hostname", "desk"), new StoredFile.Field("battery", "80%"));
		StoredFile r = s.createRecord(id(1), "report", fields, 1).file().orElseThrow();
		assertEquals(FileFormat.RECORD, r.format());
		assertEquals("", r.text());
		assertEquals(8 + 4 + 2 + 7 + 3 + 2, r.size());
		assertFalse(s.write(id(1), "x", 2).done(), "a record is not edited as text");
		List<StoredFile.Field> many = new ArrayList<>();
		for (int i = 0; i <= StoredFile.MAX_FIELDS; i++) {
			many.add(new StoredFile.Field("k" + i, "v"));
		}
		assertFalse(s.createRecord(id(2), "big", many, 1).done());
		assertThrows(IllegalArgumentException.class, () -> new StoredFile.Field("", "v"));
		assertThrows(IllegalArgumentException.class, () -> new StoredFile.Field("k\n", "v"));
		assertThrows(IllegalArgumentException.class, () -> new StoredFile.Field("k", "v".repeat(StoredFile.MAX_VALUE + 1)));
	}

	@Test
	void loadEnforcesTheLimits() {
		List<StoredFile> saved = new ArrayList<>();
		saved.add(new StoredFile(id(1), "a", FileFormat.TEXT, "x", List.of(), 1, 1, 1));
		saved.add(new StoredFile(id(1), "b", FileFormat.TEXT, "x", List.of(), 1, 1, 1)); // repeated id
		saved.add(new StoredFile(id(2), "A", FileFormat.TEXT, "x", List.of(), 1, 1, 1)); // repeated name
		for (int i = 10; i < 10 + FileStore.MAX_FILES; i++) {
			saved.add(new StoredFile(id(i), "f" + i, FileFormat.TEXT, "", List.of(), 1, 1, 1));
		}
		FileStore s = FileStore.load(saved);
		assertEquals(FileStore.MAX_FILES, s.count());
		assertEquals("a", s.get(id(1)).orElseThrow().name(), "the first of a repeated id kept");
		assertTrue(s.get(id(2)).isEmpty());
		assertEquals(saved.size() - FileStore.MAX_FILES, FileStore.dropped(saved));
		List<StoredFile> big = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			big.add(new StoredFile(id(i), "b" + i, FileFormat.TEXT, "x".repeat(StoredFile.MAX_BYTES), List.of(), 1, 1, 1));
		}
		assertEquals(FileStore.CAPACITY, FileStore.load(big).used(), "the capacity is enforced on load");
	}
}
