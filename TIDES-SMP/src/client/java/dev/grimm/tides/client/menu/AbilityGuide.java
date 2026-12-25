package dev.grimm.tides.client.menu;

import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.patron.TotemItem;
import net.minecraft.ChatFormatting;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * The menu's explanation of what each stage of a Totem gives. The words are in the language file
 * under {@code guide.<namespace>.<patron>.<stage>}; the timers are the server's.
 */
public final class AbilityGuide {

	/** Replaced by the server's values on joining. */
	private static TidesConfig.Abilities numbers = new TidesConfig.Abilities();

	private AbilityGuide() {}

	public static void numbers(TidesConfig.Abilities sent) {
		numbers = sent;
	}

	/**
	 * The tooltip for stage 1 to 4 of this Totem, or null for a patron with nothing written.
	 * {@code reached} is the stage the Totem is at.
	 */
	static List<Component> lines(TotemItem totem, int stage, int reached) {
		String patron = totem.patron().id().getPath();
		String key = "guide." + totem.patron().id().getNamespace() + "." + patron + "." + stage;
		if (!Language.getInstance().has(key)) {
			return null;
		}
		List<Component> lines = new ArrayList<>();
		lines.add(Component.translatable(key + ".title").withStyle(ChatFormatting.GOLD));
		lines.add(Component.translatable(key, (Object[]) timers(patron, stage)).withStyle(ChatFormatting.GRAY));
		for (String extra : new String[] {"charged", "primed"}) {
			if (Language.getInstance().has(key + "." + extra)) {
				lines.add(Component.translatable(key + "." + extra).withStyle(ChatFormatting.AQUA));
			}
		}
		lines.add(reached >= stage
				? Component.translatable("screen.tides.medal.reached").withStyle(ChatFormatting.GREEN)
				: Component.translatable("guide.tides.unlock." + stage).withStyle(ChatFormatting.RED));
		return lines;
	}

	/** The times the text of this stage quotes, in the order it quotes them. */
	private static String[] timers(String patron, int stage) {
		int[] seconds = new int[0];
		String[] texts = new String[seconds.length];
		for (int i = 0; i < seconds.length; i++) {
			int s = seconds[i];
			texts[i] = s >= 120 && s % 60 == 0 ? s / 60 + " min" : s + "s";
		}
		return texts;
	}
}
