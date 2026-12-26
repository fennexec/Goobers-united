package dev.malady.client.hud;

import dev.malady.body.Body;
import dev.malady.body.BodyStat;
import dev.malady.injury.Trauma;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;

/** Red edges when hurt, dark ones without blood, and near blackness when unconscious. */
final class TraumaOverlay {
	private static final ResourceLocation VIGNETTE = ResourceLocation.withDefaultNamespace("textures/misc/vignette.png");

	private TraumaOverlay() {
	}

	static void render(GuiGraphics graphics, Minecraft client, Body body, long now, float partialTick) {
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		float time = now % 24000 + partialTick;
		float beat = 0.8f + 0.2f * Mth.sin(time * 0.25f);
		float red = Math.max(Mth.clamp((60 - body.get(BodyStat.VITALITY)) / 60, 0, 1), Trauma.pain(client.player) / 160) * beat;
		float dark = Mth.clamp((75 - body.get(BodyStat.BLOOD)) / 40, 0, 0.9f);
		if (red > 0.02f || dark > 0.02f) { // this pipeline takes light away
			graphics.blit(RenderPipelines.VIGNETTE, VIGNETTE, 0, 0, 0, 0, width, height, width, height, ARGB.colorFromFloat(1, dark, Math.max(dark, red), Math.max(dark, red)));
		}
		float pale = Mth.clamp(Trauma.injuries(client.player).bleedingInside() / 8, 0, 1) * Mth.clamp((97 - body.get(BodyStat.BLOOD)) / 15, 0, 1) * (0.75f + 0.25f * Mth.sin(time * 0.45f)); // with a fast pulse
		if (pale > 0.02f) {
			int colour = ARGB.color(Math.round(120 * pale), 0xD8DCE0);
			graphics.fillGradient(0, 0, width, height / 3, colour, 0x00D8DCE0);
			graphics.fillGradient(0, height * 2 / 3, width, height, 0x00D8DCE0, colour);
		}
		if (Trauma.collapsed(client.player)) {
			graphics.fill(0, 0, width, height, ARGB.color(Math.round(195 + 25 * Mth.sin(time * 0.08f)), 0x080000));
			graphics.drawCenteredString(client.font, Component.translatable("malady.collapse.title"), width / 2, height / 2 - 14, 0xFFE0D0D0);
			boolean bleeding = Trauma.injuries(client.player).bleeding() > 1;
			boolean alone = client.getConnection() == null || client.getConnection().getOnlinePlayers().size() < 2;
			String hint = bleeding ? "malady.collapse.bleeding" : alone ? "malady.collapse.alone" : "malady.collapse.hint";
			graphics.drawCenteredString(client.font, Component.translatable(hint), width / 2, height / 2 + 2, 0xFF9A8A8A);
		}
	}
}
