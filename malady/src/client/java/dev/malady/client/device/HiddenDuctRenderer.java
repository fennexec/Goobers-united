package dev.malady.client.device;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.malady.device.AirDuct;
import dev.malady.device.Devices;
import dev.malady.device.HiddenDucts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Shows the ducts inside of blocks, through walls, to who holds something that belongs to them; as NexTech shows its cables. */
public final class HiddenDuctRenderer {
	private static final int NEAR = 24;
	private static final int REFRESH_TICKS = 4;
	private static final float HALF = 3 / 16f;
	private static final int COLOUR = 0x9FD6E6;
	/** The corners of each side, counter-clockwise from outside, as low (0) or high (1) ends of x, y, z. */
	private static final int[][][] SIDES = {
			{{0, 0, 1}, {0, 0, 0}, {1, 0, 0}, {1, 0, 1}},
			{{0, 1, 0}, {0, 1, 1}, {1, 1, 1}, {1, 1, 0}},
			{{1, 1, 0}, {1, 0, 0}, {0, 0, 0}, {0, 1, 0}},
			{{0, 1, 1}, {0, 0, 1}, {1, 0, 1}, {1, 1, 1}},
			{{0, 1, 0}, {0, 0, 0}, {0, 0, 1}, {0, 1, 1}},
			{{1, 1, 1}, {1, 0, 1}, {1, 0, 0}, {1, 1, 0}}};
	private static final int[] SHADE = {50, 100, 80, 80, 65, 65};

	/** A box in the block at pos, and the side where it goes on, which is left open. */
	private record Piece(BlockPos pos, float[] box) {
	}

	private static List<Piece> shown = List.of();
	private static int ticks;

	private HiddenDuctRenderer() {
	}

	/** How many pieces are shown, for the pictures. */
	public static int count() {
		return shown.size();
	}

	private static boolean belongs(ItemStack stack) {
		return stack.is(Devices.AIR_DUCT.asItem()) || stack.is(Devices.AIR_VENT.asItem()) || stack.is(Devices.CENTRAL_AIR.asItem()) || stack.is(Devices.AIR_CONDITIONER.asItem());
	}

	/** Works out what to draw, a few times a second. */
	static void tick(Minecraft client) {
		ClientLevel level = client.level;
		if (level == null || client.player == null || !belongs(client.player.getMainHandItem()) && !belongs(client.player.getOffhandItem())) {
			shown = List.of();
			return;
		}
		if (++ticks % REFRESH_TICKS != 0) {
			return;
		}
		BlockPos eye = BlockPos.containing(client.player.getEyePosition());
		List<Piece> pieces = new ArrayList<>();
		for (int x = eye.getX() - NEAR >> 4; x <= eye.getX() + NEAR >> 4; x++) {
			for (int z = eye.getZ() - NEAR >> 4; z <= eye.getZ() + NEAR >> 4; z++) {
				LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
				if (chunk == null) {
					continue;
				}
				for (BlockPos pos : HiddenDucts.in(chunk)) {
					if (pos.closerThan(eye, NEAR)) {
						add(level, pos, pieces);
					}
				}
			}
		}
		shown = pieces;
	}

	private static void add(ClientLevel level, BlockPos pos, List<Piece> pieces) {
		float low = 0.5f - HALF;
		float high = 0.5f + HALF;
		pieces.add(new Piece(pos, new float[] {low, low, low, high, high, high}));
		for (Direction side : Direction.values()) {
			if (AirDuct.opens(level, pos.relative(side), side.getOpposite())) {
				float[] box = {low, low, low, high, high, high};
				int axis = side.getAxis().ordinal();
				boolean up = side.getAxisDirection() == Direction.AxisDirection.POSITIVE;
				box[axis] = up ? high : 0;
				box[axis + 3] = up ? 1 : low;
				pieces.add(new Piece(pos, box));
			}
		}
	}

	/** @param camera where it is; the pose is there too */
	public static void submit(PoseStack poses, Vec3 camera, SubmitNodeCollector collector) {
		List<Piece> now = shown;
		if (!now.isEmpty()) {
			collector.submitCustomGeometry(poses, RenderType.textBackgroundSeeThrough(), (pose, buffer) -> now.forEach(piece -> draw(pose, buffer, piece, camera)));
		}
	}

	private static void draw(PoseStack.Pose pose, VertexConsumer buffer, Piece piece, Vec3 camera) {
		float[] box = piece.box;
		float x = (float) (piece.pos.getX() - camera.x);
		float y = (float) (piece.pos.getY() - camera.y);
		float z = (float) (piece.pos.getZ() - camera.z);
		for (Direction side : Direction.values()) {
			int shade = SHADE[side.ordinal()];
			int colour = 0xB0 << 24 | (COLOUR >> 16 & 255) * shade / 100 << 16 | (COLOUR >> 8 & 255) * shade / 100 << 8 | (COLOUR & 255) * shade / 100;
			for (int[] corner : SIDES[side.ordinal()]) {
				buffer.addVertex(pose, x + box[corner[0] * 3], y + box[corner[1] * 3 + 1], z + box[corner[2] * 3 + 2]).setColor(colour).setLight(LightTexture.FULL_BRIGHT);
			}
		}
	}
}
