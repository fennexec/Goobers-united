package dev.grimm.tides.mixin;

import dev.grimm.tides.patron.abilities.Bulwark;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
public class PlayerMixin {
	/** An axe (or anything else that disables shields) does not disable a Bulwark's shield. */
	@Inject(method = "disableShield", at = @At("HEAD"), cancellable = true)
	private void tides$bulwarkHolds(CallbackInfo info) {
		if (Bulwark.shieldHolds((Player) (Object) this)) {
			info.cancel();
		}
	}
}
