package dev.malady.body;

import dev.malady.Balance;
import dev.malady.Malady;
import dev.malady.api.HealthEvents;
import dev.malady.api.Rate;
import dev.malady.api.Rates;
import dev.malady.needs.Needs;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.server.level.ServerPlayer;

/** The {@link Rates} of a player, worked out once a second from the game rules, the difficulty and what other mods do. */
public final class BodyRates implements Rates {
	private static final Rate[] RATES = Rate.values();
	private static final float MOST_FEVER = 4;
	private static final AttachmentType<BodyRates> KEY = AttachmentRegistry.create(Malady.id("rates"));

	private final float[] values = new float[RATES.length];
	private float fever;
	private float ache;

	private BodyRates() {
	}

	/** Loads this class in time, which registers the attachment. */
	public static void register() {
	}

	/** One rate of a player now. */
	public static float of(ServerPlayer player, Rate rate) {
		BodyRates rates = player.getAttached(KEY);
		return (rates == null ? update(player) : rates).get(rate);
	}

	/** Called every tick for every player, before all that depends on it. */
	public static void tick(ServerPlayer player) {
		if (player.tickCount % 20 == 0 && player.isAlive()) {
			update(player);
		}
	}

	public static BodyRates update(ServerPlayer player) {
		BodyRates rates = new BodyRates();
		for (Rate rate : RATES) {
			rates.values[rate.ordinal()] = Balance.of(player.level(), rate);
		}
		if (Needs.active(player)) {
			HealthEvents.RATES.invoker().rates(player, rates);
		}
		player.setAttached(KEY, rates);
		Bodies.update(player, body -> body.with(BodyStat.FEVER, Math.min(MOST_FEVER, rates.fever)).with(BodyStat.ACHE, rates.ache));
		return rates;
	}

	@Override
	public float get(Rate rate) {
		return values[rate.ordinal()];
	}

	@Override
	public void multiply(Rate rate, float factor) {
		if (!(factor >= 0) || Float.isInfinite(factor)) {
			throw new IllegalArgumentException("a factor of " + factor + " for " + rate);
		}
		values[rate.ordinal()] *= factor;
	}

	@Override
	public void fever(float degrees) {
		fever += Math.max(0, degrees);
	}

	@Override
	public void ache(float pain) {
		ache += Math.max(0, pain);
	}
}
