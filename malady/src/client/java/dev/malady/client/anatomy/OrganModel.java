package dev.malady.client.anatomy;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import dev.malady.Malady;
import dev.malady.anatomy.Anatomy;
import dev.malady.anatomy.Organ;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * An organ or a bone sculpted from small cubes: {@code assets/malady/organs/*.json}, made by {@code tools/organs.py}. Read when first needed.
 * In a file, x goes to the body's left, y (the layers) to the head, z to the belly, or to the face for brain and skull.
 */
final class OrganModel {
	private static final Map<String, OrganModel> MODELS = new HashMap<>();
	/** Sides that lie together become one, but not large ones: they are coloured by how near they are to a shot. */
	private static final int LONGEST = 4;
	private static final Vector3f[] OUT = {new Vector3f(-1, 0, 0), new Vector3f(1, 0, 0), new Vector3f(0, -1, 0), new Vector3f(0, 1, 0), new Vector3f(0, 0, -1), new Vector3f(0, 0, 1)};

	/** One side of some cubes: a corner and two edges, all of the whole being 1. */
	private record Side(float x, float y, float z, float ax, float ay, float az, float bx, float by, float bz, int colour) {
	}

	/** A way through the body, in the pixels of the part. */
	record Way(Vector3f from, Vector3f to) {
		float distance(float x, float y, float z) {
			float dx = to.x - from.x;
			float dy = to.y - from.y;
			float dz = to.z - from.z;
			float t = Mth.clamp(((x - from.x) * dx + (y - from.y) * dy + (z - from.z) * dz) / Math.max(1.0E-6f, dx * dx + dy * dy + dz * dz), 0, 1);
			return Mth.sqrt(Mth.square(x - from.x - t * dx) + Mth.square(y - from.y - t * dy) + Mth.square(z - from.z - t * dz));
		}
	}

	private final List<List<Side>> sides = new ArrayList<>();

	private OrganModel(JsonObject json) {
		JsonArray size = json.getAsJsonArray("size");
		int[] n = {size.get(0).getAsInt(), size.get(1).getAsInt(), size.get(2).getAsInt()};
		Map<Character, Integer> palette = new HashMap<>();
		json.getAsJsonObject("palette").entrySet().forEach(entry -> palette.put(entry.getKey().charAt(0), Integer.parseInt(entry.getValue().getAsString().substring(1), 16)));
		int[][][] cubes = new int[n[0]][n[1]][n[2]]; // -1 is air, -2 lies inside
		JsonArray layers = json.getAsJsonArray("layers");
		for (int y = 0; y < n[1]; y++) {
			for (int z = 0; z < n[2]; z++) {
				String row = layers.get(y).getAsJsonArray().get(z).getAsString();
				for (int x = 0; x < n[0]; x++) {
					char sign = row.charAt(x);
					cubes[x][y][z] = sign == '.' ? -1 : sign == '_' ? -2 : palette.get(sign);
				}
			}
		}
		for (int direction = 0; direction < 6; direction++) {
			sides.add(sides(cubes, n, direction));
		}
	}

	private static List<Side> sides(int[][][] cubes, int[] n, int direction) {
		int axis = direction / 2;
		int step = direction % 2 == 0 ? -1 : 1;
		int a = (axis + 1) % 3;
		int b = (axis + 2) % 3;
		List<Side> found = new ArrayList<>();
		int[] at = new int[3];
		for (int deep = 0; deep < n[axis]; deep++) {
			int[][] seen = new int[n[a]][n[b]];
			for (int i = 0; i < n[a]; i++) {
				for (int j = 0; j < n[b]; j++) {
					at[axis] = deep;
					at[a] = i;
					at[b] = j;
					int cube = cubes[at[0]][at[1]][at[2]];
					at[axis] += step;
					boolean covered = at[axis] >= 0 && at[axis] < n[axis] && cubes[at[0]][at[1]][at[2]] != -1;
					seen[i][j] = cube < 0 || covered ? -1 : cube;
				}
			}
			for (int i = 0; i < n[a]; i++) {
				for (int j = 0; j < n[b]; j++) {
					int colour = seen[i][j];
					if (colour < 0) {
						continue;
					}
					int wide = 1;
					while (wide < LONGEST && j + wide < n[b] && seen[i][j + wide] == colour) {
						wide++;
					}
					for (int k = 0; k < wide; k++) {
						seen[i][j + k] = -1;
					}
					float[] corner = new float[3];
					float[] along = new float[3];
					float[] across = new float[3];
					corner[axis] = (deep + (step > 0 ? 1 : 0)) / (float) n[axis];
					corner[a] = i / (float) n[a];
					corner[b] = j / (float) n[b];
					along[a] = 1f / n[a];
					across[b] = wide / (float) n[b];
					found.add(new Side(corner[0], corner[1], corner[2], along[0], along[1], along[2], across[0], across[1], across[2], colour));
				}
			}
		}
		return List.copyOf(found);
	}

	static void register() {
		ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
			@Override
			public ResourceLocation getFabricId() {
				return Malady.id("organs");
			}

			@Override
			public void onResourceManagerReload(ResourceManager manager) {
				MODELS.clear();
			}
		});
	}

	/** Null if its file is broken, which is said once. */
	@Nullable
	private static OrganModel of(String name) {
		if (!MODELS.containsKey(name)) {
			OrganModel model = null;
			try (Reader reader = Minecraft.getInstance().getResourceManager().openAsReader(Malady.id("organs/" + name + ".json"))) {
				model = new OrganModel(JsonParser.parseReader(reader).getAsJsonObject());
			} catch (Exception e) {
				LogUtils.getLogger().error("Malady cannot read the organ {}", name, e);
			}
			MODELS.put(name, model);
		}
		return MODELS.get(name);
	}

	private static String name(Organ organ, boolean beast) {
		return switch (organ) {
			case RIGHT_LUNG, LEFT_LUNG -> "lung";
			case RIGHT_KIDNEY, LEFT_KIDNEY -> "kidney";
			case SKULL -> beast ? "skull_beast" : "skull";
			default -> organ.getSerializedName();
		};
	}

	/**
	 * Draws one into its box.
	 *
	 * @param place from the pixels of the part to the camera
	 * @param lies  whether the head of this body is in front instead of above, as with everything on four legs
	 * @param beast whether it has a muzzle
	 * @param alpha 0 to 1
	 * @param grey  0 to 1, for what was not hit
	 * @param ways  leave their marks
	 */
	static void draw(PoseStack.Pose pose, VertexConsumer buffer, Matrix4f place, Anatomy.Inside inside, boolean lies, boolean beast, float alpha, float grey, List<Way> ways) {
		Organ organ = inside.organ();
		OrganModel model = of(name(organ, beast));
		if (model == null) {
			return;
		}
		Vector3f from = new Vector3f(inside.box().from());
		Vector3f size = new Vector3f(inside.box().to()).sub(from);
		// Thin ones are shown a bit thicker than what has to be hit
		float thicker = switch (organ) {
			case SPINE -> 1.8f;
			case BONE -> 1.25f;
			case ARTERY -> 1.4f;
			default -> 1;
		};
		boolean along = lies && size.z > size.y; // a neck goes up even so
		if (organ != Organ.SPINE) {
			along = lies;
		}
		Vector3f more = new Vector3f(size.x, along ? size.y : 0, along ? 0 : size.z).mul(thicker - 1);
		from.sub(new Vector3f(more).mul(0.5f));
		size.add(more);
		float longways = along ? size.z : size.y;
		int pieces = organ == Organ.RIBS ? 8 : organ == Organ.SPINE ? Math.max(1, Math.round(longways / (0.8f * size.x))) : 1;
		boolean mirrored = organ == Organ.RIGHT_LUNG || organ == Organ.RIGHT_KIDNEY;
		Vector3f px = new Vector3f(mirrored ? -size.x : size.x, 0, 0);
		Vector3f py = along ? new Vector3f(0, 0, size.z / pieces) : new Vector3f(0, size.y / pieces, 0);
		Vector3f pz = along ? new Vector3f(0, -size.y, 0) : new Vector3f(0, 0, size.z);
		Vector3f corner = new Vector3f(from.x + (mirrored ? size.x : 0), from.y + (along ? size.y : 0), from.z);
		Vector3f ex = place.transformDirection(new Vector3f(px));
		Vector3f ey = place.transformDirection(new Vector3f(py));
		Vector3f ez = place.transformDirection(new Vector3f(pz));
		Matrix3f normals = new Matrix3f(ex, ey, ez).invert().transpose();
		int a = (int) (255 * alpha) << 24;
		for (int direction = 0; direction < 6; direction++) {
			Vector3f out = normals.transform(new Vector3f(OUT[direction])).normalize();
			float light = out.x * out.x * 0.7f + out.z * out.z * 0.86f + out.y * out.y * (out.y > 0 ? 1.05f : 0.58f);
			for (int piece = 0; piece < pieces; piece++) {
				Vector3f start = new Vector3f(py).mul(piece).add(corner);
				Vector3f o = place.transformPosition(new Vector3f(start));
				for (Side s : model.sides.get(direction)) {
					float x = o.x + s.x * ex.x + s.y * ey.x + s.z * ez.x;
					float y = o.y + s.x * ex.y + s.y * ey.y + s.z * ez.y;
					float z = o.z + s.x * ex.z + s.y * ey.z + s.z * ez.z;
					if (x * out.x + y * out.y + z * out.z >= 0) {
						continue; // seen from behind
					}
					int colour = s.colour;
					if (!ways.isEmpty()) {
						float mx = s.x + (s.ax + s.bx) / 2;
						float my = s.y + (s.ay + s.by) / 2;
						float mz = s.z + (s.az + s.bz) / 2;
						colour = wounded(colour, ways, start.x + mx * px.x, start.y + my * py.y + mz * pz.y, start.z + my * py.z + mz * pz.z);
					}
					colour = a | shaded(colour, light, grey);
					float ax = s.ax * ex.x + s.ay * ey.x + s.az * ez.x;
					float ay = s.ax * ex.y + s.ay * ey.y + s.az * ez.y;
					float az = s.ax * ex.z + s.ay * ey.z + s.az * ez.z;
					float bx = s.bx * ex.x + s.by * ey.x + s.bz * ez.x;
					float by = s.bx * ex.y + s.by * ey.y + s.bz * ez.y;
					float bz = s.bx * ex.z + s.by * ey.z + s.bz * ez.z;
					buffer.addVertex(pose, x, y, z).setColor(colour);
					buffer.addVertex(pose, x + ax, y + ay, z + az).setColor(colour);
					buffer.addVertex(pose, x + ax + bx, y + ay + by, z + az + bz).setColor(colour);
					buffer.addVertex(pose, x + bx, y + by, z + bz).setColor(colour);
				}
			}
		}
	}

	/** A dark hole with torn, bloody edges. */
	private static int wounded(int colour, List<Way> ways, float x, float y, float z) {
		float near = Float.MAX_VALUE;
		for (Way way : ways) {
			near = Math.min(near, way.distance(x, y, z));
		}
		float torn = 0.12f * Mth.sin(x * 9 + z * 5) * Mth.cos(y * 8 - x * 3);
		if (near + torn < 0.55f) {
			return 0x1C0204;
		}
		float blood = Mth.clamp((1.7f - near - 2 * torn) / 0.8f, 0, 1);
		return mix(colour, 0x6A060A, 0.85f * blood);
	}

	private static int mix(int a, int b, float t) {
		int red = (int) Mth.lerp(t, a >> 16 & 255, b >> 16 & 255);
		int green = (int) Mth.lerp(t, a >> 8 & 255, b >> 8 & 255);
		int blue = (int) Mth.lerp(t, a & 255, b & 255);
		return red << 16 | green << 8 | blue;
	}

	private static int shaded(int colour, float light, float grey) {
		if (grey > 0) {
			int even = ((colour >> 16 & 255) * 3 + (colour >> 8 & 255) * 5 + (colour & 255) * 2) / 10 * 3 / 4;
			colour = mix(colour, even << 16 | even << 8 | even, grey);
		}
		return Math.min(255, (int) ((colour >> 16 & 255) * light)) << 16 | Math.min(255, (int) ((colour >> 8 & 255) * light)) << 8 | Math.min(255, (int) ((colour & 255) * light));
	}
}
