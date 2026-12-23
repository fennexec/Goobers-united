package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.nextech.mod.content.machine.ChargingPadBlockEntity;
import dev.nextech.mod.content.machine.MachineBlock;
import dev.nextech.mod.content.network.NetworkContent;
import net.minecraft.client.renderer.SubmitNodeCollector;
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
import org.jetbrains.annotations.Nullable;

/** What lies on a charging pad: a laptop shut, as it is carried; any other item flat. */
final class ChargingPadRenderer implements BlockEntityRenderer<ChargingPadBlockEntity, ChargingPadRenderer.State> {
	/** What to draw. */
	static final class State extends BlockEntityRenderState {
		private boolean laptop;
		private final ItemStackRenderState item = new ItemStackRenderState();
	}

	private final ItemModelResolver items;

	ChargingPadRenderer(BlockEntityRendererProvider.Context context) {
		this.items = context.itemModelResolver();
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(ChargingPadBlockEntity pad, State state, float partial, Vec3 camera, ModelFeatureRenderer.@Nullable CrumblingOverlay breaking) {
		BlockEntityRenderer.super.extractRenderState(pad, state, partial, camera, breaking);
		ItemStack stack = pad.getItem(0);
		state.laptop = stack.is(NetworkContent.LAPTOP.asItem());
		items.updateForTopItem(state.item, state.laptop ? ItemStack.EMPTY : stack, ItemDisplayContext.FIXED, pad.getLevel(), null, 0);
	}

	@Override
	public void submit(State state, PoseStack pose, SubmitNodeCollector out, CameraRenderState camera) {
		pose.pushPose();
		ScreenCanvas.face(pose, state.blockState.getValue(MachineBlock.FACING));
		if (state.laptop) {
			pose.translate(0.5f, 3 / 16f, 0.5f);
			pose.scale(0.9f, 0.9f, 0.9f);
			pose.translate(-0.5f, 0, -7 / 16f);
			MovingParts.draw(MovingParts.LAPTOP_BASE, pose, out, state.lightCoords);
			MovingParts.lid(pose, 0);
			MovingParts.draw(MovingParts.LID, pose, out, state.lightCoords);
		} else if (!state.item.isEmpty()) {
			pose.translate(0.5f, 3.6f / 16, 0.5f);
			pose.mulPose(Axis.XP.rotationDegrees(90));
			pose.scale(0.6f, 0.6f, 0.6f);
			state.item.submit(pose, out, state.lightCoords, OverlayTexture.NO_OVERLAY, 0);
		}
		pose.popPose();
	}
}
