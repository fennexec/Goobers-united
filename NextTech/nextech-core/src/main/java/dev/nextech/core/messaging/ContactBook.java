package dev.nextech.core.messaging;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * One laptop's contacts: at most {@link #MAX_CONTACTS}, each a device UUID with a label of at most
 * {@link #MAX_NAME} characters, in the order they were added. A device is saved at most once;
 * names may repeat (the device tells them apart). Nothing is ever evicted: adding to a full book is
 * refused. Pure and deterministic; the caller decides which devices may be added (only laptops
 * reachable now, checked on the server).
 */
public final class ContactBook {
	/** Most contacts per laptop. */
	public static final int MAX_CONTACTS = 32;
	/** Longest contact name, characters (as long as a hostname). */
	public static final int MAX_NAME = 24;

	/** What adding did. */
	public enum Added {
		/** Saved. */
		ADDED,
		/** Already saved: nothing changed (its name kept). */
		ALREADY,
		/** The book is full: nothing changed. */
		FULL,
		/** The name is empty once cleaned: nothing changed. */
		BAD_NAME
	}

	private final LinkedHashMap<UUID, Contact> contacts = new LinkedHashMap<>();

	private ContactBook() {
	}

	/** @return an empty book */
	public static ContactBook empty() {
		return new ContactBook();
	}

	/**
	 * A book from saved contacts: the first of each device kept, at most {@link #MAX_CONTACTS}
	 * (later ones are dropped; {@link #dropped} tells how many, so the caller can say so).
	 *
	 * @param saved contacts, in the order they were added
	 * @return the book
	 */
	public static ContactBook load(Collection<Contact> saved) {
		ContactBook book = new ContactBook();
		for (Contact c : saved) {
			if (book.contacts.size() >= MAX_CONTACTS) {
				break;
			}
			book.contacts.putIfAbsent(c.device(), c);
		}
		return book;
	}

	/**
	 * @param saved contacts as saved
	 * @return how many {@link #load} would drop (repeated devices and those past the limit)
	 */
	public static int dropped(Collection<Contact> saved) {
		return saved.size() - load(saved).size();
	}

	/**
	 * Cleans a contact name: control and formatting characters removed, whitespace runs made one
	 * space, trimmed, cut to {@link #MAX_NAME} characters. Null is "".
	 *
	 * @param name a name
	 * @return the cleaned name (maybe empty)
	 */
	public static String clean(String name) {
		if (name == null) {
			return "";
		}
		StringBuilder out = new StringBuilder();
		name.codePoints().forEach(c -> {
			if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
				out.append(' ');
			} else if (!Character.isISOControl(c) && c != '§' && Character.getType(c) != Character.FORMAT) {
				out.appendCodePoint(c);
			}
		});
		String s = out.toString().replaceAll(" +", " ").strip();
		return s.length() > MAX_NAME ? s.substring(0, MAX_NAME).strip() : s;
	}

	/** @return the contacts, in the order they were added */
	public List<Contact> contacts() {
		return List.copyOf(contacts.values());
	}

	/** @return how many */
	public int size() {
		return contacts.size();
	}

	/** @return the contact for a device */
	public Optional<Contact> get(UUID device) {
		return Optional.ofNullable(contacts.get(device));
	}

	/**
	 * Saves a device.
	 *
	 * @param device the device (the caller has checked it may be saved)
	 * @param name   its label (usually its hostname now)
	 * @return what happened
	 */
	public Added add(UUID device, String name) {
		if (contacts.containsKey(device)) {
			return Added.ALREADY;
		}
		if (contacts.size() >= MAX_CONTACTS) {
			return Added.FULL;
		}
		String clean = clean(name);
		if (clean.isEmpty()) {
			return Added.BAD_NAME;
		}
		contacts.put(device, new Contact(device, clean));
		return Added.ADDED;
	}

	/**
	 * Renames a saved contact (the label only).
	 *
	 * @return false if the device is not saved or the name is empty once cleaned
	 */
	public boolean rename(UUID device, String name) {
		String clean = clean(name);
		if (!contacts.containsKey(device) || clean.isEmpty()) {
			return false;
		}
		contacts.put(device, new Contact(device, clean)); // keeps its place
		return true;
	}

	/**
	 * Removes a contact (only the contact: conversations are not touched).
	 *
	 * @return whether it was saved
	 */
	public boolean remove(UUID device) {
		return contacts.remove(device) != null;
	}

	/** @return the contacts as a new list (for saving) */
	public List<Contact> export() {
		return new ArrayList<>(contacts.values());
	}
}
