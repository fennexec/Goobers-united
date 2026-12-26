package dev.malady.body;

import dev.malady.injury.Injuries;
import dev.malady.injury.Trauma;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

import java.util.Locale;

/**
 * What instruments read from a body; worked out from it on either side.
 *
 * @param pulse       beats a minute
 * @param oxygen      in the blood, %
 * @param temperature °C
 */
public record Vitals(int pulse, int oxygen, float temperature, float blood, float vitality, State state) {
	/** From well to bad. */
	public enum State {
		STABLE, WEAK, CRITICAL;

		public String id() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	public static Vitals of(Player player) {
		return of(Bodies.get(player), Trauma.injuries(player), Trauma.pain(player), Trauma.collapsed(player), (float) player.getAirSupply() / player.getMaxAirSupply());
	}

	/** @param breath 0 to 1; less under water */
	public static Vitals of(Body body, Injuries injuries, float pain, boolean collapsed, float breath) {
		float blood = body.get(BodyStat.BLOOD);
		float core = body.get(BodyStat.TEMPERATURE);
		float vitality = body.get(BodyStat.VITALITY);
		float lost = Mth.clamp((100 - blood) / 55, 0, 1); // the heart makes up for it by beating faster
		float pulse = 68 + 62 * lost + 0.25f * pain + 0.55f * (100 - body.get(BodyStat.STAMINA)) + 9 * Math.max(0, core - 37) + 0.15f * (100 - body.get(BodyStat.HYDRATION));
		pulse *= 1 - 0.6f * Mth.clamp((35 - core) / 6, 0, 1);
		if (collapsed) {
			pulse *= 0.62f;
		}
		float oxygen = 99 - 9 * lost - 30 * (1 - Mth.clamp(breath, 0, 1)) - 25 * injuries.breathless() - (collapsed ? 6 : 0);
		float infection = injuries.infection();
		float bleeding = injuries.bleeding();
		State state = collapsed || blood < 55 || vitality < 25 || core < 33 || core > 40.5f || infection >= 85 || bleeding > 15 ? State.CRITICAL
				: blood < 80 || vitality < 60 || core < 35.5f || core > 38.5f || infection >= 25 || bleeding > 2 ? State.WEAK : State.STABLE;
		return new Vitals(Math.round(Mth.clamp(pulse, 28, 190)), Math.round(Mth.clamp(oxygen, 50, 99)), core, blood, vitality, state);
	}

	/** In a line, for a laptop. */
	public String summary() {
		return state.id() + ", pulse " + pulse + ", blood " + Math.round(blood) + "%, " + String.format(Locale.ROOT, "%.1f", temperature) + " °C";
	}
}
