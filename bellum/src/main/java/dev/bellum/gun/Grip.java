package dev.bellum.gun;

import dev.malady.api.Health;
import dev.malady.body.BodyStat;
import dev.malady.injury.BodyPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;

/** What a hurt body does to the hands at a gun. Everybody knows the injuries of everybody, so that it is the same on either side. */
public final class Grip {
	/** An arm that has lost more of its use than this holds nothing up. A broken one is worth more than that again with a splint. */
	private static final float USELESS = 0.5f;
	private static final float SLOWEST = 2.5f;
	private static final float WORST = 5;
	/** With less blood than this one gets weak, and with so much less than that it is as bad as it gets, %. */
	private static final float PALE = 80;
	private static final float FAINT = 35;

	private Grip() {
	}

	private static float hurt(Player player, HumanoidArm arm) {
		return Health.injuries(player).impairment(arm == HumanoidArm.RIGHT ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM);
	}

	/** 0 is sound; wounded arms, up to 1.8. The one with the gun counts twice. */
	public static float weakness(Player player) {
		return 1.2f * hurt(player, player.getMainArm()) + 0.6f * hurt(player, player.getMainArm().getOpposite());
	}

	/** Whether the other arm is too badly hurt to help. */
	public static boolean oneHanded(Player player) {
		return hurt(player, player.getMainArm().getOpposite()) > USELESS;
	}

	/** How many times as long everything takes that hands do with a gun. */
	public static float pace(Player player) {
		return Math.min(SLOWEST, 1 + 0.8f * hurt(player, player.getMainArm()) + 1.1f * hurt(player, player.getMainArm().getOpposite()) + Health.pain(player) / 250);
	}

	/** How many times as far the barrel strays as with a sound and rested body. */
	public static float unsteady(Player player) {
		var body = Health.body(player);
		float tired = Mth.clamp((45 - body.get(BodyStat.STAMINA)) / 45, 0, 1);
		return Math.min(WORST, 1 + 1.5f * weakness(player) + Health.pain(player) / 60 + 1.6f * tired + 1.8f * faint(player) + 1.2f * Health.injuries(player).breathless());
	}

	/** 0 to 1, by the blood that is lost: everything swims. */
	public static float faint(Player player) {
		return Mth.clamp((PALE - Health.body(player).get(BodyStat.BLOOD)) / FAINT, 0, 1);
	}
}
