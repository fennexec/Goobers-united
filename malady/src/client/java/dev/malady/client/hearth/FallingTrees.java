package dev.malady.client.hearth;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.hearth.FallPayload;
import dev.malady.hearth.TreeFall;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.List;

/** Trees on their way to the ground. */
public final class FallingTrees {
	/** How long one lies there before it is gone, so that it is not gone before its logs are seen. */
	private static final int REST = 4;

	private static final class Tree {
		final TreeFall fall;
		final List<FallPayload.Part> seen = new ArrayList<>();
		final int[] colours;
		final int light;
		final int ticks;
		int age;

		Tree(ClientLevel level, FallPayload payload) {
			fall = payload.fall();
			ticks = fall.ticks();
			LongSet all = new LongOpenHashSet();
			payload.parts().forEach(part -> all.add(part.pos().asLong()));
			for (FallPayload.Part part : payload.parts()) { // not what is hidden between the others
				if (!java.util.Arrays.stream(Direction.values()).allMatch(side -> all.contains(part.pos().relative(side).asLong()))) {
					seen.add(part);
				}
			}
			colours = seen.stream().mapToInt(part -> Minecraft.getInstance().getBlockColors().getColor(part.state(), level, part.pos(), 0)).toArray();
			light = LevelRenderer.getLightColor(level, BlockPos.containing(fall.foot()).above());
		}
	}

	private static final List<Tree> TREES = new ArrayList<>();

	private FallingTrees() {
	}

	static void add(ClientLevel level, FallPayload payload) {
		TREES.add(new Tree(level, payload));
	}

	/** For the pictures. */
	public static int count() {
		return TREES.size();
	}

	static void tick(Minecraft client) {
		if (client.level == null) {
			TREES.clear();
			return;
		}
		if (client.isPaused()) {
			return;
		}
		for (Tree tree : TREES) {
			tree.age++;
			boolean lands = tree.age == tree.ticks;
			float angle = tree.fall.angle(tree.age);
			int every = lands ? 3 : 40;
			for (FallPayload.Part part : tree.seen) {
				if (client.level.random.nextInt(every) == 0 && (lands || part.state().getBlock() instanceof LeavesBlock)) {
					Vec3 at = tree.fall.turned(Vec3.atCenterOf(part.pos()), angle);
					for (int i = 0; i < (lands ? 3 : 1); i++) {
						if (lands && i == 0) { // and dust from the ground
							client.level.addParticle(ParticleTypes.POOF, at.x, at.y - 0.3, at.z, 0.12 * (client.level.random.nextDouble() - 0.5), 0.03, 0.12 * (client.level.random.nextDouble() - 0.5));
						}
						client.level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, part.state()), at.x + client.level.random.nextFloat() - 0.5, at.y, at.z + client.level.random.nextFloat() - 0.5,
								0, lands ? 0.15 : 0, 0);
					}
				}
			}
		}
		TREES.removeIf(tree -> tree.age > tree.ticks + REST);
	}

	/** @param camera where it is; the pose is there too */
	public static void submit(PoseStack poses, Vec3 camera, SubmitNodeCollector collector) {
		Minecraft client = Minecraft.getInstance();
		float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		for (Tree tree : TREES) {
			Vec3 foot = tree.fall.foot();
			float angle = Mth.lerp(partialTick, tree.fall.angle(tree.age), tree.fall.angle(tree.age + 1));
			poses.pushPose();
			poses.translate(foot.x - camera.x, foot.y - camera.y, foot.z - camera.z);
			// Around the level line across the way, so that the top goes ahead
			poses.mulPose(new Quaternionf().rotationAxis(angle, Mth.sin(tree.fall.way()), 0, -Mth.cos(tree.fall.way())));
			for (int i = 0; i < tree.seen.size(); i++) {
				BlockPos pos = tree.seen.get(i).pos();
				BlockState state = tree.seen.get(i).state();
				int colour = tree.colours[i];
				poses.pushPose();
				poses.translate(pos.getX() - foot.x, pos.getY() - foot.y, pos.getZ() - foot.z);
				collector.submitBlockModel(poses, Sheets.cutoutBlockSheet(), client.getBlockRenderer().getBlockModel(state), (colour >> 16 & 255) / 255f, (colour >> 8 & 255) / 255f, (colour & 255) / 255f,
						tree.light, OverlayTexture.NO_OVERLAY, 0);
				poses.popPose();
			}
			poses.popPose();
		}
	}
}
