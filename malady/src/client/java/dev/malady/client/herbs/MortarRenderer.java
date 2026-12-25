package dev.malady.client.herbs;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.Malady;
import dev.malady.client.hearth.WorkClient;
import dev.malady.hearth.Work;
import dev.malady.herbs.Herb;
import dev.malady.herbs.Mortar;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** The pestle, which goes with the hand of whoever grinds, and what is in the bowl. */
final class MortarRenderer implements BlockEntityRenderer<Mortar.Entity, MortarRenderer.State> {
	static final class State extends BlockEntityRenderState {
		final ItemStackRenderState pestle = new ItemStackRenderState();
		final ItemStackRenderState herb = new ItemStackRenderState();
		final ItemStackRenderState paste = new ItemStackRenderState();
		Pestle at;
		int herbs;
		int ground;
	}

	private final ItemModelResolver items;

	MortarRenderer(BlockEntityRendererProvider.Context context) {
		items = context.itemModelResolver();
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	/** A model of tools/herbs.py that belongs to no item. */
	private static ItemStack look(String model) {
		ItemStack stack = new ItemStack(Items.STICK);
		stack.set(DataComponents.ITEM_MODEL, Malady.id(model));
		return stack;
	}

	@Override
	public void extractRenderState(Mortar.Entity mortar, State state, float partialTick, Vec3 camera, ModelFeatureRenderer.CrumblingOverlay crumbling) {
		BlockEntityRenderer.super.extractRenderState(mortar, state, partialTick, camera, crumbling);
		state.at = Pestle.REST;
		for (Player player : mortar.getLevel().players()) {
			WorkClient.Pose work = WorkClient.pose(player, partialTick);
			if (work != null && work.kind() == Work.Kind.GRIND && work.at().equals(mortar.getBlockPos())) {
				state.at = Pestle.at(work.ticks(), work.weight());
			}
		}
		items.updateForTopItem(state.pestle, look("mortar_pestle"), ItemDisplayContext.NONE, mortar.getLevel(), null, 0);
		Herb herb = mortar.herb();
		state.herbs = mortar.done() ? 0 : mortar.count();
		state.ground = mortar.ground();
		if (herb != null) {
			items.updateForTopItem(state.herb, new ItemStack(herb.plant()), ItemDisplayContext.NONE, mortar.getLevel(), null, 0);
			items.updateForTopItem(state.paste, look("paste_" + herb.getSerializedName()), ItemDisplayContext.NONE, mortar.getLevel(), null, 0);
		}
	}

	@Override
	public void submit(State state, PoseStack poses, SubmitNodeCollector collector, CameraRenderState camera) {
		poses.pushPose();
		poses.scale(1 / 16f, 1 / 16f, 1 / 16f);
		float fine = (float) state.ground / Mortar.FINE;
		for (int i = 0; i < state.herbs; i++) { // they get shorter the longer one grinds
			float around = i * Mth.TWO_PI / 3 + 0.5f;
			Quaternionf turn = new Quaternionf().rotateY(-around + Mth.HALF_PI).rotateX(0.75f + 0.5f * fine);
			draw(state.herb, new Vector3f(8 + 1.2f * Mth.cos(around), 5.6f - 2.2f * fine, 8 + 1.2f * Mth.sin(around)), turn, 9 - 4 * fine, state, poses, collector);
		}
		if (state.ground > 0) {
			draw(state.paste, new Vector3f(8, 2.6f + 1.4f * fine, 8), new Quaternionf(), 16, state, poses, collector);
		}
		draw(state.pestle, state.at.along(0.5f), new Quaternionf().rotationTo(new Vector3f(0, 1, 0), state.at.way()), 16, state, poses, collector);
		poses.popPose();
	}

	/** An item, of which the middle is drawn at a place, in pixels. */
	private static void draw(ItemStackRenderState item, Vector3f at, Quaternionf turn, float size, State state, PoseStack poses, SubmitNodeCollector collector) {
		poses.pushPose();
		poses.translate(at.x, at.y, at.z);
		poses.mulPose(turn);
		poses.scale(size, size, size);
		item.submit(poses, collector, state.lightCoords, OverlayTexture.NO_OVERLAY, 0);
		poses.popPose();
	}
}
