package dev.malady.mixin;

import dev.malady.needs.Needs;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** No experience orbs, whoever makes them: mobs, ores, furnaces, fishing, breeding, trading. And nights that rest the sleepers. */
@Mixin(ServerLevel.class)
abstract class ServerLevelMixin {
	@Shadow
	@Final
	private List<ServerPlayer> players;

	@Inject(method = "addEntity", at = @At("HEAD"), cancellable = true)
	private void malady$noOrbs(Entity entity, CallbackInfoReturnable<Boolean> info) {
		if (entity instanceof ExperienceOrb) {
			info.setReturnValue(false);
		}
	}

	/** Only called when a night was skipped. */
	@Inject(method = "wakeUpAllPlayers", at = @At("HEAD"))
	private void malady$morning(CallbackInfo info) {
		players.stream().filter(ServerPlayer::isSleeping).forEach(Needs::sleptThroughNight);
	}
}
