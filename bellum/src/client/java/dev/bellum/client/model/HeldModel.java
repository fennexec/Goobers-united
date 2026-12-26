package dev.bellum.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import dev.bellum.gun.BellumItems;
import dev.bellum.gun.Cartridge;
import dev.bellum.gun.Dirt;
import dev.bellum.gun.GunItem;
import dev.bellum.gun.GunState;
import dev.bellum.gun.Jam;
import dev.bellum.gun.Magazine;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.Set;

/** Bellum's items in the hands of others, on the ground and in frames. */
public record HeldModel(String geometry) implements SpecialModelRenderer<HeldModel.Look> {
	/** Blocks for a millimetre: larger than life, as all that Minecraft's hands hold. */
	private static final float SCALE = 1 / 330f;

	public record Look(Set<String> hidden, boolean open, boolean cocked, Jam jam, Cartridge round, int dirt) {
		static final Look PLAIN = new Look(Set.of(), false, false, Jam.NONE, Cartridge.FMJ_9MM, 0);
	}

	/** Which parts of a gun or magazine are not there. */
	public static Set<String> missing(@Nullable Magazine magazine) {
		if (magazine == null) {
			return Set.of("magazine", "round", "follower");
		}
		return magazine.isEmpty() ? Set.of("round") : Set.of();
	}

	@Override
	public Look extractArgument(ItemStack stack) {
		if (stack.getItem() instanceof GunItem) {
			GunState state = GunItem.state(stack);
			return new Look(missing(state.magazine().orElse(null)), state.open(), state.open() || state.chamber().isPresent() && state.jam() != Jam.DUD || state.jam() == Jam.STUCK, state.jam(), state.chamber().orElse(Cartridge.FMJ_9MM), Dirt.grade(state.dirt()));
		}
		Magazine magazine = stack.get(BellumItems.MAGAZINE_CONTENTS);
		return magazine == null ? Look.PLAIN : new Look(missing(magazine), false, false, Jam.NONE, Cartridge.FMJ_9MM, 0);
	}

	/** Nobody sees each screw from far away, and there may be many players. */
	private static String version(PoseStack poses, ItemDisplayContext context) {
		if (context.firstPerson() || context == ItemDisplayContext.GUI) {
			return "";
		}
		Vector3f at = poses.last().pose().getTranslation(new Vector3f());
		return at.lengthSquared() < 6 * 6 ? "_far" : "_low";
	}

	@Override
	public void submit(@Nullable Look look, ItemDisplayContext context, PoseStack poses, SubmitNodeCollector collector, int light, int overlay, boolean foil, int outline) {
		Geometry model = Models.geometry(geometry.equals("corvus") ? geometry + version(poses, context) : geometry);
		if (model == null) {
			return;
		}
		Movement.Pose pose = new Movement.Pose();
		if (look != null && look.cocked) {
			pose.at("hammer").rotation().x = 30;
		}
		if (look != null) {
			pose.at("slide").position().z = look.open ? dev.bellum.client.gun.GunView.OPEN : Jammed.open(look.jam);
		}
		poses.pushPose();
		poses.translate(0.5f, 0.5f, 0.5f);
		poses.scale(SCALE, SCALE, SCALE);
		if (!context.firstPerson() && context != ItemDisplayContext.THIRD_PERSON_RIGHT_HAND && context != ItemDisplayContext.THIRD_PERSON_LEFT_HAND && geometry.equals("corvus")) {
			poses.translate(0, 25, 55); // its middle, not its grip
		}
		model.submit(poses, collector, pose, look == null ? new HashSet<>() : look.hidden, look == null ? 0 : look.dirt, light, overlay);
		if (look != null) {
			Jammed.submit(poses, collector, model, pose, look.jam, look.round, !version(poses, context).isEmpty(), light);
		}
		poses.popPose();
	}

	@Override
	public void getExtents(Set<Vector3f> out) {
		Geometry model = Models.geometry(geometry);
		if (model != null) {
			model.extents(corner -> out.add(corner.mul(SCALE).add(0.5f, 0.5f, 0.5f)));
		}
	}

	public record Unbaked(String geometry) implements SpecialModelRenderer.Unbaked {
		public static final MapCodec<Unbaked> CODEC = Codec.STRING.fieldOf("geometry").xmap(Unbaked::new, Unbaked::geometry);

		@Override
		public SpecialModelRenderer<?> bake(BakingContext context) {
			return new HeldModel(geometry);
		}

		@Override
		public MapCodec<Unbaked> type() {
			return CODEC;
		}
	}
}
