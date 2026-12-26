package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.api.machine.BuildPlan;
import dev.nextech.mod.api.machine.MachineKitBlock;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.api.machine.MachinePanelItem;
import dev.nextech.mod.api.machine.MachineSize;
import dev.nextech.mod.content.kit.KitContent;
import dev.nextech.mod.content.kit.MachineSpaceBlock;
import net.fabricmc.fabric.api.client.model.loading.v1.CustomUnbakedBlockStateModel;
import net.fabricmc.fabric.api.client.model.loading.v1.ExtraModelKey;
import net.fabricmc.fabric.api.client.model.loading.v1.PreparableModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.SimpleUnbakedExtraModel;
import net.fabricmc.fabric.api.client.model.loading.v1.UnbakedExtraModel;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.special.SpecialModelRenderers;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BlockModelRotation;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ResolvableModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * The models of the machine kit. Every file in {@code assets/<mod>/models/machine_part/} is loaded, whatever mod it is of: block models
 * ({@code .json}) and shapes of any form ({@code .obj}, {@link Shape}).
 * What stands still of a machine is part of the chunks: each of its cells draws the faces that lie in it, so that light and
 * what is out of sight are right for machines of any size, and a finished machine costs no more than other blocks.
 */
final class KitModels {
	private static final String FOLDER = "machine_part";
	private static volatile Map<ResourceLocation, ExtraModelKey<Shape>> keys = Map.of();
	/** The faces of a model at a place, by the cell they lie in. Filled by the threads that build chunks. */
	private static final Map<Placed, Map<BlockPos, List<Shape.Face>>> CELLS = new ConcurrentHashMap<>();
	/** Models with some of their groups only, and those of blocks. */
	private static final Map<Object, Shape> MADE = new ConcurrentHashMap<>();

	private record Placed(Shape model, Vec3 at, MachineSize size) {
	}

	private record Without(Shape model, String without) {
	}

	/** What the folder holds: block models by name, shapes with their content. */
	private record Found(List<ResourceLocation> models, Map<ResourceLocation, Shape.File> shapes) {
	}

	/** A shape on its way to its textures. */
	private record UnbakedShape(ResourceLocation id, Shape.File file) implements UnbakedExtraModel<Shape> {
		@Override
		public void resolveDependencies(ResolvableModel.Resolver resolver) {
			// needs no other models
		}

		@Override
		@SuppressWarnings("deprecation") // the atlas' texture location: what Material takes
		public Shape bake(ModelBaker baker) {
			return Shape.of(file, texture -> baker.sprites().get(new Material(TextureAtlas.LOCATION_BLOCKS, ResourceLocation.parse(texture)), id::toString));
		}
	}

	private KitModels() {
	}

	static void register() {
		PreparableModelLoadingPlugin.register((state, executor) -> CompletableFuture.supplyAsync(() -> find(state.resourceManager()), executor), (found, context) -> {
			Map<ResourceLocation, ExtraModelKey<Shape>> now = new HashMap<>();
			for (ResourceLocation id : found.models) {
				ExtraModelKey<Shape> key = ExtraModelKey.create(id::toString);
				now.put(id, key);
				context.addModel(key, new SimpleUnbakedExtraModel<>(id, (model, baker) -> Shape.of(model.bakeTopGeometry(model.getTopTextureSlots(), baker,
						BlockModelRotation.X0_Y0).getAll())));
			}
			found.shapes.forEach((id, file) -> {
				ExtraModelKey<Shape> key = ExtraModelKey.create(id::toString);
				now.put(id, key);
				context.addModel(key, new UnbakedShape(id, file));
			});
			keys = Map.copyOf(now);
			CELLS.clear();
			MADE.clear();
		});
		CustomUnbakedBlockStateModel.register(ResourceLocation.fromNamespaceAndPath("nextech", "machine_kit"), Unbaked.CODEC);
		CustomUnbakedBlockStateModel.register(ResourceLocation.fromNamespaceAndPath("nextech", "machine_frame"), UnbakedFrame.CODEC);
		SpecialModelRenderers.ID_MAPPER.put(ResourceLocation.fromNamespaceAndPath("nextech", "machine_part"), PartItemRenderer.Unbaked.CODEC);
	}

	private static Found find(ResourceManager resources) {
		List<ResourceLocation> models = new ArrayList<>();
		Map<ResourceLocation, Shape.File> shapes = new HashMap<>();
		resources.listResources("models/" + FOLDER, id -> id.getPath().endsWith(".json") || id.getPath().endsWith(".obj")).forEach((file, resource) -> {
			String path = file.getPath();
			ResourceLocation id = file.withPath(path.substring("models/".length(), path.lastIndexOf('.')));
			if (path.endsWith(".json")) {
				models.add(id);
				return;
			}
			try (BufferedReader in = resource.openAsReader()) {
				shapes.put(id, Shape.read(in));
			} catch (IOException e) {
				NexTechLog.MAIN.error("{} cannot be read", file, e);
			}
		});
		models.removeAll(shapes.keySet());
		return new Found(models, shapes);
	}

	/** @return a model by its id, or {@code null} if there is no such file */
	static @Nullable Shape shape(ResourceLocation id) {
		return shape(id, false);
	}

	/**
	 * A model by its id.
	 *
	 * @param id  the id
	 * @param far whether it is seen from far away: without the groups whose names begin with {@code near}, instead of those with {@code far}
	 * @return the model, or {@code null} if there is no such file
	 */
	static @Nullable Shape shape(ResourceLocation id, boolean far) {
		ExtraModelKey<Shape> key = keys.get(id);
		Shape shape = key == null ? null : Minecraft.getInstance().getModelManager().getModel(key);
		return shape == null ? null : part(shape, far ? "near" : "far");
	}

	private record Only(Shape model, String group) {
	}

	/** @return one group of a model */
	static Shape group(Shape shape, String group) {
		return MADE.computeIfAbsent(new Only(shape, group), k -> shape.only(group::equals));
	}

	/** @return a model without the groups whose names begin with a word */
	static Shape part(Shape shape, String without) {
		return MADE.computeIfAbsent(new Without(shape, without), k -> shape.only(g -> !g.startsWith(without)));
	}

	private record Covering(Shape model, int open, Direction side) {
	}

	/**
	 * The model of a panel. Its file has sixteen groups, {@code p0} to {@code p15}, for the north side of a block: 1 is added where the machine goes
	 * on to the west, 2 to the east, 4 below, 8 above.
	 *
	 * @param id   its model
	 * @param size the machine's size
	 * @param cell the cell it covers
	 * @param side the side of the cell, as if the front faced north
	 * @return the shape in the cell, or {@code null} if there is no such file
	 */
	static @Nullable Shape panel(ResourceLocation id, MachineSize size, BlockPos cell, Direction side) {
		Shape model = shape(id);
		if (model == null) {
			return null;
		}
		boolean top = side == Direction.UP;
		BlockPos east = top ? new BlockPos(1, 0, 0) : MachineSize.place(BlockPos.ZERO, side, new BlockPos(1, 0, 0));
		BlockPos above = top ? new BlockPos(0, 0, 1) : new BlockPos(0, 1, 0);
		int open = (size.contains(cell.subtract(east)) ? 1 : 0) + (size.contains(cell.offset(east)) ? 2 : 0) + (size.contains(cell.subtract(above)) ? 4 : 0) + (size.contains(cell.offset(above)) ? 8 : 0);
		return MADE.computeIfAbsent(new Covering(model, open, side), k -> model.only(g -> g.equals("p" + open)).turned(side));
	}

	/** Draws a panel, the pose at the corner of the machine's control block. */
	static void panel(ResourceLocation id, MachineSize size, BlockPos cell, Direction side, PoseStack pose, java.util.function.Consumer<@Nullable Shape> drawn) {
		pose.pushPose();
		pose.translate(cell.getX(), cell.getY(), cell.getZ());
		drawn.accept(panel(id, size, cell, side));
		pose.popPose();
	}

	/** @return the model of a block that needs nothing but its state */
	static Shape shape(BlockState state) {
		if (state.is(KitContent.FRAME)) {
			Shape frame = shape(ResourceLocation.fromNamespaceAndPath("nextech", FOLDER + "/machine_frame"));
			return frame == null ? new Shape(List.of()) : frame(frame, state);
		}
		return MADE.computeIfAbsent(state, k -> Shape.of(quads(Minecraft.getInstance().getBlockRenderer().getBlockModel(state))));
	}

	private static List<BakedQuad> quads(BlockStateModel model) {
		List<BakedQuad> out = new ArrayList<>();
		for (BlockModelPart part : model.collectParts(RandomSource.create(0))) {
			out.addAll(part.getQuads(null));
			for (Direction side : Direction.values()) {
				out.addAll(part.getQuads(side));
			}
		}
		return out;
	}

	private record Framed(Shape model, BlockState state) {
	}

	/**
	 * A machine frame between others. The groups of its model are {@code floor}, {@code edge_a_b}, seen where no frame is on the sides a and b,
	 * {@code corner_a_b_c}, where none is on all three, and {@code joint_a_b_c}, where the beam between the sides b and c goes on into the frame on side a.
	 */
	private static Shape frame(Shape model, BlockState state) {
		return MADE.computeIfAbsent(new Framed(model, state), k -> model.only(group -> {
			String[] word = group.split("_");
			int joined = 0;
			boolean first = false;
			for (int i = 1; i < word.length; i++) {
				boolean on = state.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(Direction.byName(word[i])));
				joined += on ? 1 : 0;
				first |= on && i == 1;
			}
			return switch (word[0]) {
				case "floor" -> !state.getValue(PipeBlock.DOWN);
				case "joint" -> joined == 1 && first;
				default -> joined == 0;
			};
		}));
	}

	// ------------------------------------------------------------------ in the world

	/** The model of the control block and of the space block. */
	private record Unbaked(ResourceLocation particle) implements CustomUnbakedBlockStateModel {
		static final MapCodec<Unbaked> CODEC = ResourceLocation.CODEC.fieldOf("particle").xmap(Unbaked::new, Unbaked::particle);

		@Override
		public MapCodec<? extends CustomUnbakedBlockStateModel> codec() {
			return CODEC;
		}

		@Override
		public void resolveDependencies(Resolver resolver) {
			// its models are loaded by the plugin above
		}

		@Override
		public BlockStateModel bake(ModelBaker baker) {
			return new Baked(sprite(baker, particle));
		}
	}

	@SuppressWarnings("deprecation") // the atlas' texture location: what Material takes
	private static TextureAtlasSprite sprite(ModelBaker baker, ResourceLocation id) {
		return baker.sprites().get(new Material(TextureAtlas.LOCATION_BLOCKS, id), () -> "nextech:machine_kit");
	}

	private record Baked(TextureAtlasSprite particleIcon) implements BlockStateModel {
		@Override
		public void collectParts(RandomSource random, List<BlockModelPart> parts) {
			// needs the machine: drawn by emitQuads only
		}

		@Override
		public void emitQuads(QuadEmitter out, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, Predicate<Direction> cullTest) {
			boolean space = state.getBlock() instanceof MachineSpaceBlock;
			if (!space && !(state.getBlock() instanceof MachineKitBlock)) {
				return;
			}
			BlockPos cell = space ? MachineSpaceBlock.cell(state) : BlockPos.ZERO;
			if (level.getBlockEntityRenderData(space ? MachineSpaceBlock.control(pos, state) : pos) instanceof MachineKitBlockEntity.Look look) {
				for (BuildPlan.Model part : look.models()) {
					Shape model = shape(part.model());
					if (model != null) {
						float x = (float) part.at().x / 16 - cell.getX();
						float y = (float) part.at().y / 16 - cell.getY();
						float z = (float) part.at().z / 16 - cell.getZ();
						for (Shape.Face face : CELLS.computeIfAbsent(new Placed(model, part.at(), look.size()), KitModels::split).getOrDefault(cell, List.of())) {
							Shape.emit(out, face, x, y, z, look.facing());
						}
					}
				}
				for (MachineKitBlockEntity.Panel cover : look.panels()) {
					Shape model = cover.cell().equals(cell) && cover.item().getItem() instanceof MachinePanelItem kind ? panel(kind.model(), look.size(), cell, cover.side()) : null;
					if (model != null) {
						model.faces().forEach(face -> Shape.emit(out, face, 0, 0, 0, look.facing()));
					}
				}
			}
		}
	}

	/** The model of the machine frame. */
	private record UnbakedFrame(ResourceLocation particle) implements CustomUnbakedBlockStateModel {
		static final MapCodec<UnbakedFrame> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
				ResourceLocation.CODEC.fieldOf("particle").forGetter(UnbakedFrame::particle)
		).apply(i, UnbakedFrame::new));

		@Override
		public MapCodec<? extends CustomUnbakedBlockStateModel> codec() {
			return CODEC;
		}

		@Override
		public void resolveDependencies(Resolver resolver) {
			// its model is loaded by the plugin above
		}

		@Override
		public BlockStateModel bake(ModelBaker baker) {
			return new BakedFrame(sprite(baker, particle));
		}
	}

	private record BakedFrame(TextureAtlasSprite particleIcon) implements BlockStateModel {
		@Override
		public void collectParts(RandomSource random, List<BlockModelPart> parts) {
			// drawn by emitQuads only
		}

		@Override
		public void emitQuads(QuadEmitter out, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, Predicate<Direction> cullTest) {
			if (state.is(KitContent.FRAME)) {
				shape(state).faces().forEach(face -> Shape.emit(out, face, 0, 0, 0, Direction.NORTH));
			}
		}
	}

	/** Which cell each face lies in; what sticks out of the machine belongs to the nearest one. */
	private static Map<BlockPos, List<Shape.Face>> split(Placed placed) {
		Map<BlockPos, List<Shape.Face>> out = new HashMap<>();
		MachineSize size = placed.size();
		for (Shape.Face face : placed.model().faces()) {
			Direction side = face.side(); // a face on the border between two cells belongs to the one it is the outside of
			out.computeIfAbsent(new BlockPos(cell(face.middle(0) + placed.at().x / 16 - side.getStepX() * 0.01, size.width()),
					cell(face.middle(1) + placed.at().y / 16 - side.getStepY() * 0.01, size.height()),
					cell(face.middle(2) + placed.at().z / 16 - side.getStepZ() * 0.01, size.depth())), c -> new ArrayList<>()).add(face);
		}
		return out;
	}

	private static int cell(double at, int size) {
		return Math.clamp((int) Math.floor(at), 0, size - 1);
	}

	// ------------------------------------------------------------------ by themselves

	/** Moves the pose from the machine's corner to a place in it. */
	static void move(PoseStack pose, Vec3 at) {
		pose.translate(at.x / 16, at.y / 16, at.z / 16);
	}

	/** Moves the pose to where a moving part stands after so many seconds at full speed. */
	static void turn(PoseStack pose, BuildPlan.Moving part, double seconds) {
		move(pose, part.slid(seconds));
		move(pose, part.pivot());
		pose.mulPose((switch (part.axis()) {
			case X -> Axis.XP;
			case Y -> Axis.YP;
			case Z -> Axis.ZP;
		}).rotationDegrees(part.angle(seconds)));
		move(pose, part.pivot().reverse());
	}

	/** Draws a model that moves. */
	static void draw(ResourceLocation id, boolean far, PoseStack pose, SubmitNodeCollector out, int light) {
		draw(shape(id, far), pose, out, light);
	}

	/** Draws a model that moves, with all its details. */
	static void draw(ResourceLocation id, PoseStack pose, SubmitNodeCollector out, int light) {
		draw(shape(id), pose, out, light);
	}

	/** Draws a model that is not part of the world. */
	static void draw(@Nullable Shape shape, PoseStack pose, SubmitNodeCollector out, int light) {
		if (shape != null) {
			out.submitCustomGeometry(pose, Sheets.cutoutBlockSheet(), (at, buffer) -> shape.draw(at, buffer, light));
		}
	}

	/** Draws a model as something that could be here: see-through, in one tint. */
	static void ghost(ResourceLocation id, PoseStack pose, SubmitNodeCollector out, float red, float green, float blue, float alpha) {
		ghost(shape(id), pose, out, red, green, blue, alpha);
	}

	/** Draws a model see-through, in one tint. */
	static void ghost(@Nullable Shape shape, PoseStack pose, SubmitNodeCollector out, float red, float green, float blue, float alpha) {
		if (shape != null) {
			out.submitCustomGeometry(pose, FluidShape.layer(), (at, buffer) -> shape.draw(at, buffer, red, green, blue, alpha, 0xF000F0, OverlayTexture.NO_OVERLAY));
		}
	}
}
