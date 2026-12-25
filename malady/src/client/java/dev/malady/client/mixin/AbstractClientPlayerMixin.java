package dev.malady.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.malady.agility.Pace;
import dev.malady.treatment.Treating;
import net.minecraft.client.player.AbstractClientPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Whoever treats a wound is slow, but does not see less for it; and a sprint does not widen the view as much as its speed would. */
@Mixin(AbstractClientPlayer.class)
abstract class AbstractClientPlayerMixin {
	@ModifyReturnValue(method = "getFieldOfViewModifier", at = @At("RETURN"))
	private float malady$steadyView(float modifier) {
		AbstractClientPlayer player = (AbstractClientPlayer) (Object) this;
		if (Treating.active(player) != null) {
			return 1;
		}
		return Pace.sprints(player) ? 1 + (modifier - 1) * 0.7f : modifier;
	}
}
