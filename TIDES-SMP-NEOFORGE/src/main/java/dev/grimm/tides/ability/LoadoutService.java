package dev.grimm.tides.ability;

import dev.grimm.tides.combat.CombatTracker;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.patron.Patron;
import dev.grimm.tides.platform.Attach;
import dev.grimm.tides.vfx.TidesMoments;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * Learning, choosing and reading a player's abilities. Changes happen on the server; the client
 * reads its synchronised copy (everyone's, so that a guard or a bow looks right on others too).
 */
public final class LoadoutService {

	/** What choosing an ability in the menu did. */
	public enum Choice { EQUIPPED, TAKEN_OFF, UNKNOWN, IN_COMBAT }

	/** What using a Glyph did: nothing, learned, or learned straight into its empty slot. */
	public enum Learned { NOTHING, LEARNED, EQUIPPED }

	private LoadoutService() {}

	public static Loadout loadout(Player player) {
		return Attach.get(player, TidesAttachments.LOADOUT, Loadout.EMPTY);
	}

	public static void set(Player player, Loadout loadout) {
		Attach.set(player, TidesAttachments.LOADOUT, loadout);
	}

	/** The ability in a slot, if it is still registered and still known. */
	public static @Nullable AbilityRegistry.Entry equipped(Player player, AbilitySlot slot) {
		Loadout loadout = loadout(player);
		AbilityRegistry.Entry entry = AbilityRegistry.get(loadout.equipped(slot));
		return entry != null && entry.slot() == slot && loadout.knows(entry.id()) ? entry : null;
	}

	public static @Nullable Ability ability(Player player, AbilitySlot slot) {
		AbilityRegistry.Entry entry = equipped(player, slot);
		return entry == null ? null : entry.ability();
	}

	/** True if this ability is in its slot. Everything an ability does outside its own key asks this. */
	public static boolean has(Player player, Ability ability) {
		AbilityRegistry.Entry entry = AbilityRegistry.of(ability);
		return entry != null && equipped(player, entry.slot()) == entry;
	}

	/** True if any slot holds an ability. */
	public static boolean hasAny(Player player) {
		for (AbilitySlot slot : AbilitySlot.values()) {
			if (equipped(player, slot) != null) {
				return true;
			}
		}
		return false;
	}

	/** True if an equipped ability comes from this patron's tradition: what a Frame of that patron needs. */
	public static boolean follows(Player player, Patron patron) {
		return follows(player, patron.id());
	}

	public static boolean follows(Player player, ResourceLocation patron) {
		for (AbilitySlot slot : AbilitySlot.values()) {
			AbilityRegistry.Entry entry = equipped(player, slot);
			if (entry != null && entry.patron().id().equals(patron)) {
				return true;
			}
		}
		return false;
	}

	/** The patron whose look the menu takes: the ultimate's, else the skill's, else the passive's. */
	public static @Nullable Patron theme(Player player) {
		for (AbilitySlot slot : new AbilitySlot[] {AbilitySlot.ACTIVE, AbilitySlot.UTILITY, AbilitySlot.PASSIVE}) {
			AbilityRegistry.Entry entry = equipped(player, slot);
			if (entry != null) {
				return entry.patron();
			}
		}
		return null;
	}

	/**
	 * Learn an ability from its Glyph, for good. The first ability of its kind goes straight into
	 * its empty slot, unless the player is fighting. Nothing if it is not a registered ability or
	 * already known.
	 */
	public static Learned learn(ServerPlayer player, ResourceLocation ability) {
		AbilityRegistry.Entry entry = AbilityRegistry.get(ability);
		Loadout loadout = loadout(player);
		if (entry == null || loadout.knows(ability)) {
			return Learned.NOTHING;
		}
		loadout = loadout.learn(ability);
		boolean slotted = loadout.equipped(entry.slot()) == null && !CombatTracker.inCombat(player);
		if (slotted) {
			loadout = loadout.equip(entry.slot(), ability);
		}
		set(player, loadout);
		TidesMoments.learned(player, entry);
		return slotted ? Learned.EQUIPPED : Learned.LEARNED;
	}

	/** Forget an ability (operators). False if it was not known. */
	public static boolean forget(ServerPlayer player, ResourceLocation ability) {
		Loadout loadout = loadout(player);
		if (!loadout.knows(ability)) {
			return false;
		}
		set(player, loadout.forget(ability));
		return true;
	}

	/** Put a known ability in its slot, or take it out if it is there already. Not while fighting. */
	public static Choice choose(ServerPlayer player, ResourceLocation ability) {
		AbilityRegistry.Entry entry = AbilityRegistry.get(ability);
		Loadout loadout = loadout(player);
		if (entry == null || !loadout.knows(ability)) {
			return Choice.UNKNOWN;
		}
		if (CombatTracker.inCombat(player)) {
			return Choice.IN_COMBAT;
		}
		if (ability.equals(loadout.equipped(entry.slot()))) {
			set(player, loadout.equip(entry.slot(), null));
			return Choice.TAKEN_OFF;
		}
		set(player, loadout.equip(entry.slot(), ability));
		TidesMoments.equipped(player, entry);
		return Choice.EQUIPPED;
	}
}
