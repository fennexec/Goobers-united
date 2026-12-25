package dev.malady.agility;

import dev.malady.Malady;
import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;

/** Walking, jogging and sprinting. A jog is what Minecraft calls sprinting; a sprint is faster still, by a modifier that everyone gets to know. */
public final class Pace {
	private static final ResourceLocation SPRINT = Malady.id("sprint");
	/** On top of Minecraft's 30 %: about 7 blocks a second, after 5.6 in a jog and 4.3 in a walk. */
	private static final AttributeModifier FASTER = new AttributeModifier(SPRINT, 0.25, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
	/** Stamina needed to begin a sprint out of a jog. */
	private static final float FROM_STAMINA = 15;
	/** Of what Minecraft takes for a way: a full sprint empties stamina in 20 seconds, a jog in about a minute. */
	private static final float SPRINT_EFFORT = 0.8f;
	private static final float JOG_EFFORT = 0.33f;

	private Pace() {
	}

	/** Whether a player sprints, known on all sides. */
	public static boolean sprints(Player player) {
		AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
		return player.isSprinting() && speed != null && speed.hasModifier(SPRINT);
	}

	public static boolean jogs(Player player) {
		return player.isSprinting() && !sprints(player);
	}

	/** Every tick, on the server and for a client's own player. */
	public static void update(Player player, boolean key) {
		AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
		if (speed == null) {
			return;
		}
		boolean before = speed.hasModifier(SPRINT);
		boolean fast = key && player.isSprinting() && !player.isInWater() && !player.getAbilities().flying && !player.isPassenger()
				&& (before || player.getAbilities().invulnerable || Bodies.get(player).get(BodyStat.STAMINA) >= FROM_STAMINA);
		if (fast && !before) {
			speed.addTransientModifier(FASTER);
		} else if (before && !fast) {
			speed.removeModifier(SPRINT);
		}
	}

	/** How strenuous it is, against Minecraft. */
	public static float effort(Player player) {
		return !player.isSprinting() || player.isInWater() ? 1 : sprints(player) ? SPRINT_EFFORT : JOG_EFFORT;
	}
}
