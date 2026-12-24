package dev.malady.client.hud;

import dev.malady.food.Nutrition;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/** What a food is good for, in its tooltip. */
public final class NutritionTooltip {
	private NutritionTooltip() {
	}

	public static void add(ItemStack stack, Item.TooltipContext context, TooltipFlag flag, List<Component> lines) {
		Minecraft client = Minecraft.getInstance();
		if (client.level == null) {
			return;
		}
		Nutrition.of(stack, client.level.registryAccess()).ifPresent(nutrition -> {
			line(lines, "energy", nutrition.energy(), 10, ChatFormatting.GOLD);
			line(lines, "water", nutrition.water(), 10, ChatFormatting.BLUE);
			line(lines, "protein", nutrition.protein(), 8, ChatFormatting.RED);
			line(lines, "vitamins", nutrition.vitamins(), 8, ChatFormatting.GREEN);
			line(lines, "carbohydrates", nutrition.carbohydrates(), 8, ChatFormatting.YELLOW);
			if (nutrition.risk() > 0) {
				lines.add(Component.translatable("malady.nutrition.risk").withStyle(ChatFormatting.DARK_GREEN));
			}
		});
	}

	/** One to four plus signs. */
	private static void line(List<Component> lines, String what, float amount, float step, ChatFormatting colour) {
		if (amount > 0) {
			MutableComponent name = Component.translatable("malady.nutrition." + what).withStyle(ChatFormatting.GRAY);
			lines.add(name.append(Component.literal(" " + "+".repeat(Math.clamp((int) Math.ceil(amount / step), 1, 4))).withStyle(colour)));
		}
	}
}
