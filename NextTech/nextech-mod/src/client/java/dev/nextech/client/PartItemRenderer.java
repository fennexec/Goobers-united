package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.NoDataSpecialModelRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.Set;

/**
 * Draws a part of a machine as an item: {@code nextech:machine_part} in an item's model definition.
 *
 * @param model   the part's model
 * @param without groups of the model that are not drawn begin with this; "" for none
 * @param only    the one group that is drawn; "" for all
 */
record PartItemRenderer(ResourceLocation model, String without, String only) implements NoDataSpecialModelRenderer {
	@Override
	public void submit(ItemDisplayContext context, PoseStack pose, SubmitNodeCollector out, int light, int overlay, boolean foil, int outline) {
		Shape shape = shape();
		if (shape != null) {
			out.submitCustomGeometry(pose, Sheets.cutoutBlockSheet(), (at, buffer) -> shape.draw(at, buffer, 1, 1, 1, 1, light, overlay));
		}
	}

	private @Nullable Shape shape() {
		Shape shape = KitModels.shape(model);
		return shape == null || without.isEmpty() && only.isEmpty() ? shape : only.isEmpty() ? KitModels.part(shape, without) : KitModels.group(shape, only);
	}

	@Override
	public void getExtents(Set<Vector3f> out) {
		out.add(new Vector3f(0, 0, 0)); // its size in a slot comes from the display settings
		out.add(new Vector3f(1, 1, 1));
	}

	/** As written in a file. */
	record Unbaked(ResourceLocation model, String without, String only) implements SpecialModelRenderer.Unbaked {
		static final MapCodec<Unbaked> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
				ResourceLocation.CODEC.fieldOf("model").forGetter(Unbaked::model),
				Codec.STRING.optionalFieldOf("without", "").forGetter(Unbaked::without),
				Codec.STRING.optionalFieldOf("only", "").forGetter(Unbaked::only)
		).apply(i, Unbaked::new));

		@Override
		public SpecialModelRenderer<?> bake(BakingContext context) {
			return new PartItemRenderer(model, without, only);
		}

		@Override
		public MapCodec<Unbaked> type() {
			return CODEC;
		}
	}
}
