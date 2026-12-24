package dev.malady.client.device;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.malady.device.DeviceBlock;
import dev.malady.device.StockedDevice;
import net.fabricmc.fabric.api.client.model.loading.v1.ExtraModelKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** A device with a door that swings and things behind it. */
final class CabinetRenderer<T extends StockedDevice> implements BlockEntityRenderer<T, CabinetRenderer.State> {
	/** Where things stand, in pixels of the model: x, y, z. */
	static final float[][] SHELVES = places(new float[] {10.2f, 5.9f, 1.6f}, new float[] {3.9f, 8, 12.1f}, new float[] {9});
	static final float[][] TRAY = places(new float[] {5.8f}, new float[] {4.9f, 9.1f}, new float[] {11, 6});
	private static final float SIZE = 0.24f;

	static final class State extends BlockEntityRenderState {
		final List<ItemStackRenderState> items = new ArrayList<>();
		float door;
	}

	interface Door<T> {
		/** 0 closed, 1 wide open. */
		float open(T device, float partialTick);
	}

	private final ItemModelResolver items;
	private final ExtraModelKey<BlockStateModel> model;
	private final float hinge;
	private final float widest;
	private final float[][] places;
	private final Door<T> door;

	/**
	 * @param hinge  x of the hinge, in pixels
	 * @param widest degrees
	 */
	CabinetRenderer(BlockEntityRendererProvider.Context context, ExtraModelKey<BlockStateModel> model, float hinge, float widest, float[][] places, Door<T> door) {
		this.items = context.itemModelResolver();
		this.model = model;
		this.hinge = hinge;
		this.widest = widest;
		this.places = places;
		this.door = door;
	}

	private static float[][] places(float[] heights, float[] across, float[] deep) {
		List<float[]> all = new ArrayList<>();
		for (float y : heights) {
			for (float z : deep) {
				for (float x : across) {
					all.add(new float[] {x, y, z});
				}
			}
		}
		return all.toArray(new float[0][]);
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(T device, State state, float partialTick, Vec3 camera, ModelFeatureRenderer.CrumblingOverlay crumbling) {
		BlockEntityRenderer.super.extractRenderState(device, state, partialTick, camera, crumbling);
		state.door = door.open(device, partialTick);
		state.items.clear();
		for (ItemStack stack : device.items()) {
			if (!stack.isEmpty() && state.items.size() < places.length) {
				ItemStackRenderState item = new ItemStackRenderState();
				items.updateForTopItem(item, stack, ItemDisplayContext.ON_SHELF, device.getLevel(), null, state.items.size());
				state.items.add(item);
			}
		}
	}

	@Override
	public void submit(State state, PoseStack poses, SubmitNodeCollector collector, CameraRenderState camera) {
		poses.pushPose();
		poses.translate(0.5f, 0, 0.5f);
		poses.mulPose(Axis.YP.rotationDegrees(-state.blockState.getValue(DeviceBlock.FACING).toYRot()));
		poses.translate(-0.5f, 0, -0.5f);
		for (int i = 0; i < state.items.size(); i++) {
			ItemStackRenderState item = state.items.get(i);
			poses.pushPose();
			poses.translate(places[i][0] / 16, places[i][1] / 16, places[i][2] / 16);
			poses.mulPose(Axis.YP.rotationDegrees(180));
			poses.scale(SIZE, SIZE, SIZE);
			poses.translate(0, -item.getModelBoundingBox().minY, 0);
			item.submit(poses, collector, state.lightCoords, OverlayTexture.NO_OVERLAY, 0);
			poses.popPose();
		}
		BlockStateModel panel = Minecraft.getInstance().getModelManager().getModel(model);
		if (panel != null) {
			poses.translate(hinge / 16, 0, 14 / 16f);
			poses.mulPose(Axis.YP.rotationDegrees(-widest * (float) net.minecraft.util.Mth.smoothstep(state.door)));
			poses.translate(-hinge / 16, 0, -14 / 16f);
			collector.submitBlockModel(poses, Sheets.translucentItemSheet(), panel, 1, 1, 1, state.lightCoords, OverlayTexture.NO_OVERLAY, 0);
		}
		poses.popPose();
	}
}
