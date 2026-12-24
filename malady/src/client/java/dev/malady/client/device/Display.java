package dev.malady.client.device;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.malady.device.DeviceBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;

/** A shining screen on the front of a device, drawn on in pixels from its upper left corner. */
final class Display {
	private final PoseStack poses;
	private final SubmitNodeCollector collector;

	/**
	 * Leaves the pose stack one deeper, until {@link #close}.
	 *
	 * @param x     of the upper left corner in the model, the front to the south, as y and z
	 * @param pixel size of a pixel, in those of the model
	 */
	Display(PoseStack poses, SubmitNodeCollector collector, BlockState state, float x, float y, float z, float pixel) {
		this.poses = poses;
		this.collector = collector;
		poses.pushPose();
		poses.translate(0.5f, 0, 0.5f);
		poses.mulPose(Axis.YP.rotationDegrees(-state.getValue(DeviceBlock.FACING).toYRot()));
		poses.translate(x / 16 - 0.5f, y / 16, z / 16 - 0.5f);
		poses.scale(pixel / 16, -pixel / 16, pixel / 16);
	}

	void close() {
		poses.popPose();
	}

	static int width(Component text) {
		return Minecraft.getInstance().font.width(text);
	}

	void text(Component text, float x, float y, float size, int colour) {
		poses.pushPose();
		poses.translate(x, y, 0.2f);
		poses.scale(size, size, 1);
		collector.submitText(poses, 0, 0, text.getVisualOrderText(), false, Font.DisplayMode.POLYGON_OFFSET, LightTexture.FULL_BRIGHT, 0xFF000000 | colour, 0, 0);
		poses.popPose();
	}

	void text(String text, float x, float y, float size, int colour) {
		text(Component.literal(text), x, y, size, colour);
	}

	void fill(float x0, float y0, float x1, float y1, int argb) {
		strip(new float[] {x0, x1}, new float[] {(y0 + y1) / 2, (y0 + y1) / 2}, y1 - y0, argb);
	}

	/** A line through points, of some thickness. */
	void strip(float[] x, float[] y, float thick, int argb) {
		collector.submitCustomGeometry(poses, RenderType.textBackground(), (pose, buffer) -> {
			for (int i = 0; i + 1 < x.length; i++) {
				float dx = x[i + 1] - x[i];
				float dy = y[i + 1] - y[i];
				float length = Math.max(0.001f, Mth.sqrt(dx * dx + dy * dy));
				float across = -dy / length * thick / 2;
				float down = dx / length * thick / 2;
				buffer.addVertex(pose, x[i] - across, y[i] - down, 0.1f).setColor(argb).setLight(LightTexture.FULL_BRIGHT);
				buffer.addVertex(pose, x[i] + across, y[i] + down, 0.1f).setColor(argb).setLight(LightTexture.FULL_BRIGHT);
				buffer.addVertex(pose, x[i + 1] + across, y[i + 1] + down, 0.1f).setColor(argb).setLight(LightTexture.FULL_BRIGHT);
				buffer.addVertex(pose, x[i + 1] - across, y[i + 1] - down, 0.1f).setColor(argb).setLight(LightTexture.FULL_BRIGHT);
			}
		});
	}
}
