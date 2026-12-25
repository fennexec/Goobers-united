package dev.malady.client.hearth;

import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Draws boxes with the textures of other blocks into the model of a block. Measures are in pixels. */
final class Boxes {
	/** The corners of each side, counter-clockwise from outside, as low (0) or high (1) ends of x, y, z. */
	private static final int[][][] SIDES = {
			{{0, 0, 1}, {0, 0, 0}, {1, 0, 0}, {1, 0, 1}},
			{{0, 1, 0}, {0, 1, 1}, {1, 1, 1}, {1, 1, 0}},
			{{1, 1, 0}, {1, 0, 0}, {0, 0, 0}, {0, 1, 0}},
			{{0, 1, 1}, {0, 0, 1}, {1, 0, 1}, {1, 1, 1}},
			{{0, 1, 0}, {0, 0, 0}, {0, 0, 1}, {0, 1, 1}},
			{{1, 1, 1}, {1, 0, 1}, {1, 0, 0}, {1, 1, 0}}};

	/** What a side looks like. */
	interface Paint {
		TextureAtlasSprite sprite(Direction side);
	}

	/** A colour that is not the same everywhere, by the place in pixels. */
	interface Shade {
		int at(Vector3f place);
	}

	private final QuadEmitter out;
	private final Matrix4f turn;
	private Paint paint;
	private int colour = -1;
	private Shade shade;
	private boolean glows;
	private ChunkSectionLayer layer = ChunkSectionLayer.SOLID;

	/** For what moves: collected first, and then drawn at once. */
	record Quad(ChunkSectionLayer layer, Vector3f[] places, float[][] uv, int[] colours, Vector3f normal, boolean glows) {
	}

	private final List<Quad> into;

	Boxes(QuadEmitter out, Matrix4f turn) {
		this(out, null, turn);
	}

	Boxes(List<Quad> into, Matrix4f turn) {
		this(null, into, turn);
	}

	private Boxes(QuadEmitter out, List<Quad> into, Matrix4f turn) {
		this.out = out;
		this.into = into;
		this.turn = turn;
	}

	static void submit(List<Quad> quads, PoseStack poses, SubmitNodeCollector collector, int light) {
		for (ChunkSectionLayer layer : new ChunkSectionLayer[] {ChunkSectionLayer.SOLID, ChunkSectionLayer.CUTOUT, ChunkSectionLayer.TRANSLUCENT}) {
			List<Quad> own = quads.stream().filter(quad -> quad.layer == layer).toList();
			if (own.isEmpty()) {
				continue;
			}
			RenderType type = layer == ChunkSectionLayer.SOLID ? Sheets.solidBlockSheet() : layer == ChunkSectionLayer.CUTOUT ? Sheets.cutoutBlockSheet() : Sheets.translucentItemSheet();
			collector.submitCustomGeometry(poses, type, (pose, vertices) -> {
				for (Quad quad : own) {
					for (int i = 0; i < 4; i++) {
						vertices.addVertex(pose, quad.places[i].x, quad.places[i].y, quad.places[i].z).setColor(quad.colours[i]).setUv(quad.uv[i][0], quad.uv[i][1])
								.setOverlay(OverlayTexture.NO_OVERLAY).setLight(quad.glows ? LightTexture.FULL_BRIGHT : light).setNormal(pose, quad.normal.x, quad.normal.y, quad.normal.z);
					}
				}
			});
		}
	}

	/** For a block that is built as if its front was to the south. */
	static Matrix4f facing(Direction facing) {
		return new Matrix4f().translate(0.5f, 0.5f, 0.5f).rotateY((float) Math.toRadians(-facing.toYRot())).translate(-0.5f, -0.5f, -0.5f);
	}

	Boxes turned(Matrix4f more) {
		Boxes boxes = new Boxes(out, into, new Matrix4f(turn).mul(more));
		boxes.paint = paint;
		boxes.colour = colour;
		boxes.shade = shade;
		boxes.glows = glows;
		boxes.layer = layer;
		return boxes;
	}

	// ------------------------------------------------------------------ textures

	static TextureAtlasSprite sprite(String block) {
		return Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(net.minecraft.data.AtlasIds.BLOCKS).getSprite(block.contains(":") ? ResourceLocation.parse(block).withPrefix("block/") : ResourceLocation.withDefaultNamespace("block/" + block));
	}

	/** As a block looks from each side. */
	static Paint of(BlockState state) {
		BlockStateModel model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
		TextureAtlasSprite[] sprites = new TextureAtlasSprite[6];
		List<BlockModelPart> parts = model.collectParts(RandomSource.create(42));
		for (Direction side : Direction.values()) {
			sprites[side.ordinal()] = parts.stream().flatMap(part -> part.getQuads(side).stream()).map(BakedQuad::sprite).findFirst().orElseGet(model::particleIcon);
		}
		return side -> sprites[side.ordinal()];
	}

	Boxes paint(Paint paint) {
		this.paint = paint;
		this.glows = false;
		this.layer = ChunkSectionLayer.SOLID;
		return shade(1);
	}

	Boxes paint(String block) {
		TextureAtlasSprite sprite = sprite(block);
		return paint(side -> sprite);
	}

	Boxes shade(float brightness) {
		return tint(brightness, brightness, brightness);
	}

	Boxes tint(float red, float green, float blue) {
		colour = colour(red, green, blue);
		shade = null;
		return this;
	}

	static int colour(float red, float green, float blue) {
		return 0xFF000000 | Math.clamp((int) (red * 255), 0, 255) << 16 | Math.clamp((int) (green * 255), 0, 255) << 8 | Math.clamp((int) (blue * 255), 0, 255);
	}

	Boxes shade(Shade shade) {
		this.shade = shade;
		return this;
	}

	Boxes glowing() {
		glows = true;
		return this;
	}

	Boxes layer(ChunkSectionLayer layer) {
		this.layer = layer;
		return this;
	}

	// ------------------------------------------------------------------ boxes

	Boxes box(float x0, float y0, float z0, float x1, float y1, float z1) {
		return box(x0, y0, z0, x1, y1, z1, Direction.values());
	}

	/** The texture lies on it as on a whole block, so that boxes beside each other fit. Where one leaves the block it goes on as on the next one. */
	Boxes box(float x0, float y0, float z0, float x1, float y1, float z1, Direction... sides) {
		float[] low = {x0, y0, z0};
		float[] high = {x1, y1, z1};
		for (Direction side : sides) {
			int across = side.getAxis() == Direction.Axis.X ? 2 : 0;
			int up = side.getAxis() == Direction.Axis.Y ? 2 : 1;
			for (float[] a : cells(low[across], high[across])) {
				for (float[] b : cells(low[up], high[up])) {
					Vector3f[] corners = new Vector3f[4];
					float[][] uv = new float[4][];
					for (int i = 0; i < 4; i++) {
						int[] corner = SIDES[side.ordinal()][i];
						float[] at = new float[3];
						for (int k = 0; k < 3; k++) {
							at[k] = k == across ? a[corner[k]] : k == up ? b[corner[k]] : corner[k] == 0 ? low[k] : high[k];
						}
						corners[i] = new Vector3f(at[0], at[1], at[2]);
						float u = at[across] - a[2];
						float v = at[up] - b[2];
						uv[i] = switch (side) {
							case UP -> new float[] {u, v};
							case SOUTH, WEST -> new float[] {u, 16 - v};
							case DOWN -> new float[] {u, 16 - v};
							case NORTH, EAST -> new float[] {16 - u, 16 - v};
						};
					}
					quad(paint.sprite(side), corners, uv);
				}
			}
		}
		return this;
	}

	/** Cut at the borders of blocks: from, to, and where the block begins. */
	private static List<float[]> cells(float low, float high) {
		List<float[]> cells = new ArrayList<>();
		for (float start = (float) Math.floor(low / 16) * 16; start < high; start += 16) {
			cells.add(new float[] {Math.max(low, start), Math.min(high, start + 16), start});
		}
		return cells;
	}

	/** An upright sheet of glass as large as it likes, seen from both sides: its edge is that of the texture, and the rest is repeated. */
	void glass(TextureAtlasSprite sprite, float x0, float y0, float x1, float y1, float z) {
		for (float[] a : slices(x0, x1)) {
			for (float[] b : slices(y0, y1)) {
				Vector3f[] pane = {new Vector3f(a[0], b[1], z), new Vector3f(a[0], b[0], z), new Vector3f(a[1], b[0], z), new Vector3f(a[1], b[1], z)};
				quad(sprite, pane, new float[][] {{a[2], 16 - b[3]}, {a[2], 16 - b[2]}, {a[3], 16 - b[2]}, {a[3], 16 - b[3]}});
				quad(sprite, new Vector3f[] {pane[3], pane[2], pane[1], pane[0]}, new float[][] {{a[3], 16 - b[3]}, {a[3], 16 - b[2]}, {a[2], 16 - b[2]}, {a[2], 16 - b[3]}});
			}
		}
	}

	/** From, to, and both in the texture. */
	private static List<float[]> slices(float low, float high) {
		List<float[]> slices = new ArrayList<>();
		slices.add(new float[] {low, low + 1, 0, 1});
		for (float at = low + 1; at < high - 1; at += 14) {
			float end = Math.min(at + 14, high - 1);
			slices.add(new float[] {at, end, 1, 1 + end - at});
		}
		slices.add(new float[] {high - 1, high, 15, 16});
		return slices;
	}

	private static final int SEGMENTS = 4;

	/**
	 * A piece of split wood along x around the origin, lying on y = 0, with bark on two sides. It chars from its middle to its ends: first it gets brown, then
	 * black patches grow together, and as long as there is fire they glow.
	 *
	 * @param burnt 0 to 1
	 * @param seed  so that no two look the same
	 */
	void wood(Paint bark, Paint inside, float length, float thick, float burnt, boolean fire, int seed) {
		float thin = thick * worn(burnt) / 2;
		TextureAtlasSprite rind = bark.sprite(Direction.NORTH);
		TextureAtlasSprite wood = inside.sprite(Direction.NORTH);
		RandomSource random = RandomSource.create(seed * 341873128712L + 5);
		random.nextInt();
		float[] chars = new float[SEGMENTS + 1];
		for (int i = 0; i <= SEGMENTS; i++) {
			float end = Math.abs(i - SEGMENTS / 2f) / (SEGMENTS / 2f);
			chars[i] = burnt <= 0 ? 0 : Math.clamp(burnt * 1.45f - 0.3f * end * (1 - burnt) + 0.16f * (random.nextFloat() - 0.5f) * Math.min(1, burnt * 6), 0, 1);
		}
		int patch = random.nextInt(4) * 4;
		Shade brown = place -> {
			float at = Math.clamp((place.x / length + 0.5f) * SEGMENTS, 0, SEGMENTS);
			int low = Math.min((int) at, SEGMENTS - 1);
			return toasted(chars[low] + (chars[low + 1] - chars[low]) * (at - low));
		};
		Direction[] around = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH};
		for (int i = 0; i < SEGMENTS; i++) {
			float x0 = length * (i / (float) SEGMENTS - 0.5f);
			float x1 = length * ((i + 1) / (float) SEGMENTS - 0.5f);
			float level = (chars[i] + chars[i + 1]) / 2;
			int black = Math.min(8, (int) (Math.max(0, level - 0.12f) * 9.8f));
			int hot = !fire || level < 0.3f ? 0 : level < 0.5f ? 1 : level < 0.75f ? 2 : 3;
			for (Direction side : around) {
				boolean barked = side == Direction.DOWN || side == Direction.SOUTH;
				Vector3f[] corners = corners(side, x0, 0, -thin, x1, thin * 2, thin);
				paint(bark).shade(brown);
				quad(barked ? rind : wood, corners, along(side, length * i / SEGMENTS, length * (i + 1) / SEGMENTS, side == Direction.DOWN ? 4 : 8));
				if (black > 0) {
					paint(bark).layer(ChunkSectionLayer.CUTOUT);
					quad(sprite("malady:char_" + black), corners(side, x0, -0.02f, -thin - 0.02f, x1, thin * 2 + 0.02f, thin + 0.02f), along(side, 4 * i, 4 * i + 4, patch));
				}
				if (hot > 0) {
					paint(bark).layer(ChunkSectionLayer.CUTOUT).glowing();
					quad(sprite("malady:glow_" + hot), corners(side, x0, -0.04f, -thin - 0.04f, x1, thin * 2 + 0.04f, thin + 0.04f), along(side, 4 * i, 4 * i + 4, patch));
				}
			}
		}
		float[][] quarter = {{1, 1}, {1, 7}, {7, 7}, {7, 1}};
		for (Direction side : new Direction[] {Direction.WEST, Direction.EAST}) {
			float level = chars[side == Direction.WEST ? 0 : SEGMENTS];
			int end = toasted(level);
			paint(bark).shade(place -> end);
			quad(bark.sprite(Direction.UP), corners(side, -length / 2, 0, -thin, length / 2, thin * 2, thin), quarter);
			int black = Math.min(8, (int) (Math.max(0, level - 0.12f) * 9.8f));
			if (black > 0) {
				paint(bark).layer(ChunkSectionLayer.CUTOUT);
				quad(sprite("malady:char_" + black), corners(side, -length / 2 - 0.02f, 0, -thin, length / 2 + 0.02f, thin * 2, thin), quarter);
			}
		}
	}

	/** How thick a piece still is: it shrinks slowly, and falls in at the end. */
	static float worn(float burnt) {
		return 1 - 0.3f * burnt * burnt - 0.35f * (float) Math.pow(burnt, 6);
	}

	/** From fresh wood over light and dark brown to nearly black. */
	private static int toasted(float level) {
		float[][] steps = {{1, 1, 1}, {0.86f, 0.7f, 0.52f}, {0.55f, 0.4f, 0.3f}, {0.3f, 0.24f, 0.21f}, {0.2f, 0.18f, 0.17f}};
		float at = Math.clamp(level, 0, 1) * (steps.length - 1);
		int low = Math.min((int) at, steps.length - 2);
		float between = at - low;
		float[] mixed = new float[3];
		for (int i = 0; i < 3; i++) {
			mixed[i] = steps[low][i] + (steps[low + 1][i] - steps[low][i]) * between;
		}
		return colour(mixed[0], mixed[1], mixed[2]);
	}

	private static Vector3f[] corners(Direction side, float x0, float y0, float z0, float x1, float y1, float z1) {
		Vector3f[] corners = new Vector3f[4];
		for (int i = 0; i < 4; i++) {
			int[] corner = SIDES[side.ordinal()][i];
			corners[i] = new Vector3f(corner[0] == 0 ? x0 : x1, corner[1] == 0 ? y0 : y1, corner[2] == 0 ? z0 : z1);
		}
		return corners;
	}

	/** The grain runs along x: there v is x. */
	private static float[][] along(Direction side, float low, float high, float from) {
		float[][] uv = new float[4][];
		for (int i = 0; i < 4; i++) {
			int[] corner = SIDES[side.ordinal()][i];
			int across = side.getAxis() == Direction.Axis.Y ? corner[2] : corner[1];
			uv[i] = new float[] {from + 4 * across, corner[0] == 0 ? low : high};
		}
		return uv;
	}

	/** An upright sheet of flames between two places, seen from both sides. */
	void flames(String name, float x0, float z0, float x1, float z1, float y, float high, boolean mirrored) {
		TextureAtlasSprite fire = sprite("malady:" + name);
		paint(side -> fire).layer(ChunkSectionLayer.CUTOUT).glowing();
		Vector3f[] sheet = {new Vector3f(x0, y + high, z0), new Vector3f(x0, y, z0), new Vector3f(x1, y, z1), new Vector3f(x1, y + high, z1)};
		float left = mirrored ? 16 : 0;
		float right = 16 - left;
		quad(fire, sheet, new float[][] {{left, 0}, {left, 16}, {right, 16}, {right, 0}});
		quad(fire, new Vector3f[] {sheet[3], sheet[2], sheet[1], sheet[0]}, new float[][] {{right, 0}, {right, 16}, {left, 16}, {left, 0}});
	}

	/** @param uv in pixels of the texture */
	void quad(TextureAtlasSprite sprite, Vector3f[] corners, float[][] uv) {
		if (into != null) {
			Vector3f[] places = new Vector3f[4];
			float[][] on = new float[4][];
			int[] colours = new int[4];
			for (int i = 0; i < 4; i++) {
				places[i] = turn.transformPosition(new Vector3f(corners[i]).div(16));
				on[i] = new float[] {sprite.getU(uv[i][0] / 16), sprite.getV(uv[i][1] / 16)};
				colours[i] = shade == null ? colour : shade.at(corners[i]);
			}
			Vector3f normal = new Vector3f(places[1]).sub(places[0]).cross(new Vector3f(places[2]).sub(places[1])).normalize();
			into.add(new Quad(layer, places, on, colours, normal, glows));
			return;
		}
		for (int i = 0; i < 4; i++) {
			Vector3f at = turn.transformPosition(new Vector3f(corners[i]).div(16));
			out.pos(i, at.x, at.y, at.z);
			out.uv(i, sprite.getU(uv[i][0] / 16), sprite.getV(uv[i][1] / 16));
			out.color(i, shade == null ? colour : shade.at(corners[i]));
		}
		out.renderLayer(layer);
		out.emissive(glows);
		out.diffuseShade(!glows);
		out.emit();
	}
}
