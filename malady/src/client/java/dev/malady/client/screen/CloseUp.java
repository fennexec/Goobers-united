package dev.malady.client.screen;

import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import dev.malady.climate.Climate;
import dev.malady.client.minigame.Minigame;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Trauma;
import dev.malady.treatment.Treatment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** What all work at a wound from near has in common: the cloth below and one's own hands. */
final class CloseUp {
	private CloseUp() {
	}

	/** How much the hands shake, 0 to 1: from pain, a hurt arm, tiredness and cold. */
	static float tremor(boolean rightWorks) {
		var player = Minecraft.getInstance().player;
		var body = Bodies.get(player);
		BodyPart hand = rightWorks ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM;
		float pain = Math.max(0, Trauma.pain(player) - 25) / 75;
		float tired = Math.max(0, body.get(BodyStat.FATIGUE) - 70) / 30;
		return Mth.clamp(0.6f * pain + 0.5f * Trauma.injuries(player).impairment(hand) + 0.4f * tired + 0.8f * Climate.chill(body), 0, 1);
	}

	/** A cloth under the limb. */
	static void table(GuiGraphics graphics) {
		graphics.fill(0, 0, Minigame.WIDTH, Minigame.HEIGHT, 0xFF2F3A3C);
		for (int px = 0; px < Minigame.WIDTH; px += 20) {
			graphics.fill(px, 0, px + 1, Minigame.HEIGHT, 0xFF38464A);
		}
		for (int py = 10; py < Minigame.HEIGHT; py += 20) {
			graphics.fill(0, py, Minigame.WIDTH, py + 1, 0xFF38464A);
		}
	}

	/** An arm of one's own, its fingertips at a place, coming from a direction in degrees; 0 is straight from below. */
	static void arm(GuiGraphics graphics, BodyPart arm, double x, double y, float angle) {
		var player = Minecraft.getInstance().player;
		boolean slim = SkinArt.slim(player);
		SkinArt.Region front = SkinArt.front(arm, slim);
		SkinArt.Region sleeve = SkinArt.clothes(arm, slim);
		ResourceLocation texture = SkinArt.texture(player);
		int wide = 11 * front.width();
		graphics.pose().pushMatrix();
		graphics.pose().translate((float) x, (float) y);
		graphics.pose().rotate((float) Math.toRadians(angle + 180)); // the hand is the lower end of the skin
		graphics.fill(-wide / 2 - 1, -133, wide / 2 + 1, 1, 0x60000000);
		SkinArt.draw(graphics, texture, -wide / 2, -132, wide, 132, front);
		SkinArt.draw(graphics, texture, -wide / 2, -132, wide, 132, sleeve);
		graphics.fillGradient(-wide / 2, -132, wide / 2, 0, 0x50000000, 0x00000000);
		graphics.pose().popMatrix();
	}

	/** Where a hand is, seen from what it works with. */
	static double[] grip(Treatment treatment) {
		return switch (treatment) {
			case STITCH, SEW, CLOSE -> new double[] {13, 14};
			case EXTRACT -> new double[] {27, 28};
			case OPEN -> new double[] {20, 22};
			case CLAMP -> new double[] {24, 24};
			case BANDAGE, RAG, SPLINT -> new double[] {12, 5};
			default -> new double[] {6, 4};
		};
	}

	/** How it went, across the lower end. */
	static void result(GuiGraphics graphics, float well) {
		String word = well >= 0.8f ? "good" : well >= 0.45f ? "fair" : "poor";
		int colour = well >= 0.8f ? 0xFFA8E090 : well >= 0.45f ? 0xFFF0DC90 : 0xFFF09070;
		int y = Minigame.HEIGHT - 12;
		graphics.fill(0, y - 12, Minigame.WIDTH, y + 12, 0xC0101010);
		graphics.drawCenteredString(Minecraft.getInstance().font, Component.translatable("malady.game.result." + word), Minigame.WIDTH / 2, y - 4, colour);
	}
}
