package dev.malady.client.mixin;

import dev.malady.client.DrinkingClient;
import dev.malady.client.PillClient;
import dev.malady.injury.Trauma;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Minecraft ignores the use key on water with an empty hand. The unconscious use nothing. */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	@Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
	private void malady$drink(CallbackInfo info) {
		Minecraft client = (Minecraft) (Object) this;
		if (client.player != null && Trauma.collapsed(client.player) || PillClient.waits() || DrinkingClient.use(client)) {
			info.cancel();
		}
	}
}
