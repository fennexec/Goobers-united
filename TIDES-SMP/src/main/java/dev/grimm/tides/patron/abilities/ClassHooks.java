package dev.grimm.tides.patron.abilities;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/** Every class's changes to damage in one place; called from the damage mixin. */
public final class ClassHooks {

	private ClassHooks() {}

	public static float modify(LivingEntity victim, DamageSource source, float amount) {
		float result = amount;
		if (source.getEntity() != null) {
			result = Mirage.ambush(source, result);
			result = Farsight.projectileBonus(source, result);
			result = Marauder.bannerBonus(source, result);
		}
		result = dev.grimm.tides.frame.Frames.dealt(victim, source, result);
		result = Farsight.markedBonus(victim, result);
		result = Marauder.windReduction(victim, result);
		return result;
	}
}
