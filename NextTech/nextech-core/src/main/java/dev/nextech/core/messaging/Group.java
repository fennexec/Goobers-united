package dev.nextech.core.messaging;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A group conversation's identity and membership, as one laptop knows it (M9.4). The id is fixed
 * for the group's life (the name is only a label); members are laptop device UUIDs, the owner
 * always first; only the owner changes the name and the members, each change raising
 * {@link #revision}; a laptop that left or was removed keeps the record ({@link #left}) so its
 * history stays readable.
 *
 * @param id       the group's id
 * @param name     its label, cleaned like a contact name, 1 to {@link #MAX_NAME} characters
 * @param owner    the owner's device
 * @param members  the members' devices, owner first, no repeats, at most {@link #MAX_MEMBERS}
 * @param revision the owner's membership revision
 * @param left     whether this laptop is no longer a member (left or removed)
 * @param nonce    the creator's random number: the id is {@link #idFor}(owner, nonce), so no other
 *                 laptop can claim a group id as its own
 */
public record Group(UUID id, String name, UUID owner, List<UUID> members, long revision, boolean left, long nonce) {
	/** Most members, the owner included. */
	public static final int MAX_MEMBERS = 8;
	/** Longest group name. */
	public static final int MAX_NAME = ContactBook.MAX_NAME;
	/** Most groups a laptop takes part in (group conversations are never evicted). */
	public static final int MAX_GROUPS = 3;

	/**
	 * A group's id: derived from its owner and the owner's random number, so a laptop can only make
	 * ids for groups it owns, and a receiver can check that a group belongs to the owner it names.
	 *
	 * @param owner the owner's device
	 * @param nonce the owner's random number
	 * @return the id
	 */
	public static UUID idFor(UUID owner, long nonce) {
		return UUID.nameUUIDFromBytes(("nextech-group:" + owner + ":" + nonce).getBytes(java.nio.charset.StandardCharsets.UTF_8));
	}

	public Group {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(owner, "owner");
		name = ContactBook.clean(name);
		if (name.isEmpty()) {
			throw new IllegalArgumentException("a group needs a name");
		}
		LinkedHashSet<UUID> set = new LinkedHashSet<>();
		set.add(owner);
		for (UUID m : members == null ? List.<UUID>of() : members) {
			if (m != null && set.size() < MAX_MEMBERS) {
				set.add(m);
			}
		}
		members = List.copyOf(set);
		revision = Math.max(1, revision);
	}

	/** @return whether a device is a member */
	public boolean has(UUID device) {
		return members.contains(device);
	}

	/** @return the members other than this laptop */
	public List<UUID> others(UUID self) {
		return members.stream().filter(m -> !m.equals(self)).toList();
	}

	public Group withName(String next) {
		return new Group(id, next, owner, members, revision + 1, left, nonce);
	}

	public Group with(UUID member) {
		List<UUID> next = new ArrayList<>(members);
		next.add(member);
		return new Group(id, name, owner, next, revision + 1, left, nonce);
	}

	public Group without(UUID member) {
		return new Group(id, name, owner, members.stream().filter(m -> !m.equals(member)).toList(), revision + 1, left, nonce);
	}

	public Group withLeft(boolean value) {
		return new Group(id, name, owner, members, revision, value, nonce);
	}
}
