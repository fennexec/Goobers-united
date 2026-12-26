package dev.malady.climate;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import dev.malady.Malady;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * A closed room: all the air that is reached from a place without getting outside. Whole block faces hold it in: walls, slabs, stairs, glass and
 * closed doors. Open doors, fences, bars and leaves do not.
 */
public final class Room {
	/** More air than this is no room but a hall or a cave, and the outside. */
	public static final int LARGEST = 2000;
	/** Found rooms are used again for this many ticks, by everyone and everything in them. */
	private static final int FRESH_TICKS = 20;
	/** °C that a source gives a room, times its volume; walls take some of it too. */
	private static final float SPREAD = 60;
	private static final float WALLS = 30;
	private static final float WARMEST = 25;
	private static final float COOLEST = -12;
	private static final float MOST_HEATED = 40;
	private static final float MOST_COOLED = -40;

	/** Holds air though it is not a full block: glass panes. */
	private static final TagKey<Block> AIRTIGHT = TagKey.create(Registries.BLOCK, Malady.id("airtight"));
	/** Lets air through though it is a full block: leaves, grates. */
	private static final TagKey<Block> DRAFTY = TagKey.create(Registries.BLOCK, Malady.id("drafty"));

	private static final Map<Level, List<Room>> FOUND = new WeakHashMap<>();
	/** Places that a longer search has shown to be no room, as in caves: nobody else there has to search again. */
	private static final Map<Level, List<Outside>> OUTSIDE = new WeakHashMap<>();
	/** Shorter searches are not worth remembering. */
	private static final int LONG_SEARCH = 100;

	private record Outside(LongSet air, long foundAt) {
	}

	private final LongSet air;
	private final float heat;
	private final List<BlockPos> devices;
	private final long foundAt;

	private Room(LongSet air, float heat, List<BlockPos> devices, long foundAt) {
		this.air = air;
		this.heat = heat;
		this.devices = devices;
		this.foundAt = foundAt;
	}

	/** Blocks of air in it. */
	public int volume() {
		return air.size();
	}

	public boolean contains(BlockPos pos) {
		return air.contains(pos.asLong());
	}

	/** °C by which the fires in it warm the air everywhere in it, or ice cools it. The larger, the less. */
	public float warming() {
		return Mth.clamp(heat * SPREAD / size(), COOLEST, WARMEST);
	}

	/** °C by which the {@link AirSource}s in it have warmed it so far, or cooled it. */
	public float conditioning(Level level) {
		float sum = 0;
		for (BlockPos pos : devices) {
			if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof AirSource source) {
				sum += source.heat();
			}
		}
		return Mth.clamp(sum / size(), MOST_COOLED, MOST_HEATED);
	}

	/** What it takes to warm it by 1 °C, in °C times blocks: the air and its walls. */
	public float size() {
		return volume() + WALLS;
	}

	/** The room around a place, or null if it is not closed. For the server; a room is at most a second old, and one that was just closed is found at once. */
	public static Room at(Level level, BlockPos pos) {
		return at(level, pos, false);
	}

	/** The same for all the players, who are asked about each second: that a cave is no room is remembered as long as a room is. */
	static Room around(Level level, BlockPos pos) {
		return at(level, pos, true);
	}

	private static Room at(Level level, BlockPos pos, boolean remembers) {
		long now = level.getGameTime();
		List<Room> found = FOUND.computeIfAbsent(level, key -> new ArrayList<>());
		for (Iterator<Room> each = found.iterator(); each.hasNext(); ) {
			Room room = each.next();
			if (now - room.foundAt >= FRESH_TICKS || now < room.foundAt) {
				each.remove();
			} else if (room.contains(pos)) {
				return room;
			}
		}
		List<Outside> outside = OUTSIDE.computeIfAbsent(level, key -> new ArrayList<>());
		for (Iterator<Outside> each = outside.iterator(); remembers && each.hasNext(); ) {
			Outside place = each.next();
			if (now - place.foundAt >= FRESH_TICKS || now < place.foundAt) {
				each.remove();
			} else if (place.air.contains(pos.asLong())) {
				return null;
			}
		}
		LongSet air = new LongOpenHashSet();
		Room room = find(level, pos, air);
		if (room != null) {
			found.add(room);
		} else if (remembers && air.size() >= LONG_SEARCH) {
			outside.add(new Outside(air, now));
		}
		return room;
	}

	/** Follows the air from a place until there is no more, or it got outside. */
	static Room find(Level level, BlockPos start) {
		return find(level, start, new LongOpenHashSet());
	}

	/** @param air empty; afterwards all that was reached, also if it is no room */
	private static Room find(Level level, BlockPos start, LongSet air) {
		LongSet walls = new LongOpenHashSet();
		ArrayDeque<BlockPos> next = new ArrayDeque<>();
		if (!level.isLoaded(start) || solid(level, start, level.getBlockState(start))) {
			return null;
		}
		air.add(start.asLong());
		next.add(start);
		while (!next.isEmpty()) {
			BlockPos pos = next.poll();
			if (pos.getY() >= level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ())) {
				return null; // under the open sky
			}
			BlockState state = level.getBlockState(pos);
			for (Direction side : Direction.values()) {
				BlockPos beside = pos.relative(side);
				if (air.contains(beside.asLong()) || closes(level, pos, state, side)) {
					continue;
				}
				if (!level.isLoaded(beside)) {
					return null;
				}
				BlockState other = level.getBlockState(beside);
				if (solid(level, beside, other) || closes(level, beside, other, side.getOpposite())) {
					walls.add(beside.asLong());
					continue;
				}
				air.add(beside.asLong());
				if (air.size() > LARGEST) {
					return null;
				}
				next.add(beside);
			}
		}
		walls.addAll(air); // a furnace in the wall warms as well
		float heat = 0;
		List<BlockPos> devices = new ArrayList<>();
		for (long each : walls) {
			BlockPos pos = BlockPos.of(each);
			BlockState state = level.getBlockState(pos);
			if (state.hasBlockEntity() && level.getBlockEntity(pos) instanceof AirSource) {
				devices.add(pos);
			} else {
				heat += Weather.strength(state);
			}
		}
		return new Room(air, heat, devices, level.getGameTime());
	}

	/** Whether no air at all is in a block. */
	private static boolean solid(Level level, BlockPos pos, BlockState state) {
		if (state.isAir() || state.is(DRAFTY)) {
			return false;
		}
		return state.is(AIRTIGHT) || !state.getFluidState().isEmpty() && state.getFluidState().isSource() && state.getCollisionShape(level, pos).isEmpty()
				|| state.isCollisionShapeFullBlock(level, pos);
	}

	/** Whether a block closes one of its sides, as a door, a slab or a stair does. */
	private static boolean closes(Level level, BlockPos pos, BlockState state, Direction side) {
		return !state.isAir() && !state.is(DRAFTY) && Block.isFaceFull(state.getCollisionShape(level, pos), side);
	}
}
