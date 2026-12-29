package dev.grimm.tides.client.menu;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;

/**
 * How the abilities menu looks for one patron: {@code assets/<namespace>/patron_themes/<patron>.json}.
 * Colours are written {@code #RRGGBB}.
 */
public record PatronTheme(int accent, int glow, ResourceLocation backdrop, ResourceLocation seal) {

	/** Declared before the codec that reads it. */
	private static final Codec<Integer> COLOR = Codec.STRING.comapFlatMap(text -> text.matches("#[0-9a-fA-F]{6}")
			? DataResult.success(Integer.parseInt(text.substring(1), 16))
			: DataResult.error(() -> "Colours are written #RRGGBB, not " + text),
			color -> String.format("#%06X", color));

	static final Codec<PatronTheme> CODEC = RecordCodecBuilder.create(i -> i.group(
			COLOR.fieldOf("accent").forGetter(PatronTheme::accent),
			COLOR.fieldOf("glow").forGetter(PatronTheme::glow),
			ResourceLocation.CODEC.fieldOf("backdrop").forGetter(PatronTheme::backdrop),
			ResourceLocation.CODEC.fieldOf("seal").forGetter(PatronTheme::seal)
	).apply(i, PatronTheme::new));
}
