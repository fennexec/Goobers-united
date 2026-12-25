package dev.grimm.tides.domain;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.grimm.tides.TidesSMP;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Every Domain of one world, saved to {@code <world>/data/tides/domains.dat}. */
public class DomainStorage extends SavedData {

	static final int VERSION = 1;

	final List<Domain> domains = new ArrayList<>();
	/**
	 * Uninterrupted charging ticks per Totem. Deliberately not saved: a server restart is an
	 * interruption.
	 */
	final Map<UUID, Integer> progress = new HashMap<>();

	/** Delete the record at a position. A Totem still held there is discarded with it. */
	public void removeAt(ResourceKey<Level> dimension, BlockPos pos) {
		if (domains.removeIf(d -> d.dimension.equals(dimension) && d.pos.equals(pos))) {
			setDirty();
		}
	}

	public static final Codec<DomainStorage> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.INT.fieldOf("version").validate(v -> v == VERSION ? DataResult.success(v)
					: DataResult.error(() -> "Unsupported Domain data version " + v)).forGetter(s -> VERSION),
			Domain.CODEC.listOf().fieldOf("domains").forGetter(s -> s.domains)
	).apply(instance, (version, domains) -> {
		DomainStorage storage = new DomainStorage();
		storage.domains.addAll(domains);
		return storage;
	}));

	public static final SavedDataType<DomainStorage> TYPE = new SavedDataType<>(
			TidesSMP.id("domains"), DomainStorage::new, CODEC, null);
}
