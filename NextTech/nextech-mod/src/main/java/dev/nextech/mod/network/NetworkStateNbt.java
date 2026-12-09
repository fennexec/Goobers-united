package dev.nextech.mod.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.AccessAction;
import dev.nextech.api.network.AccessList;
import dev.nextech.api.network.AccessRule;
import dev.nextech.api.network.AccessSelector;
import dev.nextech.api.network.AddressMode;
import dev.nextech.api.network.InterfaceKind;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.Ipv4Subnet;
import dev.nextech.api.network.LanGroupMode;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.WirelessNetworkConfig;
import dev.nextech.core.network.NetworkSnapshot;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * NBT form of a {@link NetworkSnapshot} (schema version 1, docs/NETWORK_SYSTEM.md §9.2).
 *
 * <p><b>Strictness.</b> A field the entry cannot exist without (a device's id, role or interfaces;
 * both ends of a cable) rejects the whole entry, which the caller quarantines. A broken optional
 * value is dropped and quarantined on its own, so the rest of the device's configuration survives:
 * <ul>
 *   <li>an unreadable static, reserved or remembered address: dropped (the engine then repairs the mode);</li>
 *   <li>an unreadable router subnet: dropped, and the group is given a new automatic subnet;</li>
 *   <li>an unreadable wireless network: dropped (associations to it are then rejected by the engine);</li>
 *   <li>an unreadable access list: replaced by "deny everything" (fail-closed, like a failing policy),
 *       never by "allow everything".</li>
 * </ul>
 * Missing optional fields take their defaults (enabled, automatic, sequence 0, no rules).
 *
 * <p><b>Unknown keys</b> of the top level, devices, interfaces, LAN groups, cables and
 * associations are kept in an {@link Extras} map and written back unchanged with the same entry.
 */
public final class NetworkStateNbt {
	static final String SCHEMA_VERSION = "schema_version";
	static final String NEXT_SEQUENCE = "next_sequence";
	static final String DEVICES = "devices";
	static final String WIRED = "wired";
	static final String ASSOCIATIONS = "associations";
	static final String QUARANTINE = "quarantine";
	/** Schema 2 (M5.1): settings set aside by reconfigurations ({@link QuarantinedSettingsStore}). */
	static final String QUARANTINED_SETTINGS = "quarantined_settings";
	static final Set<String> TOP_KEYS = Set.of(SCHEMA_VERSION, NEXT_SEQUENCE, DEVICES, WIRED, ASSOCIATIONS, QUARANTINE, QUARANTINED_SETTINGS);

	private static final Set<String> DEVICE_KEYS = Set.of("id", "role", "enabled", "interfaces", "address_mode", "static_address", "sequence",
			"reserved", "remembered", "groups", "access");
	private static final Set<String> IFACE_KEYS = Set.of("kind", "group", "enabled", "wireless");
	private static final Set<String> GROUP_KEYS = Set.of("group", "mode", "subnet", "automatic");
	private static final Set<String> WIRED_KEYS = Set.of("a", "b", "enabled");
	private static final Set<String> ASSOCIATION_KEYS = Set.of("client", "ap", "key");

	private NetworkStateNbt() {
	}

	/** Unknown keys found on read, by entry, to be written back with the same entry. */
	public static final class Extras {
		private final Map<String, CompoundTag> byEntry = new HashMap<>();

		void keep(String entry, CompoundTag tag, Set<String> known) {
			CompoundTag extra = new CompoundTag();
			for (String key : tag.keySet()) {
				if (!known.contains(key)) {
					extra.put(key, tag.get(key).copy());
				}
			}
			if (!extra.isEmpty()) {
				byEntry.put(entry, extra);
			}
		}

		CompoundTag start(String entry) {
			CompoundTag extra = byEntry.get(entry);
			return extra == null ? new CompoundTag() : extra.copy();
		}

		/**
		 * Returns the number of entries with unknown keys.
		 *
		 * @return the count
		 */
		public int size() {
			return byEntry.size();
		}

		static String top() {
			return "";
		}

		static String device(DeviceId id) {
			return "d:" + id;
		}

		static String iface(DeviceId id, int index) {
			return "i:" + id + "/" + index;
		}

		static String group(DeviceId id, int group) {
			return "g:" + id + "#" + group;
		}

		static String wired(InterfaceRef a, InterfaceRef b) {
			return "w:" + a + "|" + b;
		}

		static String association(InterfaceRef client) {
			return "a:" + client;
		}
	}

	// ------------------------------------------------------------------ decode

	/**
	 * Decodes a device entry.
	 *
	 * @param tag        the entry
	 * @param extras     receives unknown keys
	 * @param quarantine receives {@code (reason, original)} for each dropped optional value
	 * @return the entry
	 * @throws IllegalArgumentException if a required field is missing or invalid
	 */
	public static NetworkSnapshot.DeviceEntry decodeDevice(CompoundTag tag, Extras extras, BiConsumer<String, Tag> quarantine) {
		DeviceId id = new DeviceId(uuid(tag, "id"));
		NetworkRole role = enumValue(NetworkRole.class, string(tag, "role"));
		boolean enabled = tag.getBooleanOr("enabled", true);
		ListTag ifaceTags = tag.getList("interfaces").orElseThrow(() -> new IllegalArgumentException("missing or invalid 'interfaces'"));
		List<NetworkSnapshot.InterfaceEntry> interfaces = new ArrayList<>();
		for (int i = 0; i < ifaceTags.size(); i++) {
			if (!(ifaceTags.get(i) instanceof CompoundTag ifaceTag)) {
				throw new IllegalArgumentException("interface " + i + " is not a compound");
			}
			interfaces.add(decodeInterface(id, i, ifaceTag, extras, quarantine));
		}
		AddressMode mode = tag.contains("address_mode") ? enumValue(AddressMode.class, string(tag, "address_mode")) : AddressMode.AUTOMATIC;
		Optional<Ipv4Address> staticAddress = optionalAddress(id, tag, "static_address", quarantine);
		long sequence = tag.getLongOr("sequence", 0);
		Optional<Ipv4Address> reserved = optionalAddress(id, tag, "reserved", quarantine);
		Optional<Ipv4Address> remembered = optionalAddress(id, tag, "remembered", quarantine);
		List<NetworkSnapshot.GroupEntry> groups = new ArrayList<>();
		for (Tag element : tag.getListOrEmpty("groups")) {
			try {
				if (!(element instanceof CompoundTag groupTag)) {
					throw new IllegalArgumentException("not a compound");
				}
				groups.add(decodeGroup(id, groupTag, extras, quarantine));
			} catch (RuntimeException e) {
				quarantine.accept("invalid LAN group of device " + id + ": " + e.getMessage(), field(id, "groups", element));
			}
		}
		AccessList access = AccessList.ALLOW_ALL;
		if (tag.contains("access")) {
			try {
				access = decodeAccess(tag.getCompound("access").orElseThrow(() -> new IllegalArgumentException("not a compound")));
			} catch (RuntimeException e) {
				quarantine.accept("invalid access list of device " + id + " (replaced by deny-all): " + e.getMessage(),
						field(id, "access", tag.get("access")));
				access = new AccessList(AccessAction.DENY, List.of());
			}
		}
		extras.keep(Extras.device(id), tag, DEVICE_KEYS);
		return new NetworkSnapshot.DeviceEntry(id, role, enabled, interfaces, mode, staticAddress, sequence, reserved, remembered, groups, access);
	}

	private static NetworkSnapshot.InterfaceEntry decodeInterface(DeviceId id, int index, CompoundTag tag, Extras extras,
			BiConsumer<String, Tag> quarantine) {
		InterfaceKind kind = enumValue(InterfaceKind.class, string(tag, "kind"));
		int group = tag.getIntOr("group", 0);
		boolean enabled = tag.getBooleanOr("enabled", true);
		Optional<WirelessNetworkConfig> wireless = Optional.empty();
		if (tag.contains("wireless")) {
			try {
				CompoundTag w = tag.getCompound("wireless").orElseThrow(() -> new IllegalArgumentException("not a compound"));
				Optional<String> key = w.contains("key") ? Optional.of(string(w, "key")) : Optional.empty();
				wireless = Optional.of(new WirelessNetworkConfig(string(w, "name"), key, w.getBooleanOr("enabled", true)));
			} catch (RuntimeException e) {
				quarantine.accept("invalid wireless network of " + new InterfaceRef(id, index) + ": " + e.getMessage(),
						field(id, "interfaces/" + index + "/wireless", tag.get("wireless")));
			}
		}
		extras.keep(Extras.iface(id, index), tag, IFACE_KEYS);
		return new NetworkSnapshot.InterfaceEntry(kind, group, enabled, wireless);
	}

	private static NetworkSnapshot.GroupEntry decodeGroup(DeviceId id, CompoundTag tag, Extras extras, BiConsumer<String, Tag> quarantine) {
		int group = integer(tag, "group");
		LanGroupMode mode = enumValue(LanGroupMode.class, string(tag, "mode"));
		boolean automatic = tag.getBooleanOr("automatic", false);
		Optional<Ipv4Subnet> subnet = Optional.empty();
		if (tag.contains("subnet")) {
			try {
				subnet = Optional.of(Ipv4Subnet.parse(string(tag, "subnet")));
			} catch (RuntimeException e) {
				quarantine.accept("invalid subnet of LAN group " + id + "#" + group + " (a new automatic subnet is allocated): " + e.getMessage(),
						field(id, "groups/" + group + "/subnet", tag.get("subnet")));
				automatic = true;
			}
		}
		extras.keep(Extras.group(id, group), tag, GROUP_KEYS);
		return new NetworkSnapshot.GroupEntry(group, mode, subnet, automatic);
	}

	private static AccessList decodeAccess(CompoundTag tag) {
		AccessAction defaultAction = enumValue(AccessAction.class, string(tag, "default"));
		List<AccessRule> rules = new ArrayList<>();
		for (Tag element : tag.getListOrEmpty("rules")) {
			if (!(element instanceof CompoundTag rule)) {
				throw new IllegalArgumentException("rule is not a compound");
			}
			Optional<NamespacedId> channel = rule.contains("channel") ? Optional.of(NamespacedId.parse(string(rule, "channel"))) : Optional.empty();
			rules.add(new AccessRule(enumValue(AccessAction.class, string(rule, "action")), selector(string(rule, "source")),
					selector(string(rule, "destination")), channel));
		}
		return new AccessList(defaultAction, rules);
	}

	/**
	 * Decodes a cable entry.
	 *
	 * @param tag    the entry
	 * @param extras receives unknown keys
	 * @return the entry
	 * @throws IllegalArgumentException if invalid
	 */
	public static NetworkSnapshot.WiredEntry decodeWired(CompoundTag tag, Extras extras) {
		InterfaceRef a = ref(tag, "a");
		InterfaceRef b = ref(tag, "b");
		extras.keep(Extras.wired(a, b), tag, WIRED_KEYS);
		return new NetworkSnapshot.WiredEntry(a, b, tag.getBooleanOr("enabled", true));
	}

	/**
	 * Decodes an association entry.
	 *
	 * @param tag    the entry
	 * @param extras receives unknown keys
	 * @return the entry
	 * @throws IllegalArgumentException if invalid
	 */
	public static NetworkSnapshot.AssociationEntry decodeAssociation(CompoundTag tag, Extras extras) {
		InterfaceRef client = ref(tag, "client");
		InterfaceRef ap = ref(tag, "ap");
		Optional<String> key = tag.contains("key") ? Optional.of(string(tag, "key")) : Optional.empty();
		extras.keep(Extras.association(client), tag, ASSOCIATION_KEYS);
		return new NetworkSnapshot.AssociationEntry(client, ap, key);
	}

	// ------------------------------------------------------------------ encode

	/**
	 * Encodes a device entry, merging its preserved unknown keys.
	 *
	 * @param entry  the entry
	 * @param extras preserved unknown keys
	 * @return the tag
	 */
	public static CompoundTag encodeDevice(NetworkSnapshot.DeviceEntry entry, Extras extras) {
		DeviceId id = entry.id();
		CompoundTag tag = extras.start(Extras.device(id));
		tag.putString("id", id.toString());
		tag.putString("role", entry.role().name());
		tag.putBoolean("enabled", entry.enabled());
		ListTag interfaces = new ListTag();
		for (int i = 0; i < entry.interfaces().size(); i++) {
			interfaces.add(encodeInterface(id, i, entry.interfaces().get(i), extras));
		}
		tag.put("interfaces", interfaces);
		tag.putString("address_mode", entry.mode().name());
		entry.staticAddress().ifPresent(a -> tag.putString("static_address", a.toString()));
		tag.putLong("sequence", entry.sequence());
		entry.reserved().ifPresent(a -> tag.putString("reserved", a.toString()));
		entry.remembered().ifPresent(a -> tag.putString("remembered", a.toString()));
		if (!entry.groups().isEmpty()) {
			ListTag groups = new ListTag();
			for (NetworkSnapshot.GroupEntry group : entry.groups()) {
				groups.add(encodeGroup(id, group, extras));
			}
			tag.put("groups", groups);
		}
		if (!entry.access().equals(AccessList.ALLOW_ALL)) {
			tag.put("access", encodeAccess(entry.access()));
		}
		return tag;
	}

	static CompoundTag encodeInterface(DeviceId id, int index, NetworkSnapshot.InterfaceEntry entry, Extras extras) {
		CompoundTag tag = extras.start(Extras.iface(id, index));
		tag.putString("kind", entry.kind().name());
		tag.putInt("group", entry.lanGroup());
		tag.putBoolean("enabled", entry.enabled());
		entry.wireless().ifPresent(w -> {
			CompoundTag wireless = new CompoundTag();
			wireless.putString("name", w.name());
			w.key().ifPresent(k -> wireless.putString("key", k));
			wireless.putBoolean("enabled", w.enabled());
			tag.put("wireless", wireless);
		});
		return tag;
	}

	static CompoundTag encodeGroup(DeviceId id, NetworkSnapshot.GroupEntry entry, Extras extras) {
		CompoundTag tag = extras.start(Extras.group(id, entry.group()));
		tag.putInt("group", entry.group());
		tag.putString("mode", entry.mode().name());
		entry.subnet().ifPresent(s -> tag.putString("subnet", s.toString()));
		tag.putBoolean("automatic", entry.automatic());
		return tag;
	}

	static CompoundTag encodeAccess(AccessList list) {
		CompoundTag tag = new CompoundTag();
		tag.putString("default", list.defaultAction().name());
		ListTag rules = new ListTag();
		for (AccessRule rule : list.rules()) {
			CompoundTag r = new CompoundTag();
			r.putString("action", rule.action().name());
			r.putString("source", selector(rule.source()));
			r.putString("destination", selector(rule.destination()));
			rule.channel().ifPresent(c -> r.putString("channel", c.toString()));
			rules.add(r);
		}
		tag.put("rules", rules);
		return tag;
	}

	/**
	 * Encodes a cable entry.
	 *
	 * @param entry  the entry
	 * @param extras preserved unknown keys
	 * @return the tag
	 */
	public static CompoundTag encodeWired(NetworkSnapshot.WiredEntry entry, Extras extras) {
		CompoundTag tag = extras.start(Extras.wired(entry.a(), entry.b()));
		tag.put("a", ref(entry.a()));
		tag.put("b", ref(entry.b()));
		tag.putBoolean("enabled", entry.enabled());
		return tag;
	}

	/**
	 * Encodes an association entry.
	 *
	 * @param entry  the entry
	 * @param extras preserved unknown keys
	 * @return the tag
	 */
	public static CompoundTag encodeAssociation(NetworkSnapshot.AssociationEntry entry, Extras extras) {
		CompoundTag tag = extras.start(Extras.association(entry.client()));
		tag.put("client", ref(entry.client()));
		tag.put("ap", ref(entry.accessPoint()));
		entry.key().ifPresent(k -> tag.putString("key", k));
		return tag;
	}

	/**
	 * Encodes a value a restore rejected or repaired, for the quarantine.
	 *
	 * @param device   the device it belongs to, if known
	 * @param original the snapshot record or dropped value
	 * @param extras   preserved unknown keys
	 * @return the tag
	 */
	public static Tag encodeOriginal(Optional<DeviceId> device, Object original, Extras extras) {
		DeviceId id = device.orElse(null);
		return switch (original) {
			case NetworkSnapshot.DeviceEntry e -> encodeDevice(e, extras);
			case NetworkSnapshot.WiredEntry e -> encodeWired(e, extras);
			case NetworkSnapshot.AssociationEntry e -> encodeAssociation(e, extras);
			case NetworkSnapshot.GroupEntry e when id != null -> field(id, "groups", encodeGroup(id, e, extras));
			case NetworkSnapshot.InterfaceEntry e when id != null -> field(id, "interface", encodeInterface(id, 0, e, new Extras()));
			default -> id != null ? field(id, "value", StringTag.valueOf(original.toString())) : StringTag.valueOf(original.toString());
		};
	}

	// ------------------------------------------------------------------ helpers

	/** A quarantined field: which device and field it came from, and the original value. */
	static CompoundTag field(DeviceId id, String field, Tag value) {
		CompoundTag tag = new CompoundTag();
		tag.putString("device", id.toString());
		tag.putString("field", field);
		if (value != null) {
			tag.put("value", value.copy());
		}
		return tag;
	}

	private static Optional<Ipv4Address> optionalAddress(DeviceId id, CompoundTag tag, String key, BiConsumer<String, Tag> quarantine) {
		if (!tag.contains(key)) {
			return Optional.empty();
		}
		try {
			return Optional.of(Ipv4Address.parse(string(tag, key)));
		} catch (RuntimeException e) {
			quarantine.accept("invalid '" + key + "' of device " + id + " (dropped): " + e.getMessage(), field(id, key, tag.get(key)));
			return Optional.empty();
		}
	}

	private static AccessSelector selector(String text) {
		if (text.equals("any")) {
			return AccessSelector.ANY;
		}
		if (text.startsWith("device:")) {
			return AccessSelector.device(DeviceId.parse(text.substring("device:".length())));
		}
		if (text.startsWith("subnet:")) {
			return AccessSelector.subnet(Ipv4Subnet.parse(text.substring("subnet:".length())));
		}
		throw new IllegalArgumentException("unknown selector '" + text + "'");
	}

	private static String selector(AccessSelector selector) {
		return switch (selector) {
			case AccessSelector.Any any -> "any";
			case AccessSelector.Device d -> "device:" + d.id();
			case AccessSelector.Subnet s -> "subnet:" + s.subnet();
		};
	}

	private static CompoundTag ref(InterfaceRef ref) {
		CompoundTag tag = new CompoundTag();
		tag.putString("device", ref.device().toString());
		tag.putInt("index", ref.index());
		return tag;
	}

	private static InterfaceRef ref(CompoundTag parent, String key) {
		CompoundTag tag = parent.getCompound(key).orElseThrow(() -> new IllegalArgumentException("missing or invalid '" + key + "'"));
		return new InterfaceRef(new DeviceId(uuid(tag, "device")), integer(tag, "index"));
	}

	private static String string(CompoundTag tag, String key) {
		return tag.getString(key).orElseThrow(() -> new IllegalArgumentException("missing or invalid '" + key + "'"));
	}

	private static int integer(CompoundTag tag, String key) {
		return tag.getInt(key).orElseThrow(() -> new IllegalArgumentException("missing or invalid '" + key + "'"));
	}

	private static UUID uuid(CompoundTag tag, String key) {
		String text = string(tag, key);
		try {
			return UUID.fromString(text);
		} catch (IllegalArgumentException e) {
			throw new IllegalArgumentException("'" + key + "' is not a UUID: " + text, e);
		}
	}

	private static <E extends Enum<E>> E enumValue(Class<E> type, String text) {
		try {
			return Enum.valueOf(type, text);
		} catch (IllegalArgumentException e) {
			throw new IllegalArgumentException("unknown " + type.getSimpleName() + " '" + text + "'", e);
		}
	}
}
