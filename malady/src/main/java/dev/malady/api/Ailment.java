package dev.malady.api;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.ToDoubleFunction;

/**
 * Something wrong with a body that has an icon at the edge of the screen and on the body screen, besides those of Malady. Its picture is the GUI sprite
 * {@code <namespace>:condition/<path>} (16 x 16), its names are the translations {@code malady.condition.<namespace>.<path>.1} to {@code .3}.
 *
 * @param side  injuries are at the left, needs at the right
 * @param level how bad it is: 0 not at all, up to 3 for the worst; the icon gets redder on the way. Asked on the client, also for other
 *              players that are examined, so what it reads has to be known there
 */
public record Ailment(ResourceLocation id, Side side, ToDoubleFunction<Player> level) {
	public enum Side {
		INJURY, NEED
	}

	private static final Map<ResourceLocation, Ailment> ALL = Collections.synchronizedMap(new LinkedHashMap<>());

	/** While mods are initialized, on both sides. */
	public static Ailment register(ResourceLocation id, Side side, ToDoubleFunction<Player> level) {
		Ailment ailment = new Ailment(id, side, level);
		if (ALL.putIfAbsent(id, ailment) != null) {
			throw new IllegalArgumentException("there is an ailment " + id + " already");
		}
		return ailment;
	}

	public static Collection<Ailment> all() {
		return Collections.unmodifiableCollection(ALL.values());
	}

	/** Between 0 and 3. */
	public float of(Player player) {
		double now = level.applyAsDouble(player);
		return now > 0 ? (float) Math.min(3, now) : 0;
	}

	/** Its name at a severity, 1 to 3. */
	public Component name(int severity) {
		return Component.translatable("malady.condition." + id.toLanguageKey() + "." + severity);
	}
}
