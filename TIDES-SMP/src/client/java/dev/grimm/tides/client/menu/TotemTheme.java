package dev.grimm.tides.client.menu;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;

/**
 * How the Totem menu looks for one patron: {@code assets/<namespace>/totem_themes/<patron>.json}.
 * Colours are written {@code #RRGGBB}.
 */
public record TotemTheme(int accent, int glow, Identifier backdrop, Identifier seal) {

	/** Declared before the codec that reads it. */
	private static final Codec<Integer> COLOR = Codec.STRING.comapFlatMap(text -> text.matches("#[0-9a-fA-F]{6}")
			? DataResult.success(Integer.parseInt(text.substring(1), 16))
			: DataResult.error(() -> "Colours are written #RRGGBB, not " + text),
			color -> String.format("#%06X", color));

	static final Codec<TotemTheme> CODEC = RecordCodecBuilder.create(i -> i.group(
			COLOR.fieldOf("accent").forGetter(TotemTheme::accent),
			COLOR.fieldOf("glow").forGetter(TotemTheme::glow),
			Identifier.CODEC.fieldOf("backdrop").forGetter(TotemTheme::backdrop),
			Identifier.CODEC.fieldOf("seal").forGetter(TotemTheme::seal)
	).apply(i, TotemTheme::new));
}
