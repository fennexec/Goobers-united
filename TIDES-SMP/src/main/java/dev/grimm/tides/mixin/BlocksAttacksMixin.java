package dev.grimm.tides.mixin;

import dev.grimm.tides.patron.abilities.Bulwark;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlocksAttacks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlocksAttacks.class)
public class BlocksAttacksMixin {
	/** An axe (or anything else that disables shields) does not disable a Bulwark's shield. */
	@Inject(method = "disable", at = @At("HEAD"), cancellable = true)
	private void tides$bulwarkHolds(ServerLevel level, LivingEntity user, float seconds, ItemStack stack, CallbackInfo info) {
		if (Bulwark.shieldHolds(user)) {
			info.cancel();
		}
	}
}
