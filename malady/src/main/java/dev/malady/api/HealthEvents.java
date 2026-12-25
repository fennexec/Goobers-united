package dev.malady.api;

import dev.malady.injury.Injury;
import dev.malady.treatment.Treatment;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** What happens to bodies. All of it is on the server. For what is worn see {@link dev.malady.wear.Wearing#CHANGED}. */
public final class HealthEvents {
	@FunctionalInterface
	public interface RatesAsked {
		/** Once a second for every player whose needs change, and once before a night is slept through. */
		void rates(ServerPlayer player, Rates rates);
	}

	@FunctionalInterface
	public interface WoundsAsked {
		/**
		 * Which wounds a damage leaves, for a mod that knows better than Malady what its weapons do. {@link dev.malady.injury.BodyPart#at} tells which part was hit.
		 *
		 * @param damage after armor and all that softens it
		 * @return the fresh wounds, none if it hurts the body as a whole, or null to leave it to other mods and to Malady
		 */
		@Nullable
		List<Injury> wounds(ServerPlayer player, DamageSource source, float damage);
	}

	@FunctionalInterface
	public interface Injured {
		/** After it was added. @param cause null for frostbite, commands and wounds that a mod adds */
		void injured(ServerPlayer player, Injury injury, @Nullable DamageSource cause);
	}

	@FunctionalInterface
	public interface Treated {
		/** After a wound was treated. The healer may be the patient. */
		void treated(ServerPlayer healer, ServerPlayer patient, Treatment treatment, Injury before, Injury after);
	}

	@FunctionalInterface
	public interface Consumed {
		/** Eaten, drunk or swallowed, one at a time. {@link dev.malady.food.Nutrition#of} tells what it gives. */
		void consumed(ServerPlayer player, ItemStack stack);
	}

	@FunctionalInterface
	public interface DrankFromWater {
		/** One sip from the hand, straight from water. */
		void drank(ServerPlayer player, BlockPos water, boolean salty);
	}

	@FunctionalInterface
	public interface Collapsed {
		void collapsed(ServerPlayer player);
	}

	@FunctionalInterface
	public interface Woke {
		/** From unconsciousness. @param helper who helped, or null */
		void woke(ServerPlayer player, @Nullable ServerPlayer helper);
	}

	@FunctionalInterface
	public interface Slept {
		/** Through a night; sheltered means under a roof. */
		void slept(ServerPlayer player, boolean sheltered);
	}

	public static final Event<RatesAsked> RATES = EventFactory.createArrayBacked(RatesAsked.class, all -> (player, rates) -> {
		for (RatesAsked each : all) {
			each.rates(player, rates);
		}
	});
	/** The first one that answers decides. The damage costs vitality in any case, less if there are wounds. */
	public static final Event<WoundsAsked> WOUNDS = EventFactory.createArrayBacked(WoundsAsked.class, all -> (player, source, damage) -> {
		for (WoundsAsked each : all) {
			List<Injury> wounds = each.wounds(player, source, damage);
			if (wounds != null) {
				return wounds;
			}
		}
		return null;
	});
	public static final Event<Injured> INJURED = EventFactory.createArrayBacked(Injured.class, all -> (player, injury, cause) -> {
		for (Injured each : all) {
			each.injured(player, injury, cause);
		}
	});
	public static final Event<Treated> TREATED = EventFactory.createArrayBacked(Treated.class, all -> (healer, patient, treatment, before, after) -> {
		for (Treated each : all) {
			each.treated(healer, patient, treatment, before, after);
		}
	});
	public static final Event<Consumed> CONSUMED = EventFactory.createArrayBacked(Consumed.class, all -> (player, stack) -> {
		for (Consumed each : all) {
			each.consumed(player, stack);
		}
	});
	public static final Event<DrankFromWater> DRANK_FROM_WATER = EventFactory.createArrayBacked(DrankFromWater.class, all -> (player, water, salty) -> {
		for (DrankFromWater each : all) {
			each.drank(player, water, salty);
		}
	});
	public static final Event<Collapsed> COLLAPSED = EventFactory.createArrayBacked(Collapsed.class, all -> player -> {
		for (Collapsed each : all) {
			each.collapsed(player);
		}
	});
	public static final Event<Woke> WOKE = EventFactory.createArrayBacked(Woke.class, all -> (player, helper) -> {
		for (Woke each : all) {
			each.woke(player, helper);
		}
	});
	public static final Event<Slept> SLEPT = EventFactory.createArrayBacked(Slept.class, all -> (player, sheltered) -> {
		for (Slept each : all) {
			each.slept(player, sheltered);
		}
	});

	private HealthEvents() {
	}
}
