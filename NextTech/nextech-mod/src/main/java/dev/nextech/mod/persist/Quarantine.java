package dev.nextech.mod.persist;

import dev.nextech.mod.NexTechLog;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Invalid data that NexTech refuses to interpret but must not discard. Stored alongside the
 * good data in the same file, so it survives saves and can be repaired by hand.
 */
public final class Quarantine {
	private final String owner;
	private final ListTag entries;

	/**
	 * Creates a quarantine list.
	 *
	 * @param owner    the data name, for logs
	 * @param existing previously saved entries, or an empty list
	 */
	public Quarantine(String owner, ListTag existing) {
		this.owner = owner;
		this.entries = existing.copy();
	}

	/**
	 * Adds an entry and logs it.
	 *
	 * @param reason why the data was rejected
	 * @param data   the original data (copied)
	 */
	public void add(String reason, Tag data) {
		CompoundTag entry = new CompoundTag();
		entry.putString("reason", reason);
		entry.putLong("time", System.currentTimeMillis());
		entry.put("data", data.copy());
		entries.add(entry);
		NexTechLog.DATA.warn("{}: quarantined data ({}): {}", owner, reason, data);
	}

	/**
	 * Returns the number of entries.
	 *
	 * @return the count
	 */
	public int size() {
		return entries.size();
	}

	/**
	 * Returns a copy for saving.
	 *
	 * @return the entries
	 */
	public ListTag toTag() {
		return entries.copy();
	}

	/**
	 * Returns one entry (a copy).
	 *
	 * @param index the entry, from 0
	 * @return {@code {reason, time, data}}
	 * @throws IndexOutOfBoundsException if there is no such entry
	 */
	public CompoundTag entry(int index) {
		return entries.getCompoundOrEmpty(index).copy();
	}

	/**
	 * Adds a note to an entry, keeping the entry (for example how an operator resolved it).
	 *
	 * @param index the entry
	 * @param key   the note's key
	 * @param value its value
	 */
	public void annotate(int index, String key, String value) {
		CompoundTag entry = entries.getCompoundOrEmpty(index);
		entry.putString(key, value);
		entries.set(index, entry);
	}
}
