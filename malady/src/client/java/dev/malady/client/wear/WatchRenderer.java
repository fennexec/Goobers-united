package dev.malady.client.wear;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.body.Vitals;
import dev.malady.wear.SmartWatch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.network.chat.Component;

/** The smart watch: on its screen are the time and the pulse of whoever wears it, as long as it has energy. */
final class WatchRenderer implements WearRenderer {
	private static final float PIXEL = 0.27f;
	private static final float SMALL = 0.21f;

	@Override
	public void render(View view, PoseStack poses, SubmitNodeCollector collector, int light) {
		ItemOnBody.wrist(view, poses);
		ItemOnBody.draw(view, poses, collector, light);
		if (!SmartWatch.works(view.stack())) {
			return;
		}
		Vitals vitals = Vitals.of(view.player());
		Component pulse = Component.literal(String.valueOf(vitals.pulse()));
		int colour = switch (vitals.state()) {
			case STABLE -> 0xFF4BE07C;
			case WEAK -> 0xFFF2B33D;
			case CRITICAL -> 0xFFF2453D;
		};
		text(poses, collector, Component.literal(WearClient.time(view.player().level())), 2.5f, SMALL, 0xFFE6ECEF);
		text(poses, collector, pulse, 0, PIXEL, colour);
	}

	/** @param y of its upper edge, above the middle of the screen */
	private static void text(PoseStack poses, SubmitNodeCollector collector, Component text, float y, float pixel, int colour) {
		poses.pushPose();
		poses.translate(0, y / 16, 7.45f / 16);
		poses.scale(pixel / 16, -pixel / 16, pixel / 16);
		collector.submitText(poses, -Minecraft.getInstance().font.width(text) / 2f + 0.5f, 0, text.getVisualOrderText(), false, Font.DisplayMode.POLYGON_OFFSET,
				LightTexture.FULL_BRIGHT, colour, 0, 0);
		poses.popPose();
	}
}
