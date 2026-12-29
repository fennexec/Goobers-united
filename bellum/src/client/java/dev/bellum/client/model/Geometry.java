package dev.bellum.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** A model from Bedrock geometry, as Blockbench writes it, in millimetres. Its sides are worked out once and shared by all who draw it. */
public final class Geometry {
	/** x, y, z, u, v and the normal of a corner. */
	private static final int CORNER = 8;
	private static final int SIDE = 4 * CORNER;

	private record Bone(String name, Bone parent, Vector3f pivot, float[] sides) {
	}

	/** Clean, and then dirtier and dirtier if there are such pictures. */
	private final ResourceLocation[] textures;
	private final List<Bone> bones = new ArrayList<>();
	private final Map<String, Bone> byName = new HashMap<>();
	private final Vector3f least = new Vector3f(Float.MAX_VALUE);
	private final Vector3f most = new Vector3f(-Float.MAX_VALUE);

	Geometry(JsonObject file, ResourceLocation... textures) {
		this.textures = textures;
		JsonObject model = file.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
		JsonObject description = model.getAsJsonObject("description");
		float width = description.get("texture_width").getAsFloat();
		float height = description.get("texture_height").getAsFloat();
		for (JsonElement element : model.getAsJsonArray("bones")) { // parents come first
			JsonObject json = element.getAsJsonObject();
			Vector3f pivot = mirrored(json.getAsJsonArray("pivot"));
			List<float[]> sides = new ArrayList<>();
			if (json.has("cubes")) {
				for (JsonElement cube : json.getAsJsonArray("cubes")) {
					cube(cube.getAsJsonObject(), width, height, sides);
				}
			}
			if (json.has("poly_mesh")) {
				mesh(json.getAsJsonObject("poly_mesh"), sides);
			}
			float[] all = new float[sides.size() * SIDE];
			for (int i = 0; i < sides.size(); i++) {
				System.arraycopy(sides.get(i), 0, all, i * SIDE, SIDE);
			}
			Bone bone = new Bone(json.get("name").getAsString(), json.has("parent") ? byName.get(json.get("parent").getAsString()) : null, pivot, all);
			bones.add(bone);
			byName.put(bone.name, bone);
		}
	}

	private static Vector3f vector(JsonArray json) {
		return new Vector3f(json.get(0).getAsFloat(), json.get(1).getAsFloat(), json.get(2).getAsFloat());
	}

	/** Bedrock's x points the other way. */
	private static Vector3f mirrored(JsonArray json) {
		return vector(json).mul(-1, 1, 1);
	}

	/** Sides of any shape with a normal at each corner, which makes them look round. */
	private void mesh(JsonObject mesh, List<float[]> sides) {
		JsonArray positions = mesh.getAsJsonArray("positions");
		JsonArray normals = mesh.getAsJsonArray("normals");
		JsonArray uvs = mesh.getAsJsonArray("uvs");
		for (JsonElement element : mesh.getAsJsonArray("polys")) {
			JsonArray poly = element.getAsJsonArray();
			float[] side = new float[SIDE];
			for (int i = 0; i < 4; i++) {
				JsonArray corner = poly.get(Math.min(i, poly.size() - 1)).getAsJsonArray();
				Vector3f at = mirrored(positions.get(corner.get(0).getAsInt()).getAsJsonArray());
				Vector3f normal = mirrored(normals.get(corner.get(1).getAsInt()).getAsJsonArray()).normalize();
				JsonArray uv = uvs.get(corner.get(2).getAsInt()).getAsJsonArray();
				least.min(at);
				most.max(at);
				put(side, i, at, uv.get(0).getAsFloat(), uv.get(1).getAsFloat(), normal);
			}
			sides.add(side);
		}
	}

	private static void put(float[] side, int corner, Vector3f at, float u, float v, Vector3f normal) {
		int i = corner * CORNER;
		side[i] = at.x;
		side[i + 1] = at.y;
		side[i + 2] = at.z;
		side[i + 3] = u;
		side[i + 4] = v;
		side[i + 5] = normal.x;
		side[i + 6] = normal.y;
		side[i + 7] = normal.z;
	}

	private void cube(JsonObject cube, float width, float height, List<float[]> sides) {
		Vector3f size = vector(cube.getAsJsonArray("size"));
		Vector3f from = vector(cube.getAsJsonArray("origin"));
		from.x = -from.x - size.x;
		Vector3f to = new Vector3f(from).add(size);
		Matrix4f turn = new Matrix4f();
		if (cube.has("rotation")) {
			Vector3f pivot = mirrored(cube.getAsJsonArray("pivot"));
			Vector3f angles = vector(cube.getAsJsonArray("rotation")).mul(-1, -1, 1);
			turn.translate(pivot).rotate(turn(angles)).translate(pivot.negate());
		}
		for (Map.Entry<String, JsonElement> entry : cube.getAsJsonObject("uv").entrySet()) {
			float[][] corners = corners(entry.getKey(), from, to);
			Vector3f normal = switch (entry.getKey()) {
				case "north" -> new Vector3f(0, 0, -1);
				case "south" -> new Vector3f(0, 0, 1);
				case "east" -> new Vector3f(1, 0, 0);
				case "west" -> new Vector3f(-1, 0, 0);
				case "up" -> new Vector3f(0, 1, 0);
				default -> new Vector3f(0, -1, 0);
			};
			turn.transformDirection(normal).normalize();
			JsonObject json = entry.getValue().getAsJsonObject();
			JsonArray start = json.getAsJsonArray("uv");
			JsonArray wide = json.getAsJsonArray("uv_size");
			float u0 = start.get(0).getAsFloat();
			float v0 = start.get(1).getAsFloat();
			float u1 = u0 + wide.get(0).getAsFloat();
			float v1 = v0 + wide.get(1).getAsFloat();
			if (entry.getKey().equals("up") || entry.getKey().equals("down")) { // these are written the other way round
				float u = u0;
				float v = v0;
				u0 = u1;
				v0 = v1;
				u1 = u;
				v1 = v;
			}
			float[][] uvs = {{u0, v0}, {u0, v1}, {u1, v1}, {u1, v0}};
			int[] order = {0, 3, 2, 1}; // against the clock, as Minecraft wants it
			float[] side = new float[SIDE];
			for (int i = 0; i < 4; i++) {
				Vector3f corner = turn.transformPosition(new Vector3f(corners[order[i]]));
				least.min(corner);
				most.max(corner);
				put(side, i, corner, uvs[i][0] / width, uvs[i][1] / height, normal);
			}
			sides.add(side);
		}
	}

	/** Upper left, upper right, lower right, lower left, as one sees the side. */
	private static float[][] corners(String side, Vector3f a, Vector3f b) {
		return switch (side) {
			case "north" -> new float[][] {{b.x, b.y, a.z}, {a.x, b.y, a.z}, {a.x, a.y, a.z}, {b.x, a.y, a.z}};
			case "south" -> new float[][] {{a.x, b.y, b.z}, {b.x, b.y, b.z}, {b.x, a.y, b.z}, {a.x, a.y, b.z}};
			case "east" -> new float[][] {{b.x, b.y, b.z}, {b.x, b.y, a.z}, {b.x, a.y, a.z}, {b.x, a.y, b.z}};
			case "west" -> new float[][] {{a.x, b.y, a.z}, {a.x, b.y, b.z}, {a.x, a.y, b.z}, {a.x, a.y, a.z}};
			case "up" -> new float[][] {{a.x, b.y, a.z}, {b.x, b.y, a.z}, {b.x, b.y, b.z}, {a.x, b.y, b.z}};
			default -> new float[][] {{a.x, a.y, b.z}, {b.x, a.y, b.z}, {b.x, a.y, a.z}, {a.x, a.y, a.z}};
		};
	}

	/** Degrees, around x, then y, then z. */
	static Quaternionf turn(Vector3f degrees) {
		float d = (float) Math.PI / 180;
		return new Quaternionf().rotationZYX(degrees.z * d, degrees.y * d, degrees.x * d);
	}

	/** Moves the poses to a bone, all its parents included; what is drawn then is in the model's space around the bone's pivot. */
	public void enter(PoseStack poses, String bone, Movement.Pose pose) {
		Bone at = byName.get(bone);
		if (at != null) {
			enter(poses, at, pose);
			poses.translate(at.pivot.x, at.pivot.y, at.pivot.z);
		}
	}

	private static void enter(PoseStack poses, Bone bone, Movement.Pose pose) {
		if (bone.parent != null) {
			enter(poses, bone.parent, pose);
		}
		Movement.Place place = pose.of(bone.name);
		if (place != null) {
			poses.translate(place.position().x + bone.pivot.x, place.position().y + bone.pivot.y, place.position().z + bone.pivot.z);
			poses.mulPose(turn(place.rotation()));
			poses.translate(-bone.pivot.x, -bone.pivot.y, -bone.pivot.z);
		}
	}

	/** Draws all bones but the hidden ones. @param dirt see Dirt.grade */
	public void submit(PoseStack poses, SubmitNodeCollector collector, Movement.Pose pose, Set<String> hidden, int dirt, int light, int overlay) {
		List<PoseStack.Pose> places = new ArrayList<>(bones.size());
		List<float[]> sides = new ArrayList<>(bones.size());
		for (Bone bone : bones) {
			if (bone.sides.length == 0 || hidden.contains(bone.name)) {
				continue;
			}
			poses.pushPose();
			enter(poses, bone, pose);
			places.add(poses.last().copy());
			sides.add(bone.sides);
			poses.popPose();
		}
		collector.submitCustomGeometry(poses, RenderType.entityCutout(textures[Math.min(dirt, textures.length - 1)]), (at, consumer) -> {
			for (int i = 0; i < places.size(); i++) {
				draw(places.get(i), consumer, sides.get(i), light, overlay);
			}
		});
	}

	/** Draws some bones alone. */
	public void submitOnly(PoseStack poses, SubmitNodeCollector collector, Movement.Pose pose, Set<String> shown, int dirt, int light) {
		Set<String> hidden = new java.util.HashSet<>(byName.keySet());
		hidden.removeAll(shown);
		submit(poses, collector, pose, hidden, dirt, light, OverlayTexture.NO_OVERLAY);
	}

	public void submit(PoseStack poses, SubmitNodeCollector collector, int light) {
		submit(poses, collector, Movement.Pose.STILL, Set.of(), 0, light, OverlayTexture.NO_OVERLAY);
	}

	private static void draw(PoseStack.Pose pose, VertexConsumer consumer, float[] sides, int light, int overlay) {
		Vector3f normal = new Vector3f();
		for (int i = 0; i < sides.length; i += CORNER) {
			pose.transformNormal(sides[i + 5], sides[i + 6], sides[i + 7], normal);
			consumer.addVertex(pose, sides[i], sides[i + 1], sides[i + 2]).setColor(-1).setUv(sides[i + 3], sides[i + 4]).setOverlay(overlay).setLight(light).setNormal(normal.x, normal.y, normal.z);
		}
	}

	/** The corners of a box around everything. */
	void extents(Consumer<Vector3f> out) {
		out.accept(new Vector3f(least));
		out.accept(new Vector3f(most));
	}
}
