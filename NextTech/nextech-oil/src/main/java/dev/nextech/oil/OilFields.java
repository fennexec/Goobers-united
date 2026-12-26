package dev.nextech.oil;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The oil of one dimension: where it is, from the seed, and how much was taken, which is all that is saved. */
public final class OilFields extends SavedData {
	/** What is saved of a field: its region and the droplets taken. */
	private record Taken(int x, int z, long droplets) {
		static final Codec<Taken> CODEC = RecordCodecBuilder.create(i -> i.group(
				Codec.INT.fieldOf("x").forGetter(Taken::x),
				Codec.INT.fieldOf("z").forGetter(Taken::z),
				Codec.LONG.fieldOf("taken").forGetter(Taken::droplets)
		).apply(i, Taken::new));
	}

	private record Region(int x, int z) {
	}

	private static final SavedDataType<OilFields> TYPE = new SavedDataType<>("nextech_oil_fields",
			context -> new OilFields(context.levelOrThrow(), List.of()),
			context -> Taken.CODEC.listOf().fieldOf("fields").codec().xmap(saved -> new OilFields(context.levelOrThrow(), saved), OilFields::saved),
			DataFixTypes.SAVED_DATA_COMMAND_STORAGE); // no data fixer of the game knows it, but one has to be named

	private final OilMap map;
	private final boolean any;
	private final Map<Region, OilUse> used = new HashMap<>();
	/** Fields of tests; with any, there are no others. */
	private final List<OilField> extra = new ArrayList<>();
	private final Map<Region, Long> taken = new HashMap<>();

	private OilFields(ServerLevel level, List<Taken> saved) {
		map = map(level);
		any = hasOil(level);
		saved.forEach(t -> taken.put(new Region(t.x, t.z), t.droplets));
	}

	/**
	 * The oil of a dimension.
	 *
	 * @param level the dimension
	 * @return its fields
	 */
	public static OilFields of(ServerLevel level) {
		return level.getDataStorage().computeIfAbsent(TYPE);
	}

	/**
	 * Where a dimension's oil is. From any thread: worlds are generated beside the server's.
	 *
	 * @param level the dimension
	 * @return the map
	 */
	static OilMap map(ServerLevel level) {
		long own = level.dimension() == Level.OVERWORLD ? 0 : level.dimension().location().toString().hashCode() * 0x9E3779B97F4A7C15L;
		return new OilMap(level.getSeed() ^ own);
	}

	/**
	 * Whether a dimension has oil at all: the tag {@code nextech_oil:has_oil}.
	 *
	 * @param level the dimension
	 * @return whether it has
	 */
	static boolean hasOil(ServerLevel level) {
		return level.dimensionTypeRegistration().is(NexTechOil.HAS_OIL);
	}

	private List<Taken> saved() {
		Map<Region, Long> all = new HashMap<>(taken);
		used.forEach((region, use) -> {
			if (use.taken() > 0) {
				all.put(region, use.taken());
			}
		});
		List<Taken> out = new ArrayList<>();
		all.forEach((region, droplets) -> out.add(new Taken(region.x, region.z, droplets)));
		return out;
	}

	/**
	 * The field under a place.
	 *
	 * @param pos the place
	 * @return the field, if there is oil exactly there
	 */
	public Optional<OilField> at(BlockPos pos) {
		return within(pos, 0).stream().filter(f -> f.richness(pos.getX(), pos.getZ()) > 0).findFirst();
	}

	/**
	 * All fields that may reach into a square.
	 *
	 * @param pos   its middle
	 * @param range blocks from the middle to each side
	 * @return the fields
	 */
	public List<OilField> within(BlockPos pos, int range) {
		if (!any) {
			return List.of();
		}
		return extra.isEmpty() ? map.within(pos.getX(), pos.getZ(), range) : List.copyOf(extra);
	}

	/** What is taken out of a field. */
	OilUse use(OilField field) {
		Region region = new Region(field.regionX(), field.regionZ());
		return used.computeIfAbsent(region, r -> new OilUse(field, taken.getOrDefault(r, 0L)));
	}

	/**
	 * How strong a field still is.
	 *
	 * @param field the field
	 * @return 1 for a fresh one, down to {@link OilField#TRICKLE}
	 */
	public double left(OilField field) {
		return field.left(use(field).taken());
	}

	/** For tests: a field besides those of other tests and in place of the world's own, until the server stops. */
	void add(OilField field) {
		extra.add(field);
		used.put(new Region(field.regionX(), field.regionZ()), new OilUse(field, 0)); // a test's world is kept for the next run
	}
}
