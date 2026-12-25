package dev.grimm.tides.ability;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * A player's running abilities, as the game times they end. Not saved: logging out or dying ends
 * them. Synchronised to the player, whose client needs some of them for movement and the HUD.
 *
 * @param fallGuard   set from a Skyward Spark until landing: the time it was launched, or 0
 * @param primedUntil until when the active ability is Primed by a utility used before it, or 0
 */
public record Windows(long sightUntil, long parryUntil, int parryCharges, long huntUntil, long armedUntil,
		long frenzyUntil, long fallGuard, long primedUntil) {

	public static final Windows NONE = new Windows(0, 0, 0, 0, 0, 0, 0, 0);

	public static final StreamCodec<ByteBuf, Windows> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_LONG, Windows::sightUntil,
			ByteBufCodecs.VAR_LONG, Windows::parryUntil,
			ByteBufCodecs.VAR_INT, Windows::parryCharges,
			ByteBufCodecs.VAR_LONG, Windows::huntUntil,
			ByteBufCodecs.VAR_LONG, Windows::armedUntil,
			ByteBufCodecs.VAR_LONG, Windows::frenzyUntil,
			ByteBufCodecs.VAR_LONG, Windows::fallGuard,
			ByteBufCodecs.VAR_LONG, Windows::primedUntil,
			Windows::new);

	public Windows sight(long until) {
		return new Windows(until, parryUntil, parryCharges, huntUntil, armedUntil, frenzyUntil, fallGuard, primedUntil);
	}

	public Windows parry(long until, int charges) {
		return new Windows(sightUntil, until, charges, huntUntil, armedUntil, frenzyUntil, fallGuard, primedUntil);
	}

	public Windows hunt(long until) {
		return new Windows(sightUntil, parryUntil, parryCharges, until, armedUntil, frenzyUntil, fallGuard, primedUntil);
	}

	public Windows armed(long until) {
		return new Windows(sightUntil, parryUntil, parryCharges, huntUntil, until, frenzyUntil, fallGuard, primedUntil);
	}

	public Windows frenzy(long until) {
		return new Windows(sightUntil, parryUntil, parryCharges, huntUntil, armedUntil, until, fallGuard, primedUntil);
	}

	public Windows falling(long launched) {
		return new Windows(sightUntil, parryUntil, parryCharges, huntUntil, armedUntil, frenzyUntil, launched, primedUntil);
	}

	public Windows primed(long until) {
		return new Windows(sightUntil, parryUntil, parryCharges, huntUntil, armedUntil, frenzyUntil, fallGuard, until);
	}
}
