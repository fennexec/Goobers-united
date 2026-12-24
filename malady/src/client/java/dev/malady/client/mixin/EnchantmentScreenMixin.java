package dev.malady.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.malady.enchanting.EnchantingCost;
import dev.malady.enchanting.EnchantingProgress;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.EnchantmentScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

/** Shows what an enchantment costs now, and how far the table is. */
@Mixin(EnchantmentScreen.class)
abstract class EnchantmentScreenMixin extends AbstractContainerScreen<EnchantmentMenu> {
	private EnchantmentScreenMixin(EnchantmentMenu menu, Inventory inventory, Component title) {
		super(menu, inventory, title);
	}

	/** An offer is greyed out if the materials are missing. */
	@ModifyExpressionValue(method = "renderBg", at = @At(value = "FIELD", target = "Lnet/minecraft/client/player/LocalPlayer;experienceLevel:I"))
	private int malady$canPay(int level, @Local(ordinal = 5) int offer) {
		return EnchantingCost.of(offer).canPay(minecraft.player, menu.getGoldCount()) ? Integer.MAX_VALUE : -1;
	}

	@Inject(method = "renderBg", at = @At("TAIL"))
	private void malady$progress(GuiGraphics graphics, float delta, int mouseX, int mouseY, CallbackInfo info) {
		EnchantingProgress progress = (EnchantingProgress) menu;
		if (progress.malady$offer() >= 0) {
			int x = leftPos + 61;
			int y = topPos + 14 + 19 * progress.malady$offer() + 16;
			graphics.fill(x, y, x + 106, y + 2, 0xFF1E1426);
			graphics.fill(x, y, x + 106 * progress.malady$percent() / 100, y + 2, 0xFFC77DFF);
		}
	}

	@ModifyArg(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/GuiGraphics;setComponentTooltipForNextFrame(Lnet/minecraft/client/gui/Font;Ljava/util/List;II)V"))
	private List<Component> malady$costTooltip(List<Component> vanilla, @Local(ordinal = 3) int offer) {
		Player player = minecraft.player;
		if (player.hasInfiniteMaterials()) {
			return vanilla;
		}
		List<Component> lines = new ArrayList<>();
		lines.add(vanilla.getFirst());
		lines.add(CommonComponents.EMPTY);
		EnchantingProgress progress = (EnchantingProgress) menu;
		if (progress.malady$offer() == offer) {
			lines.add(Component.translatable("container.malady.enchant.working", progress.malady$percent()).withStyle(ChatFormatting.LIGHT_PURPLE));
			return lines;
		}
		EnchantingCost cost = EnchantingCost.of(offer);
		malady$line(lines, "lapis", cost.lapis(), menu.getGoldCount() >= cost.lapis());
		malady$line(lines, "amethyst", cost.amethyst(), EnchantingCost.has(player, Items.AMETHYST_SHARD, cost.amethyst()));
		malady$line(lines, "diamond", cost.diamonds(), EnchantingCost.has(player, Items.DIAMOND, cost.diamonds()));
		lines.add(Component.translatable("container.malady.enchant.time", cost.ticks() / 20).withStyle(ChatFormatting.GRAY));
		return lines;
	}

	@Unique
	private static void malady$line(List<Component> lines, String what, int count, boolean enough) {
		if (count > 0) {
			lines.add(Component.translatable("container.malady.enchant." + what, count).withStyle(enough ? ChatFormatting.GRAY : ChatFormatting.RED));
		}
	}
}
