package dev.grimm.tides.patron;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

import java.util.function.Consumer;

/** A drinkable elixir; what it does is in {@link Elixirs}. */
public class ElixirItem extends Item {

	private final Elixirs.Kind kind;

	public ElixirItem(Properties properties, Elixirs.Kind kind) {
		super(properties);
		this.kind = kind;
	}

	@Override
	public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
		if (entity instanceof ServerPlayer player) {
			Elixirs.drink(player, kind);
		}
		return super.finishUsingItem(stack, level, entity);
	}

	@Override
	@SuppressWarnings("deprecation")
	public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
			Consumer<Component> lines, TooltipFlag flag) {
		lines.accept(Component.translatable("tooltip.tides.elixir." + kind.name().toLowerCase())
				.withStyle(net.minecraft.ChatFormatting.GRAY));
	}
}
