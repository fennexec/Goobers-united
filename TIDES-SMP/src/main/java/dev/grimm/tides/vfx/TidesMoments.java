package dev.grimm.tides.vfx;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.equipment.TidesEquipment;
import dev.grimm.tides.patron.TotemItem;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Which effect each event of the game shows. These only present what has already happened; none of
 * them changes gameplay. Patron moments are {@code <patron>/<moment>}, with a shared fallback.
 */
public final class TidesMoments {

	/** Two players further apart than this do not get a shared alliance effect. */
	private static final double ALLIANCE_RANGE = 32;

	private TidesMoments() {}

	/** Compare a player's slots before and after a change. */
	public static void equipmentChanged(ServerPlayer player, TidesEquipment before, TidesEquipment after) {
		if (player.connection == null || !player.isAlive()) {
			return;
		}
		if (before.avatar() && !after.avatar()) {
			self(player, TidesSMP.id("common/avatar_fade"));
		}
		if (!(after.totem().getItem() instanceof TotemItem totem)) {
			return;
		}
		if (!before.avatar() && after.avatar()) {
			self(player, patron(totem, "avatar"));
		} else if (before.totem().getItem() != totem) {
			self(player, patron(totem, "equip"));
		} else if (TotemItem.stageOf(after.totem()).ordinal() > TotemItem.stageOf(before.totem()).ordinal()) {
			self(player, patron(totem, "ascend"));
		}
	}

	public static void degraded(ServerPlayer player) {
		at(player.level(), "common/degrade", player.position().add(0, 1, 0));
	}

	public static void soulRises(ServerLevel level, Vec3 position) {
		at(level, "common/soul_rises", position);
	}

	/** Called repeatedly while a structure charges, so it stops as soon as charging does. */
	public static void domainCharging(ServerLevel level, Vec3 centre) {
		at(level, "common/domain_charge", centre);
	}

	public static void domainEstablished(ServerLevel level, Vec3 centre) {
		at(level, "common/domain_established", centre);
	}

	public static void allied(ServerPlayer first, ServerPlayer second) {
		if (first.level() == second.level() && first.distanceTo(second) <= ALLIANCE_RANGE) {
			Vfx.play(TidesSMP.id("common/alliance"), first, second);
		}
	}

	/** The deities witness a contract becoming active. */
	public static void witnessed(ServerPlayer participant) {
		self(participant, TidesSMP.id("common/witness"));
	}

	private static Identifier patron(TotemItem totem, String moment) {
		Identifier id = totem.patron().id();
		return id.withPath(id.getPath() + "/" + moment);
	}

	private static void self(ServerPlayer player, Identifier effect) {
		Vfx.play(effect, player, player);
	}

	private static void at(ServerLevel level, String effect, Vec3 position) {
		Vfx.playAt(TidesSMP.id(effect), level, position, position);
	}
}
