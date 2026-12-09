package dev.nextech.mod.device.state;

import com.mojang.serialization.Codec;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.data.Migration;
import dev.nextech.core.data.MigrationChain;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DeviceStateSavedDataTest {
	static final NamespacedId TYPE = NamespacedId.of("test", "counter");
	static final DeviceId A = new DeviceId(new UUID(1, 1));
	static final DeviceStateSpec<Integer> V1 = new DeviceStateSpec<>(TYPE, Codec.INT, () -> 0,
			MigrationChain.<Tag>builder("counter", 1).build());
	/** Version 2 stores the counter as a string. */
	static final DeviceStateSpec<String> V2 = new DeviceStateSpec<>(TYPE, Codec.STRING, () -> "0",
			MigrationChain.<Tag>builder("counter", 2)
					.add(new Migration<>(1, "int -> string", t -> StringTag.valueOf(String.valueOf(((IntTag) t).intValue()))))
					.build());

	static CompoundTag entry(DeviceId id, NamespacedId type, int version, Tag data) {
		CompoundTag tag = new CompoundTag();
		tag.putString("id", id.toString());
		tag.putString("type", type.toString());
		tag.putInt("version", version);
		tag.put("data", data);
		return tag;
	}

	@Test
	void putGetRoundTripAndDefaults() {
		DeviceStateSavedData store = DeviceStateSavedData.parse(new CompoundTag());
		assertEquals(0, store.get(A, V1));
		store.put(A, V1, 41);
		DeviceStateSavedData reloaded = DeviceStateSavedData.parse(store.write());
		assertEquals(41, reloaded.get(A, V1));
		reloaded.remove(A);
		assertEquals(0, reloaded.size());
	}

	@Test
	void perTypeMigrationRunsOnAccess() {
		CompoundTag raw = new CompoundTag();
		ListTag states = new ListTag();
		states.add(entry(A, TYPE, 1, IntTag.valueOf(7)));
		raw.put("states", states);
		DeviceStateSavedData store = DeviceStateSavedData.parse(raw);
		assertEquals("7", store.get(A, V2));
		CompoundTag saved = store.write().getListOrEmpty("states").getCompoundOrEmpty(0);
		assertEquals(2, saved.getIntOr("version", -1));
	}

	@Test
	void undecodableAndUnknownEntriesAreKeptVerbatim() {
		DeviceId b = new DeviceId(new UUID(1, 2));
		CompoundTag raw = new CompoundTag();
		ListTag states = new ListTag();
		states.add(entry(A, TYPE, 1, StringTag.valueOf("not an int")));
		states.add(entry(b, NamespacedId.of("removed", "addon"), 3, IntTag.valueOf(5)));
		states.add(StringTag.valueOf("garbage"));
		raw.put("states", states);
		DeviceStateSavedData store = DeviceStateSavedData.parse(raw);
		assertEquals(1, store.quarantineSize());
		assertEquals(0, store.get(A, V1), "undecodable -> defaults");
		CompoundTag saved = store.write();
		assertEquals(2, saved.getListOrEmpty("states").size(), "both raw entries written back");
		assertEquals("not an int", saved.getListOrEmpty("states").getCompoundOrEmpty(0).get("data").asString().orElse(""));

		store.put(A, V1, 3);
		assertEquals(2, store.quarantineSize(), "overwriting undecodable data quarantines it first");
	}
}
