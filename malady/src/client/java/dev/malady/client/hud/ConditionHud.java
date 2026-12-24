package dev.malady.client.hud;

import dev.malady.Malady;
import dev.malady.body.Bodies;
import dev.malady.body.Body;
import dev.malady.body.BodyStat;
import dev.malady.client.climate.ClimateClient;
import dev.malady.injury.Trauma;
import dev.malady.needs.Condition;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;

/**
 * Small icons, only for what is wrong: needs at the right edge, injuries at the left. A new or worse one shows its name for a while.
 * The worse it is, the redder its background.
 */
public final class ConditionHud {
	private static final int MILD = 0xC0807C78;
	private static final int WORST = 0xF0D01010;
	private static final int NAME_TICKS = 80;
	private static final int[] severities = new int[Condition.values().length];
	private static final long[] namedUntil = new long[Condition.values().length];

	private ConditionHud() {
	}

	public static void render(GuiGraphics graphics, DeltaTracker delta) {
		Minecraft client = Minecraft.getInstance();
		if (client.player == null || client.options.hideGui || client.player.getAbilities().invulnerable) {
			return;
		}
		Body body = Bodies.get(client.player);
		long now = client.level.getGameTime();
		drowse(graphics, body.get(BodyStat.FATIGUE), now + delta.getGameTimeDeltaPartialTick(false));

		ClimateClient.overlay(graphics, body, now % 24000 + delta.getGameTimeDeltaPartialTick(false));
		TraumaOverlay.render(graphics, client, body, now, delta.getGameTimeDeltaPartialTick(false));

		int right = graphics.guiHeight() / 4;
		int left = right;
		for (Condition condition : Condition.values()) {
			int i = condition.ordinal();
			int severity = condition.severity(body, Trauma.injuries(client.player));
			if (severity > severities[i]) {
				namedUntil[i] = now + NAME_TICKS;
			}
			severities[i] = severity;
			if (severity == 0) {
				continue;
			}
			int x = condition.injury() ? 4 : graphics.guiWidth() - 24;
			int y = condition.injury() ? left : right;
			graphics.fill(x, y, x + 20, y + 20, 0xC0101010);
			graphics.fill(x + 1, y + 1, x + 19, y + 19, ARGB.lerp(condition.intensity(body, Trauma.injuries(client.player)), MILD, WORST));
			graphics.blitSprite(RenderPipelines.GUI_TEXTURED, Malady.id("condition/" + condition.id()), x + 2, y + 2, 16, 16);
			if (now < namedUntil[i] && namedUntil[i] - now <= NAME_TICKS) { // the second part: another world has another time
				Component name = Component.translatable("malady.condition." + condition.id() + "." + severity);
				graphics.drawString(client.font, name, condition.injury() ? x + 24 : x - 4 - client.font.width(name), y + 6, 0xFFFFFFFF);
			}
			if (condition.injury()) {
				left += 22;
			} else {
				right += 22;
			}
		}
	}

	/** Eyes that fall shut for a moment when very tired. */
	private static void drowse(GuiGraphics graphics, float fatigue, float time) {
		if (fatigue <= 85) {
			return;
		}
		float period = Mth.lerp((fatigue - 85) / 15, 400, 120);
		float inBlink = time % period / 24;
		if (inBlink < 1) {
			float shut = Mth.sin(inBlink * Mth.PI) * Mth.lerp((fatigue - 85) / 15, 0.5f, 0.95f);
			graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), ARGB.color(Math.round(255 * shut), 0));
		}
	}
}
