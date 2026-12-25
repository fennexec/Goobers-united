package dev.grimm.tides.mixin;

import dev.grimm.tides.patron.abilities.Wraith;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mob.class)
public class MobMixin {
	/** However a goal chose it, a servant of a Wraith never takes its owner or the owner's friends as a target. */
	@Inject(method = "setTarget", at = @At("HEAD"), cancellable = true)
	private void tides$noTurningOnTheOwner(LivingEntity target, CallbackInfo ci) {
		if (target != null && (Wraith.protects((Mob) (Object) this, target)
				|| dev.grimm.tides.patron.abilities.Mirage.hidden(target) && !Wraith.isServant((Mob) (Object) this))) {
			ci.cancel();
		}
	}
}
