package dev.grimm.tides.patron;

import net.minecraft.server.level.ServerPlayer;

/**
 * Who is using an ability. {@code avatar} is true in the Avatar state. {@code inDomain} is true
 * within the Domain belonging to the equipped Totem, where abilities are to be enhanced.
 * {@code charged} is true when the Resonance meter was full: the ability is stronger and empties it.
 * {@code primed} is true for an active ability used soon after a utility ability.
 */
public record AbilityContext(ServerPlayer player, TotemStage stage, boolean avatar, boolean inDomain,
		boolean charged, boolean primed) {

	/** For passives and other uses that are never charged or primed. */
	public AbilityContext(ServerPlayer player, TotemStage stage, boolean avatar, boolean inDomain) {
		this(player, stage, avatar, inDomain, false, false);
	}

	/** 0 to 2 for the stored stages, 3 in Avatar: an index into a passive's four values. */
	public int tier() {
		return avatar ? 3 : stage.ordinal();
	}
}
