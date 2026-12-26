package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.nextech.mod.api.machine.BuildPlan;
import dev.nextech.mod.api.machine.MachineKit;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.api.machine.MachinePanelItem;
import dev.nextech.mod.content.kit.FrameSite;
import dev.nextech.mod.content.kit.KitContent;
import dev.nextech.mod.content.kit.MachineSpaceBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Shows in the world where a machine would stand: with its first part in hand among the frames the player aims at, and with
 * frames in hand for the machine chosen in the menu.
 */
public final class KitSite {
	private static @Nullable MachineKit<?> wanted;
	private static @Nullable FrameSite site;
	/** What of the machine is shown when no frame is missing. */
	private static BuildPlan.@Nullable Part part;

	private record Cover(MachineKitBlockEntity machine, ResourceLocation model, BlockPos cell, Direction side) {
	}

	/** Where the panel in hand would go. */
	private static @Nullable Cover cover;

	private KitSite() {
	}

	/** From now on shows where the frames of a machine go. */
	static void want(MachineKit<?> kit) {
		wanted = kit;
		tell(Component.literal("Hold Machine Frames and look where the ").append(kit.block().getName()).append(" shall stand"));
	}

	/** @return how many frames are missing at the place that is shown, or -1 if none is shown */
	public static int missing() {
		return site == null ? -1 : site.missing().size();
	}

	private static void tell(Component text) {
		if (Minecraft.getInstance().player != null) {
			Minecraft.getInstance().player.displayClientMessage(text, true);
		}
	}

	static void tick(Minecraft client) {
		site = null;
		part = null;
		cover = null;
		LocalPlayer player = client.player;
		if (player == null || client.level == null) {
			wanted = null;
			return;
		}
		if (!(client.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
			return;
		}
		BlockPos at = hit.getBlockPos();
		if (player.getMainHandItem().getItem() instanceof MachinePanelItem panel) {
			BlockState state = client.level.getBlockState(at);
			MachineKitBlockEntity machine = state.getBlock() instanceof MachineSpaceBlock ? MachineSpaceBlock.machine(client.level, at, state)
					: client.level.getBlockEntity(at) instanceof MachineKitBlockEntity m ? m : null;
			if (machine != null && machine.kit().framed() && machine.finished() && hit.getDirection() != Direction.DOWN) {
				MachineKitBlockEntity.Panel there = machine.panelAt(hit);
				cover = there != null && there.item().is(panel) ? null : new Cover(machine, panel.model(), machine.cellAt(hit), machine.sideAt(hit));
			}
			return;
		}
		if (client.level.getBlockState(at).is(KitContent.FRAME)) {
			ItemStack stack = player.getMainHandItem().isEmpty() ? player.getOffhandItem() : player.getMainHandItem();
			site = FrameSite.find(client.level, at, stack, player);
			if (site != null) {
				part = FrameSite.plan(client.level, site.kit()).steps().getFirst().part(stack).orElse(null);
				return;
			}
		} else if (!client.level.getBlockState(at).canBeReplaced()) {
			at = at.relative(hit.getDirection());
		}
		if (wanted == null || !player.getMainHandItem().is(KitContent.FRAME_ITEM) && !player.getOffhandItem().is(KitContent.FRAME_ITEM)) {
			return;
		}
		FrameSite found = FrameSite.find(client.level, at, wanted, player);
		if (!found.missing().isEmpty()) {
			site = found;
			return;
		}
		List<BuildPlan.Step> steps = FrameSite.plan(client.level, wanted).steps();
		if (!steps.isEmpty()) {
			tell(Component.literal("All frames are there. Now use the ").append(new ItemStack(steps.getFirst().parts().getFirst().item()).getHoverName()).append(" on them"));
		}
		wanted = null;
	}

	/** Draws it. */
	public static void draw(PoseStack pose, Vec3 camera, SubmitNodeCollector out) {
		Minecraft client = Minecraft.getInstance();
		FrameSite shown = site;
		if (cover != null && client.level != null && !cover.machine.isRemoved()) {
			Vec3 at = Vec3.atLowerCornerOf(cover.machine.getBlockPos()).subtract(camera);
			float light = 0.5f + 0.15f * (float) Math.sin(client.level.getGameTime() * 0.2);
			pose.pushPose();
			pose.translate(at.x, at.y, at.z);
			ScreenCanvas.face(pose, cover.machine.facing());
			KitModels.panel(cover.model, cover.machine.kit().size(), cover.cell, cover.side, pose, shape -> KitModels.ghost(shape, pose, out, 0.55f, 0.95f, 1, light));
			pose.popPose();
		}
		if (shown == null || client.level == null) {
			return;
		}
		float glow = 0.45f + 0.15f * (float) Math.sin(client.level.getGameTime() * 0.2);
		for (BlockPos pos : shown.missing()) {
			boolean free = client.level.getBlockState(pos).canBeReplaced();
			Vec3 at = Vec3.atLowerCornerOf(pos).subtract(camera);
			pose.pushPose();
			pose.translate(at.x, at.y, at.z);
			KitModels.ghost(KitModels.shape(KitContent.FRAME.joined(side -> shown.missing().contains(pos.relative(side)) || client.level.getBlockState(pos.relative(side)).is(KitContent.FRAME))),
					pose, out, free ? 0.55f : 1, free ? 0.95f : 0.3f, free ? 1 : 0.25f, glow);
			pose.popPose();
		}
		if (shown.missing().isEmpty() && part != null) {
			Vec3 at = Vec3.atLowerCornerOf(shown.control()).subtract(camera);
			pose.pushPose();
			pose.translate(at.x, at.y, at.z);
			ScreenCanvas.face(pose, shown.facing());
			part.models().forEach(m -> KitRenderer.ghost(m.model(), m.at(), glow, pose, out));
			part.moving().forEach(m -> KitRenderer.ghost(m.model(), m.at(), glow, pose, out));
			pose.popPose();
		}
	}
}
