package dev.grimm.tides.mixin;

import dev.grimm.tides.domain.DomainService;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.patron.TotemItem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(LivingEntity.class)
public class LivingEntityMixin {
	/** Stored counter damage, and the Mirage's ambush, join the blow of their owner. */
	@ModifyVariable(method = "hurtServer", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private float tides$classBonuses(float amount, ServerLevel level, DamageSource source) {
		return dev.grimm.tides.patron.abilities.ClassHooks.modify(tides$self(), source, amount);
	}

	/** Natural regeneration is stronger in the player's own Domain. */
	@ModifyVariable(method = "healNaturally", at = @At("HEAD"), argsOnly = true)
	private float tides$domainRegeneration(float amount) {
		return tides$self() instanceof ServerPlayer player
				&& EquipmentService.equipment(player).totem().getItem() instanceof TotemItem totem
				&& DomainService.isInOwnDomain(player)
				? amount * (1 + totem.patron().domainRegeneration()) : amount;
	}

	/** A Wraith's servants cannot aim at the Wraith or its friends. */
	@org.spongepowered.asm.mixin.injection.Inject(method = "canAttack(Lnet/minecraft/world/entity/LivingEntity;)Z",
			at = @At("HEAD"), cancellable = true)
	private void tides$servantsSpareTheirOwner(LivingEntity target,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
		if (dev.grimm.tides.patron.abilities.Wraith.protects(tides$self(), target)
				|| tides$self() instanceof net.minecraft.world.entity.Mob && dev.grimm.tides.patron.abilities.Mirage.hidden(target)) {
			cir.setReturnValue(false);
		}
	}

	/** The pull animation of a Farsight's bow matches its quicker draw. */
	@org.spongepowered.asm.mixin.injection.Inject(method = "getTicksUsingItem()I", at = @At("RETURN"), cancellable = true)
	private void tides$quickPull(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Integer> cir) {
		LivingEntity self = tides$self();
		if (self.isUsingItem() && self.getUseItem().is(net.minecraft.world.item.Items.BOW)) {
			double speed = dev.grimm.tides.patron.abilities.Farsight.drawSpeed(self);
			if (speed > 1) {
				cir.setReturnValue((int) Math.round(cir.getReturnValueI() * speed));
			}
		}
	}

	@Unique
	private LivingEntity tides$self() {
		return (LivingEntity) (Object) this;
	}
}
