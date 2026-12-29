package dev.grimm.tides.mixin;

import dev.grimm.tides.patron.abilities.Mirage;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
public class ServerPlayerMixin {
	/** A player hidden by a Vanishing Act is not sent to anyone who may not see them: gone, as with a vanish plugin. */
	@Inject(method = "broadcastToPlayer", at = @At("HEAD"), cancellable = true)
	private void tides$vanished(ServerPlayer viewer, CallbackInfoReturnable<Boolean> cir) {
		if (Mirage.hiddenFrom((ServerPlayer) (Object) this, viewer)) {
			cir.setReturnValue(false);
		}
	}
}
