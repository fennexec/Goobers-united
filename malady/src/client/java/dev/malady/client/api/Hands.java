package dev.malady.client.api;

import dev.malady.client.DrinkingClient;
import dev.malady.client.TreatingClient;
import dev.malady.client.agility.AgilityClient;
import dev.malady.client.agility.DoorHands;
import dev.malady.client.agility.Hanging;
import dev.malady.client.agility.Running;
import dev.malady.client.hearth.WorkClient;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Trauma;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;

/**
 * What the arms of a player are doing, for mods that move them too: whoever holds a tool or a weapon with an animation of its own lets go of it
 * with an arm that is busy. Works for every player in sight, in first and in third person.
 */
public final class Hands {
	private Hands() {
	}

	/**
	 * Whether Malady moves an arm now: at a wound, drinking from water, working at something, on a ledge or a door handle, crawling, sliding, or lying unconscious.
	 * Walking and running do not count, see {@link #gait}.
	 */
	public static boolean busy(Player player, HumanoidArm arm, float partialTick) {
		if (Trauma.collapsed(player) || DrinkingClient.pose(player, partialTick) != null || TreatingClient.pose(player, partialTick) != null || WorkClient.pose(player, partialTick) != null) {
			return true;
		}
		TreatingClient.Offered offered = TreatingClient.offered(player, partialTick);
		if (offered != null && offered.arm() == (arm == HumanoidArm.RIGHT ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM)) {
			return true;
		}
		DoorHands.Pose door = DoorHands.of(player, partialTick);
		if (door != null && door.right() == (arm == HumanoidArm.RIGHT)) {
			return true;
		}
		Running.Pose running = Running.of(player, partialTick);
		return AgilityClient.over(player, partialTick) != null || Hanging.of(player, partialTick) != null || AgilityClient.crawl(player, partialTick) != null
				|| running != null && running.slide() > 0.05f && arm != player.getMainArm();
	}

	/**
	 * How a player goes, smoothly from one to the other.
	 *
	 * @param run    0 is a walk or standing, 1 a jog or sprint
	 * @param sprint 0 is a jog, 1 a sprint
	 * @param phase  of the steps in radians: the right leg is ahead at 0
	 * @param air    0 on the ground, 1 in a jump
	 */
	public record Gait(float run, float sprint, float phase, float air) {
		public static final Gait STILL = new Gait(0, 0, 0, 0);
	}

	public static Gait gait(Player player, float partialTick) {
		Running.Pose pose = Running.of(player, partialTick);
		return pose == null ? Gait.STILL : new Gait(Mth.clamp(pose.run(), 0, 1), Mth.clamp(pose.sprint(), 0, 1), pose.phase(), pose.air());
	}
}
