package dev.grimm.tides.patron;

import net.minecraft.server.level.ServerPlayer;

/**
 * Who is using an ability. {@code charged} is true when the Art gauge was full: the ability is
 * stronger and empties it. {@code primed} is true for an ultimate used soon after a skill.
 */
public record AbilityContext(ServerPlayer player, boolean charged, boolean primed) {

	/** For passives and other uses that are never charged or primed. */
	public AbilityContext(ServerPlayer player) {
		this(player, false, false);
	}
}
