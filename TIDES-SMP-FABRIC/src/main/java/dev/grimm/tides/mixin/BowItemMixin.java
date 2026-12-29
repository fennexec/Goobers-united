package dev.grimm.tides.mixin;

import dev.grimm.tides.patron.abilities.Farsight;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(BowItem.class)
public class BowItemMixin {
	/** A Farsight's bow counts as drawn for longer than it was held: the draw is quicker. */
	@ModifyVariable(method = "releaseUsing", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private int tides$quickDraw(int timeLeft, ItemStack stack, Level level, LivingEntity entity) {
		double speed = Farsight.drawSpeed(entity);
		if (speed <= 1) {
			return timeLeft;
		}
		int duration = stack.getUseDuration(entity);
		int held = duration - timeLeft;
		return duration - (int) Math.round(held * speed);
	}
}
