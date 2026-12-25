package dev.malady.client.agility;

import dev.malady.agility.Agility;
import dev.malady.agility.Pace;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;
import java.util.WeakHashMap;

/** How players walk, jog, sprint, jump and slide, as it is seen. */
public final class Running {
	/**
	 * @param steps  walks, jogs or sprints with Malady's own steps, ahead or back, 0 to 1
	 * @param walk   goes ahead on its feet, however fast, 0 to 1
	 * @param run    against a walk, 0 to 1
	 * @param sprint 0 is a jog, 1 a sprint
	 * @param slide  0 to 1
	 * @param yaw    of the slide
	 * @param phase  of the steps: the right leg is ahead at 0
	 * @param air    0 on the ground, 1 in a jump
	 * @param climbs how fast it goes up in the air, in blocks a tick
	 * @param lands  1 just after a jump, then fading
	 */
	public record Pose(float steps, float walk, float run, float sprint, float slide, float yaw, float phase, float air, float climbs, float lands, boolean leftLeads) {
		public Pose onlySlide() {
			return new Pose(0, 0, 0, 0, slide, yaw, phase, 0, 0, 0, leftLeads);
		}
	}

	/** Radians for a unit of Minecraft's walk, which is 0.86 a tick in a walk and 1 in a jog or sprint: the faster, the quicker the steps. */
	private static final float MINECRAFT_STEPS = 0.6662f;
	private static final float WALK_STEPS = 0.43f; // 1.2 times both legs a second
	private static final float JOG_STEPS = 0.425f; // 1.35
	private static final float SPRINT_STEPS = 0.45f; // 1.43

	public static final RenderStateDataKey<Pose> KEY = RenderStateDataKey.create(() -> "malady running");

	private static final class Look {
		private float steps;
		private float stepsBefore;
		private float walk;
		private float walkBefore;
		private float run;
		private float runBefore;
		private float sprint;
		private float sprintBefore;
		private float slide;
		private float slideBefore;
		private float yaw;
		private float phase;
		private float phaseBefore;
		private float air;
		private float airBefore;
		private float climbs;
		private float climbsBefore;
		private float lands;
		private float landsBefore;
		private int airborne;
		private boolean leftLeads;
		/** Ticks in which the low pose still comes from the slide. */
		private int slid;
		/** Minecraft's swimming fades out slowly, and is not to be seen after a slide. */
		private boolean hidesSwimming;
	}

	private static final Map<Player, Look> LOOKS = new WeakHashMap<>();

	private Running() {
	}

	static void clear() {
		LOOKS.clear();
	}

	static void tick(ClientLevel level) {
		for (Player player : level.players()) {
			Look look = LOOKS.computeIfAbsent(player, key -> new Look());
			double x = player.getX() - player.xo;
			double z = player.getZ() - player.zo;
			float yaw = player.yBodyRot * Mth.DEG_TO_RAD;
			double ahead = -Mth.sin(yaw) * x + Mth.cos(yaw) * z;
			boolean steps = Math.abs(ahead) > 0.07 && Math.abs(ahead) < 1 && !player.isCrouching() && !player.isPassenger() && !player.isInWater() && !player.getAbilities().flying && !player.isFallFlying() && !player.onClimbable()
					&& player.getPose() == net.minecraft.world.entity.Pose.STANDING;
			boolean walks = steps && ahead > 0;
			boolean runs = walks && player.isSprinting();
			if (steps && look.steps < 0.02f && look.air == 0) {
				look.phase = player.walkAnimation.position() * MINECRAFT_STEPS; // goes on with the step Minecraft has made
			}
			look.stepsBefore = look.steps;
			look.steps += ((steps ? 1 : 0) - look.steps) * 0.3f;
			look.walkBefore = look.walk;
			look.walk += ((walks ? 1 : 0) - look.walk) * 0.3f;
			look.runBefore = look.run;
			look.run += ((runs ? 1 : 0) - look.run) * 0.3f;
			look.sprintBefore = look.sprint;
			look.sprint += ((runs && Pace.sprints(player) ? 1 : 0) - look.sprint) * 0.2f; // it takes some steps to get faster
			jump(player, look);
			look.phaseBefore = look.phase;
			look.phase += (steps && ahead < 0 ? -1 : 1) * player.walkAnimation.speed() * Mth.lerp(look.run, WALK_STEPS, Mth.lerp(look.sprint, JOG_STEPS, SPRINT_STEPS)) * (1 - look.air); // a leap holds the step
			Agility.Sliding sliding = Agility.sliding(player);
			look.slideBefore = look.slide;
			look.slide = Mth.approach(look.slide, sliding == null ? 0 : 1, sliding == null ? 0.2f : 0.34f);
			look.slid = Math.max(0, look.slid - 1);
			if (sliding != null) {
				look.yaw = sliding.yaw();
				look.slid = 4;
				look.hidesSwimming = true;
				dust(level, player);
			} else if (player.getSwimAmount(1) == 0 || player.isInWater() || look.slid == 0 && player.isVisuallyCrawling()) {
				look.hidesSwimming = false;
			}
		}
	}

	private static void jump(Player player, Look look) {
		boolean falls = !player.onGround() && !player.isInWater() && !player.isPassenger() && !player.isFallFlying() && !player.getAbilities().flying && !player.onClimbable() && !player.isSleeping()
				&& Agility.sliding(player) == null && AgilityClient.over(player, 1) == null && Hanging.of(player, 1) == null;
		look.airborne = falls ? look.airborne + 1 : 0;
		double up = player.getY() - player.yo;
		boolean jumps = falls && (up > 0.05 || look.airborne > 5 || look.air > 0); // stairs down are no jump
		if (jumps && look.air == 0) {
			look.leftLeads = Mth.cos(look.phase) < 0;
			look.climbs = look.climbsBefore = (float) up;
		}
		look.climbsBefore = look.climbs;
		look.climbs = Mth.lerp(0.6f, look.climbs, (float) up);
		look.landsBefore = look.lands;
		look.lands = player.onGround() && look.airBefore > 0.6f && look.lands == 0 && look.air == 1 ? 1 : Math.max(0, look.lands - 0.17f);
		look.airBefore = look.air;
		look.air = Mth.approach(look.air, jumps ? 1 : 0, jumps ? 0.34f : 0.3f);
	}

	private static void dust(ClientLevel level, Player player) {
		BlockState ground = level.getBlockState(player.getOnPos());
		if (!player.onGround() || ground.getRenderShape() == RenderShape.INVISIBLE) {
			return;
		}
		var random = level.getRandom();
		for (int i = 0; i < 3; i++) {
			level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, ground), player.getX() + (random.nextDouble() - 0.5) * 0.7, player.getY() + 0.1, player.getZ() + (random.nextDouble() - 0.5) * 0.7,
					(player.getX() - player.xo) * 2, 0.9 + random.nextDouble(), (player.getZ() - player.zo) * 2);
		}
	}

	/** Whether the low pose of a player is that of a slide, not of crawling. */
	static boolean slid(Player player) {
		Look look = LOOKS.get(player);
		return look != null && look.slid > 0;
	}

	public static boolean hidesSwimming(Player player) {
		Look look = LOOKS.get(player);
		return look != null && look.hidesSwimming;
	}

	/** Null for a player of whom nothing is known yet. */
	public static Pose of(Player player, float partialTick) {
		Look look = LOOKS.get(player);
		return look == null ? null : new Pose(Mth.lerp(partialTick, look.stepsBefore, look.steps), Mth.lerp(partialTick, look.walkBefore, look.walk), Mth.lerp(partialTick, look.runBefore, look.run), Mth.lerp(partialTick, look.sprintBefore, look.sprint),
				(float) Mth.smoothstep(Mth.lerp(partialTick, look.slideBefore, look.slide)), look.yaw, Mth.lerp(partialTick, look.phaseBefore, look.phase),
				(float) Mth.smoothstep(Mth.lerp(partialTick, look.airBefore, look.air)), Mth.lerp(partialTick, look.climbsBefore, look.climbs), Mth.lerp(partialTick, look.landsBefore, look.lands), look.leftLeads);
	}
}
