package dev.malady.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.malady.enchanting.AnvilLapisCost;
import dev.malady.enchanting.EnchantingCost;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Anvils take lapis from the inventory instead of levels. Renaming is free, and so are repairs with material, which cost the material. */
@Mixin(AnvilMenu.class)
abstract class AnvilMenuMixin implements AnvilLapisCost {
	@Shadow
	@Final
	private DataSlot cost;
	@Shadow
	private int repairItemCountCost;
	@Shadow
	private boolean onlyRenaming;

	@Override
	public int malady$lapisCost() {
		return onlyRenaming || repairItemCountCost > 0 ? 0 : cost.get();
	}

	@Inject(method = "mayPickup", at = @At("HEAD"), cancellable = true)
	private void malady$needsLapis(Player player, boolean hasItem, CallbackInfoReturnable<Boolean> info) {
		info.setReturnValue(cost.get() > 0 && (player.hasInfiniteMaterials() || EnchantingCost.has(player, Items.LAPIS_LAZULI, malady$lapisCost())));
	}

	@WrapOperation(method = "onTake", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;giveExperienceLevels(I)V"))
	private void malady$takeLapis(Player player, int levels, Operation<Void> original) {
		EnchantingCost.take(player, Items.LAPIS_LAZULI, malady$lapisCost());
	}
}
