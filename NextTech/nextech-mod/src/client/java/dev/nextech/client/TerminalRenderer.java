package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.nextech.mod.content.network.TerminalBlock;
import dev.nextech.mod.content.network.TerminalBlockEntity;
import dev.nextech.mod.device.DeviceMounting;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** What a powered terminal's screen shows: its console, the last things it was asked and heard. */
final class TerminalRenderer implements BlockEntityRenderer<TerminalBlockEntity, TerminalRenderer.State> {
	private static final int W = 150;
	private static final int H = 105;

	/** What to draw. */
	static final class State extends BlockEntityRenderState {
		private boolean online;
		private boolean lit;
		private boolean wall;
		private boolean cursor;
		private Direction facing = Direction.NORTH;
		private List<String> console = List.of();
	}

	TerminalRenderer(BlockEntityRendererProvider.Context context) {
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public int getViewDistance() {
		return ScreenCanvas.VIEW_DISTANCE;
	}

	@Override
	public void extractRenderState(TerminalBlockEntity terminal, State state, float partial, Vec3 camera,
			ModelFeatureRenderer.@Nullable CrumblingOverlay breaking) {
		BlockEntityRenderer.super.extractRenderState(terminal, state, partial, camera, breaking);
		var block = terminal.getBlockState();
		state.online = block.getValue(TerminalBlock.ONLINE);
		state.lit = block.getValue(TerminalBlock.LIT);
		state.wall = block.getValue(DeviceMounting.FLOOR_OR_WALL) == AttachFace.WALL;
		state.facing = block.getValue(DeviceMounting.FACING);
		state.cursor = terminal.getLevel() != null && terminal.getLevel().getGameTime() / 10 % 2 == 0;
		state.console = terminal.console();
	}

	@Override
	public void submit(State state, PoseStack pose, SubmitNodeCollector out, CameraRenderState camera) {
		if (!state.online) {
			return;
		}
		pose.pushPose();
		ScreenCanvas.face(pose, state.facing);
		// the glass: design/blockbench/generate_mounted_devices.py (SCREEN_AREA, housing front; wall_offset)
		float up = state.wall ? 2 : 0;
		ScreenCanvas c = ScreenCanvas.on(pose, out, 3, 13, 4 + up, 11 + up, (state.wall ? 13 : 8) - 0.05f, W, H);
		c.fill(0, 0, W, H, 0, 0xFF0B1F28);
		c.fill(0, 0, W, 12, 1, 0xFF1D6E8C);
		c.text("NexTech Terminal", 4, 2, 2, 0xFFE2F6FF);
		float y = 15;
		for (String line : state.console) {
			int color = switch (line.charAt(0)) {
				case 'g' -> LaptopScreen.GREEN;
				case 'r' -> LaptopScreen.RED;
				case 'a' -> LaptopScreen.AMBER;
				default -> LaptopScreen.TEXT;
			};
			c.text(c.font().plainSubstrByWidth(line.substring(1), W - 8), 4, y, 1, color);
			y += 9.5f;
		}
		c.text(state.cursor ? "> _" : ">", 4, y, 1, LaptopScreen.CYAN);
		if (state.lit) {
			c.fill(0, H - 4, W, H, 2, LaptopScreen.AMBER);
		}
		pose.popPose();
	}
}
