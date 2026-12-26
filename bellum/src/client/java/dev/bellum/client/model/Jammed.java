package dev.bellum.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.bellum.gun.Cartridge;
import dev.bellum.gun.Jam;
import net.minecraft.client.renderer.SubmitNodeCollector;

/** What sticks in the opening of a jammed gun. */
public final class Jammed {
	private Jammed() {
	}

	/** How far it holds the slide open, in millimetres. */
	public static float open(Jam jam) {
		return switch (jam) {
			case STUCK -> 12;
			case FEED -> 20;
			case NONE, DUD -> 0;
		};
	}

	/** @param far whether few would see what it is */
	public static void submit(PoseStack poses, SubmitNodeCollector collector, Geometry gun, Movement.Pose pose, Jam jam, Cartridge round, boolean far, int light) {
		if (open(jam) == 0) {
			return;
		}
		Geometry stuck = Models.geometry(jam == Jam.STUCK ? far ? "case_far" : "case_9mm" : round == Cartridge.HOLLOW_9MM ? "cartridge_9mm_hollow" : "cartridge_9mm");
		if (stuck == null || far && jam == Jam.FEED) {
			return;
		}
		poses.pushPose();
		gun.enter(poses, "root", pose);
		if (jam == Jam.STUCK) { // pinched by its base, the mouth up and to the right
			poses.translate(6, 40, -4);
			poses.mulPose(Axis.ZP.rotationDegrees(-32));
			poses.mulPose(Axis.XP.rotationDegrees(84));
		} else { // its nose against the upper edge of the barrel
			poses.translate(2, 29, 0);
			poses.mulPose(Axis.YP.rotationDegrees(-7));
			poses.mulPose(Axis.XP.rotationDegrees(27));
		}
		stuck.submit(poses, collector, light);
		poses.popPose();
	}
}
