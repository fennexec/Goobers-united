package dev.malady.client.dressing;

import dev.malady.Malady;
import dev.malady.client.animation.Wound;
import dev.malady.injury.BodyPart;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;

/** A player's body, a little thicker than its clothes, of which only one part at a time is seen. */
public final class DressingModel extends Model<DressingModel.Worn> {
	/** The model is posed when it is drawn, so this has to say all. */
	public record Worn(AvatarRenderState state, BodyPart part) {
	}

	static final ModelLayerLocation WIDE = new ModelLayerLocation(Malady.id("dressing"), "wide");
	static final ModelLayerLocation SLIM = new ModelLayerLocation(Malady.id("dressing"), "slim");

	private final PlayerModel body;

	public DressingModel(ModelPart root, boolean slim) {
		super(root, RenderType::entityCutoutNoCull);
		body = new PlayerModel(root, slim);
	}

	/** @param thickness how far from the body, in its pixels */
	public static LayerDefinition create(boolean slim, float thickness) {
		return LayerDefinition.create(PlayerModel.createMesh(new CubeDeformation(thickness), slim), 64, 64);
	}

	@Override
	public void setupAnim(Worn worn) {
		body.setupAnim(worn.state);
		for (BodyPart part : BodyPart.values()) {
			Wound.part(body, part).visible = part == worn.part;
		}
		body.hat.visible = body.jacket.visible = body.leftSleeve.visible = body.rightSleeve.visible = body.leftPants.visible = body.rightPants.visible = false;
	}
}
