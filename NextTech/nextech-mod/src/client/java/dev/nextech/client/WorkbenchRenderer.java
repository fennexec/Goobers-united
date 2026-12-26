package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.content.workbench.WorkbenchBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** The workbench: a machine of the kit, and on it the materials that become something under the press, on the winder or under the hammer. */
final class WorkbenchRenderer implements BlockEntityRenderer<WorkbenchBlockEntity, WorkbenchRenderer.State> {
	/** Of the work in hand: until when the materials come, when they are gone, and from when on the finished thing is taken away. */
	private static final float COME = 0.16f;
	private static final float TURN = 0.55f;
	private static final float TURNED = 0.75f;
	private static final float GO = 0.9f;
	private static final int PILE = 3;

	/** An item on the bench: its place in pixels, its size, and how it lies. */
	private record Lying(ItemStackRenderState item, Vec3 at, float size, float yaw, float roll, boolean upright) {
	}

	/** What to draw. */
	static final class State extends BlockEntityRenderState {
		private KitRenderer.@Nullable State kit;
		private final List<Lying> lying = new ArrayList<>();
	}

	private final KitRenderer kit;
	private final ItemModelResolver items;

	WorkbenchRenderer(BlockEntityRendererProvider.Context context) {
		kit = new KitRenderer(context);
		items = context.itemModelResolver();
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public boolean shouldRenderOffScreen() {
		return true;
	}

	@Override
	public int getViewDistance() {
		return MovingParts.VIEW_DISTANCE;
	}

	@Override
	public void extractRenderState(WorkbenchBlockEntity bench, State state, float partial, Vec3 camera, ModelFeatureRenderer.@Nullable CrumblingOverlay breaking) {
		BlockEntityRenderer.super.extractRenderState(bench, state, partial, camera, breaking);
		state.kit = state.kit == null ? kit.createRenderState() : state.kit;
		kit.extractRenderState(bench, state.kit, partial, camera, breaking);
		state.lying.clear();
		WorkbenchBlockEntity.Scene scene = bench.scene();
		if (scene.result().isEmpty() || bench.getLevel() == null) {
			return;
		}
		float t = bench.shown(partial);
		Vec3 spot = WorkbenchBlockEntity.spot(scene.station());
		boolean upright = scene.station().equals("winder"); // it turns on the spindle
		float roll = upright ? (float) (bench.movement("winder", 0, partial) * 360) : 0;
		float struck = upright ? 0 : 0.06f * Math.max(0, Mth.sin((float) (t * scene.strokes() * 2 * Math.PI))); // pressed flat for a moment
		if (t < TURNED) {
			float come = smooth(Math.min(1, t / COME));
			float left = 1 - smooth(Math.clamp((t - TURN) / (TURNED - TURN), 0, 1));
			int count = scene.needs().size();
			for (int i = 0; i < count; i++) {
				double angle = 2 * Math.PI * i / count + 0.6;
				double wide = count == 1 ? 0 : 2.6 * (1 - 0.6 * smooth(Math.clamp(t / TURN, 0, 1))); // they move together
				Vec3 at = spot.add(wide * Math.cos(angle), 0.35 * i + 5 * (1 - come), wide * Math.sin(angle) + 4 * (1 - come));
				pile(bench, state, scene.needs().get(i), at, (0.3f - struck) * left * come, 40 * i, roll, upright);
			}
		}
		if (t > TURN) {
			float there = smooth(Math.clamp((t - TURN) / (TURNED - TURN), 0, 1));
			float go = smooth(Math.clamp((t - GO) / (1 - GO), 0, 1));
			pile(bench, state, scene.result(), spot.add(0, 0.4 + 4 * go, -5 * go), (0.42f - struck) * there * (1 - 0.7f * go), 0, roll * (1 - go), upright);
		}
	}

	private void pile(WorkbenchBlockEntity bench, State state, ItemStack stack, Vec3 at, float size, float yaw, float roll, boolean upright) {
		if (size < 0.02f) {
			return;
		}
		int count = upright ? 1 : Math.min(PILE, Math.ceilDiv(stack.getCount(), 4));
		for (int i = 0; i < count; i++) {
			ItemStackRenderState item = new ItemStackRenderState();
			items.updateForTopItem(item, stack, ItemDisplayContext.FIXED, bench.getLevel(), null, i);
			state.lying.add(new Lying(item, at.add(0.5 * i, 0.55 * i, 0.3 * i), size, yaw + 13 * i, roll, upright));
		}
	}

	private static float smooth(float x) {
		return x * x * (3 - 2 * x);
	}

	@Override
	public void submit(State state, PoseStack pose, SubmitNodeCollector out, CameraRenderState camera) {
		if (state.kit == null) {
			return;
		}
		kit.submit(state.kit, pose, out, camera);
		if (state.lying.isEmpty()) {
			return;
		}
		pose.pushPose();
		ScreenCanvas.face(pose, state.blockState.getValue(dev.nextech.mod.api.machine.MachineKitBlock.FACING));
		for (Lying lying : state.lying) {
			pose.pushPose();
			pose.translate(lying.at.x / 16, lying.at.y / 16, lying.at.z / 16);
			if (lying.upright) {
				pose.mulPose(Axis.XP.rotationDegrees(lying.roll));
			} else {
				pose.mulPose(Axis.YP.rotationDegrees(180 + lying.yaw));
				if (!lying.item.usesBlockLight()) { // a picture is laid down; what has a shape lies as it is
					pose.mulPose(Axis.XP.rotationDegrees(90));
				}
			}
			pose.scale(lying.size, lying.size, lying.size);
			lying.item.submit(pose, out, state.lightCoords, OverlayTexture.NO_OVERLAY, 0);
			pose.popPose();
		}
		pose.popPose();
	}

	/** Sparks and smoke where somebody solders. */
	static void tick(MachineKitBlockEntity machine) {
		if (!(machine instanceof WorkbenchBlockEntity bench) || bench.getLevel() == null || bench.scene().rate() <= 0 || Minecraft.getInstance().player == null
				|| Minecraft.getInstance().player.distanceToSqr(bench.middle()) > 24 * 24) {
			return;
		}
		String station = bench.scene().station();
		float t = bench.shown(0);
		long time = bench.getLevel().getGameTime();
		if (t < COME || t > GO || station.equals("winder") || time % (station.equals("soldering") ? 4 : 14) != 0) {
			return;
		}
		Vec3 at = KitClient.world(bench, WorkbenchBlockEntity.spot(station).add(Mth.sin(time * 0.7f) * 1.5, 1, 0));
		bench.getLevel().addParticle(station.equals("soldering") ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.CRIT, at.x, at.y, at.z, 0, 0.05, 0);
		if (station.equals("soldering") && time % 8 == 0) {
			bench.getLevel().addParticle(ParticleTypes.SMOKE, at.x, at.y, at.z, 0, 0.02, 0);
		}
	}
}
