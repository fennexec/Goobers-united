package dev.malady.client.screen;

import com.mojang.blaze3d.platform.NativeImage;
import dev.malady.client.minigame.Canvas;
import dev.malady.client.minigame.Minigame;
import dev.malady.hearth.Work;
import dev.malady.hunting.PetResultPayload;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.treatment.Treatment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;

import java.io.IOException;
import java.io.InputStream;

/** The wound of a pet from near: the same games as for players, in its fur. */
public final class PetScreen extends Screen implements WoundScreen {
	private static final int WIDTH = Minigame.WIDTH + 16;
	private static final int HEIGHT = Minigame.HEIGHT + 52;
	private static final int RESULT_TICKS = 24;
	private static final int BROWN = 0x8A5E3C;
	/** The server may take this long to say that it began. */
	private static final int PATIENCE = 40;

	private final LivingEntity pet;
	private final Treatment treatment;
	private final Minigame game;
	private final boolean right;
	private final int fur;
	private int ticks;
	private int doneAt = -1;
	private int hurtAt = -100;
	private boolean began;
	private double mouseX;
	private double mouseY;

	public PetScreen(LivingEntity pet, Treatment treatment) {
		super(Component.translatable("malady.treat." + treatment.id()));
		this.pet = pet;
		this.treatment = treatment;
		InjuryType type = switch (treatment) {
			case SEAL -> InjuryType.HURT_LUNG;
			case PACK -> InjuryType.HURT_LIVER;
			case SPLINT -> InjuryType.BROKEN_BONE;
			default -> InjuryType.DEEP_WOUND;
		};
		game = Minigame.of(treatment, Injury.fresh(type, BodyPart.TORSO, 50));
		right = Minecraft.getInstance().player.getMainArm() == HumanoidArm.RIGHT;
		fur = coat(pet);
	}

	/** The middle colour of its own texture, so that a white horse has white hair here as well. */
	private static int coat(LivingEntity pet) {
		Minecraft client = Minecraft.getInstance();
		if (client.getEntityRenderDispatcher().getRenderer(pet) instanceof LivingEntityRenderer<?, ?, ?> renderer) {
			ResourceLocation texture = texture(renderer, pet);
			try (InputStream in = client.getResourceManager().open(texture); NativeImage image = NativeImage.read(in)) {
				long red = 0;
				long green = 0;
				long blue = 0;
				int count = 0;
				for (int x = 0; x < image.getWidth(); x++) {
					for (int y = 0; y < image.getHeight(); y++) {
						int pixel = image.getPixel(x, y);
						if (ARGB.alpha(pixel) > 200) {
							red += ARGB.red(pixel);
							green += ARGB.green(pixel);
							blue += ARGB.blue(pixel);
							count++;
						}
					}
				}
				if (count > 0) {
					return (int) (red / count) << 16 | (int) (green / count) << 8 | (int) (blue / count);
				}
			} catch (IOException e) {
				// a texture that is made while the game runs: brown will do
			}
		}
		return BROWN;
	}

	@SuppressWarnings("unchecked")
	private static <S extends LivingEntityRenderState> ResourceLocation texture(LivingEntityRenderer<?, S, ?> renderer, LivingEntity pet) {
		return renderer.getTextureLocation(((LivingEntityRenderer<LivingEntity, S, ?>) renderer).createRenderState(pet, 1));
	}

	/** For the pictures, whose hands are steady. */
	@Override
	public Minigame game() {
		return game;
	}

	/** Where a place of the game is on the screen. */
	@Override
	public double[] onScreen(double x, double y) {
		return new double[] {canvasX() + (right ? x : Minigame.WIDTH - x), canvasY() + y};
	}

	private int left() {
		return Math.max(4, width - WIDTH - 6);
	}

	private int top() {
		return (height - HEIGHT) / 2;
	}

	private int canvasX() {
		return left() + 8;
	}

	private int canvasY() {
		return top() + 22;
	}

	@Override
	protected void init() {
		mouseX = width / 2.0;
		mouseY = height - 40.0;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	private void moveHand(float partialTick) {
		float time = ticks + partialTick;
		float shake = 5 * CloseUp.tremor(right);
		double x = mouseX - canvasX() + shake * (0.6f * Mth.sin(time * 1.1f) + 0.4f * Mth.sin(time * 2.7f));
		double y = mouseY - canvasY() + shake * (0.6f * Mth.cos(time * 1.3f) + 0.4f * Mth.sin(time * 2.3f));
		if (doneAt < 0) {
			game.move(right ? x : Minigame.WIDTH - x, y);
		}
	}

	@Override
	public void tick() {
		ticks++;
		Work.Doing doing = Work.of(minecraft.player);
		boolean active = doing != null && doing.kind() == Work.Kind.CARE;
		began |= active;
		if (doneAt >= 0) {
			if (ticks - doneAt >= RESULT_TICKS) {
				minecraft.setScreen(null);
			}
			return;
		}
		if (began ? !active : ticks > PATIENCE) { // interrupted, or it never began
			minecraft.setScreen(null);
			return;
		}
		moveHand(0);
		game.tick();
		if (game.takeOuch()) {
			hurtAt = ticks;
			minecraft.player.playSound(SoundEvents.SLIME_SQUISH_SMALL, 0.6f, 0.7f);
		}
		if (began && game.done()) {
			doneAt = ticks;
			ClientPlayNetworking.send(new PetResultPayload(game.well()));
			minecraft.player.playSound(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 0.8f, 1.2f);
		}
	}

	@Override
	public void onClose() {
		if (doneAt < 0) {
			ClientPlayNetworking.send(new PetResultPayload(-1));
		}
		super.onClose();
	}

	@Override
	public void mouseMoved(double x, double y) {
		mouseX = x;
		mouseY = y;
		moveHand(0);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		mouseMoved(event.x(), event.y());
		return true;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
		if (event.button() == 0 && doneAt < 0) {
			mouseMoved(event.x(), event.y());
			game.press();
			minecraft.player.playSound(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 0.25f, 1.6f);
		}
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (event.button() == 0) {
			game.release();
		}
		return true;
	}

	@Override
	public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		Panel.draw(graphics, left(), top(), WIDTH, HEIGHT);
	}

	@Override
	public void render(GuiGraphics graphics, int screenX, int screenY, float sinceLast) {
		mouseX = screenX;
		mouseY = screenY;
		super.render(graphics, screenX, screenY, sinceLast);
		float partialTick = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		moveHand(partialTick);
		graphics.drawString(font, title, left() + 8, top() + 8, Panel.TEXT);
		Component name = pet.getDisplayName();
		graphics.drawString(font, name, left() + WIDTH - 8 - font.width(name), top() + 8, Panel.FAINT);

		int x = canvasX();
		int y = canvasY();
		graphics.enableScissor(x, y, x + Minigame.WIDTH, y + Minigame.HEIGHT);
		graphics.pose().pushMatrix();
		graphics.pose().translate(x, y);
		CloseUp.table(graphics);
		fur(graphics, partialTick);
		if (doneAt < 0) {
			CloseUp.arm(graphics, right ? BodyPart.LEFT_ARM : BodyPart.RIGHT_ARM, right ? 12 : Minigame.WIDTH - 12, Minigame.BOTTOM - 14, right ? 24 : -24);
		}
		game.render(new Canvas(graphics, !right), partialTick);
		if (doneAt < 0) {
			double[] grip = CloseUp.grip(treatment);
			CloseUp.arm(graphics, right ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM, mouseX - x + (right ? grip[0] : -grip[0]), mouseY - y + grip[1], right ? -34 : 34);
		}
		float flash = 1 - (ticks + partialTick - hurtAt) / 8;
		if (flash > 0) {
			graphics.fill(0, 0, Minigame.WIDTH, Minigame.HEIGHT, ARGB.color(Math.round(90 * flash), 0xC01010));
		}
		if (doneAt >= 0) {
			CloseUp.result(graphics, game.well());
		}
		graphics.pose().popMatrix();
		graphics.disableScissor();

		int bar = Math.round(Minigame.WIDTH * game.progress());
		graphics.fill(x, y + Minigame.HEIGHT + 3, x + Minigame.WIDTH, y + Minigame.HEIGHT + 6, 0xFF101010);
		graphics.fill(x, y + Minigame.HEIGHT + 3, x + bar, y + Minigame.HEIGHT + 6, 0xFFD8D2C4);
		int lineY = y + Minigame.HEIGHT + 9;
		for (var line : font.split(Component.translatable("malady.game." + game.hint()), Minigame.WIDTH)) {
			graphics.drawString(font, line, x + (Minigame.WIDTH - font.width(line)) / 2, lineY, Panel.FAINT);
			lineY += 10;
		}
	}

	/** Its coat across the canvas in short strokes; a broken leg is bent in the middle. */
	private void fur(GuiGraphics graphics, float partialTick) {
		float bend = game.bend(partialTick);
		strokes(graphics, 0, Minigame.WIDTH / 2);
		graphics.pose().pushMatrix();
		graphics.pose().rotateAbout((float) Math.toRadians(right ? bend : -bend), Minigame.WIDTH / 2f, (Minigame.TOP + Minigame.BOTTOM) / 2f);
		strokes(graphics, Minigame.WIDTH / 2, Minigame.WIDTH);
		graphics.pose().popMatrix();
		int middle = (Minigame.TOP + Minigame.BOTTOM) / 2;
		graphics.fillGradient(0, Minigame.TOP, Minigame.WIDTH, Minigame.TOP + 14, 0x28FFFFFF, 0x00FFFFFF);
		graphics.fillGradient(0, middle, Minigame.WIDTH, Minigame.BOTTOM, 0x00000000, 0x80000000);
	}

	private void strokes(GuiGraphics graphics, int from, int to) {
		graphics.fill(from, Minigame.TOP, to, Minigame.BOTTOM, 0xFF000000 | fur);
		for (int py = Minigame.TOP; py < Minigame.BOTTOM; py += 4) {
			for (int px = from; px < to; px += 10) {
				int seed = (px * 73 + py * 151 + px * py) & 63;
				int colour = ARGB.color(40 + seed, seed % 2 == 0 ? 0xFFFFFF : 0x201008);
				int start = Math.min(px + seed % 7, to - 3);
				graphics.fill(start, py, Math.min(start + 5 + seed % 5, to), py + 2, colour);
			}
		}
	}
}
