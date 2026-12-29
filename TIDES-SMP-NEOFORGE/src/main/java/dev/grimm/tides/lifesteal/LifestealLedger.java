package dev.grimm.tides.lifesteal;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.grimm.tides.TidesSMP;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.level.saveddata.SavedData;
import dev.grimm.tides.platform.SavedDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Recent heart movements and ended alliances, which the anti-farming rules look back at. Saved to
 * {@code <world>/data/tides/lifesteal.dat}. Times are wall-clock milliseconds.
 */
public class LifestealLedger extends SavedData {

	/** Two players and a moment: a heart moving from {@code second} to {@code first}, or a parting. */
	record Entry(UUID first, UUID second, long time) {
		static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
				UUIDUtil.STRING_CODEC.fieldOf("first").forGetter(Entry::first),
				UUIDUtil.STRING_CODEC.fieldOf("second").forGetter(Entry::second),
				Codec.LONG.fieldOf("time").forGetter(Entry::time)
		).apply(i, Entry::new));

		boolean between(UUID a, UUID b) {
			return first.equals(a) && second.equals(b) || first.equals(b) && second.equals(a);
		}
	}

	private final List<Entry> transfers = new ArrayList<>();
	private final List<Entry> partings = new ArrayList<>();

	public static final Codec<LifestealLedger> CODEC = RecordCodecBuilder.create(i -> i.group(
			Entry.CODEC.listOf().fieldOf("transfers").forGetter(l -> l.transfers),
			Entry.CODEC.listOf().fieldOf("partings").forGetter(l -> l.partings)
	).apply(i, (transfers, partings) -> {
		LifestealLedger ledger = new LifestealLedger();
		ledger.transfers.addAll(transfers);
		ledger.partings.addAll(partings);
		return ledger;
	}));

	public static final SavedDataType<LifestealLedger> TYPE = new SavedDataType<>(
			TidesSMP.id("lifesteal"), LifestealLedger::new, CODEC, null);

	@Override
	public net.minecraft.nbt.CompoundTag save(net.minecraft.nbt.CompoundTag tag,
			net.minecraft.core.HolderLookup.Provider registries) {
		return TYPE.save(this, tag, registries);
	}

	public void recordTransfer(UUID killer, UUID victim, long now) {
		transfers.add(new Entry(killer, victim, now));
		setDirty();
	}

	public void recordParting(UUID first, UUID second, long now) {
		partings.add(new Entry(first, second, now));
		setDirty();
	}

	public boolean movedBetween(UUID a, UUID b, long since) {
		return transfers.stream().anyMatch(e -> e.time() > since && e.between(a, b));
	}

	public boolean partedSince(UUID a, UUID b, long since) {
		return partings.stream().anyMatch(e -> e.time() > since && e.between(a, b));
	}

	public int gains(UUID killer, long since) {
		return (int) transfers.stream().filter(e -> e.time() > since && e.first().equals(killer)).count();
	}

	public int losses(UUID victim, long since) {
		return (int) transfers.stream().filter(e -> e.time() > since && e.second().equals(victim)).count();
	}

	/** Forget what no rule can look back at any more. */
	public void prune(long before) {
		if (transfers.removeIf(e -> e.time() <= before) | partings.removeIf(e -> e.time() <= before)) {
			setDirty();
		}
	}
}
