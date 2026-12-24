package dev.malady.client.screen;

import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import dev.malady.climate.Climate;
import dev.malady.client.animation.Wound;
import dev.malady.client.minigame.Canvas;
import dev.malady.client.minigame.Minigame;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Injury;
import dev.malady.injury.Trauma;
import dev.malady.treatment.TreatResultPayload;
import dev.malady.treatment.TreatWork;
import dev.malady.treatment.Treating;
import dev.malady.treatment.Treatment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** The wound from near, and one's own hand at it. The game goes on around it; being attacked ends it. */
public final class TreatmentScreen extends Screen {
	private static final int WIDTH = Minigame.WIDTH + 16;
	private static final int HEIGHT = Minigame.HEIGHT + 52;
	private static final int RESULT_TICKS = 24;
	/** The server may take this long to say that the treatment began. */
	private static final int PATIENCE = 40;

	private final Player patient;
	private final BodyPart part;
	private final Treatment treatment;
	private final Minigame game;
	/** Whose hand works, and so the side it comes from. */
	private final boolean rightWorks;
	/** Whether the shoulder or hip is on the right, as the limb is seen from here. */
	private final boolean upperRight;
	private final boolean behind;
	private int ticks;
	private int doneAt = -1;
	private int hurtAt = -100;
	private boolean began;
	private double mouseX;
	private double mouseY;

	public TreatmentScreen(Player patient, Injury injury, Treatment treatment) {
		super(Component.translatable("malady.treat." + treatment.id()));
		this.patient = patient;
		this.part = injury.part();
		this.treatment = treatment;
		this.game = Minigame.of(treatment, injury);
		Player player = Minecraft.getInstance().player;
		boolean self = patient == player;
		rightWorks = Treating.rightWorks(player, self, part);
		if (self) { // one's own arm lies across the chest; a leg is drawn in from its side
			upperRight = part == BodyPart.RIGHT_ARM || part == BodyPart.RIGHT_LEG;
			behind = false;
			return;
		}
		var other = (AbstractClientPlayer) patient;
		Wound wound = Wound.find(other, part, player.getEyePosition(), 1);
		Vec3 way = patient.position().subtract(player.position());
		Vec3 right = new Vec3(-way.z, 0, way.x); // of the one who looks along the way
		boolean lies = Wound.lies(other);
		upperRight = wound != null && (lies ? wound.down().dot(right) < 0 : wound.place().subtract(patient.position()).dot(right) > 0);
		behind = wound != null && wound.behind() && !lies;
	}

	/** For the pictures, whose hands are steady. */
	public Minigame game() {
		return game;
	}

	/** Where a place of the game is on the screen. */
	public double[] onScreen(double x, double y) {
		return new double[] {canvasX() + (mirrored() ? Minigame.WIDTH - x : x), canvasY() + y};
	}

	/** What the hand does, for everyone to see. */
	public TreatWork work() {
		double right = (mouseX - canvasX() - Minigame.WIDTH / 2.0) / 30;
		double lower = (mouseY - canvasY() - (Minigame.TOP + Minigame.BOTTOM) / 2.0) / 25;
		float progress = doneAt >= 0 ? 1 : game.progress();
		if (part == BodyPart.HEAD || part == BodyPart.TORSO) {
			return new TreatWork((float) lower, (float) -right, game.held(), progress);
		}
		int side = upperRight ? -1 : 1;
		return new TreatWork((float) (side * right), (float) (side * lower), game.held(), progress);
	}

	private TreatWork told;

	private void tell() {
		TreatWork work = work();
		if (began && doneAt < 0 && ticks % 2 == 0 && !work.equals(told)) {
			told = work;
			ClientPlayNetworking.send(work);
		}
	}

	/** Where the camera looks from, in degrees around the wound, and how steeply down. Drag with the right button. */
	private float around;
	private float above = 18;

	public Player patient() {
		return patient;
	}

	public BodyPart part() {
		return part;
	}

	/** Turned by the player, positive to the side of the hand that rests, so that the working one is not in the way. */
	public float around() {
		return (rightWorks ? -1 : 1) * (patient == minecraft.player ? 32 : 118) + around;
	}

	public float above() {
		return above;
	}

	/** The middle of the free space beside the panel, -1 to 1 across the window. */
	public float free() {
		return left() / (float) width - 1;
	}

	/** The games are made for the right hand and a limb whose upper end is on the left. */
	private boolean mirrored() {
		return treatment == Treatment.SPLINT ? upperRight : !rightWorks;
	}

	private int left() {
		return Math.max(4, width - WIDTH - 6); // beside it one sees the same on the body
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

	/** How much the hands shake, 0 to 1: from pain, a hurt arm, tiredness and cold. */
	private float tremor() {
		var body = Bodies.get(minecraft.player);
		BodyPart hand = rightWorks ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM;
		float pain = Math.max(0, Trauma.pain(minecraft.player) - 25) / 75;
		float tired = Math.max(0, body.get(BodyStat.FATIGUE) - 70) / 30;
		return Mth.clamp(0.6f * pain + 0.5f * Trauma.injuries(minecraft.player).impairment(hand) + 0.4f * tired + 0.8f * Climate.chill(body), 0, 1);
	}

	private void moveHand(float partialTick) {
		float time = ticks + partialTick;
		float shake = 5 * tremor();
		double x = mouseX - canvasX() + shake * (0.6f * Mth.sin(time * 1.1f) + 0.4f * Mth.sin(time * 2.7f));
		double y = mouseY - canvasY() + shake * (0.6f * Mth.cos(time * 1.3f) + 0.4f * Mth.sin(time * 2.3f));
		if (doneAt < 0) {
			game.move(mirrored() ? Minigame.WIDTH - x : x, y);
		}
	}

	@Override
	public void tick() {
		ticks++;
		boolean active = Treating.active(minecraft.player) != null;
		began |= active;
		if (doneAt >= 0) {
			if (ticks - doneAt >= RESULT_TICKS && !active) {
				boolean more = !Trauma.injuries(patient).list().isEmpty();
				minecraft.setScreen(more ? new BodyScreen(patient, part) : null);
			} else if (ticks - doneAt > RESULT_TICKS + PATIENCE) {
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
		tell();
		if (game.takeOuch()) {
			hurtAt = ticks;
			minecraft.player.playSound(SoundEvents.SLIME_SQUISH_SMALL, 0.6f, 0.7f);
		}
		if (began && game.done()) {
			doneAt = ticks;
			ClientPlayNetworking.send(new TreatResultPayload(game.well()));
			minecraft.player.playSound(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 0.8f, 1.2f);
		}
	}

	@Override
	public void onClose() {
		if (doneAt < 0) {
			ClientPlayNetworking.send(new TreatResultPayload(-1));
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
		if (event.button() == 1) {
			around += (float) dx;
			above = Mth.clamp(above + (float) dy * 0.6f, -10, 75);
			return true;
		}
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
		float partialTick = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false); // the game only tells the time since the last frame
		moveHand(partialTick);
		graphics.drawString(font, title, left() + 8, top() + 8, Panel.TEXT);
		Component where = Component.translatable("malady.part." + part.getSerializedName());
		graphics.drawString(font, where, left() + WIDTH - 8 - font.width(where), top() + 8, Panel.FAINT);

		int x = canvasX();
		int y = canvasY();
		graphics.enableScissor(x, y, x + Minigame.WIDTH, y + Minigame.HEIGHT);
		graphics.pose().pushMatrix();
		graphics.pose().translate(x, y);
		table(graphics);
		limb(graphics, partialTick);
		if (doneAt < 0) {
			restingHand(graphics);
		}
		game.render(new Canvas(graphics, mirrored()), partialTick);
		if (doneAt < 0) {
			workingHand(graphics);
		}
		float flash = 1 - (ticks + partialTick - hurtAt) / 8;
		if (flash > 0) {
			graphics.fill(0, 0, Minigame.WIDTH, Minigame.HEIGHT, ARGB.color(Math.round(90 * flash), 0xC01010));
		}
		if (doneAt >= 0) {
			result(graphics);
		}
		graphics.pose().popMatrix();
		graphics.disableScissor();

		Component turn = Component.translatable("malady.game.view");
		if (left() > font.width(turn) + 8) {
			graphics.drawString(font, turn, (left() - font.width(turn)) / 2, 6, 0xB0FFFFFF);
		}
		int bar = Math.round(Minigame.WIDTH * game.progress());
		graphics.fill(x, y + Minigame.HEIGHT + 3, x + Minigame.WIDTH, y + Minigame.HEIGHT + 6, 0xFF101010);
		graphics.fill(x, y + Minigame.HEIGHT + 3, x + bar, y + Minigame.HEIGHT + 6, 0xFFD8D2C4);
		boolean shaking = tremor() > 0.15f && ticks / 60 % 3 == 2;
		Component hint = Component.translatable(shaking ? "malady.game.tremor" : "malady.game." + game.hint());
		int lineY = y + Minigame.HEIGHT + 9;
		for (var line : font.split(hint, Minigame.WIDTH)) {
			graphics.drawString(font, line, x + (Minigame.WIDTH - font.width(line)) / 2, lineY, shaking ? 0xFFE09060 : Panel.FAINT);
			lineY += 10;
		}
	}

	/** A cloth under the limb. */
	private static void table(GuiGraphics graphics) {
		graphics.fill(0, 0, Minigame.WIDTH, Minigame.HEIGHT, 0xFF2F3A3C);
		for (int px = 0; px < Minigame.WIDTH; px += 20) {
			graphics.fill(px, 0, px + 1, Minigame.HEIGHT, 0xFF38464A);
		}
		for (int py = 10; py < Minigame.HEIGHT; py += 20) {
			graphics.fill(0, py, Minigame.WIDTH, py + 1, 0xFF38464A);
		}
	}

	/** The patient's own skin across the canvas, the upper end on the left. */
	private void limb(GuiGraphics graphics, float partialTick) {
		float bend = game.bend(partialTick);
		if (Math.abs(bend) < 0.05f) {
			skin(graphics, 0, 8);
			return;
		}
		skin(graphics, 0, 4);
		graphics.pose().pushMatrix();
		graphics.pose().rotateAbout((float) Math.toRadians(upperRight ? -bend : bend), Minigame.WIDTH / 2f, (Minigame.TOP + Minigame.BOTTOM) / 2f);
		skin(graphics, 4, 8);
		graphics.pose().popMatrix();
	}

	/** Eight rows of a skin make the length of the canvas. */
	private void skin(GuiGraphics graphics, int from, int to) {
		SkinArt.Region front = behind ? SkinArt.back(part, SkinArt.slim(patient)) : SkinArt.front(part, SkinArt.slim(patient));
		boolean limb = part != BodyPart.HEAD && part != BodyPart.TORSO;
		ResourceLocation texture = SkinArt.texture(patient);
		int thick = Minigame.BOTTOM - Minigame.TOP;
		int step = Minigame.WIDTH / 8;
		int length = (to - from) * step;
		int x1 = limb && upperRight ? Minigame.WIDTH - to * step : from * step;
		if (limb) { // lies on its side
			graphics.pose().pushMatrix();
			if (upperRight) {
				graphics.pose().translate(x1 + length, Minigame.TOP);
				graphics.pose().rotate((float) (Math.PI / 2));
			} else {
				graphics.pose().translate(x1, Minigame.BOTTOM);
				graphics.pose().rotate((float) (-Math.PI / 2));
			}
			SkinArt.draw(graphics, texture, 0, 0, thick, length, new SkinArt.Region(front.u(), front.v() + 3 + from, front.width(), to - from));
			graphics.pose().popMatrix();
		} else {
			int row = part == BodyPart.HEAD ? 0 : 4;
			SkinArt.Region rows = new SkinArt.Region(front.u() + from, front.v() + row, to - from, 4);
			if (patient == minecraft.player) { // one's right is on the right, looking down or into a mirror
				SkinArt.drawMirrored(graphics, texture, x1, Minigame.TOP, length, thick, rows);
			} else {
				SkinArt.draw(graphics, texture, x1, Minigame.TOP, length, thick, rows);
			}
		}
		// Round: light from above
		int middle = (Minigame.TOP + Minigame.BOTTOM) / 2;
		graphics.fillGradient(x1, Minigame.TOP, x1 + length, Minigame.TOP + 14, 0x30FFFFFF, 0x00FFFFFF);
		graphics.fillGradient(x1, middle, x1 + length, Minigame.BOTTOM, 0x00000000, 0x90000000);
	}

	/** An arm of one's own, its fingertips at a place, coming from a direction in degrees; 0 is straight from below. */
	private void arm(GuiGraphics graphics, BodyPart arm, double x, double y, float angle) {
		boolean slim = SkinArt.slim(minecraft.player);
		SkinArt.Region front = SkinArt.front(arm, slim);
		SkinArt.Region sleeve = SkinArt.clothes(arm, slim);
		ResourceLocation texture = SkinArt.texture(minecraft.player);
		int wide = 11 * front.width();
		graphics.pose().pushMatrix();
		graphics.pose().translate((float) x, (float) y);
		graphics.pose().rotate((float) Math.toRadians(angle + 180)); // the hand is the lower end of the skin
		graphics.fill(-wide / 2 - 1, -133, wide / 2 + 1, 1, 0x60000000);
		SkinArt.draw(graphics, texture, -wide / 2, -132, wide, 132, front);
		SkinArt.draw(graphics, texture, -wide / 2, -132, wide, 132, sleeve);
		graphics.fillGradient(-wide / 2, -132, wide / 2, 0, 0x50000000, 0x00000000);
		graphics.pose().popMatrix();
	}

	/** Holds the limb still, unless it is the one that is treated. */
	private void restingHand(GuiGraphics graphics) {
		if (patient != minecraft.player || part != BodyPart.LEFT_ARM && part != BodyPart.RIGHT_ARM) {
			arm(graphics, rightWorks ? BodyPart.LEFT_ARM : BodyPart.RIGHT_ARM, rightWorks ? 12 : Minigame.WIDTH - 12, Minigame.BOTTOM - 14, rightWorks ? 24 : -24);
		}
	}

	private void workingHand(GuiGraphics graphics) {
		double[] grip = switch (treatment) {
			case STITCH -> new double[] {13, 14};
			case EXTRACT -> new double[] {27, 28};
			case BANDAGE, RAG, SPLINT -> new double[] {12, 5};
			default -> new double[] {6, 4};
		};
		double x = mouseX - canvasX() + (rightWorks ? grip[0] : -grip[0]);
		arm(graphics, rightWorks ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM, x, mouseY - canvasY() + grip[1], rightWorks ? -34 : 34);
	}

	private void result(GuiGraphics graphics) {
		float well = game.well();
		String word = well >= 0.8f ? "good" : well >= 0.45f ? "fair" : "poor";
		int colour = well >= 0.8f ? 0xFFA8E090 : well >= 0.45f ? 0xFFF0DC90 : 0xFFF09070;
		int y = Minigame.HEIGHT - 12;
		graphics.fill(0, y - 12, Minigame.WIDTH, y + 12, 0xC0101010);
		graphics.drawCenteredString(font, Component.translatable("malady.game.result." + word), Minigame.WIDTH / 2, y - 4, colour);
	}
}
