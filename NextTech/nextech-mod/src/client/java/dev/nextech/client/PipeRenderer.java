package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.nextech.core.fluid.PipeGrid;
import dev.nextech.mod.content.NexTechContent;
import dev.nextech.mod.content.fluid.FluidMachineBlock;
import dev.nextech.mod.content.fluid.PipeBlock;
import dev.nextech.mod.content.fluid.PumpBlock;
import dev.nextech.mod.content.fluid.TankBlock;
import dev.nextech.mod.fluid.Pipe;
import dev.nextech.mod.fluid.PipeChunk;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The fluid in the visible pipes near the player, sloping from pipe to pipe the way it flows; and, for a player who holds a
 * pipe or the Cable Tool, the hidden pipes through the blocks they are in.
 */
public final class PipeRenderer {
	/** How far fluid is drawn, blocks. */
	private static final int NEAR = 48;
	/** How far hidden pipes are shown, blocks. */
	private static final int REVEAL = 24;
	private static final int REFRESH_TICKS = 4;
	private static final float LOW = 5.4f / 16;
	private static final float HIGH = 10.6f / 16;
	private static final int HIDDEN_COLOUR = 0x90A8B0BA;

	/** A pipe near the player: its look, and the pipes it is joined to by side ({@code null}: none, or a machine). */
	private record Near(Pipe pipe, @Nullable FluidShape look, int arms, @Nullable Pipe[] next) {
	}

	private static List<Near> visible = List.of();
	private static List<Near> hidden = List.of();
	private static int ticks;

	private PipeRenderer() {
	}

	/** Works out what to draw (a client tick). */
	static void tick(Minecraft client) {
		ClientLevel level = client.level;
		LocalPlayer player = client.player;
		if (level == null || player == null) {
			visible = List.of();
			hidden = List.of();
			return;
		}
		if (++ticks % REFRESH_TICKS == 0) {
			refresh(level, BlockPos.containing(player.getEyePosition()), shows(player.getMainHandItem()) || shows(player.getOffhandItem()));
		}
		visible.forEach(PipeRenderer::follow);
		hidden.forEach(PipeRenderer::follow);
	}

	private static boolean shows(ItemStack held) {
		return PipeBlock.isPipe(held) || held.is(NexTechContent.CABLE_TOOL);
	}

	private static void follow(Near near) {
		float real = (float) near.pipe.amount() / PipeGrid.CAPACITY;
		near.pipe.shown = near.pipe.shown < 0 ? real : near.pipe.shown + (real - near.pipe.shown) * 0.3f;
	}

	private static void refresh(ClientLevel level, BlockPos eye, boolean reveal) {
		Map<BlockPos, Pipe> pipes = new HashMap<>();
		int reach = (NEAR >> 4) + 1;
		for (int cx = (eye.getX() >> 4) - reach; cx <= (eye.getX() >> 4) + reach; cx++) {
			for (int cz = (eye.getZ() >> 4) - reach; cz <= (eye.getZ() >> 4) + reach; cz++) {
				LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
				PipeChunk here = chunk == null ? null : chunk.getAttached(PipeChunk.TYPE);
				if (here != null) {
					for (Pipe pipe : here.pipes(chunk.getPos())) {
						if (pipe.pos().closerThan(eye, NEAR + 1)) {
							pipes.put(pipe.pos(), pipe);
						}
					}
				}
			}
		}
		List<Near> open = new ArrayList<>();
		List<Near> covered = new ArrayList<>();
		for (Pipe pipe : pipes.values()) {
			BlockPos pos = pipe.pos();
			if (pipe.hidden() ? !reveal || !pos.closerThan(eye, REVEAL) : pipe.metal() || pipe.amount() == 0 && pipe.shown <= 0) {
				continue;
			}
			BlockState state = level.getBlockState(pos);
			Pipe[] next = new Pipe[6];
			int arms = 0;
			for (Direction side : Direction.values()) {
				BlockPos beside = pos.relative(side);
				next[side.ordinal()] = pipes.get(beside);
				boolean arm = state.getBlock() instanceof PipeBlock ? state.getValue(PipeBlock.SIDES.get(side))
						: next[side.ordinal()] != null || takes(level, beside, side.getOpposite());
				arms |= arm ? FluidShape.bit(side) : 0;
			}
			(pipe.hidden() ? covered : open).add(new Near(pipe, FluidShape.of(pipe.fluid(), level, pos), arms, next));
		}
		visible = open;
		hidden = covered;
	}

	private static boolean takes(ClientLevel level, BlockPos pos, Direction side) {
		Block block = level.getBlockState(pos).getBlock();
		return block instanceof TankBlock || block instanceof PumpBlock || block instanceof FluidMachineBlock || FluidStorage.SIDED.find(level, pos, side) != null;
	}

	/** @return how many hidden pipes are shown (tests) */
	public static int count() {
		return hidden.size();
	}

	/** @return how many pipes are drawn with fluid (tests) */
	public static int filled() {
		return (int) visible.stream().filter(n -> n.look != null && n.pipe.shown > 0).count();
	}

	/**
	 * Submits what to draw.
	 *
	 * @param pose   the pose at the camera
	 * @param camera the camera's position
	 * @param out    the collector
	 */
	public static void submit(PoseStack pose, Vec3 camera, SubmitNodeCollector out) {
		for (Near near : visible) {
			if (near.look != null && near.pipe.shown > 0.002f) {
				BlockPos pos = near.pipe.pos();
				pose.pushPose();
				pose.translate(pos.getX() - camera.x, pos.getY() - camera.y, pos.getZ() - camera.z);
				out.submitCustomGeometry(pose, FluidShape.layer(), (at, buffer) -> fluid(at, buffer, near));
				pose.popPose();
			}
		}
		List<Near> covered = hidden;
		if (!covered.isEmpty()) {
			out.submitCustomGeometry(pose, RenderType.textBackgroundSeeThrough(), (at, buffer) -> covered.forEach(n -> outline(at, buffer, n, camera)));
		}
	}

	private static float height(float level) {
		return LOW + (HIGH - LOW) * Math.clamp(level, 0, 1);
	}

	/** How full it is where two pipes meet. */
	private static float meet(Near near, Direction side) {
		Pipe next = near.next[side.ordinal()];
		return next == null ? near.pipe.shown : (near.pipe.shown + Math.max(0, next.shown < 0 ? near.pipe.shown : next.shown)) / 2;
	}

	private static void fluid(PoseStack.Pose at, com.mojang.blaze3d.vertex.VertexConsumer buffer, Near near) {
		float top = height(near.pipe.shown);
		int sides = FluidShape.ALL;
		for (Direction side : Direction.Plane.HORIZONTAL) {
			if ((near.arms & FluidShape.bit(side)) == 0) {
				continue;
			}
			sides &= ~FluidShape.bit(side);
			float end = height(meet(near, side));
			boolean low = side.getAxisDirection() == Direction.AxisDirection.NEGATIVE;
			int ends = FluidShape.bit(side) | FluidShape.bit(side.getOpposite());
			if (side.getAxis() == Direction.Axis.X) {
				float west = low ? end : top;
				float east = low ? top : end;
				near.look.box(at, buffer, new float[] {low ? 0 : HIGH, LOW, LOW, low ? LOW : 1, 0, HIGH}, west, east, east, west, FluidShape.ALL & ~ends);
			} else {
				float north = low ? end : top;
				float south = low ? top : end;
				near.look.box(at, buffer, new float[] {LOW, LOW, low ? 0 : HIGH, HIGH, 0, low ? LOW : 1}, north, north, south, south, FluidShape.ALL & ~ends);
			}
		}
		near.look.box(at, buffer, new float[] {LOW, LOW, LOW, HIGH, top, HIGH}, sides);
		int walls = FluidShape.ALL & ~FluidShape.bit(Direction.UP) & ~FluidShape.bit(Direction.DOWN);
		if ((near.arms & FluidShape.bit(Direction.DOWN)) != 0) {
			float half = (HIGH - LOW) / 2 * (float) Math.sqrt(Math.clamp(meet(near, Direction.DOWN), 0, 1));
			near.look.box(at, buffer, new float[] {0.5f - half, 0, 0.5f - half, 0.5f + half, LOW, 0.5f + half}, walls);
		}
		if ((near.arms & FluidShape.bit(Direction.UP)) != 0) {
			float half = (HIGH - LOW) / 2 * (float) Math.sqrt(Math.clamp(meet(near, Direction.UP), 0, 1));
			near.look.box(at, buffer, new float[] {0.5f - half, top, 0.5f - half, 0.5f + half, 1, 0.5f + half}, walls);
		}
	}

	/** A hidden pipe: a grey tube, and in it the colour of its fluid as thick as it is full. */
	private static void outline(PoseStack.Pose at, com.mojang.blaze3d.vertex.VertexConsumer buffer, Near near, Vec3 camera) {
		tube(at, buffer, near, camera, 2.5f / 16, HIDDEN_COLOUR);
		if (near.look != null && near.pipe.shown > 0) {
			tube(at, buffer, near, camera, 2f / 16 * (float) Math.sqrt(Math.min(1, near.pipe.shown)), 0xE0000000 | plain(near) & 0xFFFFFF);
		}
	}

	/** One colour for a fluid: lava has it in its picture, not in its tint. */
	private static int plain(Near near) {
		return FluidShape.plain(near.pipe.fluid());
	}

	private static void tube(PoseStack.Pose at, com.mojang.blaze3d.vertex.VertexConsumer buffer, Near near, Vec3 camera, float half, int colour) {
		float low = 0.5f - half;
		float high = 0.5f + half;
		CableRenderer.box(at, buffer, near.pipe.pos(), new float[] {low, low, low, high, high, high}, camera, colour);
		for (Direction side : Direction.values()) {
			if ((near.arms & FluidShape.bit(side)) != 0) {
				float[] arm = {low, low, low, high, high, high};
				int axis = side.getAxis().ordinal();
				boolean up = side.getAxisDirection() == Direction.AxisDirection.POSITIVE;
				arm[axis] = up ? high : 0;
				arm[axis + 3] = up ? 1 : low;
				CableRenderer.box(at, buffer, near.pipe.pos(), arm, camera, colour);
			}
		}
	}
}
