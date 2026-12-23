package dev.nextech.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.TextureFormat;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.sync.LaptopScreenPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The laptop screens this player closed without shutting the laptop down: the screen itself, so that
 * opening it again continues where they were, and a picture of its last frame for the laptop's lid.
 * Both stay on this client (a picture may show private messages; other players see only which windows
 * are open, {@link LaptopRenderer}). They count only while the laptop still has the same windows: once
 * it was shut down or somebody else rearranged it, they are out of date.
 */
final class LaptopScreens {
	/** Laptops remembered, the least recently used dropped first (a picture takes about 0.5 MB). */
	private static final int MAX = 16;
	private static final int MIP_LEVELS = 4;

	/** A closed screen. */
	private static final class Left {
		private final LaptopScreen screen;
		private final String desk;
		private final int clockX;
		private @Nullable ResourceLocation picture;

		private Left(LaptopScreen screen, String desk, int clockX) {
			this.screen = screen;
			this.desk = desk;
			this.clockX = clockX;
		}
	}

	/**
	 * The last frame of a laptop's screen.
	 *
	 * @param texture the texture
	 * @param clockX  where its clock starts (the lid draws the time now over it)
	 */
	record Picture(ResourceLocation texture, int clockX) {
	}

	private static final Map<UUID, Left> LEFT = new LinkedHashMap<>(16, 0.75f, true);
	private static int pictures;

	private LaptopScreens() {
	}

	private static Optional<LaptopBlockEntity> laptop(Minecraft client, BlockPos pos) {
		return client.level != null && client.level.getBlockEntity(pos) instanceof LaptopBlockEntity l ? Optional.of(l) : Optional.empty();
	}

	private static @Nullable Left left(LaptopBlockEntity laptop) {
		Left left = laptop.clientDeviceId().map(id -> LEFT.get(id.uuid())).orElse(null);
		return left != null && left.desk.equals(laptop.desk()) && left.screen.pos().equals(laptop.getBlockPos()) ? left : null;
	}

	/** The item of the laptop in the player's hands (a request from the hand names no block). */
	private static Optional<dev.nextech.mod.content.network.CarriedLaptop> inHand(Minecraft client) {
		if (client.player == null) {
			return Optional.empty();
		}
		for (net.minecraft.world.InteractionHand hand : net.minecraft.world.InteractionHand.values()) {
			var item = client.player.getItemInHand(hand).get(dev.nextech.mod.content.network.NetworkContent.CARRIED_LAPTOP);
			if (item != null) {
				return Optional.of(item);
			}
		}
		return Optional.empty();
	}

	private static boolean held(BlockPos pos) {
		return pos.equals(dev.nextech.mod.sync.LaptopActionPayload.HELD);
	}

	/** A screen that waits for the lid to open, and the ticks left. */
	private static @Nullable LaptopScreenPayload waiting;
	private static int wait;

	/** The player used a laptop: opens its screen, once its lid is open if they just switched it on. */
	static void used(Minecraft client, LaptopScreenPayload data) {
		boolean lidOpen = held(data.pos()) ? HandLaptop.ready(client) : laptop(client, data.pos()).map(l -> MovingParts.on(l.getBlockState()) && l.swing().position() >= 1).orElse(true);
		if (lidOpen) {
			waiting = null;
			show(client, data);
		} else {
			waiting = data;
			wait = held(data.pos()) ? HandLaptop.TICKS + 1 : MovingParts.LID_TICKS + 4;
		}
	}

	/** Every client tick. */
	static void tick(Minecraft client) {
		if (waiting != null && --wait <= 0) {
			LaptopScreenPayload data = waiting;
			waiting = null;
			// not if the player did something else meanwhile, or the laptop is off or gone again
			if (client.screen == null && held(data.pos()) ? inHand(client).isPresent() : client.screen == null && laptop(client, data.pos()).filter(l -> MovingParts.on(l.getBlockState())).isPresent()) {
				show(client, data);
			}
		}
	}

	/** Opens a laptop's screen: the one left open, or a new one with the windows the laptop has. */
	private static void show(Minecraft client, LaptopScreenPayload data) {
		if (held(data.pos())) {
			// the last screen of this laptop goes on only if it was in the hand too and nobody changed its windows since
			var item = inHand(client);
			Left before = item.map(i -> LEFT.get(i.device())).orElse(null);
			if (before != null && held(before.screen.pos()) && before.desk.equals(item.get().desk())) {
				before.screen.resume(data);
				client.setScreen(before.screen);
			} else {
				client.setScreen(new LaptopScreen(data, item.map(dev.nextech.mod.content.network.CarriedLaptop::desk).orElse("")));
			}
			return;
		}
		Optional<LaptopBlockEntity> laptop = laptop(client, data.pos());
		Left left = data.on() ? laptop.map(LaptopScreens::left).orElse(null) : null;
		if (left != null) {
			left.screen.resume(data);
			client.setScreen(left.screen);
		} else {
			client.setScreen(new LaptopScreen(data, laptop.map(LaptopBlockEntity::desk).orElse("")));
		}
	}

	/** A laptop screen closes: keeps it, and takes the picture from the frame still in the main target. */
	static void closed(LaptopScreen screen) {
		Minecraft client = Minecraft.getInstance();
		UUID id = held(screen.pos()) ? inHand(client).map(dev.nextech.mod.content.network.CarriedLaptop::device).orElse(null)
				: laptop(client, screen.pos()).flatMap(LaptopBlockEntity::clientDeviceId).map(d -> d.uuid()).orElse(null);
		if (id == null) {
			return;
		}
		drop(LEFT.remove(id));
		if (!screen.data().on()) {
			return;
		}
		int[] area = screen.deskArea();
		Left left = new Left(screen, screen.windows().layout(), screen.taskbarLayout().clockX() - area[0]);
		LEFT.put(id, left);
		if (LEFT.size() > MAX) {
			UUID oldest = LEFT.keySet().iterator().next();
			drop(LEFT.remove(oldest));
		}
		if (held(screen.pos())) {
			return; // no lid shows it
		}
		int scale = client.getWindow().getGuiScale();
		Screenshot.takeScreenshot(client.getMainRenderTarget(), image -> {
			try (image) {
				int x = area[0] * scale;
				int y = area[1] * scale;
				int w = area[2] * scale;
				int h = area[3] * scale;
				// the pixels arrive a frame or so later: the laptop may be open again or forgotten by then
				if (LEFT.get(id) == left && x >= 0 && y >= 0 && x + w <= image.getWidth() && y + h <= image.getHeight()) {
					ResourceLocation name = ResourceLocation.fromNamespaceAndPath("nextech", "laptop_picture/" + pictures++);
					client.getTextureManager().register(name, new PictureTexture(image, x, y, w, h, area[2], area[3]));
					left.picture = name;
				}
			}
		});
	}

	/** @return this player's picture of the laptop's screen, if it still shows what the laptop has open */
	static @Nullable Picture picture(LaptopBlockEntity laptop) {
		Left left = left(laptop);
		return left == null || left.picture == null ? null : new Picture(left.picture, left.clockX);
	}

	/** Forgets everything (another world). */
	static void clear() {
		waiting = null;
		LEFT.values().forEach(LaptopScreens::drop);
		LEFT.clear();
	}

	private static void drop(@Nullable Left left) {
		if (left != null && left.picture != null) {
			Minecraft.getInstance().getTextureManager().release(left.picture);
			left.picture = null;
		}
	}

	/** Part of a screenshot at GUI resolution, with smaller levels so that it does not flicker from afar. */
	private static final class PictureTexture extends AbstractTexture {
		private PictureTexture(NativeImage from, int x, int y, int w, int h, int width, int height) {
			var device = RenderSystem.getDevice();
			texture = device.createTexture("nextech laptop picture", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
					TextureFormat.RGBA8, width, height, 1, MIP_LEVELS);
			textureView = device.createTextureView(texture);
			setFilter(true, true);
			setClamp(true);
			for (int level = 0; level < MIP_LEVELS; level++) {
				try (NativeImage small = new NativeImage(width >> level, height >> level, false)) {
					from.resizeSubRectTo(x, y, w, h, small);
					device.createCommandEncoder().writeToTexture(texture, small, level, 0, 0, 0, width >> level, height >> level, 0, 0);
				}
			}
		}
	}
}
