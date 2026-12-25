package dev.nextech.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.nextech.client.mixin.SpriteContentsAccessor;
import dev.nextech.mod.api.StoredFluid;
import dev.nextech.mod.content.fluid.FluidContent;
import net.fabricmc.fabric.api.transfer.v1.client.fluid.FluidVariantRendering;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariantAttributes;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * How a fluid is drawn inside a block: its picture and colour, and boxes of it with a top that may slope.
 *
 * @param sprite its picture
 * @param colour its colour, opaque ARGB
 * @param light  the light on it
 */
record FluidShape(TextureAtlasSprite sprite, int colour, int light) {
	/** Every side of a box. */
	static final int ALL = 63;

	/**
	 * The look of a fluid at a place.
	 *
	 * @param fluid the fluid
	 * @param level the level
	 * @param pos   where
	 * @return its look, or {@code null} if it has none
	 */
	static @Nullable FluidShape of(FluidVariant fluid, ClientLevel level, BlockPos pos) {
		TextureAtlasSprite sprite = fluid.isBlank() ? null : FluidVariantRendering.getSprite(fluid);
		if (sprite == null) {
			return null;
		}
		int light = LevelRenderer.getLightColor(level, pos);
		int glow = FluidVariantAttributes.getLuminance(fluid);
		return new FluidShape(sprite, 0xFF000000 | FluidVariantRendering.getColor(fluid, level, pos),
				LightTexture.pack(Math.max(glow, LightTexture.block(light)), LightTexture.sky(light)));
	}

	/** Plain colours by sprite; empty again when the pictures are loaded anew, as the sprites are other ones then. */
	private static final Map<TextureAtlasSprite, Integer> AVERAGES = new WeakHashMap<>();

	/**
	 * The one colour that stands for a fluid: its tint over the average of its picture (lava has its colour only there).
	 *
	 * @param fluid the fluid, not blank
	 * @return the colour, opaque
	 */
	static int plain(FluidVariant fluid) {
		int tint = FluidVariantRendering.getColor(fluid);
		if (fluid.getFluid() instanceof StoredFluid) {
			return 0xFF000000 | tint;
		}
		TextureAtlasSprite sprite = FluidVariantRendering.getSprite(fluid);
		int average = sprite == null ? 0xFFFFFF : AVERAGES.computeIfAbsent(sprite, FluidShape::average);
		int out = 0xFF000000;
		for (int shift = 0; shift <= 16; shift += 8) {
			out |= (tint >> shift & 255) * (average >> shift & 255) / 255 << shift;
		}
		return out;
	}

	private static int average(TextureAtlasSprite sprite) {
		NativeImage image = ((SpriteContentsAccessor) sprite.contents()).nextech$image();
		long r = 0;
		long g = 0;
		long b = 0;
		int n = Math.min(sprite.contents().width(), image.getWidth()) * Math.min(sprite.contents().height(), image.getHeight());
		for (int i = 0; i < n; i++) {
			int c = image.getPixel(i % sprite.contents().width(), i / sprite.contents().width());
			r += c >> 16 & 255;
			g += c >> 8 & 255;
			b += c & 255;
		}
		return (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
	}

	/** One colour going over into another, {@code t} from 0 to 1. */
	static int blend(int from, int to, float t) {
		int out = 0xFF000000;
		for (int shift = 0; shift <= 16; shift += 8) {
			int a = from >> shift & 255;
			out |= Math.round(a + ((to >> shift & 255) - a) * t) << shift;
		}
		return out;
	}

	/**
	 * The grey picture of stored fluids, lit as a fluid at a place, to be drawn in any colour.
	 *
	 * @param fluid the fluid whose glow counts; blank for none to draw
	 * @param level the level
	 * @param pos   where
	 * @return the look, or {@code null}
	 */
	static @Nullable FluidShape stirred(FluidVariant fluid, ClientLevel level, BlockPos pos) {
		FluidShape look = of(fluid, level, pos);
		TextureAtlasSprite grey = look == null ? null : FluidVariantRendering.getSprite(FluidVariant.of(FluidContent.LIQUID_SLIME));
		return grey == null ? null : new FluidShape(grey, 0xFFFFFFFF, look.light);
	}

	/** The same in another colour. */
	FluidShape tinted(int other) {
		return new FluidShape(sprite, other, light);
	}

	/** A colour for each place. */
	interface Paint {
		/** @return opaque ARGB */
		int at(float x, float y, float z);
	}

	private static final int COLUMNS = 16;
	private static final int ROWS = 10;
	/** A little clear, so that what stirs it shows. */
	private static final int GRID_ALPHA = 0xD4000000;

	/** Draws the front (north) and the top of a box, finely divided, each corner in a colour of its own. */
	void grid(PoseStack.Pose at, VertexConsumer out, float x0, float y0, float z0, float x1, float y1, float z1, Paint paint) {
		for (int i = 0; i < COLUMNS; i++) {
			float a = x0 + (x1 - x0) * i / COLUMNS;
			float b = x0 + (x1 - x0) * (i + 1) / COLUMNS;
			for (int j = 0; j < ROWS; j++) {
				float low = y0 + (y1 - y0) * j / ROWS;
				float high = y0 + (y1 - y0) * (j + 1) / ROWS;
				point(at, out, b, high, z0, 1 - b, 1 - high, paint);
				point(at, out, b, low, z0, 1 - b, 1 - low, paint);
				point(at, out, a, low, z0, 1 - a, 1 - low, paint);
				point(at, out, a, high, z0, 1 - a, 1 - high, paint);
			}
			for (int j = 0; j < COLUMNS; j++) {
				float near = z0 + (z1 - z0) * j / COLUMNS;
				float far = z0 + (z1 - z0) * (j + 1) / COLUMNS;
				point(at, out, a, y1, near, a, near, paint);
				point(at, out, a, y1, far, a, far, paint);
				point(at, out, b, y1, far, b, far, paint);
				point(at, out, b, y1, near, b, near, paint);
			}
		}
	}

	private void point(PoseStack.Pose at, VertexConsumer out, float x, float y, float z, float u, float v, Paint paint) {
		int c = GRID_ALPHA | paint.at(x, y, z) & 0xFFFFFF;
		out.addVertex(at, x, y, z).setColor(c).setUv(sprite.getU(Math.clamp(u, 0f, 1f)), sprite.getV(Math.clamp(v, 0f, 1f)))
				.setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(at, 0, 1, 0); // lit as from above: behind glass, not in shade
	}

	/** @return how it is drawn */
	static RenderType layer() {
		return Sheets.translucentItemSheet();
	}

	/** The bit of a side in a set of sides. */
	static int bit(Direction side) {
		return 1 << side.ordinal();
	}

	/**
	 * Draws a box with a flat top.
	 *
	 * @param at    the pose, at the block's low corner
	 * @param out   the buffer
	 * @param box   low x, y, z and high x, y, z in blocks
	 * @param sides which sides to draw
	 */
	void box(PoseStack.Pose at, VertexConsumer out, float[] box, int sides) {
		box(at, out, box, box[4], box[4], box[4], box[4], sides);
	}

	/**
	 * Draws a box whose top has a height of its own at each corner.
	 *
	 * @param nw the height at low x, low z
	 * @param ne at high x, low z
	 * @param se at high x, high z
	 * @param sw at low x, high z
	 */
	void box(PoseStack.Pose at, VertexConsumer out, float[] box, float nw, float ne, float se, float sw, int sides) {
		float x0 = box[0];
		float y0 = box[1];
		float z0 = box[2];
		float x1 = box[3];
		float z1 = box[5];
		if ((sides & bit(Direction.UP)) != 0) {
			quad(at, out, Direction.UP, 100, x0, nw, z0, x0, z0, x0, sw, z1, x0, z1, x1, se, z1, x1, z1, x1, ne, z0, x1, z0);
		}
		if ((sides & bit(Direction.DOWN)) != 0) {
			quad(at, out, Direction.DOWN, 60, x0, y0, z1, x0, z1, x0, y0, z0, x0, z0, x1, y0, z0, x1, z0, x1, y0, z1, x1, z1);
		}
		if ((sides & bit(Direction.NORTH)) != 0) {
			quad(at, out, Direction.NORTH, 85, x1, ne, z0, x1, 1 - ne, x1, y0, z0, x1, 1 - y0, x0, y0, z0, x0, 1 - y0, x0, nw, z0, x0, 1 - nw);
		}
		if ((sides & bit(Direction.SOUTH)) != 0) {
			quad(at, out, Direction.SOUTH, 85, x0, sw, z1, x0, 1 - sw, x0, y0, z1, x0, 1 - y0, x1, y0, z1, x1, 1 - y0, x1, se, z1, x1, 1 - se);
		}
		if ((sides & bit(Direction.WEST)) != 0) {
			quad(at, out, Direction.WEST, 75, x0, nw, z0, z0, 1 - nw, x0, y0, z0, z0, 1 - y0, x0, y0, z1, z1, 1 - y0, x0, sw, z1, z1, 1 - sw);
		}
		if ((sides & bit(Direction.EAST)) != 0) {
			quad(at, out, Direction.EAST, 75, x1, se, z1, z1, 1 - se, x1, y0, z1, z1, 1 - y0, x1, y0, z0, z0, 1 - y0, x1, ne, z0, z0, 1 - ne);
		}
	}

	/** Four corners, each x, y, z and its place on the picture. */
	private void quad(PoseStack.Pose at, VertexConsumer out, Direction side, int shade, float... v) {
		int c = 0xFF000000 | (colour >> 16 & 255) * shade / 100 << 16 | (colour >> 8 & 255) * shade / 100 << 8 | (colour & 255) * shade / 100;
		for (int i = 0; i < v.length; i += 5) {
			out.addVertex(at, v[i], v[i + 1], v[i + 2]).setColor(c).setUv(sprite.getU(Math.clamp(v[i + 3], 0f, 1f)), sprite.getV(Math.clamp(v[i + 4], 0f, 1f)))
					.setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(at, side.getStepX(), side.getStepY(), side.getStepZ());
		}
	}
}
