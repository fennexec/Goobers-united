package dev.grimm.tides.platform;

import com.mojang.serialization.Codec;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.function.Supplier;

/**
 * World data stored with a codec, in {@code <world>/data/<namespace>_<path>.dat}. The saved data
 * class implements {@code save} by calling {@link #save}.
 *
 * <p>An unreadable file makes {@link DataStorage#get} return null, so that the caller can keep a
 * copy before the next save overwrites it.</p>
 */
public record SavedDataType<T extends SavedData>(ResourceLocation id, Supplier<T> constructor, Codec<T> codec,
		Object dataFix) {

	public String fileName() {
		return id.getNamespace() + "_" + id.getPath().replace('/', '_');
	}

	SavedData.Factory<T> factory() {
		return new SavedData.Factory<>(constructor, this::load, null);
	}

	private T load(CompoundTag tag, HolderLookup.Provider registries) {
		Tag value = tag.get("value");
		if (value == null) {
			throw new IllegalStateException(fileName() + " has no value");
		}
		return codec.parse(registries.createSerializationContext(NbtOps.INSTANCE), value)
				.getOrThrow(message -> new IllegalStateException(fileName() + ": " + message));
	}

	public CompoundTag save(T data, CompoundTag tag, HolderLookup.Provider registries) {
		tag.put("value", codec.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), data)
				.getOrThrow(message -> new IllegalStateException(fileName() + ": " + message)));
		return tag;
	}
}
