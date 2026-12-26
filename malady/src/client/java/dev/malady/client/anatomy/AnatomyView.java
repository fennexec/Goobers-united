package dev.malady.client.anatomy;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.malady.Malady;
import dev.malady.anatomy.Anatomy;
import dev.malady.anatomy.Organ;
import dev.malady.hunting.Shot;
import dev.malady.injury.BodyPart;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.List;
import java.util.Set;

/** Looks into bodies, to see whether the organs are where they belong: {@code /anatomy}, for operators, as it also shows who stands behind a wall. */
public final class AnatomyView {
	private static final double NEAR = 24;
	private static final int OPERATOR = 2;
	/** After skins and clothes, which would hide it. */
	private static final int LAST = 1000;
	/** The corners of each side, as low (0) or high (1) ends of x, y, z. */
	private static final int[][][] SIDES = {
			{{0, 0, 1}, {0, 0, 0}, {1, 0, 0}, {1, 0, 1}},
			{{0, 1, 0}, {0, 1, 1}, {1, 1, 1}, {1, 1, 0}},
			{{1, 1, 0}, {1, 0, 0}, {0, 0, 0}, {0, 1, 0}},
			{{0, 1, 1}, {0, 0, 1}, {1, 0, 1}, {1, 1, 1}},
			{{0, 1, 0}, {0, 0, 0}, {0, 0, 1}, {0, 1, 1}},
			{{1, 1, 1}, {1, 0, 1}, {1, 0, 0}, {1, 1, 0}}};
	private static final int[] SHADE = {50, 100, 80, 80, 65, 65};

	/** Drawn as if it was nearer than all else, but one organ still covers another. */
	private static final RenderType INSIDE = RenderType.create("malady_inside", 1 << 18, RenderPipelines.register(RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
			.withLocation(Malady.id("pipeline/inside")).withCull(false).withDepthBias(0, -7.0E6f).build()), RenderType.CompositeState.builder().createCompositeState(false));

	private static boolean shown;

	private AnatomyView() {
	}

	public static void register() {
		OrganModel.register();
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> dispatcher.register(ClientCommandManager.literal("anatomy")
				.requires(source -> source.getPlayer().hasPermissions(OPERATOR)).executes(command -> {
					show(!shown);
					command.getSource().sendFeedback(Component.translatable(shown ? "commands.malady.anatomy.on" : "commands.malady.anatomy.off"));
					return 1;
				})));
	}

	public static void show(boolean show) {
		shown = show;
	}

	/** @param camera where it is; the pose is there too */
	public static void submit(PoseStack poses, Vec3 camera, SubmitNodeCollector collector) {
		Minecraft client = Minecraft.getInstance();
		if (!shown || client.level == null || client.player == null || !client.player.hasPermissions(OPERATOR)) {
			return;
		}
		float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		for (LivingEntity entity : client.level.getEntitiesOfClass(LivingEntity.class, client.player.getBoundingBox().inflate(NEAR), LivingEntity::isAlive)) {
			Anatomy anatomy = entity == client.player && !client.gameRenderer.getMainCamera().isDetached() ? null : Anatomy.of(entity);
			if (anatomy != null) {
				Vec3 feet = entity.getPosition(partialTick).subtract(camera);
				collector.order(LAST).submitCustomGeometry(poses, RenderType.textBackgroundSeeThrough(), (pose, buffer) -> draw(pose, buffer, anatomy, entity, feet));
			}
		}
	}

	private static void draw(PoseStack.Pose pose, VertexConsumer buffer, Anatomy anatomy, LivingEntity entity, Vec3 feet) {
		for (Anatomy.Part part : anatomy.parts()) {
			box(pose, buffer, anatomy.place(entity, part, feet), part.box(), 0x30FFFFFF);
		}
		for (Anatomy.Part part : anatomy.parts()) {
			Matrix4d place = anatomy.place(entity, part, feet);
			for (Anatomy.Inside inside : part.inside()) {
				box(pose, buffer, place, inside.box(), (inside.organ().bone() ? 0x50000000 : 0xB0000000) | inside.organ().colour());
			}
		}
	}

	/**
	 * Into one body, with the ways through it.
	 *
	 * @param hit    the organs that keep their colours
	 * @param weight 0 to 1, to fade it in
	 */
	public static void inside(PoseStack poses, SubmitNodeCollector collector, Anatomy anatomy, LivingEntity body, Vec3 feet, Set<Organ> hit, List<Shot> shots, float weight) {
		boolean lies = anatomy.parts().stream().filter(part -> part.part() == BodyPart.TORSO).anyMatch(part -> part.box().to().z - part.box().from().z > part.box().to().y - part.box().from().y);
		collector.order(LAST).submitCustomGeometry(poses, INSIDE, (pose, buffer) -> {
			Matrix4d whole = anatomy.body(body, feet);
			for (boolean bones : new boolean[] {false, true}) { // one looks through those, so they come last
				for (Anatomy.Part part : anatomy.parts()) {
					Matrix4d place = anatomy.place(body, part, feet);
					Matrix4d into = new Matrix4d(place).invert().mul(whole);
					List<OrganModel.Way> ways = shots.stream().map(shot -> new OrganModel.Way(moved(into, shot.in()), moved(into, shot.out()))).toList();
					Matrix4f near = new Matrix4f(place);
					for (Anatomy.Inside inside : part.inside()) {
						if (inside.organ().bone() == bones) {
							boolean struck = hit.contains(inside.organ());
							OrganModel.draw(pose, buffer, near, inside, lies && part.part() == BodyPart.TORSO, lies, (bones ? 0.5f : 1) * weight, struck || bones ? 0 : 0.35f, struck ? ways : List.of());
						}
					}
				}
			}
		});
		collector.order(LAST + 1).submitCustomGeometry(poses, RenderType.textBackgroundSeeThrough(), (pose, buffer) -> {
			Matrix4d place = anatomy.body(body, feet);
			for (Shot shot : shots) {
				line(pose, buffer, place, shot, weight);
			}
		});
	}

	private static Vector3f moved(Matrix4d by, Vector3f point) {
		return new Vector3f(by.transformPosition(new Vector3d(point)));
	}

	/** Thin inside of the body, and a mark where it went in. */
	private static void line(PoseStack.Pose pose, VertexConsumer buffer, Matrix4d place, Shot shot, float weight) {
		Vector3d in = new Vector3d(shot.in());
		Vector3d way = new Vector3d(shot.out()).sub(in);
		double length = way.length();
		if (length < 0.01) {
			return;
		}
		Matrix4d along = new Matrix4d(place).translate(in).rotate(new Quaterniond().rotationTo(new Vector3d(0, 0, 1), way.normalize()));
		float far = (float) length;
		box(pose, buffer, along, new Anatomy.Box(new Vector3f(-0.16f, -0.16f, -8), new Vector3f(0.16f, 0.16f, 0)), (int) (0x70 * weight) << 24 | 0xFFE9A0);
		box(pose, buffer, along, new Anatomy.Box(new Vector3f(-0.1f, -0.1f, 0), new Vector3f(0.1f, 0.1f, far)), (int) (0xC0 * weight) << 24 | 0xFFD23C);
		box(pose, buffer, along, new Anatomy.Box(new Vector3f(-0.6f, -0.6f, -0.15f), new Vector3f(0.6f, 0.6f, 0.15f)), (int) (0xFF * weight) << 24 | 0xFF5A3C);
	}

	private static void box(PoseStack.Pose pose, VertexConsumer buffer, Matrix4d place, Anatomy.Box box, int colour) {
		for (int side = 0; side < SIDES.length; side++) {
			int shade = SHADE[side];
			int shaded = colour & 0xFF000000 | (colour >> 16 & 255) * shade / 100 << 16 | (colour >> 8 & 255) * shade / 100 << 8 | (colour & 255) * shade / 100;
			for (int[] corner : SIDES[side]) {
				Vector3d at = place.transformPosition(new Vector3d((corner[0] == 0 ? box.from() : box.to()).x, (corner[1] == 0 ? box.from() : box.to()).y, (corner[2] == 0 ? box.from() : box.to()).z));
				buffer.addVertex(pose, (float) at.x, (float) at.y, (float) at.z).setColor(shaded).setLight(LightTexture.FULL_BRIGHT);
			}
		}
	}
}
