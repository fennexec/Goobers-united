package dev.nextech.mod.automation;

import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.persist.Quarantine;
import com.mojang.serialization.Dynamic;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The world's redstone automations ({@code data/nextech_automations.dat}, overworld, global).
 * Schema version 12. Entries that do not decode (or break the rules in {@link Automation#problem})
 * are quarantined, kept in the file unchanged and never run; a duplicate id keeps the first.
 */
public final class AutomationSavedData extends SavedData {
	/** Data name. */
	public static final String NAME = "nextech_automations";
	/**
	 * Schema version: 2 adds event triggers (an optional {@code trigger}), 3 direct actions (an optional
	 * {@code action}; absent = the redstone pulse), 4 the battery action (kind {@code BATTERY} with a
	 * {@code battery_mode}), 5 the redstone-mode action (kind {@code REDSTONE} with a required
	 * {@code redstone_mode}), 6 the message action (kind {@code MESSAGE} with a required {@code text});
	 * 7 switch and breaker triggers (modes {@code ON_SWITCH}, {@code ON_BREAKER} with a required trigger
	 * {@code change}), 8 the breaker action (kind {@code BREAKER}, {@code on}: reset, otherwise trip); older
	 * data reads unchanged; 9 the presence trigger (mode {@code ON_PRESENCE} with a required {@code change});
	 * 10 action delays (an optional {@code delay}, absent: 0) and the {@code pending} delayed actions with
	 * {@code next_seq}. Pending entries that do not decode, repeat a number or belong to no automation are
	 * quarantined and never run; 11 an optional {@code condition} (absent: none; one that does not decode
	 * quarantines its automation); 12 breaker, generator fuel and time-of-day conditions (the time kinds have
	 * no {@code source}); 13 an optional second condition {@code and_condition} (absent: none, so older data
	 * reads unchanged; one that does not decode quarantines its automation like a bad {@code condition}); 14 the
	 * battery bank action (kind {@code BATTERY_BANK} with a {@code battery_mode}; a new kind only, so older data
	 * reads unchanged and its {@code BATTERY} actions stay per cell); 15 the machine action (kind {@code MACHINE});
	 * 16 device features: mode {@code ON_FEATURE}, action kind {@code FEATURE} and the {@code FEATURE_*} conditions, each
	 * with a {@code feature} (its id and a value); new kinds only, so older data reads unchanged.
	 */
	public static final int SCHEMA_VERSION = 16;

	/** The saved data type. */
	public static final SavedDataType<AutomationSavedData> TYPE = new SavedDataType<>(NAME,
			context -> new AutomationSavedData(new LinkedHashMap<>(), new Quarantine(NAME, new ListTag()), new java.util.TreeMap<>(), 0),
			context -> CompoundTag.CODEC.xmap(AutomationSavedData::parse, AutomationSavedData::write),
			DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

	private final Map<UUID, Automation> entries;
	private final Quarantine quarantine;
	/** Delayed actions waiting, by number. */
	private final java.util.TreeMap<Long, PendingAction> pending;
	private long nextSeq;

	private AutomationSavedData(Map<UUID, Automation> entries, Quarantine quarantine, java.util.TreeMap<Long, PendingAction> pending, long nextSeq) {
		this.entries = entries;
		this.quarantine = quarantine;
		this.pending = pending;
		this.nextSeq = nextSeq;
	}

	/**
	 * Reads the data. Never throws.
	 *
	 * @param raw the compound
	 * @return the data
	 */
	public static AutomationSavedData parse(CompoundTag raw) {
		Quarantine quarantine = new Quarantine(NAME, raw.getListOrEmpty("quarantine"));
		int version = raw.getIntOr("schema_version", SCHEMA_VERSION);
		if (version > SCHEMA_VERSION) {
			NexTechLog.DATA.error("{} has schema {} (this build: {}); loading best-effort", NAME, version, SCHEMA_VERSION);
		}
		Map<UUID, Automation> entries = new LinkedHashMap<>();
		for (Tag element : raw.getListOrEmpty("automations")) {
			try {
				Automation a = Automation.CODEC.parse(new Dynamic<>(NbtOps.INSTANCE, element)).getOrThrow(IllegalArgumentException::new);
				if (entries.putIfAbsent(a.id(), a) != null) {
					quarantine.add("duplicate automation " + a.id(), element);
				}
			} catch (RuntimeException e) {
				quarantine.add("invalid automation: " + e.getMessage(), element);
				NexTechLog.DATA.warn("{}: an automation could not be read and is kept aside: {}", NAME, e.getMessage());
			}
		}
		java.util.TreeMap<Long, PendingAction> pending = new java.util.TreeMap<>();
		long nextSeq = Math.max(0, raw.getLongOr("next_seq", 0));
		for (Tag element : raw.getListOrEmpty("pending")) {
			try {
				PendingAction p = PendingAction.CODEC.parse(new Dynamic<>(NbtOps.INSTANCE, element)).getOrThrow(IllegalArgumentException::new);
				if (!entries.containsKey(p.automation())) {
					quarantine.add("pending action " + p.seq() + " of a missing automation " + p.automation(), element);
				} else if (pending.putIfAbsent(p.seq(), p) != null) {
					quarantine.add("duplicate pending action " + p.seq(), element);
				} else {
					nextSeq = Math.max(nextSeq, p.seq() + 1);
				}
			} catch (RuntimeException e) {
				quarantine.add("invalid pending action: " + e.getMessage(), element);
				NexTechLog.DATA.warn("{}: a pending action could not be read and is kept aside: {}", NAME, e.getMessage());
			}
		}
		return new AutomationSavedData(entries, quarantine, pending, nextSeq);
	}

	/** @return the compound written to disk */
	public CompoundTag write() {
		CompoundTag tag = new CompoundTag();
		tag.putInt("schema_version", SCHEMA_VERSION);
		ListTag list = new ListTag();
		List<Automation> sorted = new ArrayList<>(entries.values());
		sorted.sort(Comparator.comparing(Automation::id));
		for (Automation a : sorted) {
			list.add(Automation.CODEC.encodeStart(NbtOps.INSTANCE, a).getOrThrow());
		}
		tag.put("automations", list);
		ListTag waiting = new ListTag();
		for (PendingAction p : pending.values()) {
			waiting.add(PendingAction.CODEC.encodeStart(NbtOps.INSTANCE, p).getOrThrow());
		}
		tag.put("pending", waiting);
		tag.putLong("next_seq", nextSeq);
		tag.put("quarantine", quarantine.toTag());
		return tag;
	}

	/** @return every automation, in insertion order */
	public List<Automation> all() {
		return List.copyOf(entries.values());
	}

	/**
	 * Finds one.
	 *
	 * @param id its id
	 * @return it, or null
	 */
	public Automation find(UUID id) {
		return entries.get(id);
	}

	Automation get(UUID id) {
		return entries.get(id);
	}

	void put(Automation a) {
		entries.put(a.id(), a);
		setDirty();
	}

	void remove(UUID id) {
		if (entries.remove(id) != null) {
			setDirty();
		}
	}

	/** @return the delayed actions waiting, by number */
	public List<PendingAction> pending() {
		return List.copyOf(pending.values());
	}

	/** @return a new pending action number */
	long nextSeq() {
		setDirty();
		return nextSeq++;
	}

	void addPending(PendingAction p) {
		pending.put(p.seq(), p);
		setDirty();
	}

	void removePending(long seq) {
		if (pending.remove(seq) != null) {
			setDirty();
		}
	}

	/** @return how many entries were set aside as unreadable */
	public int quarantined() {
		return quarantine.size();
	}
}
