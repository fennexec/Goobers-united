package dev.malady.client.mixin;

import dev.malady.client.DrinkingClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Minecraft ignores the use key on water with an empty hand. */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	@Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
	private void malady$drink(CallbackInfo info) {
		if (DrinkingClient.use((Minecraft) (Object) this)) {
			info.cancel();
		}
	}
}
