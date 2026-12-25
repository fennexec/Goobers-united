package dev.malady.client.hearth;

import dev.malady.hearth.CampfireSite;
import dev.malady.hearth.Chimney;
import dev.malady.hearth.Fireplace;
import dev.malady.hearth.Fuel;
import dev.malady.hearth.Hearths;
import dev.malady.hearth.NotchedLog;
import dev.malady.hearth.Woods;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.BitSet;
import java.util.List;

/** How logs with holes, campfires, fireplaces and chimneys look. */
final class Drawings {
	private Drawings() {
	}

	// ------------------------------------------------------------------ a log with holes

	/** All faces between wood and air, as few large ones as it takes. Outside is bark, inside the bare wood. */
	static void notched(QuadEmitter out, BlockState state, NotchedLog.Look look, BlockAndTintGetter level, BlockPos pos) {
		Boxes boxes = new Boxes(out, new Matrix4f());
		Boxes.Paint bark = Boxes.of(look.log());
		Boxes.Paint wood = inside(look.log());
		BitSet holes = look.holes();
		for (Direction side : Direction.values()) {
			int axis = side.getAxis().ordinal();
			boolean up = side.getAxisDirection() == Direction.AxisDirection.POSITIVE;
			for (int layer = 0; layer < 16; layer++) {
				boolean outside = layer == (up ? 15 : 0);
				boolean[][] open = new boolean[16][16];
				for (int a = 0; a < 16; a++) {
					for (int b = 0; b < 16; b++) {
						open[a][b] = !holes.get(cell(axis, layer, a, b)) && (outside || holes.get(cell(axis, up ? layer + 1 : layer - 1, a, b)));
					}
				}
				if (outside) {
					boxes.paint(bark);
				} else { // the deeper, the darker
					int deep = Math.min(layer, 15 - layer);
					boxes.paint(wood).shade(1 - 0.035f * Math.min(8, deep));
				}
				rectangles(boxes, side, axis, layer, open);
			}
		}
	}

	private static void rectangles(Boxes boxes, Direction side, int axis, int layer, boolean[][] open) {
		for (int a = 0; a < 16; a++) {
			for (int b = 0; b < 16; b++) {
				if (!open[a][b]) {
					continue;
				}
				int wide = 1;
				while (b + wide < 16 && open[a][b + wide]) {
					wide++;
				}
				int high = 1;
				while (a + high < 16 && full(open[a + high], b, wide)) {
					high++;
				}
				for (int i = 0; i < high; i++) {
					java.util.Arrays.fill(open[a + i], b, b + wide, false);
				}
				float[] low = at(axis, layer, a, b);
				float[] top = at(axis, layer + 1, a + high, b + wide);
				boxes.box(low[0], low[1], low[2], top[0], top[1], top[2], side);
			}
		}
	}

	private static boolean full(boolean[] row, int from, int wide) {
		for (int i = from; i < from + wide; i++) {
			if (!row[i]) {
				return false;
			}
		}
		return true;
	}

	private static float[] at(int axis, int layer, int a, int b) {
		return axis == 0 ? new float[] {layer, a, b} : axis == 1 ? new float[] {a, layer, b} : new float[] {b, a, layer};
	}

	private static int cell(int axis, int layer, int a, int b) {
		float[] at = at(axis, layer, a, b);
		return NotchedLog.cell((int) at[0], (int) at[1], (int) at[2]);
	}

	private static Boxes.Paint inside(BlockState log) {
		return Boxes.of(Woods.inside(log.getBlock()).defaultBlockState());
	}

	// ------------------------------------------------------------------ wood

	/** @param turned in degrees around the upright */
	private static void piece(Boxes boxes, Fuel.Piece piece, float x, float y, float z, float turned, float length, float thick, boolean fire, int number) {
		BlockState log = Woods.log(piece.wood()).defaultBlockState();
		boxes.turned(new Matrix4f().translate(x / 16, y / 16, z / 16).rotateY((float) Math.toRadians(turned)))
				.wood(Boxes.of(log), inside(log), length, thick, piece.burnt() / (float) Fuel.WHOLE, fire, number);
	}

	/** What lies on other pieces sinks as they shrink. */
	private static float worn(List<Fuel.Piece> below) {
		return (float) below.stream().mapToDouble(piece -> Boxes.worn(piece.burnt() / (float) Fuel.WHOLE)).average().orElse(1);
	}

	/** How many pieces' worth of fire there is: it dies down over the second half. */
	private static float fire(List<Fuel.Piece> pieces) {
		return (float) pieces.stream().mapToDouble(piece -> Math.min(1, 2 - 2 * piece.burnt() / (double) Fuel.WHOLE)).sum();
	}

	/** What lies in the ash, a few lumps at most. */
	private static void charcoal(Boxes boxes, int many, float x, float y, float z, float wide, float deep) {
		RandomSource random = RandomSource.create(77);
		boxes.paint("coal_block").shade(0.75f);
		for (int i = 0; i < Math.min(8, many * 2); i++) {
			float size = 1.1f + 0.8f * random.nextFloat();
			boxes.turned(new Matrix4f().translate((x + wide * (random.nextFloat() - 0.5f)) / 16, y / 16, (z + deep * (random.nextFloat() - 0.5f)) / 16).rotateY(random.nextFloat() * 3))
					.box(-size / 2, 0, -size / 2, size / 2, size * 0.8f, size / 2);
		}
	}

	static void campfire(QuadEmitter out, BlockState state, CampfireSite.Look look, BlockAndTintGetter level, BlockPos pos) {
		Boxes boxes = new Boxes(out, Boxes.facing(state.getValue(CampfireSite.FACING)));
		boolean lit = state.getValue(CampfireSite.LIT);
		if (look.ash() || lit) {
			boxes.paint("malady:ash_bed").box(3, 0, 3, 13, 0.4f, 13, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST);
			boxes.shade(0.85f).box(1.5f, 0, 5, 14.5f, 0.25f, 11, Direction.UP).box(5, 0, 1.5f, 11, 0.2f, 14.5f, Direction.UP);
		}
		if (lit) {
			boxes.paint("malady:ember_bed").glowing().box(4, 0, 4, 12, 0.6f, 12, Direction.UP);
		} else {
			charcoal(boxes, look.charcoal(), 8, 0.4f, 8, 7, 7);
		}
		List<Fuel.Piece> pieces = look.pieces();
		for (int i = 0; i < pieces.size(); i++) {
			float beside = i % 2 == 0 ? 4.2f : 11.8f;
			boolean lower = i < 2;
			piece(boxes, pieces.get(i), lower ? 8 : beside, lower ? 0.02f : 0.02f + 3.38f * worn(pieces.subList(0, 2)), lower ? beside : 8, lower ? 0 : 90, 14, 3.6f, lit, i);
		}
		if (lit) {
			float strong = 0.45f + 0.55f * fire(pieces) / Fuel.MOST;
			float r = 5.4f * strong;
			boxes.flames("blaze", 8 - r, 8 - r, 8 + r, 8 + r, 0.6f, 25 * strong, false);
			boxes.flames("blaze", 8 - r, 8 + r, 8 + r, 8 - r, 0.6f, 23 * strong, true);
			float small = 4.6f * strong;
			boxes.flames("fire_1_front", 8 - small, 4.8f, 8 + small, 4.8f, 0.5f, 10 * strong, false);
			boxes.flames("fire_1_front", 8 - small, 11.2f, 8 + small, 11.2f, 0.5f, 11 * strong, true);
			boxes.flames("fire_1_back", 4.8f, 8 - small, 4.8f, 8 + small, 0.5f, 11 * strong, true);
			boxes.flames("fire_1_back", 11.2f, 8 - small, 11.2f, 8 + small, 0.5f, 10 * strong, false);
		}
	}

	// ------------------------------------------------------------------ masonry

	static void chimney(QuadEmitter out, BlockState state, BlockState material, BlockAndTintGetter level, BlockPos pos) {
		Boxes boxes = new Boxes(out, new Matrix4f());
		boxes.paint(Boxes.of(material));
		boolean top = state.getValue(Chimney.TOP);
		float y = top ? 12 : 16;
		boxes.box(0, 0, 0, 16, y, 16, Direction.DOWN);
		for (Direction side : Direction.Plane.HORIZONTAL) {
			boxes.box(0, 0, 0, 16, y, 16, side);
		}
		if (!top) {
			return;
		}
		// A rim that stands out a little, but not into what is beside it: chimneys side by side have one rim around all
		boolean north = free(level, pos.north());
		boolean south = free(level, pos.south());
		boolean west = free(level, pos.west());
		boolean east = free(level, pos.east());
		boxes.box(0, y, 0, 16, 16, 4).box(0, y, 12, 16, 16, 16).box(0, y, 4, 4, 16, 12).box(12, y, 4, 16, 16, 12);
		for (int way = -1; way <= 1; way += 2) {
			if (way < 0 ? north : south) {
				BlockPos ahead = pos.relative(Direction.SOUTH, way);
				float x0 = west ? -1 : free(level, ahead.west()) ? 0 : 1; // in a corner the one around it has that bit
				float x1 = east ? 17 : free(level, ahead.east()) ? 16 : 15;
				boxes.box(x0, y, way < 0 ? -1 : 16, x1, 16, way < 0 ? 0 : 17);
			}
			if (way < 0 ? west : east) {
				boxes.box(way < 0 ? -1 : 16, y, 0, way < 0 ? 0 : 17, 16, 16);
			}
		}
		boxes.shade(0.22f);
		boxes.box(4, 11, 4, 12, 16, 4.01f, Direction.SOUTH).box(4, 11, 11.99f, 12, 16, 12, Direction.NORTH).box(4, 11, 4, 4.01f, 16, 12, Direction.EAST).box(11.99f, 11, 4, 12, 16, 12, Direction.WEST);
		boxes.paint("black_concrete").shade(0.3f).box(4, 11, 4, 12, 12.05f, 12, Direction.UP);
	}

	/** Whether there is room for a rim. */
	private static boolean free(BlockAndTintGetter level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		return !state.is(Hearths.CHIMNEY) && !state.isSolidRender();
	}

	private static final int FLOOR = Fireplace.FLOOR;
	private static final int LINTEL = Fireplace.LINTEL;
	private static final int SIDE = Fireplace.SIDE;

	/** Where the logs lie, from the middle of the opening: across, up, back to front, turned. Below first; for one, two and three blocks. */
	private static final float[][][] PILES = {
			{{0, 0, 6.4f, 0}, {0, 0, 10, 0}, {0, 0, 13, 4}, {0, 3, 8.6f, 16}},
			{{-6.3f, 0, 9, 2}, {6.3f, 0, 9, -3}, {-6.3f, 0, 5.6f, 0}, {6.3f, 0, 5.6f, 0}, {-6.3f, 0, 12.4f, -4}, {6.3f, 0, 12.4f, 3}, {-1.5f, 3, 7, 7}, {1.5f, 3, 10.4f, -8}},
			{{0, 0, 9, 2}, {-12.4f, 0, 9, -3}, {12.4f, 0, 9, 3}, {0, 0, 5.6f, 0}, {-12.4f, 0, 5.6f, 0}, {12.4f, 0, 5.6f, 0}, {0, 0, 12.4f, -3}, {-12.4f, 0, 12.4f, 4}, {12.4f, 0, 12.4f, -4},
					{-6.4f, 3, 8.4f, 9}, {6.4f, 3, 8.8f, -10}, {0, 3, 12, 4}}};

	static void fireplace(QuadEmitter out, BlockState state, Fireplace.Look look, BlockAndTintGetter level, BlockPos pos) {
		Boxes boxes = new Boxes(out, Boxes.facing(state.getValue(Fireplace.FACING)));
		Fireplace.Part part = state.getValue(Fireplace.PART);
		boolean lit = state.getValue(Fireplace.LIT);
		float left = part.leftEnd() ? SIDE : 0;
		float right = part.rightEnd() ? 16 - SIDE : 16;

		boxes.paint(Boxes.of(look.material()));
		boxes.box(0, 0, 0, 16, 16, 16, Direction.NORTH, Direction.UP, Direction.DOWN);
		if (part.leftEnd()) {
			boxes.box(0, 0, 0, 16, 16, 16, Direction.WEST).box(0, FLOOR, 3, SIDE, LINTEL, 16, Direction.SOUTH);
		}
		if (part.rightEnd()) {
			boxes.box(0, 0, 0, 16, 16, 16, Direction.EAST).box(16 - SIDE, FLOOR, 3, 16, LINTEL, 16, Direction.SOUTH);
		}
		boxes.box(0, 0, 3, 16, FLOOR, 16, Direction.SOUTH).box(0, LINTEL, 3, 16, 16, 16, Direction.SOUTH);
		// Rounded corners of the opening
		if (part.leftEnd()) {
			boxes.box(left, LINTEL - 1.5f, 12, left + 1.5f, LINTEL, 16, Direction.SOUTH, Direction.EAST, Direction.DOWN);
		}
		if (part.rightEnd()) {
			boxes.box(right - 1.5f, LINTEL - 1.5f, 12, right, LINTEL, 16, Direction.SOUTH, Direction.WEST, Direction.DOWN);
		}

		// Inside: blackened to the top and the back, or in the light of the one fire, brightest in its middle
		float middle = 8 * part.length - 16 * part.index;
		float half = 8 * part.length - SIDE;
		float soot = look.ash() || lit ? 0.5f : 0.85f;
		boxes.shade(place -> {
			float up = Math.clamp((place.y - FLOOR) / (LINTEL - FLOOR), 0, 1);
			float deep = Math.clamp((16 - place.z) / 13, 0, 1);
			if (!lit) {
				float dark = soot * (1 - 0.45f * up * deep) * (1 - 0.3f * deep);
				return Boxes.colour(dark, dark, dark);
			}
			float glow = (1 - 0.5f * Math.abs(place.x - middle) / half) * (1 - 0.55f * up) * (0.65f + 0.35f * deep);
			return Boxes.colour(0.16f + 0.95f * glow, 0.1f + 0.62f * glow, 0.07f + 0.32f * glow);
		});
		boxes.box(left, FLOOR, 0, right, LINTEL, 3, Direction.SOUTH);
		boxes.box(left, 0, 3, right, FLOOR, 16, Direction.UP);
		boxes.box(left, LINTEL, 3, right, 16, 16, Direction.DOWN);
		if (part.leftEnd()) {
			boxes.box(0, FLOOR, 3, SIDE, LINTEL, 16, Direction.EAST);
		}
		if (part.rightEnd()) {
			boxes.box(16 - SIDE, FLOOR, 3, 16, LINTEL, 16, Direction.WEST);
		}
		if (look.ash() || lit) {
			boxes.paint("malady:ash_bed").shade(lit ? 0.7f : 0.95f);
			boxes.box(left == 0 ? 0 : left + 0.6f, FLOOR, 4, right == 16 ? 16 : right - 0.6f, FLOOR + 0.3f, 15, Direction.UP, Direction.SOUTH, Direction.EAST, Direction.WEST);
		}
		if (lit) {
			boxes.paint("malady:ember_bed").glowing().box(left == 0 ? 0 : left + 1.4f, FLOOR, 4.6f, right == 16 ? 16 : right - 1.4f, FLOOR + 0.5f, 14, Direction.UP, Direction.SOUTH);
		}
		if (part.leftEnd()) { // which has the wood of all
			fire(boxes, look, part.length, lit);
		}
		trim(boxes, look.trim(), part, left, right);
		Direction toRight = state.getValue(Fireplace.FACING).getCounterClockWise();
		mantel(boxes, look.mantel(), part.leftEnd(), part.rightEnd(), beside(level, pos.relative(toRight.getOpposite()), state), beside(level, pos.relative(toRight), state));
		if (look.front() == Fireplace.Front.SCREEN) {
			screen(boxes, part);
		}
	}

	/** One pile over the whole width on a grate, and one fire. */
	private static void fire(Boxes boxes, Fireplace.Look look, int blocks, boolean lit) {
		float middle = 8 * blocks;
		float wide = 16 * blocks - 2 * SIDE;
		float grate = FLOOR + 1.4f;
		boxes.paint("black_concrete").shade(1.3f);
		for (int i = 0; i < blocks * 2; i++) {
			float x = middle + (i - blocks + 0.5f) * (wide - 3) / (blocks * 2);
			boxes.box(x - 0.4f, FLOOR + 0.7f, 4, x + 0.4f, grate, 14.4f).box(x - 0.4f, FLOOR, 13.6f, x + 0.4f, FLOOR + 3.6f, 14.4f).box(x - 0.4f, FLOOR, 4, x + 0.4f, FLOOR + 0.7f, 4.8f);
		}
		if (!lit) {
			charcoal(boxes, look.charcoal(), middle, FLOOR + 0.3f, 10, wide * 0.75f, 8);
		}
		List<Fuel.Piece> pieces = look.pieces();
		float[][] pile = PILES[blocks - 1];
		float worn = worn(pieces);
		for (int i = 0; i < Math.min(pieces.size(), pile.length); i++) {
			float[] at = pile[i];
			piece(boxes, pieces.get(i), middle + at[0], grate + at[1] * worn, at[2], at[3], blocks == 1 ? 11 : 11.8f, 3, lit, i);
		}
		if (lit) {
			float full = Math.min(1, fire(pieces) / (Fuel.MOST * blocks));
			float strong = 0.5f + 0.5f * full;
			float half = wide / 2 * (0.7f + 0.3f * full);
			float high = LINTEL - FLOOR - 0.4f;
			String name = "fire_" + blocks;
			boxes.flames(name + "_back", middle - half, 4.4f, middle + half, 4.4f, FLOOR + 0.3f, high * strong, false);
			boxes.flames(name + "_back", middle - half * 0.94f, 8, middle + half * 0.94f, 7.6f, FLOOR + 0.3f, high * strong * 0.96f, true);
			boxes.flames(name + "_front", middle - half * 0.9f, 11.2f, middle + half * 0.9f, 11.6f, FLOOR + 0.3f, high * strong * 0.9f, false);
			boxes.flames(name + "_front", middle - half * 0.8f, 14, middle + half * 0.8f, 14, FLOOR + 0.2f, high * strong * 0.6f, true);
		}
	}

	private static boolean beside(BlockAndTintGetter level, BlockPos pos, BlockState state) {
		BlockState other = level.getBlockState(pos);
		return other.is(Hearths.FIREPLACE) && other.getValue(Fireplace.FACING) == state.getValue(Fireplace.FACING);
	}

	private static void metal(Boxes boxes, ItemStack metal) {
		if (metal.isEmpty()) {
			boxes.paint("black_concrete").shade(1.5f);
		} else {
			boxes.paint(metal.is(Items.GOLD_INGOT) ? "gold_block" : metal.is(Items.COPPER_INGOT) ? "copper_block" : "iron_block");
		}
	}

	/** A post of metal at each side, where the doors hang. */
	private static void trim(Boxes boxes, ItemStack metal, Fireplace.Part part, float left, float right) {
		if (metal.isEmpty()) {
			return;
		}
		metal(boxes, metal);
		if (part.leftEnd()) {
			boxes.box(left - 1, FLOOR, 16, left, LINTEL, 16.6f);
		}
		if (part.rightEnd()) {
			boxes.box(right, FLOOR, 16, right + 1, LINTEL, 16.6f);
		}
	}

	/** A board on a ledge, with a stepped bracket at each end. It stands over at its ends, unless the next fireplace is there. */
	private static void mantel(Boxes boxes, ItemStack slab, boolean leftEnd, boolean rightEnd, boolean leftTaken, boolean rightTaken) {
		if (slab.isEmpty() || !(slab.getItem() instanceof BlockItem item)) {
			return;
		}
		Boxes.Paint wood = Boxes.of(item.getBlock().defaultBlockState());
		float left = leftEnd && !leftTaken ? -1 : 0;
		float right = rightEnd && !rightTaken ? 17 : 16;
		boxes.paint(wood).box(left, 15, 16, right, 17, 21);
		boxes.shade(0.88f).box(left == 0 ? 0 : left + 0.5f, 14, 16, right == 16 ? 16 : right - 0.5f, 15, 19.5f);
		boxes.shade(0.8f);
		if (leftEnd) {
			boxes.box(0, 12, 16, 0.95f, 14, 18.5f).box(0, 10, 16, 0.95f, 12, 17.3f);
		}
		if (rightEnd) {
			boxes.box(15.05f, 12, 16, 16, 14, 18.5f).box(15.05f, 10, 16, 16, 12, 17.3f);
		}
	}

	private static void screen(Boxes boxes, Fireplace.Part part) {
		float left = part.leftEnd() ? 1 : 0;
		float right = part.rightEnd() ? 15 : 16;
		boxes.paint("black_concrete").shade(1.4f).box(left, 12, 17, right, 12.7f, 17.7f).box(left, 0, 17, right, 0.7f, 17.7f);
		for (float x = left; x <= right - 0.5f; x += 2) {
			boxes.box(x, 0.7f, 17.15f, x + 0.5f, 12, 17.55f);
		}
		if (part.leftEnd()) {
			boxes.box(left, 0, 15.9f, left + 0.7f, 12.7f, 17.7f);
		}
		if (part.rightEnd()) {
			boxes.box(right - 0.7f, 0, 15.9f, right, 12.7f, 17.7f);
		}
	}

	/**
	 * Two doors over the whole width, each drawn by the block at its end. They slide on two tracks within the opening, the left one in front, so that they never leave the block.
	 *
	 * @param open  0 to 1
	 * @param right which one is pushed aside
	 */
	static void doors(Boxes boxes, Fireplace.Look look, Fireplace.Part part, float open, boolean right) {
		float half = (16 * part.length - 2 * SIDE) / 2f;
		float leaf = half + 0.4f; // so that there is no gap between them
		float moved = (half - 0.4f) * open;
		if (part.rightEnd()) {
			leaf(boxes, 16 - SIDE - leaf - (right ? moved : 0), leaf, true, look);
		}
		if (part.leftEnd()) {
			leaf(boxes, SIDE + (right ? 0 : moved), leaf, false, look);
		}
	}

	/** A sheet of glass without a frame: metal is only at its outer side, where one grabs it. */
	private static void leaf(Boxes boxes, float x, float wide, boolean right, Fireplace.Look look) {
		float z = right ? 15.05f : 15.55f;
		metal(boxes, look.trim());
		float metal = right ? x + wide - 1 : x;
		boxes.box(metal, FLOOR, z, metal + 1, LINTEL, z + 0.35f);
		float grip = right ? metal - 0.6f : metal + 1;
		boxes.box(grip, 5, z, grip + 0.6f, 9, z + 0.35f);

		// Panes break into bits of the glass they are of, clear or dyed
		ItemStack item = look.glass();
		BlockState glass = item.getItem() instanceof BlockItem block ? block.getBlock().defaultBlockState() : net.minecraft.world.level.block.Blocks.GLASS.defaultBlockState();
		TextureAtlasSprite sprite = Minecraft.getInstance().getBlockRenderer().getBlockModel(glass).particleIcon();
		boxes.paint(side -> sprite).layer(item.is(Items.GLASS_PANE) || item.is(Items.GLASS) ? ChunkSectionLayer.CUTOUT : ChunkSectionLayer.TRANSLUCENT);
		boxes.glass(sprite, right ? x : x + 1, FLOOR, right ? x + wide - 1 : x + wide, LINTEL, z + 0.17f);
	}
}
