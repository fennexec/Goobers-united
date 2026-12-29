package dev.grimm.tides.patron.abilities;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/** Every class's changes to damage in one place; called from the damage mixin. */
public final class ClassHooks {

	private ClassHooks() {}

	/** Hooks the class rules into NeoForge: damage bonuses, and who mobs may take as a target. */
	public static void init() {
		var bus = net.neoforged.neoforge.common.NeoForge.EVENT_BUS;
		// Before everything else looks at the amount, as the blow's own damage.
		bus.addListener(net.neoforged.bus.api.EventPriority.HIGHEST,
				net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent.class, event -> {
					if (!event.getEntity().level().isClientSide) {
						event.setAmount(modify(event.getEntity(), event.getSource(), event.getAmount()));
					}
				});
		// However a goal or a brain chose it, a servant of a Wraith never takes its owner or the owner's
		// friends as a target, and no mob that is not a servant takes a vanished Mirage.
		bus.addListener(net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent.class, event -> {
			LivingEntity target = event.getNewAboutToBeSetTarget();
			if (target != null && event.getEntity() instanceof net.minecraft.world.entity.Mob mob
					&& (Wraith.protects(mob, target) || Mirage.hidden(target) && !Wraith.isServant(mob))) {
				event.setCanceled(true);
			}
		});
	}

	public static float modify(LivingEntity victim, DamageSource source, float amount) {
		float result = amount;
		if (source.getEntity() != null) {
			result = Farsight.projectileBonus(source, result);
			result = Marauder.bannerBonus(source, result);
		}
		result = dev.grimm.tides.frame.Frames.dealt(victim, source, result);
		result = Farsight.markedBonus(victim, result);
		result = Marauder.windReduction(victim, result);
		return result;
	}
}
