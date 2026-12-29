package dev.grimm.tides.frame;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;

import java.util.function.Consumer;

/** A crafted Frame: not unique, made for one class, and carrying one effect. */
public class EffectFrameItem extends Item {

	private final FrameEffect effect;

	public EffectFrameItem(Properties properties, FrameEffect effect) {
		super(properties.stacksTo(1).rarity(Rarity.RARE));
		this.effect = effect;
	}

	public FrameEffect effect() {
		return effect;
	}

	@Override
	@SuppressWarnings("deprecation")
	public void appendHoverText(ItemStack stack, TooltipContext context, java.util.List<Component> builder, TooltipFlag flag) {
		builder.add(Component.translatable("tooltip.tides.frame." + effect.id()));
		builder.add(Component.translatable("tooltip.tides.frame.only_for",
				Component.translatable("patron.tides." + effect.patron())).withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
	}
}
