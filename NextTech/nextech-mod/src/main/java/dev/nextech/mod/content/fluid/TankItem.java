package dev.nextech.mod.content.fluid;

import dev.nextech.mod.fluid.FluidData;
import dev.nextech.mod.fluid.TankBanks;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.block.Block;

import java.util.function.Consumer;

/** A tank as an item: it keeps its fluid and says so. */
final class TankItem extends BlockItem {
	TankItem(Block block, Properties properties) {
		super(block, properties);
	}

	@Override
	@Deprecated // vanilla's marking; there is no other hook for an item's own lines
	public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> lines, TooltipFlag flag) {
		FluidContents contents = stack.get(FluidContent.CONTENTS);
		if (contents != null) {
			lines.accept(Component.literal(FluidData.text(contents.fluid(), contents.amount(), TankBanks.CAPACITY)).withStyle(ChatFormatting.GRAY));
		}
	}
}
