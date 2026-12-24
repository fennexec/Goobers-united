package dev.malady.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.malady.treatment.Treating;
import net.minecraft.client.player.AbstractClientPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Whoever treats a wound is slow, but does not see less for it. */
@Mixin(AbstractClientPlayer.class)
abstract class AbstractClientPlayerMixin {
	@ModifyReturnValue(method = "getFieldOfViewModifier", at = @At("RETURN"))
	private float malady$steadyView(float modifier) {
		return Treating.active((AbstractClientPlayer) (Object) this) == null ? modifier : 1;
	}
}
