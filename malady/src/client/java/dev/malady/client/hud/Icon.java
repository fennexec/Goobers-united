package dev.malady.client.hud;

import dev.malady.Malady;
import dev.malady.api.Ailment;
import dev.malady.body.Bodies;
import dev.malady.injury.Trauma;
import dev.malady.needs.Condition;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * One thing that is wrong with a player: a condition of Malady or an ailment of another mod.
 *
 * @param severity  1 to 3
 * @param intensity 0 to 1, for the background
 */
public record Icon(ResourceLocation id, Component name, int severity, float intensity, boolean injury) {
	public static List<Icon> of(Player player) {
		var body = Bodies.get(player);
		var injuries = Trauma.injuries(player);
		List<Icon> icons = new ArrayList<>();
		for (Condition condition : Condition.values()) {
			int severity = condition.severity(body, injuries);
			if (severity > 0) {
				icons.add(new Icon(Malady.id(condition.id()), Component.translatable("malady.condition." + condition.id() + "." + severity), severity,
						condition.intensity(body, injuries), condition.injury()));
			}
		}
		for (Ailment ailment : Ailment.all()) {
			float level = ailment.of(player);
			if (level > 0) {
				int severity = Mth.ceil(level);
				icons.add(new Icon(ailment.id(), ailment.name(severity), severity, level / 3, ailment.side() == Ailment.Side.INJURY));
			}
		}
		return icons;
	}

	public ResourceLocation sprite() {
		return id.withPrefix("condition/");
	}
}
