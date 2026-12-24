package dev.malady.climate;

import dev.malady.Malady;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Temperature and wind at a place, the same for everyone there. */
public final class Weather {
	private static final float DAY = 24000;
	/** Tick of the day when it is hottest; the coldest is half a day later, before dawn. */
	private static final float HOTTEST = 8500;
	/** From this height on it gets colder, by this much a block. */
	private static final int HIGH = 80;
	private static final float COLDER_PER_BLOCK = 0.08f;
	private static final float NETHER = 42;
	private static final float END = -6;

	private static final TagKey<Block> EXTREME_HEAT = TagKey.create(Registries.BLOCK, Malady.id("extreme_heat"));
	private static final TagKey<Block> STRONG_HEAT = TagKey.create(Registries.BLOCK, Malady.id("strong_heat"));
	private static final TagKey<Block> WEAK_HEAT = TagKey.create(Registries.BLOCK, Malady.id("weak_heat"));
	private static final TagKey<Block> COOLING = TagKey.create(Registries.BLOCK, Malady.id("cooling"));
	private static final int HEAT_REACH = 5;
	private static final int MOST_RAYS = 12;
	private static final int SHELTER_REACH = 12;

	private Weather() {
	}

	/**
	 * The climate of a biome.
	 *
	 * @param mean  over a day, at sea level
	 * @param swing how much hotter it gets by day, and colder by night
	 */
	record Zone(float mean, float swing) {
	}

	static Zone zone(Holder<Biome> biome) {
		float base = biome.value().getBaseTemperature();
		if (biome.is(BiomeTags.IS_SAVANNA)) {
			return new Zone(23, 10);
		}
		if (base >= 1.5f && !biome.value().hasPrecipitation()) { // deserts and badlands: nothing keeps the heat over night
			return new Zone(20, 24);
		}
		if (biome.is(BiomeTags.IS_OCEAN)) {
			float mean = biome.is(Biomes.WARM_OCEAN) ? 25 : biome.is(Biomes.LUKEWARM_OCEAN) || biome.is(Biomes.DEEP_LUKEWARM_OCEAN) ? 20
					: biome.is(Biomes.COLD_OCEAN) || biome.is(Biomes.DEEP_COLD_OCEAN) ? 6 : base < 0.2f ? -4 : 14;
			return new Zone(mean, 3);
		}
		return new Zone(Math.min(26, -7 + 30 * base), biome.is(BiomeTags.IS_JUNGLE) ? 4 : 7);
	}

	/** -1 at the coldest time of the day, 1 at the hottest. */
	static float dayCurve(long dayTime) {
		return Mth.cos((Math.floorMod(dayTime, (long) DAY) - HOTTEST) / DAY * Mth.TWO_PI);
	}

	/** Outside, in the shade. */
	static float outside(Zone zone, long dayTime, int y, float rain, float thunder) {
		float height = Math.max(0, y - HIGH) * COLDER_PER_BLOCK;
		return zone.mean + zone.swing * dayCurve(dayTime) * (1 - 0.5f * rain) - 5 * rain - 3 * thunder - height;
	}

	/**
	 * Without fires.
	 *
	 * @param open see {@link #open}
	 * @param room whether it is in a closed room
	 */
	static float air(Level level, BlockPos pos, float open, boolean room) {
		if (level.dimensionType().ultraWarm()) {
			return (level.getBiome(pos).is(Biomes.SOUL_SAND_VALLEY) ? NETHER - 12 : NETHER) - (room ? 6 : 0);
		}
		if (!level.dimensionType().hasSkyLight()) {
			return room ? END + 6 : END;
		}
		Zone zone = zone(level.getBiome(pos));
		long time = level.dimensionType().hasFixedTime() ? (long) HOTTEST - 6000 : level.getDayTime();
		float outside = outside(zone, time, pos.getY(), level.getRainLevel(1), level.getThunderLevel(1));
		// A closed room keeps out most of what the day does, and the cold rain; mere walls some of it
		float kept = room ? 0.65f : 0.35f * (1 - open);
		float mean = zone.mean - Math.max(0, pos.getY() - HIGH) * COLDER_PER_BLOCK;
		float air = Mth.lerp(kept, outside, mean) + (room ? 3 : 1 - open);
		if (level.getBrightness(LightLayer.SKY, pos) == 0) { // the deeper, the more it is the same all year
			int under = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ()) - pos.getY();
			air = Mth.lerp(Mth.clamp((under - 6) / 16f, 0, 1), air, 6 + 0.5f * zone.mean);
		}
		return air;
	}

	/** Of the water at a place: follows the air slowly. */
	static float water(Level level, BlockPos pos) {
		if (level.dimensionType().ultraWarm()) {
			return 30;
		}
		Zone zone = zone(level.getBiome(pos));
		return Mth.clamp(zone.mean + 0.2f * zone.swing * dayCurve(level.getDayTime()), 1, 30);
	}

	/** Wind in the open, m/s: it rises and falls, and blows harder in rain and on mountains. */
	static float wind(Level level, int y) {
		if (!level.dimensionType().hasSkyLight()) {
			return 0;
		}
		return wind(level.getGameTime(), y, level.getRainLevel(1), level.getThunderLevel(1));
	}

	static float wind(long time, int y, float rain, float thunder) {
		float t = time % 1_728_000 / 1200f; // minutes; starts again after a day of real time
		float slow = 0.5f + 0.25f * Mth.sin(t * 0.9f) + 0.25f * Mth.sin(t * 0.37f + 2);
		float gusts = 0.6f * Mth.sin(t * 11) + 0.4f * Mth.sin(t * 27 + 1);
		float speed = 1 + 5 * slow + 5 * rain + 6 * thunder + Math.max(0, y - HIGH) * 0.04f;
		return Math.max(0, speed * (1 + 0.25f * gusts));
	}

	/** Where it blows to, in radians; it turns slowly. */
	public static float windAngle(long time) {
		float t = time % 1_728_000 / 1200f;
		return 2.5f * Mth.sin(t * 0.11f) + 0.8f * Mth.sin(t * 0.47f);
	}

	/** How open a place is to the wind, 0 in a closed room to 1 on a plain. */
	public static float open(Level level, Vec3 eye) {
		BlockPos pos = BlockPos.containing(eye);
		int sky = level.getBrightness(LightLayer.SKY, pos);
		if (sky == 0) {
			return 0;
		}
		int free = 0;
		for (int i = 0; i < 8; i++) {
			float angle = i * Mth.PI / 4;
			free += passes(level, eye, eye.add(SHELTER_REACH * Mth.cos(angle), SHELTER_REACH * 0.2, SHELTER_REACH * Mth.sin(angle))) ? 1 : 0;
		}
		boolean above = passes(level, eye, eye.add(0, SHELTER_REACH, 0));
		return (0.7f * free / 8 + (above ? 0.3f : 0)) * Math.min(1, sky / 12f);
	}

	private static boolean passes(Level level, Vec3 from, Vec3 to) {
		return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty())).getType() == HitResult.Type.MISS;
	}

	private record Source(BlockPos pos, float warmth) {
	}

	/**
	 * °C added by fires, lava and running furnaces near by; less by ice. What is behind a wall does not count.
	 *
	 * @param room whether it is in a closed room; there an {@link AirSource} warms all the air instead
	 */
	static float heat(Level level, Vec3 eye, boolean room) {
		List<Source> sources = new ArrayList<>();
		BlockPos middle = BlockPos.containing(eye.add(0, -0.7, 0));
		for (BlockPos pos : BlockPos.betweenClosed(middle.offset(-HEAT_REACH, -3, -HEAT_REACH), middle.offset(HEAT_REACH, 3, HEAT_REACH))) {
			float strength = level.isLoaded(pos) ? strength(level.getBlockState(pos)) : 0;
			if (strength != 0 && !(room && level.getBlockEntity(pos) instanceof AirSource)) {
				double distance = Math.sqrt(eye.add(0, -0.7, 0).distanceToSqr(Vec3.atCenterOf(pos)));
				float near = Mth.clamp(1 - ((float) distance - 1.5f) / HEAT_REACH, 0, 1);
				if (near > 0) {
					sources.add(new Source(pos.immutable(), strength * near));
				}
			}
		}
		sources.sort(Comparator.comparing(source -> -Math.abs(source.warmth)));
		float most = 0;
		float others = 0;
		float cold = 0;
		for (Source source : sources.subList(0, Math.min(MOST_RAYS, sources.size()))) {
			BlockHitResult hit = level.clip(new ClipContext(eye, Vec3.atCenterOf(source.pos), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
			if (hit.getType() != HitResult.Type.MISS && !hit.getBlockPos().equals(source.pos)) {
				continue;
			}
			if (source.warmth < 0) {
				cold = Math.min(cold, source.warmth);
			} else if (most == 0) {
				most = source.warmth;
			} else {
				others += 0.3f * source.warmth;
			}
		}
		return most + Math.min(others, 0.5f * most) + cold;
	}

	/** °C that a block gives right beside it. */
	static float strength(BlockState state) {
		if (state.isAir()) {
			return 0;
		}
		if (state.is(EXTREME_HEAT) || state.getFluidState().is(FluidTags.LAVA)) {
			return 30;
		}
		if (state.getOptionalValue(BlockStateProperties.LIT).orElse(true)) {
			if (state.is(STRONG_HEAT)) {
				return 18;
			}
			if (state.is(WEAK_HEAT)) {
				return 9;
			}
		}
		return state.is(COOLING) ? -4 : 0;
	}
}
