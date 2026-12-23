package dev.nextech.core.messaging;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContactBookTest {
	static final UUID A = new UUID(0, 1);
	static final UUID B = new UUID(0, 2);

	@Test
	void addAndLookUpByDevice() {
		ContactBook book = ContactBook.empty();
		assertEquals(ContactBook.Added.ADDED, book.add(A, "lab"));
		assertEquals("lab", book.get(A).orElseThrow().name());
		assertTrue(book.get(B).isEmpty());
		assertEquals(1, book.size());
	}

	@Test
	void addingAgainIsNoDuplicateAndKeepsTheName() {
		ContactBook book = ContactBook.empty();
		book.add(A, "lab");
		book.rename(A, "Alice's desk");
		assertEquals(ContactBook.Added.ALREADY, book.add(A, "lab"));
		assertEquals(1, book.size());
		assertEquals("Alice's desk", book.get(A).orElseThrow().name(), "a second add does not undo the rename");
	}

	@Test
	void renameOnlyChangesTheLabel() {
		ContactBook book = ContactBook.empty();
		book.add(A, "lab");
		book.add(B, "desk");
		assertTrue(book.rename(A, "  Alice's   desk  "));
		assertEquals("Alice's desk", book.get(A).orElseThrow().name(), "trimmed, inner spaces folded");
		assertEquals(List.of(A, B), book.contacts().stream().map(Contact::device).toList(), "keeps its place");
		assertFalse(book.rename(new UUID(9, 9), "x"), "an unknown device");
	}

	@Test
	void renameValidation() {
		ContactBook book = ContactBook.empty();
		book.add(A, "lab");
		assertFalse(book.rename(A, ""));
		assertFalse(book.rename(A, "   \t "));
		assertFalse(book.rename(A, "\u0000\u0007§"), "nothing left after cleaning");
		assertFalse(book.rename(A, null));
		assertEquals("lab", book.get(A).orElseThrow().name(), "unchanged");
		assertTrue(book.rename(A, "x".repeat(60)));
		assertEquals(ContactBook.MAX_NAME, book.get(A).orElseThrow().name().length(), "cut to the limit");
		assertTrue(book.rename(A, "a​b§c\u0001d"));
		assertEquals("abcd", book.get(A).orElseThrow().name(), "formatting and control characters removed");
		assertEquals(ContactBook.Added.BAD_NAME, book.add(B, "  "), "an empty name is refused on add too");
		assertThrows(IllegalArgumentException.class, () -> new Contact(A, " "));
	}

	@Test
	void removeOnlyRemovesTheContact() {
		ContactBook book = ContactBook.empty();
		book.add(A, "lab");
		assertTrue(book.remove(A));
		assertFalse(book.remove(A));
		assertTrue(book.get(A).isEmpty());
		assertEquals(ContactBook.Added.ADDED, book.add(A, "lab"), "it can be saved again");
	}

	@Test
	void duplicateNamesAreAllowedAndTheDeviceTellsThemApart() {
		ContactBook book = ContactBook.empty();
		book.add(A, "lab");
		book.add(B, "lab");
		assertEquals(2, book.size());
		assertEquals(List.of(A, B), book.contacts().stream().filter(c -> c.name().equals("lab")).map(Contact::device).toList());
	}

	@Test
	void capacityRefusesAndNeverEvicts() {
		ContactBook book = ContactBook.empty();
		for (int i = 0; i < ContactBook.MAX_CONTACTS; i++) {
			assertEquals(ContactBook.Added.ADDED, book.add(new UUID(1, i), "c" + i));
		}
		assertEquals(ContactBook.Added.FULL, book.add(A, "one more"));
		assertEquals(ContactBook.MAX_CONTACTS, book.size());
		assertTrue(book.get(new UUID(1, 0)).isPresent(), "the first is still there");
		assertEquals(ContactBook.Added.ALREADY, book.add(new UUID(1, 5), "c5"), "a saved one is still recognised when full");
		book.remove(new UUID(1, 3));
		assertEquals(ContactBook.Added.ADDED, book.add(A, "now there is room"));
	}

	@Test
	void loadingKeepsTheFirstOfEachDeviceUpToTheLimit() {
		List<Contact> saved = new ArrayList<>();
		saved.add(new Contact(A, "first"));
		saved.add(new Contact(A, "again"));
		for (int i = 0; i < ContactBook.MAX_CONTACTS + 5; i++) {
			saved.add(new Contact(new UUID(2, i), "c" + i));
		}
		ContactBook book = ContactBook.load(saved);
		assertEquals(ContactBook.MAX_CONTACTS, book.size());
		assertEquals("first", book.get(A).orElseThrow().name());
		assertEquals(saved.size() - ContactBook.MAX_CONTACTS, ContactBook.dropped(saved), "the caller learns how many were dropped");
		assertEquals(List.of(A, new UUID(2, 0)), book.contacts().subList(0, 2).stream().map(Contact::device).toList(), "order kept");
	}
}
