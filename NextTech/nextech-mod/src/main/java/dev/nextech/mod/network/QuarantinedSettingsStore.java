package dev.nextech.mod.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.core.network.NetworkAdmission;
import dev.nextech.core.network.NetworkSnapshot;
import dev.nextech.core.network.QuarantinedSetting;
import dev.nextech.core.network.ReconfigurePlan;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;

/**
 * The settings a reconfiguration set aside, kept in {@code nextech_network.dat} under
 * {@code quarantined_settings} (schema 2, M5.1, docs/NETWORK_SYSTEM.md §9.0.2). Nothing reads them
 * back into the engine yet; they are kept so no player configuration is lost silently.
 *
 * <p>Each entry records its sequence number, device, scope, interface index, cause, the role and
 * interfaces before and after, the game time, and the original value in the same form as the
 * network file. An entry equal to one already kept (same device, scope, index and original) is not
 * stored again, so a device reconfigured back and forth does not grow the store.
 *
 * <p>The store is bounded: at most {@link #MAX_PER_DEVICE} entries per device and {@link #MAX_TOTAL}
 * in all, counting reservations not yet committed. Nothing is ever evicted: when a reconfiguration
 * would need more room, {@link #reserve} refuses and the reconfiguration does not happen.
 */
public final class QuarantinedSettingsStore implements NetworkAdmission.QuarantineReserver {
	/** Entries kept per device. */
	public static final int MAX_PER_DEVICE = 64;
	/** Entries kept in all. */
	public static final int MAX_TOTAL = 4096;
	/** Cause written for reconfigurations. */
	static final String CAUSE_RECONFIGURE = "reconfigure";

	private record Key(String device, String scope, int index, Tag original) {
	}

	private final List<CompoundTag> entries = new ArrayList<>();
	private final Set<Key> keys = new HashSet<>();
	private final Map<String, Integer> perDevice = new HashMap<>();
	private final Map<String, Integer> pendingPerDevice = new HashMap<>();
	private final LongSupplier gameTime;
	private final Runnable changed;
	private int pendingTotal;
	private long nextSequence = 1;

	/**
	 * Creates an empty store.
	 *
	 * @param gameTime the current game time (written with each entry)
	 * @param changed  told after entries were added (marks the file dirty)
	 */
	public QuarantinedSettingsStore(LongSupplier gameTime, Runnable changed) {
		this.gameTime = Objects.requireNonNull(gameTime, "gameTime");
		this.changed = Objects.requireNonNull(changed, "changed");
	}

	/**
	 * Loads the entries of a file. Entries that are not valid are passed to {@code malformed} (the
	 * file's general quarantine) instead; valid ones are kept as they are, unknown keys included,
	 * even past the limits (a file is never truncated).
	 *
	 * @param list      the {@code quarantined_settings} list
	 * @param malformed receives {@code (reason, original)} for invalid entries
	 */
	public void load(ListTag list, BiConsumer<String, Tag> malformed) {
		for (Tag element : list) {
			if (!(element instanceof CompoundTag tag)) {
				malformed.accept("invalid quarantined setting: not a compound", element);
				continue;
			}
			try {
				Key key = key(tag);
				long sequence = tag.getLong("seq").orElseThrow(() -> new IllegalArgumentException("missing or invalid 'seq'"));
				entries.add(tag.copy());
				keys.add(key);
				perDevice.merge(key.device(), 1, Integer::sum);
				nextSequence = Math.max(nextSequence, sequence + 1);
			} catch (RuntimeException e) {
				malformed.accept("invalid quarantined setting: " + e.getMessage(), element);
			}
		}
	}

	private static Key key(CompoundTag tag) {
		String device = tag.getString("device").orElseThrow(() -> new IllegalArgumentException("missing or invalid 'device'"));
		UUID.fromString(device);
		String scope = tag.getString("scope").orElseThrow(() -> new IllegalArgumentException("missing or invalid 'scope'"));
		QuarantinedSetting.Scope.valueOf(scope);
		int index = tag.getInt("index").orElseThrow(() -> new IllegalArgumentException("missing or invalid 'index'"));
		Tag original = tag.get("original");
		if (original == null) {
			throw new IllegalArgumentException("missing 'original'");
		}
		return new Key(device, scope, index, original.copy());
	}

	/**
	 * Returns the entries for the file.
	 *
	 * @return a copy of the list
	 */
	public ListTag toTag() {
		ListTag list = new ListTag();
		for (CompoundTag entry : entries) {
			list.add(entry.copy());
		}
		return list;
	}

	/**
	 * Returns the number of entries kept.
	 *
	 * @return the count
	 */
	public int size() {
		return entries.size();
	}

	/**
	 * Returns the number of entries kept for one device.
	 *
	 * @param device the device
	 * @return the count
	 */
	public int size(DeviceId device) {
		return perDevice.getOrDefault(device.toString(), 0);
	}

	/**
	 * Returns the number of entries reserved and not yet committed or cancelled.
	 *
	 * @return the count
	 */
	public int pending() {
		return pendingTotal;
	}

	@Override
	public Optional<NetworkAdmission.Reservation> reserve(ReconfigurePlan plan) {
		Objects.requireNonNull(plan, "plan");
		Map<Key, CompoundTag> fresh = new LinkedHashMap<>();
		for (QuarantinedSetting setting : plan.quarantine()) {
			Tag original = encode(setting);
			Key key = new Key(setting.device().toString(), setting.scope().name(), setting.index(), original);
			if (!keys.contains(key) && !fresh.containsKey(key)) {
				CompoundTag entry = new CompoundTag();
				entry.putString("device", key.device());
				entry.putString("scope", key.scope());
				entry.putInt("index", key.index());
				entry.putString("cause", CAUSE_RECONFIGURE);
				entry.putString("from", summary(plan.fromRole(), plan.fromInterfaces()));
				entry.putString("to", summary(plan.toRole(), plan.toInterfaces()));
				entry.put("original", original.copy());
				fresh.put(key, entry);
			}
		}
		String device = plan.device().toString();
		int count = fresh.size();
		if (count > 0 && (perDevice.getOrDefault(device, 0) + pendingPerDevice.getOrDefault(device, 0) + count > MAX_PER_DEVICE
				|| entries.size() + pendingTotal + count > MAX_TOTAL)) {
			return Optional.empty();
		}
		long time = gameTime.getAsLong(); // read now: commit must not depend on anything that can fail
		pendingTotal += count;
		pendingPerDevice.merge(device, count, Integer::sum);
		return Optional.of(new NetworkAdmission.Reservation() {
			private boolean done;

			/**
			 * All or nothing: if anything here throws (including marking the file dirty), the entries
			 * added so far are removed again, the reservation stays pending, and the exception
			 * propagates, so the engine rolls its change back and the caller cancels.
			 */
			@Override
			public void commit() {
				if (done) {
					return;
				}
				int entriesBefore = entries.size();
				long sequenceBefore = nextSequence;
				List<Key> added = new ArrayList<>();
				boolean counted = false;
				try {
					for (Map.Entry<Key, CompoundTag> e : fresh.entrySet()) {
						if (keys.add(e.getKey())) {
							added.add(e.getKey());
							CompoundTag entry = e.getValue().copy();
							entry.putLong("seq", nextSequence++);
							entry.putLong("game_time", time);
							entries.add(entry);
						}
					}
					if (!added.isEmpty()) {
						perDevice.merge(device, added.size(), Integer::sum);
						counted = true;
						changed.run();
					}
				} catch (RuntimeException | Error failure) {
					while (entries.size() > entriesBefore) {
						entries.removeLast();
					}
					added.forEach(keys::remove);
					nextSequence = sequenceBefore;
					if (counted) {
						perDevice.merge(device, -added.size(), Integer::sum);
						perDevice.remove(device, 0);
					}
					throw failure;
				}
				release();
			}

			@Override
			public void cancel() {
				release();
			}

			private void release() {
				if (done) {
					return;
				}
				done = true;
				pendingTotal -= count;
				pendingPerDevice.merge(device, -count, Integer::sum);
				pendingPerDevice.remove(device, 0);
			}
		});
	}

	private static String summary(NetworkRole role, List<InterfaceSpec> interfaces) {
		if (role == null) {
			return "";
		}
		return role.name() + " " + interfaces.stream().map(s -> s.kind().name() + "/" + s.lanGroup()).collect(Collectors.joining(", ", "[", "]"));
	}

	/** Encodes the original value in the form the network file uses. */
	static Tag encode(QuarantinedSetting setting) {
		DeviceId id = setting.device();
		NetworkStateNbt.Extras none = new NetworkStateNbt.Extras();
		return switch (setting.original()) {
			case QuarantinedSetting.Addressing a -> {
				CompoundTag tag = new CompoundTag();
				tag.putString("address_mode", a.mode().name());
				a.staticAddress().ifPresent(v -> tag.putString("static_address", v.toString()));
				tag.putLong("sequence", a.sequence());
				a.reserved().ifPresent(v -> tag.putString("reserved", v.toString()));
				a.remembered().ifPresent(v -> tag.putString("remembered", v.toString()));
				yield tag;
			}
			case NetworkSnapshot.GroupEntry g -> NetworkStateNbt.encodeGroup(id, g, none);
			case NetworkSnapshot.InterfaceEntry i -> NetworkStateNbt.encodeInterface(id, setting.index(), i, none);
			case NetworkSnapshot.WiredEntry w -> NetworkStateNbt.encodeWired(w, none);
			case NetworkSnapshot.AssociationEntry a -> NetworkStateNbt.encodeAssociation(a, none);
			default -> throw new IllegalArgumentException("unknown quarantined value " + setting.original().getClass());
		};
	}
}
