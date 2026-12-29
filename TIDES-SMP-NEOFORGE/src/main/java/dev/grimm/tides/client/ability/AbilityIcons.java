package dev.grimm.tides.client.ability;

import dev.grimm.tides.ability.AbilityRegistry;
import dev.grimm.tides.client.Gui;
import dev.grimm.tides.content.TidesContent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * The picture of an ability: {@code textures/gui/sprites/hud/ability/<patron>_<passive|skill|ultimate>.png}
 * in the patron's namespace, 32 by 32. An ability without one is shown by its Glyph.
 */
public final class AbilityIcons {

	private static final Map<ResourceLocation, Boolean> PRESENT = new HashMap<>();

	private AbilityIcons() {}

	public static ResourceLocation texture(AbilityRegistry.Entry ability) {
		String slot = switch (ability.slot()) {
			case PASSIVE -> "passive";
			case UTILITY -> "skill";
			case ACTIVE -> "ultimate";
		};
		ResourceLocation patron = ability.patron().id();
		return patron.withPath("textures/gui/sprites/hud/ability/" + patron.getPath() + "_" + slot + ".png");
	}

	/** The icon in a {@code size} by {@code size} box, tinted ARGB. */
	public static void draw(GuiGraphics graphics, AbilityRegistry.Entry ability, int x, int y, int size, int argb) {
		ResourceLocation texture = texture(ability);
		boolean present = PRESENT.computeIfAbsent(texture,
				id -> Minecraft.getInstance().getResourceManager().getResource(id).isPresent());
		if (present) {
			Gui.image(graphics, texture, x, y, size, size, 32, 32, argb);
			return;
		}
		ItemStack glyph = glyph(ability.id());
		if (!glyph.isEmpty()) {
			var pose = graphics.pose();
			pose.pushPose();
			pose.translate(x, y, 0);
			pose.scale(size / 16F, size / 16F, 1);
			graphics.renderItem(glyph, 0, 0);
			pose.popPose();
		}
	}

	/** The Glyph that teaches an ability, wherever it was registered. */
	public static ItemStack glyph(ResourceLocation ability) {
		var own = TidesContent.GLYPHS.get(ability);
		if (own != null) {
			return new ItemStack(own.get());
		}
		return net.minecraft.core.registries.BuiltInRegistries.ITEM.stream()
				.filter(item -> item instanceof dev.grimm.tides.ability.GlyphItem glyph && glyph.ability().equals(ability))
				.findFirst().map(ItemStack::new).orElse(ItemStack.EMPTY);
	}

	/** Forget which icons exist, after the resource packs change. */
	public static void reload() {
		PRESENT.clear();
	}
}
