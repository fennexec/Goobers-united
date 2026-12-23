package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.nextech.mod.content.network.LaptopBlock;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.laptop.LaptopApps;
import dev.nextech.mod.laptop.desktop.WindowManager;
import dev.nextech.mod.sync.LaptopScreenPayload;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The laptop's lid, which swings open and shut, and what it shows when open: the desktop as it was left. The player who left it sees the
 * picture of their own last frame ({@link LaptopScreens}); everyone else, and that player after
 * joining again, sees the same windows drawn from the layout the server sends, without their content.
 */
final class LaptopRenderer implements BlockEntityRenderer<LaptopBlockEntity, LaptopRenderer.State> {
	/** The desktop's size: the laptop screen without its bezel. */
	private static final int W = LaptopScreen.W - 8;
	private static final int H = LaptopScreen.H - 8;
	private static final int BAR_Y = H - LaptopScreen.TASKBAR;
	/** Windows drawn (the topmost ones; more would only hide each other). */
	private static final int MAX_WINDOWS = 4;

	/** What to draw. */
	static final class State extends BlockEntityRenderState {
		private boolean on;
		private boolean near;
		private float lid;
		private String desk = "";
		private String clock = "";
		private LaptopScreens.@Nullable Picture picture;
	}

	LaptopRenderer(BlockEntityRendererProvider.Context context) {
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public int getViewDistance() {
		return MovingParts.VIEW_DISTANCE;
	}

	@Override
	public void extractRenderState(LaptopBlockEntity laptop, State state, float partial, Vec3 camera,
			ModelFeatureRenderer.@Nullable CrumblingOverlay breaking) {
		BlockEntityRenderer.super.extractRenderState(laptop, state, partial, camera, breaking);
		state.on = laptop.getBlockState().getValue(LaptopBlock.ON);
		state.lid = Reach.advance(laptop, laptop.swing(), partial);
		state.near = laptop.getBlockPos().getCenter().closerThan(camera, ScreenCanvas.VIEW_DISTANCE);
		state.desk = laptop.desk();
		state.clock = laptop.getLevel() == null ? "" : LaptopScreen.clock(laptop.getLevel().getDayTime());
		state.picture = state.on ? LaptopScreens.picture(laptop) : null;
	}

	@Override
	public void submit(State state, PoseStack pose, SubmitNodeCollector out, CameraRenderState camera) {
		pose.pushPose();
		MovingParts.turn(pose, state.blockState, state.lid);
		MovingParts.draw(MovingParts.LID, pose, out, state.lightCoords);
		if (!state.on || state.lid < 0.1f) { // the screen lights up once the lid leaves the keyboard
			pose.popPose();
			return;
		}
		MovingParts.glow(MovingParts.LID_SCREEN, pose, out);
		if (!state.near) {
			pose.popPose();
			return;
		}
		ScreenCanvas c = ScreenCanvas.on(pose, out, 2.5f, 13.5f, 3, 9.5f, 10.93f, W, H);
		if (state.picture != null) {
			c.image(state.picture.texture(), 0, 0, W, H, 0, 0, 0, 1, 1);
			int x = state.picture.clockX();
			c.fill(x - 1, BAR_Y + 4, x + c.font().width("00:00") + 1, BAR_Y + 14, 1, LaptopScreen.BAR);
			c.text(state.clock, x, BAR_Y + 5, 2, LaptopScreen.TEXT);
		} else {
			desktop(c, state);
		}
		pose.popPose();
	}

	private static void desktop(ScreenCanvas c, State state) {
		List<DesktopEntry> entries = LaptopScreen.entries(LaptopApps.all().stream()
				.map(a -> new LaptopScreenPayload.App(a.id(), a.title(), a.icon())).toList());
		c.gradient(0, 0, W, BAR_Y, 0, LaptopScreen.DESK_TOP, LaptopScreen.DESK_BOTTOM);
		List<WindowManager.Window> all = WindowManager.parse(state.desk);
		List<WindowManager.Window> shown = all.stream().filter(w -> w.state() == WindowManager.State.NORMAL).toList();
		if (shown.isEmpty()) {
			int rows = Math.max(1, (BAR_Y - 8) / 36);
			for (int i = 0; i < entries.size(); i++) {
				float x = 6 + (i / rows) * 56;
				float y = 6 + (i % rows) * 36;
				DesktopEntry e = entries.get(i);
				c.icon(e, x + 18, y + 3, 16, 1);
				c.text(e.title(), x + 26 - c.font().width(e.title()) / 2f, y + 22, 1, LaptopScreen.TEXT);
			}
		}
		int layer = 1;
		for (int i = Math.max(0, shown.size() - MAX_WINDOWS); i < shown.size(); i++) {
			window(c, shown.get(i), entries, i == shown.size() - 1, layer);
			layer += 3;
		}
		c.fill(0, BAR_Y, W, H, 1, LaptopScreen.BAR);
		c.fill(4, BAR_Y + 4, 14, BAR_Y + 14, 2, LaptopScreen.BORDER_ON);
		float x = 22;
		for (DesktopEntry e : entries) {
			c.icon(e, x + 1, BAR_Y + 1, 16, 2);
			if (all.stream().anyMatch(w -> w.app().equals(e.id()))) {
				c.fill(x + 3, H - 2, x + 15, H - 1, 3, LaptopScreen.GREEN);
			}
			x += 19;
		}
		c.text(state.clock, W - 4 - c.font().width(state.clock), BAR_Y + 5, 2, LaptopScreen.TEXT);
	}

	private static void window(ScreenCanvas c, WindowManager.Window w, List<DesktopEntry> entries, boolean active, int layer) {
		float x0 = w.slot() * LaptopScreen.STEP_X;
		float y0 = w.slot() * LaptopScreen.STEP_Y;
		float x1 = x0 + W - (WindowManager.SLOTS - 1) * LaptopScreen.STEP_X;
		float y1 = y0 + BAR_Y - (WindowManager.SLOTS - 1) * LaptopScreen.STEP_Y;
		c.fill(x0, y0, x1, y1, layer, active ? LaptopScreen.BORDER_ON : LaptopScreen.BORDER_OFF);
		c.fill(x0 + 1, y0 + LaptopScreen.TITLE, x1 - 1, y1 - 1, layer + 1, active ? LaptopScreen.WINDOW : LaptopScreen.WINDOW_IDLE);
		c.fill(x0 + 1, y0 + 1, x1 - 1, y0 + LaptopScreen.TITLE, layer + 1, active ? LaptopScreen.TITLE_ON : LaptopScreen.TITLE_OFF);
		String title = w.app();
		for (DesktopEntry e : entries) {
			if (e.id().equals(w.app())) {
				title = e.title();
				c.icon(e, x0 + 3, y0 + 2, 10, layer + 2);
			}
		}
		c.text(title, x0 + 16, y0 + 3, layer + 2, active ? LaptopScreen.TEXT : LaptopScreen.DIM);
		if (active) { // content is private: lines in place of text
			for (int i = 0; i < 7; i++) {
				float y = y0 + LaptopScreen.TITLE + 10 + i * 18;
				c.fill(x0 + 10, y, x0 + 60 + (i * 37) % 50, y + 5, layer + 2, 0xFF2E5A4A);
				c.fill(x0 + 130, y, x0 + 230 + (i * 61) % 120, y + 5, layer + 2, 0xFF24302A);
			}
		}
	}
}
