package dev.malady.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.malady.agility.Agility;
import dev.malady.agility.Pace;
import dev.malady.injury.Trauma;
import dev.malady.wear.Wearing;
import dev.malady.needs.Needs;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** No experience, eating whenever one likes, exertion that reaches {@link Needs}, and damage that reaches {@link Trauma}. */
@Mixin(Player.class)
abstract class PlayerMixin {
	@Inject(method = {"giveExperiencePoints", "giveExperienceLevels"}, at = @At("HEAD"), cancellable = true)
	private void malady$noExperience(int amount, CallbackInfo info) {
		info.cancel();
	}

	@Inject(method = "canEat", at = @At("HEAD"), cancellable = true)
	private void malady$mayAlwaysEat(boolean always, CallbackInfoReturnable<Boolean> info) {
		info.setReturnValue(true);
	}

	/** Minecraft reports sprinting, jumping, swimming, mining and fighting here. */
	@Inject(method = "causeFoodExhaustion", at = @At("HEAD"), cancellable = true)
	private void malady$exertion(float amount, CallbackInfo info) {
		if ((Object) this instanceof ServerPlayer player) {
			Needs.exert(player, amount * Pace.effort(player));
		}
		info.cancel();
	}

	/** Where a player would lose hearts. */
	@WrapOperation(method = "actuallyHurt", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;setHealth(F)V"))
	private void malady$wound(Player self, float health, Operation<Void> original, @Local(argsOnly = true) DamageSource source, @Local(argsOnly = true) float damage) {
		if (!(self instanceof ServerPlayer player)) {
			original.call(self, health);
		} else if (Trauma.hurt(player, source, damage)) {
			original.call(self, 0f);
		}
	}

	/** With the rest of the inventory. */
	@Inject(method = "dropEquipment", at = @At("TAIL"))
	private void malady$dropWorn(ServerLevel level, CallbackInfo info) {
		if ((Object) this instanceof ServerPlayer player && !level.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) {
			Wearing.dropAll(player);
		}
	}

	@Inject(method = "isImmobile", at = @At("HEAD"), cancellable = true)
	private void malady$unconscious(CallbackInfoReturnable<Boolean> info) {
		if (Trauma.collapsed((Player) (Object) this)) {
			info.setReturnValue(true);
		}
	}

	/** Lies on the ground, crawls or slides: small, and with the eyes low. */
	@Inject(method = "getDesiredPose", at = @At("HEAD"), cancellable = true)
	private void malady$lying(CallbackInfoReturnable<Pose> info) {
		if (Trauma.collapsed((Player) (Object) this) || Agility.crawls((Player) (Object) this) || Agility.sliding((Player) (Object) this) != null) {
			info.setReturnValue(Pose.SWIMMING);
		}
	}
}
