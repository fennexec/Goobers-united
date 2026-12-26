package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.nextech.mod.api.machine.BuildPlan;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * What a part of a machine looks like: faces of any shape on textures of the block atlas, in blocks. Each corner has a direction of its own,
 * so a round thing is lit as round, and a colour, which holds the soft shadows its author painted in.
 *
 * @param faces the faces
 */
record Shape(List<Face> faces) {
	/** x, y, z, u, v and the direction of a corner. */
	private static final int CORNER = 8;

	/**
	 * A face of four corners; three are written with the last one twice.
	 *
	 * @param group   the group of its file it is in, "" for none
	 * @param corners four times place, place in the atlas, direction
	 * @param colours the corners' colours
	 * @param side    the side it looks to, roughly
	 * @param glows   whether it is bright in the dark
	 * @param shaded  whether it is darker on some sides
	 */
	record Face(String group, float[] corners, int[] colours, Direction side, boolean glows, boolean shaded) {
		/** @return the middle along an axis (0 to 2) */
		float middle(int axis) {
			return (corners[axis] + corners[CORNER + axis] + corners[2 * CORNER + axis] + corners[3 * CORNER + axis]) / 4;
		}
	}

	/** A file as it was read, before the textures are known. */
	record File(List<Raw> faces) {
	}

	/** A face whose u and v count from 0 to 1 in its own texture. */
	record Raw(String group, String texture, boolean glows, float[] corners, int[] colours) {
	}

	/** Two are the same only if they are one: shapes are looked up by it, and have thousands of faces. */
	@Override
	public boolean equals(Object other) {
		return this == other;
	}

	@Override
	public int hashCode() {
		return System.identityHashCode(this);
	}

	/** The faces in some groups only. */
	Shape only(Predicate<String> groups) {
		return new Shape(faces.stream().filter(f -> groups.test(f.group)).toList());
	}

	/**
	 * What some models take up.
	 *
	 * @param x       the middle, blocks
	 * @param y       the middle
	 * @param z       the middle
	 * @param width   along x
	 * @param height  along y
	 * @param depth   along z
	 */
	record Box(float x, float y, float z, float width, float height, float depth) {
	}

	/** What a part takes up, {@code null} if it has no models. */
	static @Nullable Box box(BuildPlan.Part part) {
		float[] low = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
		float[] high = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
		part.models().forEach(m -> widen(KitModels.shape(m.model()), m.at(), low, high));
		part.moving().forEach(m -> widen(KitModels.shape(m.model()), m.at(), low, high));
		return low[0] > high[0] ? null : new Box((low[0] + high[0]) / 2, (low[1] + high[1]) / 2, (low[2] + high[2]) / 2, high[0] - low[0], high[1] - low[1], high[2] - low[2]);
	}

	private static void widen(@Nullable Shape shape, Vec3 at, float[] low, float[] high) {
		if (shape == null) {
			return;
		}
		float[] away = {(float) at.x / 16, (float) at.y / 16, (float) at.z / 16};
		for (Face face : shape.faces) {
			for (int i = 0; i < 4 * CORNER; i++) {
				int axis = i % CORNER;
				if (axis < 3) {
					low[axis] = Math.min(low[axis], face.corners[i] + away[axis]);
					high[axis] = Math.max(high[axis], face.corners[i] + away[axis]);
				}
			}
		}
	}

	/** Turned about the middle of its block, so that its north side is another side; not the lower one. */
	Shape turned(Direction to) {
		return to == Direction.NORTH ? this : new Shape(faces.stream().map(face -> {
			float[] c = face.corners.clone();
			for (int i = 0; i < 4; i++) {
				turn(c, i * CORNER, 0.5f, to);
				turn(c, i * CORNER + 5, 0, to);
			}
			Direction side = to != Direction.UP ? Shape.turned(face.side, to) : switch (face.side) {
				case NORTH -> Direction.UP;
				case UP -> Direction.SOUTH;
				case SOUTH -> Direction.DOWN;
				case DOWN -> Direction.NORTH;
				default -> face.side;
			};
			return new Face(face.group, c, face.colours, side, face.glows, face.shaded);
		}).toList());
	}

	private static void turn(float[] c, int at, float middle, Direction to) {
		float x = c[at] - middle;
		float y = c[at + 1] - middle;
		float z = c[at + 2] - middle;
		c[at] = middle + (to == Direction.UP ? x : turnedX(x, z, to));
		c[at + 1] = middle + (to == Direction.UP ? -z : y);
		c[at + 2] = middle + (to == Direction.UP ? y : turnedZ(x, z, to));
	}

	// ------------------------------------------------------------------ from files

	/** From an ordinary block model. */
	static Shape of(List<BakedQuad> quads) {
		List<Face> out = new ArrayList<>(quads.size());
		for (BakedQuad quad : quads) {
			float[] corners = new float[4 * CORNER];
			int[] colours = new int[4];
			int[] from = quad.vertices();
			for (int i = 0; i < 4; i++) {
				for (int j = 0; j < 3; j++) {
					corners[i * CORNER + j] = Float.intBitsToFloat(from[i * CORNER + j]);
				}
				corners[i * CORNER + 3] = Float.intBitsToFloat(from[i * CORNER + 4]);
				corners[i * CORNER + 4] = Float.intBitsToFloat(from[i * CORNER + 5]);
				colours[i] = -1;
			}
			Vector3f way = across(corners);
			for (int i = 0; i < 4; i++) {
				direct(corners, i, way);
			}
			out.add(new Face("", corners, colours, quad.direction(), quad.lightEmission() > 0, quad.shade()));
		}
		return new Shape(List.copyOf(out));
	}

	/** With the textures of a file put in. */
	static Shape of(File file, Function<String, TextureAtlasSprite> textures) {
		List<Face> out = new ArrayList<>(file.faces.size());
		for (Raw raw : file.faces) {
			TextureAtlasSprite sprite = textures.apply(raw.texture);
			float[] corners = raw.corners.clone();
			Vector3f way = new Vector3f();
			for (int i = 0; i < 4; i++) {
				int at = i * CORNER;
				corners[at + 3] = sprite.getU(corners[at + 3]);
				corners[at + 4] = sprite.getV(corners[at + 4]);
				way.add(corners[at + 5], corners[at + 6], corners[at + 7]);
			}
			out.add(new Face(raw.group, corners, raw.colours, Direction.getApproximateNearest(way.x, way.y, way.z), raw.glows, true));
		}
		return new Shape(List.copyOf(out));
	}

	private static Vector3f across(float[] c) {
		Vector3f a = new Vector3f(c[2 * CORNER] - c[0], c[2 * CORNER + 1] - c[1], c[2 * CORNER + 2] - c[2]);
		Vector3f b = new Vector3f(c[3 * CORNER] - c[CORNER], c[3 * CORNER + 1] - c[CORNER + 1], c[3 * CORNER + 2] - c[CORNER + 2]);
		Vector3f way = a.cross(b);
		return way.lengthSquared() < 1e-12f ? way.set(0, 1, 0) : way.normalize();
	}

	private static void direct(float[] corners, int corner, Vector3f way) {
		corners[corner * CORNER + 5] = way.x;
		corners[corner * CORNER + 6] = way.y;
		corners[corner * CORNER + 7] = way.z;
	}

	/**
	 * Reads a Wavefront file as Blockbench and Blender write them: one unit is a block, a material's name is the texture, such as
	 * {@code mymod:block/steel}, with {@code #glow} behind it for what is bright in the dark. Corners may have colours.
	 *
	 * @param in the file
	 * @return its faces
	 * @throws IOException if it cannot be read or is not such a file
	 */
	static File read(BufferedReader in) throws IOException {
		List<float[]> places = new ArrayList<>();
		List<Integer> colours = new ArrayList<>();
		List<float[]> uvs = new ArrayList<>();
		List<float[]> ways = new ArrayList<>();
		List<Raw> faces = new ArrayList<>();
		String texture = "minecraft:missingno";
		String group = "";
		boolean glows = false;
		int number = 0;
		for (String line = in.readLine(); line != null; line = in.readLine()) {
			number++;
			String[] word = line.strip().split("\\s+");
			try {
				switch (word[0]) {
					case "v" -> {
						places.add(numbers(word, 3));
						colours.add(word.length < 7 ? -1 : ARGB.colorFromFloat(1, Float.parseFloat(word[4]), Float.parseFloat(word[5]), Float.parseFloat(word[6])));
					}
					case "vt" -> uvs.add(numbers(word, 2));
					case "vn" -> ways.add(numbers(word, 3));
					case "g", "o" -> group = word.length > 1 ? word[1] : "";
					case "usemtl" -> {
						glows = word[1].endsWith("#glow");
						texture = glows ? word[1].substring(0, word[1].length() - "#glow".length()) : word[1];
					}
					case "f" -> {
						for (int second = 1; second + 2 < word.length; second += 2) { // four corners at a time, around the first
							String[] four = {word[1], word[second + 1], word[second + 2], word[Math.min(second + 3, word.length - 1)]};
							faces.add(face(group, texture, glows, four, places, colours, uvs, ways));
						}
					}
					default -> {
						// comments, material files, smoothing: not needed
					}
				}
			} catch (RuntimeException e) {
				throw new IOException("line " + number + ": " + line, e);
			}
		}
		return new File(List.copyOf(faces));
	}

	private static float[] numbers(String[] word, int count) {
		float[] out = new float[count];
		for (int i = 0; i < count; i++) {
			out[i] = Float.parseFloat(word[i + 1]);
		}
		return out;
	}

	private static Raw face(String group, String texture, boolean glows, String[] four, List<float[]> places, List<Integer> colours, List<float[]> uvs, List<float[]> ways) {
		float[] corners = new float[4 * CORNER];
		int[] tints = new int[4];
		boolean flat = false;
		for (int i = 0; i < 4; i++) {
			String[] index = four[i].split("/");
			int at = index(index[0], places.size());
			System.arraycopy(places.get(at), 0, corners, i * CORNER, 3);
			tints[i] = colours.get(at);
			if (index.length > 1 && !index[1].isEmpty()) {
				float[] uv = uvs.get(index(index[1], uvs.size()));
				corners[i * CORNER + 3] = Math.clamp(uv[0], 0, 1);
				corners[i * CORNER + 4] = Math.clamp(1 - uv[1], 0, 1); // written from the lower edge
			}
			if (index.length > 2) {
				direct(corners, i, new Vector3f(ways.get(index(index[2], ways.size()))).normalize());
			} else {
				flat = true;
			}
		}
		if (flat) {
			Vector3f way = across(corners);
			for (int i = 0; i < 4; i++) {
				direct(corners, i, way);
			}
		}
		return new Raw(group, texture, glows, corners, tints);
	}

	private static int index(String text, int size) {
		int i = Integer.parseInt(text);
		return i < 0 ? size + i : i - 1;
	}

	// ------------------------------------------------------------------ drawing

	/** Draws the shape by itself, tinted. */
	void draw(PoseStack.Pose pose, VertexConsumer out, float red, float green, float blue, float alpha, int light, int overlay) {
		Vector3f way = new Vector3f();
		for (Face face : faces) {
			float[] c = face.corners;
			for (int i = 0; i < 4; i++) {
				int at = i * CORNER;
				int colour = face.colours[i];
				pose.transformNormal(c[at + 5], c[at + 6], c[at + 7], way);
				out.addVertex(pose, c[at], c[at + 1], c[at + 2]).setColor(ARGB.redFloat(colour) * red, ARGB.greenFloat(colour) * green, ARGB.blueFloat(colour) * blue, alpha)
						.setUv(c[at + 3], c[at + 4]).setOverlay(overlay).setLight(face.glows ? 0xF000F0 : light).setNormal(way.x, way.y, way.z);
			}
		}
	}

	void draw(PoseStack.Pose pose, VertexConsumer out, int light) {
		draw(pose, out, 1, 1, 1, 1, light, OverlayTexture.NO_OVERLAY);
	}

	/**
	 * Makes a face part of the world.
	 *
	 * @param out    the block being built
	 * @param face   the face
	 * @param x      how far it is moved before it is turned, blocks
	 * @param y      the same, up
	 * @param z      the same
	 * @param facing where the machine's front faces
	 */
	static void emit(QuadEmitter out, Face face, float x, float y, float z, Direction facing) {
		float[] c = face.corners;
		for (int i = 0; i < 4; i++) {
			int at = i * CORNER;
			float px = c[at] + x - 0.5f;
			float pz = c[at + 2] + z - 0.5f;
			float nx = c[at + 5];
			float ny = c[at + 6];
			float nz = c[at + 7];
			boolean sideways = facing.getAxis() == Direction.Axis.X;
			out.pos(i, 0.5f + turnedX(px, pz, facing), c[at + 1] + y, 0.5f + turnedZ(px, pz, facing));
			out.uv(i, c[at + 3], c[at + 4]);
			// the light of the world's sides, for any direction between them: a round thing is seen as round
			float side = sideways ? nx * nx * 0.8f + nz * nz * 0.6f : nx * nx * 0.6f + nz * nz * 0.8f;
			float bright = face.glows || !face.shaded ? 1 : Math.min(1, side + ny * ny * (ny < 0 ? 0.5f : 1));
			out.color(i, ARGB.scaleRGB(face.colours[i], bright));
		}
		out.nominalFace(turned(face.side, facing)).cullFace(null).renderLayer(ChunkSectionLayer.CUTOUT).ambientOcclusion(TriState.FALSE).diffuseShade(false).emissive(face.glows).emit();
	}

	private static float turnedX(float x, float z, Direction facing) {
		return switch (facing) {
			case EAST -> -z;
			case SOUTH -> -x;
			case WEST -> z;
			default -> x;
		};
	}

	private static float turnedZ(float x, float z, Direction facing) {
		return switch (facing) {
			case EAST -> x;
			case SOUTH -> -z;
			case WEST -> -x;
			default -> z;
		};
	}

	private static Direction turned(Direction side, Direction facing) {
		if (side.getAxis() == Direction.Axis.Y) {
			return side;
		}
		return switch (facing) {
			case EAST -> side.getClockWise();
			case SOUTH -> side.getOpposite();
			case WEST -> side.getCounterClockWise();
			default -> side;
		};
	}
}
