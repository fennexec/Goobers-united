package dev.nextech.mod.energy;

import dev.nextech.api.device.DeviceId;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Derived battery groups (docs/BATTERY_BANKS.md §2, §5, §7.3): which loaded battery cells form a bank.
 * In memory only; rebuilt from the loaded cells; nothing here is persisted and no identity leaves the
 * server. Free of Minecraft types: the caller ({@link EnergyWorld}) supplies each cell's group key and
 * its face-adjacent loaded cells.
 *
 * <p><b>Invariant.</b> Every bank has 2 to {@link #MAX_CELLS} loaded cells of one key, and once no
 * walk is pending every bank is a whole connected group. Cells not in a bank work as single
 * batteries: a group of one, a group of more than {@link #MAX_CELLS} loaded cells (OVERSIZED, every
 * cell single), or a cell without a key ({@code OWNERSHIP_UNKNOWN}, never grouped). A cell that is
 * removed or changes its key leaves its bank at once; additions and merges wait for a walk, so while
 * a walk is pending a bank keeps its previous membership and is never larger than it was (§7.3).
 * A walk stops after {@link #MAX_CELLS} + 1 cells, so an oversized group is never walked whole.
 * Walks run in device-id order under a work budget.
 *
 * <p>Not thread-safe; server thread.
 */
final class BatteryBanks {
	/** Most loaded cells in one bank. */
	static final int MAX_CELLS = 64;
	/** Member visits per tick shared by all walks (the default of {@code network.cableTraceBudgetPerTick}). */
	static final int WORK_BUDGET = 4_096;

	/**
	 * A grouping key: cells group only with cells of an equal key (one family: batteries).
	 *
	 * @param owner the known owner, or {@code null} for a known-unowned cell
	 */
	record Key(UUID owner) {
		/** The key of known-unowned cells. */
		static final Key UNOWNED = new Key(null);
	}

	/** What the caller knows about cells. */
	interface Cells {
		/**
		 * @param id a cell
		 * @return its key, or {@code null} if it is not a loaded, eligible cell (removed, ownership unknown)
		 */
		Key key(DeviceId id);

		/**
		 * @param id a loaded cell
		 * @return the loaded cells on its faces (any key; the caller filters nothing)
		 */
		Collection<DeviceId> neighbours(DeviceId id);
	}

	/** A bank: 2 to {@link #MAX_CELLS} cells of one key, connected through faces. */
	static final class Bank {
		private final int serial;
		private final Key key;
		private final SortedSet<DeviceId> members;

		private Bank(int serial, Key key, SortedSet<DeviceId> members) {
			this.serial = serial;
			this.key = key;
			this.members = Collections.unmodifiableSortedSet(members);
		}

		/** @return the session-local serial (a map key only; never persisted, shown or accepted as input) */
		int serial() {
			return serial;
		}

		/** @return the members' key */
		Key key() {
			return key;
		}

		/** @return the members, ordered by device id */
		SortedSet<DeviceId> members() {
			return members;
		}
	}

	/**
	 * Banks made and unmade by one {@link #changed} or {@link #update}. Apply all removals first.
	 *
	 * @param dissolved banks that no longer exist (their cells work singly unless they are in an added bank)
	 * @param created   banks that now exist, in the order they were made
	 * @param visits    member visits spent
	 */
	record Changes(List<Bank> dissolved, List<Bank> created, int visits) {
	}

	private final Map<DeviceId, Bank> bankOf = new HashMap<>();
	private final SortedSet<DeviceId> pending = new TreeSet<>();
	/** Cells whose last walk found more than {@link #MAX_CELLS} cells (kept, so displays need no walk per tick). */
	private final Set<DeviceId> oversized = new HashSet<>();
	private int nextSerial = 1;
	private long walks;

	/**
	 * Records that a cell was added, removed or changed its key (§7.3). A cell that leaves its bank
	 * (removed, ungroupable, or another key) leaves it now: the bank is rebuilt without it, so a
	 * removed member's storage is out of the bank at once and no group ever holds two keys. Nothing
	 * grows here: the cell, its neighbours and the rest of its old bank wait for a walk, and until then
	 * every bank keeps its previous membership (never larger than it was).
	 *
	 * @param id         the cell
	 * @param key        its key now, or {@code null} if it is gone or may not group
	 * @param neighbours the loaded cells on its faces (taken before a removal)
	 * @return the banks removed and added
	 */
	Changes changed(DeviceId id, Key key, Collection<DeviceId> neighbours) {
		List<Bank> removed = new ArrayList<>();
		List<Bank> added = new ArrayList<>();
		Bank bank = bankOf.get(id);
		if (bank != null && !bank.key.equals(key)) {
			shrink(bank, Set.of(id), removed, added);
		}
		if (key == null) {
			oversized.remove(id); // gone or ungroupable: never walked again
		}
		pending.add(id);
		pending.addAll(neighbours);
		return new Changes(removed, added, 0);
	}

	/** Replaces a bank by its members minus {@code leaving}: a new bank of the rest if at least two remain. */
	private void shrink(Bank bank, Set<DeviceId> leaving, List<Bank> removed, List<Bank> added) {
		removed.add(bank);
		TreeSet<DeviceId> rest = new TreeSet<>();
		for (DeviceId m : bank.members) {
			bankOf.remove(m);
			if (!leaving.contains(m)) {
				rest.add(m);
			}
		}
		pending.addAll(rest); // split check: the rest may now be several pieces
		if (rest.size() >= 2) {
			Bank smaller = new Bank(nextSerial++, bank.key, rest);
			for (DeviceId m : rest) {
				bankOf.put(m, smaller);
			}
			added.add(smaller);
		}
	}

	/**
	 * Walks pending cells, in device-id order, until the budget is spent. A walk that finds a group
	 * other than the bank it started in takes its cells out of every bank they were in (the rest of
	 * such a bank stays a bank and waits for its own walk) and makes the group a bank if it has 2 to
	 * {@link #MAX_CELLS} cells; a larger group's cells work singly (OVERSIZED).
	 *
	 * @param cells  the cells
	 * @param budget most member visits; the walk that crosses it still finishes (at most {@link #MAX_CELLS} + 1 more)
	 * @return the banks removed and added, and the visits spent
	 */
	Changes update(Cells cells, int budget) {
		List<Bank> removed = new ArrayList<>();
		List<Bank> added = new ArrayList<>();
		int spent = 0;
		while (!pending.isEmpty() && spent < budget) {
			DeviceId seed = pending.first();
			pending.remove(seed);
			Key key = cells.key(seed);
			if (key == null) {
				continue; // gone or ungroupable (it already left its bank in changed())
			}
			Set<DeviceId> group = walk(seed, key, cells, MAX_CELLS + 1);
			spent += group.size();
			walks++;
			pending.removeAll(group); // all of them reached the same conclusion
			boolean isBank = group.size() >= 2 && group.size() <= MAX_CELLS;
			if (group.size() > MAX_CELLS) {
				oversized.addAll(group);
			} else {
				oversized.removeAll(group);
			}
			Bank current = bankOf.get(seed);
			if (isBank && current != null && current.members.size() == group.size() && current.members.containsAll(group)) {
				continue; // unchanged
			}
			Set<Bank> touched = new LinkedHashSet<>();
			for (DeviceId m : group) {
				Bank b = bankOf.get(m);
				if (b != null) {
					touched.add(b);
				}
			}
			for (Bank b : touched) {
				shrink(b, group, removed, added);
			}
			pending.removeAll(group); // shrink() re-queued the rest of each bank only
			if (isBank) {
				Bank bank = new Bank(nextSerial++, key, new TreeSet<>(group));
				for (DeviceId m : group) {
					bankOf.put(m, bank);
				}
				added.add(bank);
			}
		}
		added.removeIf(b -> bankOf.get(b.members.first()) != b); // made and unmade within this update
		return new Changes(removed, added, spent);
	}

	/**
	 * The cells of one key connected to a start cell, in breadth-first order, at most {@code limit}.
	 *
	 * @param start a cell
	 * @param key   its key
	 * @param cells the cells
	 * @param limit most cells to return
	 * @return the cells found ({@code limit} of them means "at least that many")
	 */
	static Set<DeviceId> walk(DeviceId start, Key key, Cells cells, int limit) {
		Set<DeviceId> found = new LinkedHashSet<>();
		ArrayDeque<DeviceId> queue = new ArrayDeque<>();
		found.add(start);
		queue.add(start);
		while (!queue.isEmpty() && found.size() < limit) {
			DeviceId c = queue.poll();
			List<DeviceId> next = new ArrayList<>(cells.neighbours(c));
			Collections.sort(next);
			for (DeviceId n : next) {
				if (found.size() >= limit) {
					break;
				}
				if (!found.contains(n) && key.equals(cells.key(n))) {
					found.add(n);
					queue.add(n);
				}
			}
		}
		return found;
	}

	/**
	 * @param id a cell
	 * @return its bank, if it is in one
	 */
	Bank bankOf(DeviceId id) {
		return bankOf.get(id);
	}

	/** @return whether the cell waits for a walk */
	boolean pending(DeviceId id) {
		return pending.contains(id);
	}

	/**
	 * Whether a cell is in an OVERSIZED group, as of its last walk: a cell waiting for a walk keeps its
	 * previous answer, so a display does not flicker while a large change is walked under the budget.
	 *
	 * @param id a cell
	 * @return whether its group had more than {@link #MAX_CELLS} cells
	 */
	boolean oversized(DeviceId id) {
		return oversized.contains(id);
	}

	/** @return the cells waiting for a walk */
	int pendingCount() {
		return pending.size();
	}

	/** @return the banks, each once, ordered by lowest member id */
	List<Bank> banks() {
		Map<Integer, Bank> distinct = new HashMap<>();
		for (Bank b : bankOf.values()) {
			distinct.put(b.serial, b);
		}
		List<Bank> list = new ArrayList<>(distinct.values());
		list.sort((a, b) -> a.members.first().compareTo(b.members.first()));
		return list;
	}

	/** @return walks since the server started */
	long walks() {
		return walks;
	}

	/**
	 * Checks the invariant (tests, {@code verify()}). Cells waiting for a walk are skipped.
	 *
	 * @param cells the cells
	 * @return the problems
	 */
	List<String> verify(Cells cells) {
		List<String> problems = new ArrayList<>();
		for (Bank b : banks()) {
			if (b.members.size() < 2 || b.members.size() > MAX_CELLS) {
				problems.add("bank of " + b.members.first() + " has " + b.members.size() + " cells");
			}
			boolean waiting = false;
			for (DeviceId m : b.members) {
				waiting |= pending.contains(m);
				if (!Objects.equals(cells.key(m), b.key)) {
					problems.add(m + ": key " + cells.key(m) + " differs from its bank's " + b.key);
				}
			}
			if (!waiting && !new TreeSet<>(walk(b.members.first(), b.key, cells, MAX_CELLS + 1)).equals(b.members)) {
				problems.add("bank of " + b.members.first() + " is not its whole group");
			}
		}
		return problems;
	}
}
