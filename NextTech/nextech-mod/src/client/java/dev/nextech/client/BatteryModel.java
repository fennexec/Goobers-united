package dev.nextech.client;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import dev.nextech.mod.content.energy.BatteryBlock;
import dev.nextech.mod.content.energy.BatteryFaces;
import net.fabricmc.fabric.api.client.model.loading.v1.CustomUnbakedBlockStateModel;
import net.fabricmc.fabric.api.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * The battery's block model (docs/BATTERY_BANKS.md §9): the cells of a bank become one machine. Every flat
 * surface of a bank has one metal frame around it; inside a side's frame is one recessed window with the
 * bank's energy standing in it, inside the top's frame one recessed lid with a terminal at its corners
 * and an inlay that lights up when the energy reaches the top layer.
 * How a surface continues comes from {@link BatteryFaces}; everything shown is the server's mirror in the
 * block states.
 *
 * <p>Pieces are given in a face's own pixels: x to the right, y down, depth into the block, 0 to 16.
 * {@code generate_battery.py} paints the textures in the same coordinates and holds the item's model,
 * a single cell with the same measures.
 */
final class BatteryModel implements BlockStateModel {
	/** Frame width; the window and the lid lie inside it. */
	private static final int FRAME = 2;
	private static final int NEAR = FRAME;
	private static final int FAR = 16 - FRAME;
	/** Depths of the energy's front, the window's back and the lid. */
	private static final float ENERGY = 1;
	private static final float BACK = 2.5f;
	private static final float LID = 1;
	private static final float GLASS = 0.4f;
	private static final float WARNING = 0.6f;
	/** Distance of the lid's inlay from the block's edge. */
	private static final int INLAY = FRAME + 1;

	/** The block state's model definition: {@code "fabric:type": "nextech:battery"} with its textures by name. */
	record Unbaked(Map<String, ResourceLocation> textures) implements CustomUnbakedBlockStateModel {
		static final MapCodec<Unbaked> CODEC = Codec.unboundedMap(Codec.STRING, ResourceLocation.CODEC).fieldOf("textures")
				.xmap(Unbaked::new, Unbaked::textures);

		@Override
		public MapCodec<? extends CustomUnbakedBlockStateModel> codec() {
			return CODEC;
		}

		@Override
		public void resolveDependencies(Resolver resolver) {
			// no parent models
		}

		@Override
		@SuppressWarnings("deprecation") // the atlas' texture location: what Material takes
		public BlockStateModel bake(ModelBaker baker) {
			Map<String, TextureAtlasSprite> sprites = new HashMap<>();
			for (String key : List.of("frame", "frame_v", "frame_h", "frame_corner", "window", "fault", "energy", "surface", "glass", "lid", "inlay", "parts", "bottom")) {
				ResourceLocation texture = textures.get(key);
				sprites.put(key, texture == null ? baker.sprites().reportMissingReference(key, () -> "nextech:battery")
						: baker.sprites().get(new Material(TextureAtlas.LOCATION_BLOCKS, texture), () -> "nextech:battery"));
			}
			return new BatteryModel(sprites);
		}
	}

	private final Map<String, TextureAtlasSprite> sprites;

	private BatteryModel(Map<String, TextureAtlasSprite> sprites) {
		this.sprites = Map.copyOf(sprites);
	}

	@Override
	public void collectParts(RandomSource random, List<BlockModelPart> parts) {
		// needs the neighbours: drawn by emitQuads only
	}

	@Override
	public TextureAtlasSprite particleIcon() {
		return sprites.get("frame");
	}

	@Override
	public void emitQuads(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random,
			Predicate<Direction> cullTest) {
		for (Direction face : Direction.values()) {
			if (state.getValue(BatteryBlock.JOINED.get(face)) || cullTest.test(face)) {
				continue;
			}
			Face f = new Face(emitter, face, BatteryFaces.around(level, pos, state, face));
			f.frame();
			if (face == Direction.DOWN) {
				f.front("bottom", f.x1, f.y1, f.x2, f.y2, 0);
			} else if (face == Direction.UP) {
				f.lid(state.getValue(BatteryBlock.CHARGE) > 0, state.getValue(BatteryBlock.FAULT));
			} else {
				BlockState above = level.getBlockState(pos.above());
				boolean covered = f.has(BatteryFaces.UP) && above.getBlock() instanceof BatteryBlock && above.getValue(BatteryBlock.CHARGE) > 0;
				f.window(state.getValue(BatteryBlock.CHARGE), covered, state.getValue(BatteryBlock.FAULT));
			}
		}
	}

	/** Draws one face of one cell. */
	private final class Face {
		private final QuadEmitter out;
		private final Direction face;
		private final Direction right;
		private final Direction up;
		private final int around;
		/** The opening inside the frame; it runs to the cell's edge where the surface continues. */
		private final int x1;
		private final int y1;
		private final int x2;
		private final int y2;

		Face(QuadEmitter out, Direction face, int around) {
			this.out = out;
			this.face = face;
			this.right = BatteryFaces.right(face);
			this.up = BatteryFaces.up(face);
			this.around = around;
			this.x1 = has(BatteryFaces.LEFT) ? 0 : NEAR;
			this.x2 = has(BatteryFaces.RIGHT) ? 16 : FAR;
			this.y1 = has(BatteryFaces.UP) ? 0 : NEAR;
			this.y2 = has(BatteryFaces.DOWN) ? 16 : FAR;
		}

		boolean has(int side) {
			return (around & side) != 0;
		}

		/** The frame: along every edge where the surface ends, and in a corner whose diagonal cell is missing. */
		void frame() {
			border(BatteryFaces.UP, "frame_h", x1, 0, x2, NEAR);
			border(BatteryFaces.DOWN, "frame_h", x1, FAR, x2, 16);
			border(BatteryFaces.LEFT, "frame_v", 0, y1, NEAR, y2);
			border(BatteryFaces.RIGHT, "frame_v", FAR, y1, 16, y2);
			corner(BatteryFaces.UP, BatteryFaces.LEFT, BatteryFaces.UP_LEFT, 0, 0);
			corner(BatteryFaces.UP, BatteryFaces.RIGHT, BatteryFaces.UP_RIGHT, FAR, 0);
			corner(BatteryFaces.DOWN, BatteryFaces.LEFT, BatteryFaces.DOWN_LEFT, 0, FAR);
			corner(BatteryFaces.DOWN, BatteryFaces.RIGHT, BatteryFaces.DOWN_RIGHT, FAR, FAR);
		}

		private void border(int side, String sprite, int ax, int ay, int bx, int by) {
			if (!has(side)) {
				front(sprite, ax, ay, bx, by, 0);
			}
		}

		private void corner(int vertical, int horizontal, int diagonal, int x, int y) {
			if (!has(vertical) && !has(horizontal)) {
				front("frame", x, y, x + FRAME, y + FRAME, 0);
			} else if (has(vertical) && has(horizontal) && !has(diagonal)) {
				front("frame_corner", x, y, x + FRAME, y + FRAME, 0);
			}
		}

		/** The recess behind the frame: its floor and the walls down to it. */
		private void recess(String floor, float depth) {
			front(floor, x1, y1, x2, y2, depth);
			finish(false);
			if (!has(BatteryFaces.LEFT)) {
				wall(NEAR, y1, NEAR, y2, depth);
			}
			if (!has(BatteryFaces.RIGHT)) {
				wall(FAR, y2, FAR, y1, depth);
			}
			if (!has(BatteryFaces.UP)) {
				wall(x2, NEAR, x1, NEAR, depth);
			}
			if (!has(BatteryFaces.DOWN)) {
				wall(x1, FAR, x2, FAR, depth);
			}
			notch(BatteryFaces.UP, BatteryFaces.LEFT, BatteryFaces.UP_LEFT, 0, 0, depth);
			notch(BatteryFaces.UP, BatteryFaces.RIGHT, BatteryFaces.UP_RIGHT, FAR, 0, depth);
			notch(BatteryFaces.DOWN, BatteryFaces.LEFT, BatteryFaces.DOWN_LEFT, 0, FAR, depth);
			notch(BatteryFaces.DOWN, BatteryFaces.RIGHT, BatteryFaces.DOWN_RIGHT, FAR, FAR, depth);
		}

		private void notch(int vertical, int horizontal, int diagonal, int x, int y, float depth) {
			if (!has(vertical) || !has(horizontal) || has(diagonal)) {
				return;
			}
			if (x == 0) {
				wall(NEAR, y, NEAR, y + FRAME, depth);
			} else {
				wall(FAR, y + FRAME, FAR, y, depth);
			}
			if (y == 0) {
				wall(x + FRAME, NEAR, x, NEAR, depth);
			} else {
				wall(x, FAR, x + FRAME, FAR, depth);
			}
		}

		void window(int charge, boolean covered, boolean fault) {
			recess("window", BACK);
			// where the energy ends is the same height on every cell of a layer, whatever its frame covers
			int surface = Math.max(y1, 16 - charge * 16 / BatteryBlock.STEPS);
			if (surface < y2) {
				int body = surface;
				if (charge < BatteryBlock.STEPS || !covered) {
					body = surface + 1; // the bright line on top of the energy, and its surface seen from above
					front("surface", x1, surface, x2, body, ENERGY);
					glow();
					quad("surface", x1, surface, BACK, x1, surface, ENERGY, x2, surface, ENERGY, x2, surface, BACK, 0, 0, 16, 2);
					glow();
				}
				if (body < y2) {
					front("energy", x1, body, x2, y2, ENERGY);
					glow();
				}
			}
			if (fault) {
				ring("fault", FRAME, WARNING, true);
			}
			if (!has(BatteryFaces.UP) && !has(BatteryFaces.LEFT)) { // one reflection per window
				front("glass", NEAR, NEAR, FAR, FAR, GLASS);
				out.renderLayer(ChunkSectionLayer.TRANSLUCENT);
				finish(false);
			}
		}

		/** A line one pixel wide along the whole surface's edge, {@code inset} pixels inside it. */
		private void ring(String sprite, int inset, float depth, boolean lit) {
			int from = inset;
			int to = 16 - inset;
			int left = has(BatteryFaces.LEFT) ? 0 : from;
			int right = has(BatteryFaces.RIGHT) ? 16 : to;
			int top = has(BatteryFaces.UP) ? 0 : from + 1;
			int bottom = has(BatteryFaces.DOWN) ? 16 : to - 1;
			if (!has(BatteryFaces.UP)) {
				line(sprite, left, from, right, from + 1, depth, lit);
			}
			if (!has(BatteryFaces.DOWN)) {
				line(sprite, left, to - 1, right, to, depth, lit);
			}
			if (!has(BatteryFaces.LEFT)) {
				line(sprite, from, top, from + 1, bottom, depth, lit);
			}
			if (!has(BatteryFaces.RIGHT)) {
				line(sprite, to - 1, top, to, bottom, depth, lit);
			}
			turn(sprite, BatteryFaces.UP, BatteryFaces.LEFT, BatteryFaces.UP_LEFT, inset, depth, lit);
			turn(sprite, BatteryFaces.UP, BatteryFaces.RIGHT, BatteryFaces.UP_RIGHT, inset, depth, lit);
			turn(sprite, BatteryFaces.DOWN, BatteryFaces.LEFT, BatteryFaces.DOWN_LEFT, inset, depth, lit);
			turn(sprite, BatteryFaces.DOWN, BatteryFaces.RIGHT, BatteryFaces.DOWN_RIGHT, inset, depth, lit);
		}

		/** The ring's way around a missing diagonal cell. */
		private void turn(String sprite, int vertical, int horizontal, int diagonal, int inset, float depth, boolean lit) {
			if (!has(vertical) || !has(horizontal) || has(diagonal)) {
				return;
			}
			boolean west = horizontal == BatteryFaces.LEFT;
			boolean north = vertical == BatteryFaces.UP;
			int y = north ? inset : 15 - inset;
			int x = west ? inset : 15 - inset;
			line(sprite, west ? 0 : x, y, west ? x + 1 : 16, y + 1, depth, lit);
			line(sprite, x, north ? 0 : y + 1, x + 1, north ? y : 16, depth, lit);
		}

		private void line(String sprite, int ax, int ay, int bx, int by, float depth, boolean lit) {
			front(sprite, ax, ay, bx, by, depth);
			finish(lit);
		}

		void lid(boolean charged, boolean fault) {
			recess("lid", LID);
			ring(fault ? "fault" : charged ? "surface" : "inlay", INLAY, LID - 0.05f, fault || charged);
			boolean plus = !has(BatteryFaces.UP) && !has(BatteryFaces.LEFT);
			boolean minus = !has(BatteryFaces.DOWN) && !has(BatteryFaces.RIGHT);
			if (plus && minus) {
				terminal(4, 6, true);
				terminal(9, 6, false);
			} else if (plus || minus) {
				terminal(6, 6, plus);
			}
		}

		/** A terminal post, 3 x 4 pixels, from the lid up to the frame's height. */
		private void terminal(int x, int y, boolean plus) {
			int u = plus ? 0 : 8;
			quad("parts", x, y, 0, x, y + 4, 0, x + 3, y + 4, 0, x + 3, y, 0, u, 0, u + 3, 4);
			finish(false);
			int v = 8;
			side(x, y, x, y + 4, u, v);
			side(x + 3, y + 4, x + 3, y, u, v);
			side(x, y + 4, x + 3, y + 4, u, v);
			side(x + 3, y, x, y, u, v);
		}

		private void side(int ax, int ay, int bx, int by, int u, int v) {
			quad("parts", ax, ay, 0, ax, ay, LID, bx, by, LID, bx, by, 0, u, v, u + 3, v + 1);
			finish(false);
		}

		/** A wall of a recess, from the surface down; its visible side is to the left of a -> b as seen on the face. */
		private void wall(int ax, int ay, int bx, int by, float depth) {
			quad("parts", bx, by, 0, bx, by, depth, ax, ay, depth, ax, ay, 0, 0, 12, 4, 14);
			finish(false);
		}

		/** A piece parallel to the face; its texture lies where it is. */
		void front(String sprite, float ax, float ay, float bx, float by, float depth) {
			quad(sprite, ax, ay, depth, ax, by, depth, bx, by, depth, bx, ay, depth, ax, ay, bx, by);
			if (depth == 0) {
				finish(false);
			}
		}

		/** Four corners (x, y, depth), counter-clockwise from the visible side, and the texture area. Finish with {@link #finish}. */
		private void quad(String sprite, float x0, float y0, float d0, float xb, float yb, float d1, float xc, float yc, float d2, float xd, float yd,
				float d3, float u1, float v1, float u2, float v2) {
			corner(0, x0, y0, d0).uv(0, u1 / 16, v1 / 16);
			corner(1, xb, yb, d1).uv(1, u1 / 16, v2 / 16);
			corner(2, xc, yc, d2).uv(2, u2 / 16, v2 / 16);
			corner(3, xd, yd, d3).uv(3, u2 / 16, v1 / 16);
			out.spriteBake(sprites.get(sprite), MutableQuadView.BAKE_NORMALIZED);
			out.color(-1, -1, -1, -1).cullFace(face);
		}

		private QuadEmitter corner(int i, float x, float y, float depth) {
			float px = 0.5f + ((x - 8) * right.getStepX() + (8 - y) * up.getStepX() + (8 - depth) * face.getStepX()) / 16;
			float py = 0.5f + ((x - 8) * right.getStepY() + (8 - y) * up.getStepY() + (8 - depth) * face.getStepY()) / 16;
			float pz = 0.5f + ((x - 8) * right.getStepZ() + (8 - y) * up.getStepZ() + (8 - depth) * face.getStepZ()) / 16;
			return out.pos(i, px, py, pz);
		}

		private void glow() {
			finish(true);
		}

		private void finish(boolean lit) {
			if (lit) {
				out.emissive(true).diffuseShade(false).ambientOcclusion(TriState.FALSE);
			}
			out.emit();
		}
	}
}
