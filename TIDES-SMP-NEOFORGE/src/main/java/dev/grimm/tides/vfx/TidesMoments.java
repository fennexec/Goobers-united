package dev.grimm.tides.vfx;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.ability.AbilityRegistry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * Which effect each event of the game shows. These only present what has already happened; none of
 * them changes gameplay. Patron moments are {@code <patron>/<moment>}, with a shared fallback.
 */
public final class TidesMoments {

	/** Two players further apart than this do not get a shared alliance effect. */
	private static final double ALLIANCE_RANGE = 32;

	private TidesMoments() {}

	/** An ability was learned from its Glyph. */
	public static void learned(ServerPlayer player, AbilityRegistry.Entry ability) {
		if (player.connection != null && player.isAlive()) {
			self(player, patron(ability, "ascend"));
		}
	}

	/** An ability was put in its slot. */
	public static void equipped(ServerPlayer player, AbilityRegistry.Entry ability) {
		if (player.connection != null && player.isAlive()) {
			self(player, patron(ability, "equip"));
		}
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

	private static ResourceLocation patron(AbilityRegistry.Entry ability, String moment) {
		ResourceLocation id = ability.patron().id();
		return id.withPath(id.getPath() + "/" + moment);
	}

	private static void self(ServerPlayer player, ResourceLocation effect) {
		Vfx.play(effect, player, player);
	}
}
