package dev.malady.client.hud;

import dev.malady.body.Bodies;
import dev.malady.body.Body;
import dev.malady.body.BodyStat;
import dev.malady.client.climate.ClimateClient;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Small icons, only for what is wrong: needs at the right edge, injuries at the left. A new or worse one shows its name for a while.
 * The worse it is, the redder its background.
 */
public final class ConditionHud {
	private static final int MILD = 0xC0807C78;
	private static final int WORST = 0xF0D01010;
	private static final int NAME_TICKS = 80;
	private static final Map<ResourceLocation, Seen> SEEN = new HashMap<>();

	private record Seen(int severity, long namedUntil) {
	}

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
		List<Icon> icons = Icon.of(client.player);
		SEEN.keySet().removeIf(id -> icons.stream().noneMatch(icon -> icon.id().equals(id)));
		for (Icon icon : icons) {
			Seen seen = SEEN.get(icon.id());
			if (seen == null || seen.severity != icon.severity()) {
				seen = new Seen(icon.severity(), seen == null || icon.severity() > seen.severity ? now + NAME_TICKS : seen.namedUntil);
				SEEN.put(icon.id(), seen);
			}
			int x = icon.injury() ? 4 : graphics.guiWidth() - 24;
			int y = icon.injury() ? left : right;
			graphics.fill(x, y, x + 20, y + 20, 0xC0101010);
			graphics.fill(x + 1, y + 1, x + 19, y + 19, ARGB.lerp(icon.intensity(), MILD, WORST));
			graphics.blitSprite(RenderPipelines.GUI_TEXTURED, icon.sprite(), x + 2, y + 2, 16, 16);
			if (now < seen.namedUntil && seen.namedUntil - now <= NAME_TICKS) { // the second part: another world has another time
				graphics.drawString(client.font, icon.name(), icon.injury() ? x + 24 : x - 4 - client.font.width(icon.name()), y + 6, 0xFFFFFFFF);
			}
			if (icon.injury()) {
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
