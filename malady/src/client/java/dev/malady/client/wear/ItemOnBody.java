package dev.malady.client.wear;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;

/**
 * The model of the item itself, its front (south) to the front of the body.
 *
 * @param x     of its middle, in pixels from the joint of the part, as y (down) and z (back)
 * @param scale 1 makes it as large as a block
 */
public record ItemOnBody(float x, float y, float z, float scale) implements WearRenderer {
	@Override
	public void render(View view, PoseStack poses, SubmitNodeCollector collector, int light) {
		poses.translate(x / 16, y / 16, z / 16);
		poses.scale(scale, -scale, -scale);
		draw(view, poses, collector, light);
	}

	static void draw(View view, PoseStack poses, SubmitNodeCollector collector, int light) {
		ItemStackRenderState item = new ItemStackRenderState();
		Minecraft.getInstance().getItemModelResolver().updateForLiving(item, view.stack(), ItemDisplayContext.NONE, view.player());
		item.submit(poses, collector, light, OverlayTexture.NO_OVERLAY, 0);
	}

	/** Around a wrist, its front to the back of the hand. The model has to leave 11.5 of its 16 pixels free for an arm of 4. */
	public static final WearRenderer WRIST = (view, poses, collector, light) -> {
		wrist(view, poses);
		draw(view, poses, collector, light);
	};

	static void wrist(View view, PoseStack poses) {
		boolean right = view.slot().parts().getFirst() == dev.malady.injury.BodyPart.RIGHT_ARM;
		float middle = view.slim() ? 0.5f : 1;
		poses.translate((right ? -middle : middle) / 16, 7.4f / 16, 0);
		poses.scale(1, -1, -1);
		poses.mulPose(Axis.YP.rotationDegrees(right ? -90 : 90));
		if (view.firstPerson()) { // turned so that its wearer can read it
			poses.mulPose(Axis.ZP.rotationDegrees(180));
		}
		poses.scale(0.4f, 0.4f, view.slim() ? 0.32f : 0.4f);
	}
}
