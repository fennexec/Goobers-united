package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.nextech.api.energy.EnergyCableType;
import dev.nextech.core.network.cable.CableFace;
import dev.nextech.core.network.cable.CableLayer;
import dev.nextech.mod.cable.CableAttachment;
import dev.nextech.mod.cable.CableTypes;
import dev.nextech.mod.content.NexTechContent;
import dev.nextech.mod.content.network.CableSupply;
import dev.nextech.mod.content.network.CableToolItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Shows the cables around a player who holds the cable tool or a cable, through walls, from the cells
 * each chunk brings along ({@link CableAttachment}). Without one in hand cables are never drawn, in open
 * air neither. What to draw is worked out a few times a second, not per frame.
 */
public final class CableRenderer {
	/** How far cables are shown, blocks. */
	private static final int REVEAL = 24;
	private static final int REFRESH_TICKS = 4;
	private static final int FULL_LIGHT = 0xF000F0;
	private static final float PX = 1 / 16f;

	/** How a layer looks: half its thickness, its place beside the other kind and its colour through walls. */
	private record Look(CableLayer layer, float half, float aside, int colour) {
		static Look of(int id) {
			CableLayer layer = CableLayer.byId(id);
			return layer == null ? null : switch (layer) {
				// aside from the energy cable that may share its block
				case NETWORK -> new Look(layer, PX, 3 * PX, 0x2FE0C0);
				case ENERGY_COPPER -> new Look(layer, PX, 0, 0xFF9A3C);
				case ENERGY_REINFORCED -> new Look(layer, 1.5f * PX, 0, 0xFFD23F);
				default -> {
					EnergyCableType type = CableTypes.type(layer);
					yield new Look(layer, 1.25f * PX, 0, type == null ? 0x80868C : type.colour()); // grey: its mod is not installed
				}
			};
		}
	}

	private record Cell(BlockPos pos, Look look, int mask) {
	}

	/** One piece of cable: a box in the block at {@code pos}. */
	private record Piece(BlockPos pos, Look look, float[] box) {
	}

	private record Shown(List<Piece> pieces, CableLayer selected) {
	}

	private static final Shown NOTHING = new Shown(List.of(), CableLayer.NETWORK);
	private static Shown shown = NOTHING;
	private static int ticks;

	private CableRenderer() {
	}

	/** Works out what to draw (a client tick). */
	static void tick(Minecraft client) {
		ClientLevel level = client.level;
		LocalPlayer player = client.player;
		if (level == null || player == null) {
			shown = NOTHING;
			return;
		}
		if (++ticks % REFRESH_TICKS != 0) {
			return;
		}
		CableLayer held = CableSupply.layerOf(player.getMainHandItem());
		CableLayer selected = player.getMainHandItem().is(NexTechContent.CABLE_TOOL) ? CableToolItem.selection(player).layer()
				: held != null ? held : CableSupply.layerOf(player.getOffhandItem());
		if (selected == null) {
			shown = NOTHING;
			return;
		}
		BlockPos eye = BlockPos.containing(player.getEyePosition());
		Map<BlockPos, List<Cell>> cells = new HashMap<>();
		int reach = (REVEAL >> 4) + 1;
		for (int cx = (eye.getX() >> 4) - reach; cx <= (eye.getX() >> 4) + reach; cx++) {
			for (int cz = (eye.getZ() >> 4) - reach; cz <= (eye.getZ() >> 4) + reach; cz++) {
				LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
				CableAttachment attachment = chunk == null ? null : chunk.getAttached(CableAttachment.TYPE);
				if (attachment != null) {
					collect(attachment.entries(), cx << 4, level.getMinY(), cz << 4, cells);
				}
			}
		}
		List<Piece> pieces = new ArrayList<>();
		for (List<Cell> here : cells.values()) {
			for (Cell cell : here) {
				if (cell.pos().closerThan(eye, REVEAL)) {
					pieces(level, cell, cells, pieces);
				}
			}
		}
		shown = new Shown(pieces, selected);
	}

	private static void collect(int[] entries, int x, int minY, int z, Map<BlockPos, List<Cell>> out) {
		for (int e : entries) {
			Look look = Look.of(e >>> 26);
			if (look != null) {
				BlockPos pos = new BlockPos(x + (e & 15), minY + (e >>> 8 & 0xFFF), z + (e >>> 4 & 15));
				out.computeIfAbsent(pos, k -> new ArrayList<>(1)).add(new Cell(pos, look, e >>> 20 & 63));
			}
		}
	}

	/** @return how many pieces are shown (tests) */
	public static int count() {
		return shown.pieces().size();
	}

	// ------------------------------------------------------------------ shape

	/** The cable of one cell: from its middle to every side it links, with a plug where it enters a block or device. */
	private static void pieces(ClientLevel level, Cell cell, Map<BlockPos, List<Cell>> cells, List<Piece> out) {
		float h = cell.look().half;
		float[] mid = {0.5f + cell.look().aside, 0.5f - cell.look().aside, 0.5f + cell.look().aside};
		out.add(new Piece(cell.pos(), cell.look(), box(mid, mid, h)));
		for (Direction d : Direction.values()) {
			if ((cell.mask() & CableFace.of(d.ordinal()).bit()) == 0) {
				continue;
			}
			BlockPos next = cell.pos().relative(d);
			boolean cable = cells.getOrDefault(next, List.of()).stream().anyMatch(c -> c.look().layer.energy() == cell.look().layer.energy());
			BlockState beyond = level.getBlockState(next);
			if (!cable && beyond.isAir()) {
				continue; // the device it led to is gone: no stub in the air
			}
			int axis = d.getAxis().ordinal();
			float edge = d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
			float[] end = mid.clone();
			if (cable) {
				end[axis] = edge;
				out.add(new Piece(cell.pos(), cell.look(), box(mid, end, h)));
				continue;
			}
			// to a device: many devices do not fill their block, so lead the cable on to the device itself
			float inward = edge == 1 ? -1 : 1;
			AABB target = bounds(beyond, level, next);
			float[] low = {(float) target.minX, (float) target.minY, (float) target.minZ};
			float[] high = {(float) target.maxX, (float) target.maxY, (float) target.maxZ};
			end[axis] = edge + inward * 2 * PX;
			out.add(new Piece(cell.pos(), cell.look(), box(mid, end, h)));
			float[] turn = end.clone();
			for (int a = 0; a < 3; a++) {
				if (a != axis) {
					float margin = Math.min(2 * PX, (high[a] - low[a]) / 2);
					turn[a] = Math.clamp(end[a], low[a] + margin, high[a] - margin);
					if (turn[a] != end[a]) {
						float[] from = end.clone();
						end = end.clone();
						end[a] = turn[a];
						out.add(new Piece(cell.pos(), cell.look(), box(from, end, h)));
					}
				}
			}
			float[] plug = end.clone();
			plug[axis] = edge == 1 ? 1 + low[axis] : high[axis] - 1;
			out.add(new Piece(cell.pos(), cell.look(), box(end, plug, h)));
			float[] collar = plug.clone();
			collar[axis] += inward * PX;
			float[] seat = box(collar, plug, h + PX);
			seat[axis] = Math.min(collar[axis], plug[axis]);
			seat[axis + 3] = Math.max(collar[axis], plug[axis]);
			out.add(new Piece(cell.pos(), cell.look(), seat));
		}
	}

	private static AABB bounds(BlockState state, ClientLevel level, BlockPos pos) {
		VoxelShape shape = state.getShape(level, pos);
		return shape.isEmpty() ? new AABB(0, 0, 0, 1, 1, 1) : shape.bounds();
	}

	private static float[] box(float[] a, float[] b, float half) {
		float[] out = new float[6];
		for (int i = 0; i < 3; i++) {
			out[i] = Math.min(a[i], b[i]) - half;
			out[i + 3] = Math.max(a[i], b[i]) + half;
			// along the cable a piece ends exactly at the block's side
			if (a[i] != b[i]) {
				if (b[i] == 0 || b[i] == 1) {
					out[b[i] == 0 ? 0 + i : i + 3] = b[i];
				}
			}
		}
		return out;
	}

	// ------------------------------------------------------------------ drawing

	/**
	 * Submits the cables to draw.
	 *
	 * @param pose   the pose at the camera
	 * @param camera the camera's position
	 * @param out    the collector
	 */
	public static void submit(PoseStack pose, Vec3 camera, SubmitNodeCollector out) {
		Shown now = shown;
		if (!now.pieces().isEmpty()) {
			out.submitCustomGeometry(pose, RenderType.textBackgroundSeeThrough(), (at, buffer) -> {
				for (Piece p : now.pieces()) {
					boolean same = p.look().layer.energy() == now.selected().energy();
					draw(at, buffer, p, camera, (same ? 0xD8 : 0x50) << 24 | p.look().colour);
				}
			});
		}
	}

	/** The corners of each side, counter-clockwise from outside, as low (0) or high (1) ends of x, y, z. */
	private static final int[][][] SIDES = {
			{{0, 0, 1}, {0, 0, 0}, {1, 0, 0}, {1, 0, 1}},
			{{0, 1, 0}, {0, 1, 1}, {1, 1, 1}, {1, 1, 0}},
			{{1, 1, 0}, {1, 0, 0}, {0, 0, 0}, {0, 1, 0}},
			{{0, 1, 1}, {0, 0, 1}, {1, 0, 1}, {1, 1, 1}},
			{{0, 1, 0}, {0, 0, 0}, {0, 0, 1}, {0, 1, 1}},
			{{1, 1, 1}, {1, 0, 1}, {1, 0, 0}, {1, 1, 0}}};
	private static final int[] SHADE = {50, 100, 80, 80, 65, 65};

	/** Draws a box in a flat colour, its sides shaded. */
	private static void draw(PoseStack.Pose pose, VertexConsumer buffer, Piece piece, Vec3 camera, int colour) {
		float[] b = piece.box();
		float x = (float) (piece.pos().getX() - camera.x);
		float y = (float) (piece.pos().getY() - camera.y);
		float z = (float) (piece.pos().getZ() - camera.z);
		for (Direction side : Direction.values()) {
			int tint = SHADE[side.ordinal()];
			int flat = colour & 0xFF000000 | (colour >> 16 & 255) * tint / 100 << 16 | (colour >> 8 & 255) * tint / 100 << 8 | (colour & 255) * tint / 100;
			for (int[] corner : SIDES[side.ordinal()]) {
				buffer.addVertex(pose, x + b[corner[0] * 3], y + b[corner[1] * 3 + 1], z + b[corner[2] * 3 + 2]).setColor(flat).setLight(FULL_LIGHT);
			}
		}
	}
}
