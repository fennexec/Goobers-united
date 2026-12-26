package dev.malady.client.anatomy;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.malady.anatomy.Anatomy;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.joml.Vector3d;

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

	private static boolean shown;

	private AnatomyView() {
	}

	public static void register() {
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
