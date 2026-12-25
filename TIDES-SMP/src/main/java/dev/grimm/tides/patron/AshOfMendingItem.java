package dev.grimm.tides.patron;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.function.Consumer;

/** Heals one wound when used on the Totem Shrine that holds your Totem. See {@code ShrineBlock}. */
public class AshOfMendingItem extends Item {

	public AshOfMendingItem(Properties properties) {
		super(properties);
	}

	@Override
	@SuppressWarnings("deprecation")
	public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
			Consumer<Component> lines, TooltipFlag flag) {
		lines.accept(Component.translatable("tooltip.tides.ash_of_mending").withStyle(ChatFormatting.GRAY));
	}
}
