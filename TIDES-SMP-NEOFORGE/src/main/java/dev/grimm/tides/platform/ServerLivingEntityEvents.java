package dev.grimm.tides.platform;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/**
 * Damage and death of living things on the server.
 *
 * <ul>
 * <li>{@link #ALLOW_DAMAGE}: before any damage is taken; false cancels it (NeoForge's
 *     {@code LivingIncomingDamageEvent}).</li>
 * <li>{@link #AFTER_DAMAGE}: after health was lost ({@code LivingDamageEvent.Post}).</li>
 * <li>{@link #ALLOW_DEATH}: when a blow would kill, before any Totem of Undying; false keeps the
 *     entity alive, and the listener must give it some health back (see LivingEntityDeathMixin).</li>
 * <li>{@link #AFTER_DEATH}: the entity is dying and nothing stopped it.</li>
 * </ul>
 */
public final class ServerLivingEntityEvents {

	@FunctionalInterface
	public interface AllowDamage {
		boolean allowDamage(LivingEntity entity, DamageSource source, float amount);
	}

	@FunctionalInterface
	public interface AfterDamage {
		void afterDamage(LivingEntity entity, DamageSource source, float baseDamageTaken, float damageTaken, boolean blocked);
	}

	@FunctionalInterface
	public interface AllowDeath {
		boolean allowDeath(LivingEntity entity, DamageSource source, float damageAmount);
	}

	@FunctionalInterface
	public interface AfterDeath {
		void afterDeath(LivingEntity entity, DamageSource source);
	}

	public static final Event<AllowDamage> ALLOW_DAMAGE = EventFactory.createArrayBacked(AllowDamage.class,
			listeners -> (entity, source, amount) -> {
				for (AllowDamage listener : listeners) {
					if (!listener.allowDamage(entity, source, amount)) {
						return false;
					}
				}
				return true;
			});

	public static final Event<AfterDamage> AFTER_DAMAGE = EventFactory.createArrayBacked(AfterDamage.class,
			listeners -> (entity, source, base, taken, blocked) -> {
				for (AfterDamage listener : listeners) {
					listener.afterDamage(entity, source, base, taken, blocked);
				}
			});

	public static final Event<AllowDeath> ALLOW_DEATH = EventFactory.createArrayBacked(AllowDeath.class,
			listeners -> (entity, source, amount) -> {
				for (AllowDeath listener : listeners) {
					if (!listener.allowDeath(entity, source, amount)) {
						return false;
					}
				}
				return true;
			});

	public static final Event<AfterDeath> AFTER_DEATH = EventFactory.createArrayBacked(AfterDeath.class,
			listeners -> (entity, source) -> {
				for (AfterDeath listener : listeners) {
					listener.afterDeath(entity, source);
				}
			});

	private ServerLivingEntityEvents() {}
}
