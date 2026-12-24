package dev.malady.client.screen;

import dev.malady.Malady;
import dev.malady.body.Bodies;
import dev.malady.body.Body;
import dev.malady.body.BodyStat;
import dev.malady.body.Vitals;
import dev.malady.client.climate.Settings;
import dev.malady.client.wear.WearClient;
import dev.malady.climate.Climate;
import dev.malady.climate.Surroundings;
import dev.malady.injury.Injuries;
import dev.malady.injury.Injury;
import dev.malady.injury.Trauma;
import dev.malady.needs.Condition;
import dev.malady.wear.SmartWatch;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.Util;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;

/** The smart watch, close up: pages about oneself, turned with the arrow keys, the wheel or a click. The game goes on meanwhile. */
public final class WatchScreen extends Screen {
	/** With the picture that leads to each. */
	public enum Page {
		HOME(""), NEEDS("thirsty"), FOOD("hungry"), VITALS("hurt"), INJURIES("bleeding"), CLIMATE("warm");

		private final String icon;

		Page(String icon) {
			this.icon = icon;
		}

		Component title() {
			return Component.translatable("malady.watch.page." + name().toLowerCase(Locale.ROOT));
		}
	}

	private static final int WIDTH = 128;
	private static final int HEIGHT = 156;
	private static final int EDGE = 9;
	private static final int TILE = 20;
	private static final int SLIDE_MILLIS = 220;
	private static final int TRACE = WIDTH - 46;
	private static final int TEXT = 0xFFE6ECEF;
	private static final int DIM = 0xFF87929A;
	private static final int GOOD = 0xFF4BE07C;
	private static final int WARN = 0xFFF2B33D;
	private static final int BAD = 0xFFF2453D;
	private static final int COOL = 0xFF7CC4F2;

	/** Where one was, for the next look at it. */
	private static Page last = Page.HOME;

	private Page page = last;
	private Page before = page;
	/** When the page was turned, and which way. */
	private long turnedAt;
	private int way = 1;
	private int left;
	private int top;
	/** The heart's trace as it was drawn, from left to right and over again. */
	private final float[] trace = new float[TRACE];
	private double drawn;
	private float phase;
	private long tracedAt = Util.getMillis();

	public WatchScreen() {
		super(Component.translatable("item.malady.smart_watch"));
	}

	@Override
	protected void init() {
		left = (width - WIDTH) / 2;
		top = (height - HEIGHT) / 2;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void tick() {
		if (SmartWatch.of(minecraft.player).isEmpty() || Trauma.collapsed(minecraft.player) || !minecraft.player.isAlive()) {
			onClose();
		}
	}

	private void turn(Page to, int way) {
		if (to == page || !SmartWatch.works(SmartWatch.of(minecraft.player))) {
			return;
		}
		before = page;
		page = last = to;
		this.way = way;
		turnedAt = Util.getMillis();
		minecraft.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.15f, 1.7f);
	}

	private void step(int way) {
		turn(Page.values()[Math.floorMod(page.ordinal() + way, Page.values().length)], way);
	}

	/** For the pictures. */
	public Page page() {
		return page;
	}

	// ------------------------------------------------------------------ drawing

	/** The strap and the case. */
	@Override
	public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		int x = left - EDGE;
		int right = left + WIDTH + EDGE;
		for (int[] strap : new int[][] {{0, top - EDGE}, {top + HEIGHT + EDGE, height}}) {
			graphics.fill(x + 14, strap[0], right - 14, strap[1], 0xFF2B313A);
			graphics.fill(x + 14, strap[0], x + 17, strap[1], 0xFF3A424D);
			graphics.fill(right - 17, strap[0], right - 14, strap[1], 0xFF1D2128);
			for (int y = strap[0] + (strap[0] == 0 ? strap[1] % 9 : 4); y < strap[1]; y += 9) {
				graphics.fill(x + 22, y, right - 22, y + 2, 0xFF23282F);
			}
		}
		graphics.fill(right, top + 40, right + 5, top + 64, 0xFF2C7F79); // the button
		graphics.fill(right, top + 40, right + 4, top + 62, 0xFF3FA7A0);
		rounded(graphics, x, top - EDGE, right, top + HEIGHT + EDGE, 6, 0xFF6E757E);
		rounded(graphics, x + 1, top - EDGE + 1, right - 2, top + HEIGHT + EDGE - 2, 6, 0xFFC4CAD2);
		rounded(graphics, x + 3, top - EDGE + 3, right - 3, top + HEIGHT + EDGE - 3, 5, 0xFF9AA2AC);
		rounded(graphics, left - 4, top - 4, left + WIDTH + 4, top + HEIGHT + 4, 4, 0xFF07090B);
		graphics.fill(left, top, left + WIDTH, top + HEIGHT, 0xFF0E1216);
	}

	/** With its corners cut in steps. */
	private static void rounded(GuiGraphics graphics, int x0, int y0, int x1, int y1, int corner, int colour) {
		for (int i = 0; i < corner; i++) {
			int in = corner - (int) Math.sqrt(corner * corner - (corner - i - 0.5) * (corner - i - 0.5));
			graphics.fill(x0 + in, y0 + i, x1 - in, y0 + i + 1, colour);
			graphics.fill(x0 + in, y1 - i - 1, x1 - in, y1 - i, colour);
		}
		graphics.fill(x0, y0 + corner, x1, y1 - corner, colour);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float sinceLast) {
		super.render(graphics, mouseX, mouseY, sinceLast);
		ItemStack watch = SmartWatch.of(minecraft.player);
		if (!SmartWatch.works(watch)) {
			battery(graphics, left + WIDTH / 2 - 16, top + 52, 32, 16, 0);
			List<net.minecraft.util.FormattedCharSequence> lines = font.split(Component.translatable("malady.watch.recharge"), WIDTH - 24);
			for (int i = 0; i < lines.size(); i++) {
				graphics.drawCenteredString(font, lines.get(i), left + WIDTH / 2, top + 80 + 10 * i, DIM);
			}
			return;
		}
		graphics.enableScissor(left, top + 14, left + WIDTH, top + HEIGHT - 14);
		beat(Vitals.of(minecraft.player).pulse());
		float rest = 1 - Mth.clamp((Util.getMillis() - turnedAt) / (float) SLIDE_MILLIS, 0, 1);
		float shift = WIDTH * rest * rest * rest;
		if (shift > 0) {
			slide(graphics, before, (shift - WIDTH) * way, mouseX, mouseY);
		}
		slide(graphics, page, shift * way, mouseX, mouseY);
		graphics.disableScissor();

		// What is on every page
		if (page != Page.HOME) {
			graphics.drawString(font, WearClient.time(minecraft.level), left + 5, top + 4, TEXT, false);
		}
		int percent = SmartWatch.percent(watch);
		String charge = percent + "%";
		graphics.drawString(font, charge, left + WIDTH - 22 - font.width(charge), top + 4, percent <= 10 ? BAD : DIM, false);
		battery(graphics, left + WIDTH - 19, top + 4, 14, 7, percent);
		for (Page each : Page.values()) {
			int x = dot(each);
			graphics.fill(x, top + HEIGHT - 8, x + 4, top + HEIGHT - 4, each == page ? TEXT : 0xFF3A444C);
		}
		arrow(graphics, "<", left + 6, mouseX, mouseY);
		arrow(graphics, ">", left + WIDTH - 11, mouseX, mouseY);
	}

	private int dot(Page of) {
		return left + WIDTH / 2 - Page.values().length * 4 + of.ordinal() * 8 + 2;
	}

	private void arrow(GuiGraphics graphics, String arrow, int x, int mouseX, int mouseY) {
		boolean over = in(mouseX, mouseY, x - 6, top + HEIGHT - 14, 18, 14);
		graphics.drawString(font, arrow, x, top + HEIGHT - 10, over ? TEXT : DIM, false);
	}

	private static boolean in(double px, double py, int x, int y, int width, int height) {
		return px >= x && px < x + width && py >= y && py < y + height;
	}

	private static void battery(GuiGraphics graphics, int x, int y, int width, int height, int percent) {
		int colour = percent <= 10 ? BAD : percent <= 30 ? WARN : GOOD;
		graphics.submitOutline(x, y, width, height, percent <= 10 ? BAD : DIM);
		graphics.fill(x + width, y + height / 4 + 1, x + width + Math.max(1, width / 14), y + height - height / 4 - 1, percent <= 10 ? BAD : DIM);
		graphics.fill(x + 2, y + 2, x + 2 + Math.round((width - 4) * percent / 100f), y + height - 2, colour);
	}

	/** Not in whole pixels, or it would jerk. */
	private void slide(GuiGraphics graphics, Page which, float shift, int mouseX, int mouseY) {
		graphics.pose().pushMatrix();
		graphics.pose().translate(shift, 0);
		page(graphics, which, mouseX, mouseY);
		graphics.pose().popMatrix();
	}

	private void page(GuiGraphics graphics, Page which, int mouseX, int mouseY) {
		int x = left;
		Player player = minecraft.player;
		Body body = Bodies.get(player);
		Injuries injuries = Trauma.injuries(player);
		if (which != Page.HOME) {
			graphics.drawCenteredString(font, which.title(), x + WIDTH / 2, top + 18, COOL);
		}
		switch (which) {
			case HOME -> home(graphics, x, player, mouseX, mouseY);
			case NEEDS -> {
				row(graphics, x, 0, "thirsty", "hydration", body.get(BodyStat.HYDRATION), Condition.THIRSTY.severity(body));
				row(graphics, x, 1, "hungry", "hunger", body.get(BodyStat.NUTRITION), Condition.HUNGRY.severity(body));
				row(graphics, x, 2, "tired", "energy", 100 - body.get(BodyStat.FATIGUE), Condition.TIRED.severity(body));
				row(graphics, x, 3, "winded", "stamina", body.get(BodyStat.STAMINA), Condition.WINDED.severity(body));
			}
			case FOOD -> {
				int protein = Condition.LOW_PROTEIN.severity(body);
				int vitamins = Condition.LOW_VITAMINS.severity(body);
				int carbohydrates = Condition.LOW_CARBOHYDRATES.severity(body);
				row(graphics, x, 0, "low_protein", "protein", body.get(BodyStat.PROTEIN), protein);
				row(graphics, x, 1, "low_vitamins", "vitamins", body.get(BodyStat.VITAMINS), vitamins);
				row(graphics, x, 2, "low_carbohydrates", "carbohydrates", body.get(BodyStat.CARBOHYDRATES), carbohydrates);
				boolean good = protein + vitamins + carbohydrates == 0;
				graphics.drawWordWrap(font, Component.translatable("malady.watch.diet." + (good ? "good" : "low")), x + 8, top + 112, WIDTH - 16, good ? GOOD : WARN, false);
			}
			case VITALS -> vitals(graphics, x, Vitals.of(player));
			case INJURIES -> injuries(graphics, x, injuries);
			case CLIMATE -> climate(graphics, x, body, Climate.around(player));
		}
	}

	private void home(GuiGraphics graphics, int x, Player player, int mouseX, int mouseY) {
		String time = WearClient.time(minecraft.level);
		graphics.pose().pushMatrix();
		graphics.pose().translate(x + WIDTH / 2f, top + 30);
		graphics.pose().scale(3.4f, 3.4f);
		graphics.drawString(font, time, -font.width(time) / 2, 0, TEXT, false);
		graphics.pose().popMatrix();
		graphics.drawCenteredString(font, Component.translatable("malady.watch.day", minecraft.level.getDayTime() / 24000 + 1), x + WIDTH / 2, top + 62, DIM);
		Vitals vitals = Vitals.of(player);
		String pulse = "♥ " + vitals.pulse();
		String heat = Settings.temperature(vitals.temperature(), 1);
		int wide = font.width(pulse) + 12 + font.width(heat);
		graphics.drawString(font, pulse, x + (WIDTH - wide) / 2, top + 82, state(vitals), false);
		graphics.drawString(font, heat, x + (WIDTH + wide) / 2 - font.width(heat), top + 82, core(vitals.temperature()), false);
		for (Page each : Page.values()) {
			if (each != Page.HOME) {
				int tile = x + tile(each) - left;
				boolean over = in(mouseX, mouseY, tile, top + 108, TILE, TILE);
				rounded(graphics, tile, top + 108, tile + TILE, top + 108 + TILE, 3, over ? 0xFF3C5561 : 0xFF222C33);
				icon(graphics, each.icon, tile + 3, top + 111, 14);
				if (over && Util.getMillis() - turnedAt >= SLIDE_MILLIS) {
					graphics.setTooltipForNextFrame(each.title(), mouseX, mouseY);
				}
			}
		}
	}

	private int tile(Page of) {
		return left + 6 + (of.ordinal() - 1) * 24;
	}

	private static void icon(GuiGraphics graphics, String icon, int x, int y, int size) {
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, Malady.id("condition/" + icon), x, y, size, size);
	}

	private static int colour(int severity) {
		return severity == 0 ? GOOD : severity == 1 ? WARN : BAD;
	}

	private static int state(Vitals vitals) {
		return colour(vitals.state().ordinal());
	}

	private static int core(float temperature) {
		return temperature < 33 || temperature > 40 ? BAD : temperature < 36 || temperature > 38 ? WARN : GOOD;
	}

	/** A picture, a name, a number and a bar. */
	private void row(GuiGraphics graphics, int x, int row, String icon, String name, float percent, int severity) {
		int y = top + 33 + row * 26;
		icon(graphics, icon, x + 6, y + 1, 16);
		graphics.drawString(font, Component.translatable("malady.watch." + name), x + 27, y, TEXT, false);
		String number = Math.round(percent) + "%";
		graphics.drawString(font, number, x + WIDTH - 7 - font.width(number), y, colour(severity), false);
		bar(graphics, x + 27, y + 11, WIDTH - 34, percent, severity);
	}

	private static void bar(GuiGraphics graphics, int x, int y, int width, float percent, int severity) {
		graphics.fill(x, y, x + width, y + 5, 0xFF252E35);
		int full = Math.round(width * Mth.clamp(percent, 0, 100) / 100);
		graphics.fill(x, y, x + full, y + 5, colour(severity));
		graphics.fill(x, y, x + full, y + 1, 0x50FFFFFF);
	}

	/** A name and what it is, in a line. */
	private void line(GuiGraphics graphics, int x, int y, String name, String value, int colour) {
		graphics.drawString(font, Component.translatable("malady.watch." + name), x + 8, top + y, DIM, false);
		graphics.drawString(font, value, x + WIDTH - 8 - font.width(value), top + y, colour, false);
	}

	private void vitals(GuiGraphics graphics, int x, Vitals vitals) {
		int colour = state(vitals);
		int from = x + 6;
		graphics.fill(from, top + 32, from + TRACE, top + 60, 0xFF111C18);
		int head = (int) (drawn % TRACE);
		for (int i = 0; i < TRACE; i++) {
			int ahead = Math.floorMod(i - head, TRACE);
			if (ahead > 0 && ahead < 7) {
				continue; // wiped, for the next beats
			}
			float before = trace[i == 0 || ahead == 7 ? i : i - 1];
			graphics.fill(from + i, top + 48 - Math.round(Math.max(trace[i], before)), from + i + 1, top + 49 - Math.round(Math.min(trace[i], before)), ahead == 0 ? TEXT : colour);
		}
		String pulse = String.valueOf(vitals.pulse());
		graphics.pose().pushMatrix();
		graphics.pose().translate(x + WIDTH - 6 - 1.7f * font.width(pulse), top + 36);
		graphics.pose().scale(1.7f, 1.7f);
		graphics.drawString(font, pulse, 0, 0, colour, false);
		graphics.pose().popMatrix();
		line(graphics, x, 68, "oxygen", vitals.oxygen() + "%", colour(vitals.oxygen() < 88 ? 2 : vitals.oxygen() < 94 ? 1 : 0));
		line(graphics, x, 80, "body", Settings.temperature(vitals.temperature(), 1), core(vitals.temperature()));
		int blood = vitals.blood() < 55 ? 2 : vitals.blood() < 80 ? 1 : 0;
		line(graphics, x, 94, "blood", Math.round(vitals.blood()) + "%", colour(blood));
		bar(graphics, x + 8, top + 104, WIDTH - 16, vitals.blood(), blood);
		int vitality = vitals.vitality() < 25 ? 2 : vitals.vitality() < 60 ? 1 : 0;
		line(graphics, x, 115, "vitality", Math.round(vitals.vitality()) + "%", colour(vitality));
		bar(graphics, x + 8, top + 125, WIDTH - 16, vitals.vitality(), vitality);
	}

	/** Draws the trace on: 40 pixels a second, whatever the frame rate. */
	private void beat(int pulse) {
		long now = Util.getMillis();
		double next = drawn + Math.min(500, now - tracedAt) * 0.04;
		tracedAt = now;
		for (long column = (long) drawn + 1; column <= (long) next; column++) {
			phase = (phase + pulse / 60f / 40) % 1;
			trace[(int) (column % TRACE)] = trace(phase);
		}
		drawn = next;
	}

	/** Height of a heart's trace at a part of its beat. */
	private static float trace(float phase) {
		return phase < 0.1f ? 2 * Mth.sin(phase * 10 * Mth.PI) : phase > 0.17f && phase < 0.2f ? -3 : phase >= 0.2f && phase < 0.25f ? 13 : phase >= 0.25f && phase < 0.29f ? -6
				: phase > 0.42f && phase < 0.58f ? 3.5f * Mth.sin((phase - 0.42f) / 0.16f * Mth.PI) : 0;
	}

	private void injuries(GuiGraphics graphics, int x, Injuries injuries) {
		List<Injury> list = injuries.list();
		if (list.isEmpty()) {
			graphics.drawCenteredString(font, Component.translatable("malady.watch.no_injuries"), x + WIDTH / 2, top + 70, GOOD);
			return;
		}
		int most = list.size() > 4 ? 3 : 4;
		for (int i = 0; i < Math.min(most, list.size()); i++) {
			Injury injury = list.get(i);
			int y = top + 32 + 24 * i;
			boolean bad = injury.infected() || injury.flow() > 5;
			graphics.fill(x + 7, y, x + 9, y + 20, bad ? BAD : WARN);
			graphics.drawString(font, Component.translatable("malady.injury." + injury.type().getSerializedName()), x + 13, y + 1, TEXT, false);
			Component part = Component.translatable("malady.part." + injury.part().getSerializedName());
			graphics.drawString(font, part, x + 13, y + 11, DIM, false);
			String word = injury.infected() ? "infected" : injury.flow() > 0.05f ? "bleeding" : injury.care().dirty() ? "dirty" : null;
			if (word != null) {
				Component state = Component.translatable("malady.state." + word);
				graphics.drawString(font, state, x + WIDTH - 6 - font.width(state), y + 11, bad ? BAD : WARN, false);
			}
		}
		if (list.size() > most) {
			graphics.drawCenteredString(font, Component.translatable("malady.watch.more", list.size() - most), x + WIDTH / 2, top + 110, DIM);
		}
	}

	private void climate(GuiGraphics graphics, int x, Body body, Surroundings around) {
		String air = Settings.temperature(around.air(), 0);
		graphics.pose().pushMatrix();
		graphics.pose().translate(x + WIDTH / 2f, top + 34);
		graphics.pose().scale(2.4f, 2.4f);
		graphics.drawString(font, air, -font.width(air) / 2, 0, TEXT, false);
		graphics.pose().popMatrix();
		graphics.drawCenteredString(font, Component.translatable("malady.watch.shelter." + around.shelter()), x + WIDTH / 2, top + 58, DIM);
		float comfort = around.comfort();
		line(graphics, x, 78, "feels", Settings.temperature(around.feels(), 0), Math.abs(comfort) < 0.2f ? GOOD : comfort < 0 ? COOL : WARN);
		line(graphics, x, 91, "wind", Settings.wind(around.wind()), TEXT);
		line(graphics, x, 104, "wetness", Math.round(body.get(BodyStat.WETNESS)) + "%", colour(Condition.WET.severity(body)));
		line(graphics, x, 117, "body", Settings.temperature(body.get(BodyStat.TEMPERATURE), 1), core(body.get(BodyStat.TEMPERATURE)));
	}

	// ------------------------------------------------------------------ hands

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (WearClient.isKey(event)) {
			onClose();
			return true;
		}
		switch (event.key()) {
			case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_D, GLFW.GLFW_KEY_DOWN -> step(1);
			case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_A, GLFW.GLFW_KEY_UP -> step(-1);
			case GLFW.GLFW_KEY_HOME, GLFW.GLFW_KEY_BACKSPACE -> turn(Page.HOME, -1);
			default -> {
				int number = event.key() - GLFW.GLFW_KEY_1;
				if (number < 0 || number >= Page.values().length) {
					return super.keyPressed(event);
				}
				turn(Page.values()[number], number > page.ordinal() ? 1 : -1);
			}
		}
		return true;
	}

	@Override
	public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
		if (vertical != 0) {
			step(vertical < 0 ? 1 : -1);
		}
		return true;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
		double x = event.x();
		double y = event.y();
		if (in(x, y, left + WIDTH + EDGE - 2, top + 38, 9, 28)) { // the button on its side
			if (page == Page.HOME) {
				onClose();
			} else {
				turn(Page.HOME, -1);
			}
			return true;
		}
		if (in(x, y, left, top + HEIGHT - 14, 18, 14) || in(x, y, left + WIDTH - 17, top + HEIGHT - 14, 18, 14)) {
			step(x < left + 20 ? -1 : 1);
			return true;
		}
		for (Page each : Page.values()) {
			boolean tile = page == Page.HOME && each != Page.HOME && in(x, y, tile(each), top + 108, TILE, TILE);
			if (tile || in(x, y, dot(each) - 2, top + HEIGHT - 12, 8, 12)) {
				turn(each, each.ordinal() > page.ordinal() ? 1 : -1);
				return true;
			}
		}
		if (page == Page.CLIMATE && in(x, y, left, top + 14, WIDTH, HEIGHT - 28)) {
			Settings.setFahrenheit(!Settings.fahrenheit());
			minecraft.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.15f, 1.4f);
			return true;
		}
		return super.mouseClicked(event, twice);
	}
}
