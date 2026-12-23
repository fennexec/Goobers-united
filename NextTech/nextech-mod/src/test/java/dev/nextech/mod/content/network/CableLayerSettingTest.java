package dev.nextech.mod.content.network;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The stored form of the cable tool's layer setting (H2): text kept as it is, anything else read as "invalid". */
class CableLayerSettingTest {
	private static String read(Tag tag) {
		return CableLayerSetting.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
	}

	@Test
	void knownAndUnknownNamesAreKeptExactly() {
		for (String value : new String[] {"network", "energy_copper", "energy_reinforced", "plasma", "", "x".repeat(300)}) {
			Tag stored = CableLayerSetting.CODEC.encodeStart(NbtOps.INSTANCE, value).getOrThrow();
			assertEquals(StringTag.valueOf(value), stored, "stored as a plain string");
			assertEquals(value, read(stored));
		}
	}

	@Test
	void aValueThatIsNotTextIsReadAsInvalidInsteadOfFailing() {
		assertEquals(CableLayerSetting.INVALID, read(IntTag.valueOf(5)));
		assertEquals(CableLayerSetting.INVALID, read(new CompoundTag()));
		assertEquals(CableLayerSetting.INVALID, read(new ListTag()));
	}
}
