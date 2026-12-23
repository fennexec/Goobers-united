package dev.nextech.mod.laptop;

import dev.nextech.mod.laptop.notify.LaptopPrefs;
import dev.nextech.mod.laptop.notify.Notification;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LaptopPrefsSavedDataTest {
	static final UUID ALICE = new UUID(1, 1);
	static final UUID BOB = new UUID(2, 2);

	@Test
	void preferencesSurviveASaveAndAreEachPlayersOwn() {
		LaptopPrefsSavedData data = LaptopPrefsSavedData.parse(new CompoundTag());
		assertEquals(LaptopPrefs.DEFAULTS, data.prefs(ALICE), "a player without an entry has the defaults");
		LaptopPrefs alice = LaptopPrefs.DEFAULTS.withDnd(true).withImportantInDnd(false).withApp(Notification.AUTOMATE, false);
		assertTrue(data.put(ALICE, alice));
		CompoundTag saved = data.write();
		assertEquals(LaptopPrefsSavedData.SCHEMA_VERSION, saved.getIntOr("schema_version", -1));
		LaptopPrefsSavedData back = LaptopPrefsSavedData.parse(saved);
		assertEquals(alice, back.prefs(ALICE));
		assertEquals(LaptopPrefs.DEFAULTS, back.prefs(BOB), "Bob is unaffected");
		assertEquals(1, back.size());
	}

	@Test
	void theDefaultsAreNotStored() {
		LaptopPrefsSavedData data = LaptopPrefsSavedData.parse(new CompoundTag());
		data.put(ALICE, LaptopPrefs.DEFAULTS.withNormalToasts(false));
		data.put(ALICE, LaptopPrefs.DEFAULTS);
		assertEquals(0, data.size(), "back to the defaults removes the entry");
		assertTrue(LaptopPrefsSavedData.parse(data.write()).prefs(ALICE).isDefault());
	}

	@Test
	void malformedEntriesFallBackToDefaults() {
		CompoundTag raw = new CompoundTag();
		ListTag players = new ListTag();
		CompoundTag badId = new CompoundTag();
		badId.putString("player", "not-a-uuid");
		badId.putBoolean("dnd", true);
		players.add(badId);
		players.add(StringTag.valueOf("garbage"));
		CompoundTag partial = new CompoundTag();
		partial.putString("player", BOB.toString());
		partial.putBoolean("dnd", true); // the other flags missing: their defaults
		ListTag muted = new ListTag();
		muted.add(StringTag.valueOf(Notification.MESSAGES));
		muted.add(new CompoundTag()); // not a string: ignored
		partial.put("muted", muted);
		players.add(partial);
		CompoundTag wrongTypes = new CompoundTag();
		wrongTypes.putString("player", ALICE.toString());
		wrongTypes.putString("normal", "yes"); // wrong type: the default
		players.add(wrongTypes);
		raw.put("players", players);
		raw.putInt("schema_version", 99); // a newer build: read best-effort
		LaptopPrefsSavedData data = LaptopPrefsSavedData.parse(raw);
		LaptopPrefs bob = data.prefs(BOB);
		assertTrue(bob.dnd() && bob.normalToasts() && bob.importantToasts() && bob.importantInDnd());
		assertFalse(bob.allows(Notification.MESSAGES));
		assertEquals(1, bob.muted().size());
		assertTrue(data.prefs(ALICE).normalToasts(), "a wrong type reads as the default");
		assertTrue(data.prefs(new UUID(9, 9)).isDefault());
	}

	@Test
	void theStoreIsBounded() {
		LaptopPrefsSavedData data = LaptopPrefsSavedData.parse(new CompoundTag());
		LaptopPrefs quiet = LaptopPrefs.DEFAULTS.withDnd(true);
		for (int i = 0; i < LaptopPrefsSavedData.MAX_PLAYERS; i++) {
			assertTrue(data.put(new UUID(5, i), quiet));
		}
		assertFalse(data.put(new UUID(6, 0), quiet), "a new player beyond the limit is refused");
		assertTrue(data.put(new UUID(5, 0), quiet.withDnd(false)), "existing players can still change (here: back to defaults)");
		assertTrue(data.put(new UUID(6, 0), quiet), "and that freed a place");
	}
}
