package dev.malady.client.screen;

import dev.malady.Malady;
import dev.malady.body.Bodies;
import dev.malady.body.Body;
import dev.malady.body.BodyStat;
import dev.malady.client.TreatingClient;
import dev.malady.client.hud.Icon;
import dev.malady.client.climate.Settings;
import dev.malady.client.dressing.WoundLook;
import dev.malady.climate.Climate;
import dev.malady.climate.Surroundings;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Care;
import dev.malady.injury.Dressing;
import dev.malady.injury.Injuries;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Surgery;
import dev.malady.injury.Trauma;
import dev.malady.needs.Condition;
import dev.malady.treatment.Advice;
import dev.malady.treatment.Operating;
import dev.malady.treatment.Pulse;
import dev.malady.treatment.Treating;
import dev.malady.treatment.Treatment;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Shows a body, one's own or another player's: choose a part, see its wounds, and treat them. The game goes on meanwhile. */
public final class BodyScreen extends Screen {
	private static final int WIDTH = 304;
	/** Of the part above the line about the weather. */
	private static final int BODY = 208;
	private static final int HEIGHT = BODY + 18;
	private static final int FIGURE_X = 14;
	private static final int FIGURE_Y = 32;
	/** Size of a skin's pixel in the figure. */
	private static final int SCALE = 5;
	private static final int LIST_X = 116;
	private static final int LIST_Y = 54;
	private static final int ROW = 47;
	private static final int ROWS = 3;
	private static final int GOLD = 0xFFF2D27A;
	private static final String[] HEART = {".##...##.", "####.####", "#########", "#########", ".#######.", "..#####..", "...###...", "....#...."};

	/** The figure faces us, so its right is on our left: x and y in pixels of the skin. */
	private static final int[][] FIGURE = {{4, 0}, {4, 8}, {0, 8}, {12, 8}, {4, 20}, {8, 20}};

	/** What to do first, if one has what it takes. */
	private static final Treatment[] ORDER = {Treatment.EXTRACT, Treatment.DISINFECT, Treatment.RINSE, Treatment.POULTICE, Treatment.WARM, Treatment.SALVE, Treatment.HERB_SALVE, Treatment.STITCH, Treatment.SPLINT,
			Treatment.BANDAGE, Treatment.RAG, Treatment.PULL_OUT};

	private record Row(int index, Injury injury) {
	}

	private record Box(int x, int y, int width, int height) {
		boolean has(double px, double py) {
			return px >= x && px < x + width && py >= y && py < y + height;
		}
	}

	private final Player patient;
	private BodyPart part;
	private int scroll;
	private int left;
	private int top;
	private int ticks;

	public BodyScreen(Player patient) {
		this(patient, worst(Trauma.injuries(patient)));
	}

	public BodyScreen(Player patient, BodyPart part) {
		super(Component.translatable("malady.body.title", patient.getDisplayName()));
		this.patient = patient;
		this.part = part;
	}

	private static BodyPart worst(Injuries injuries) {
		BodyPart worst = BodyPart.TORSO;
		for (BodyPart part : BodyPart.values()) {
			if (badness(injuries, part) > badness(injuries, worst)) {
				worst = part;
			}
		}
		return worst;
	}

	/** 0 to 1. Bleeding and infection weigh more than what only needs time. */
	private static float badness(Injuries injuries, BodyPart part) {
		float sum = 0;
		for (Injury injury : injuries.list()) {
			if (injury.part() == part) {
				sum += injury.severity() / 150 + injury.flow() / 15 + injury.care().infection() / 100 + (injury.care().lodged() ? 0.3f : 0);
			}
		}
		return Mth.clamp(sum, 0, 1);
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
		ticks++;
		if (patient.isRemoved() || !patient.isAlive() || !Treating.reaches(minecraft.player, patient) || Trauma.collapsed(minecraft.player)) {
			onClose();
		}
	}

	private List<Row> rows() {
		List<Row> rows = new ArrayList<>();
		List<Injury> all = Trauma.injuries(patient).list();
		for (int i = 0; i < all.size(); i++) {
			if (all.get(i).part() == part) {
				rows.add(new Row(i, all.get(i)));
			}
		}
		scroll = Mth.clamp(scroll, 0, Math.max(0, rows.size() - ROWS));
		return rows;
	}

	private static List<Treatment> treatments(Injury injury) {
		List<Treatment> list = new ArrayList<>();
		for (Treatment treatment : Treatment.values()) {
			if (treatment.applies(injury)) {
				list.add(treatment);
			}
		}
		return list;
	}

	/** The best thing to do now with what one has, or null. */
	private Treatment next(Injury injury) {
		if (injury.type().organ() != null) {
			return Advice.inside(injury, treatment -> Treating.has(minecraft.player, treatment) && Operating.obstacle(minecraft.player, patient, treatment) == null);
		}
		if (injury.care().dressed()) {
			boolean change = injury.care().dirty() || injury.infected() || injury.leftInside() || Treatment.STITCH.applies(injury.withCare(Care.NONE)) && !injury.care().closed() && injury.flow() > 2;
			return change ? Treatment.UNDRESS : Treatment.SPLINT.applies(injury) && Treating.has(minecraft.player, Treatment.SPLINT) ? Treatment.SPLINT : null;
		}
		for (Treatment treatment : ORDER) {
			boolean worthIt = injury.type().closing() != InjuryType.Closing.NONE || injury.care().lodged() || injury.leftInside() || injury.infected() || injury.flow() > 0.5f;
			if (worthIt && treatment.applies(injury) && Treating.has(minecraft.player, treatment)) {
				return treatment;
			}
		}
		return null;
	}

	private Box box(BodyPart of) {
		SkinArt.Region front = SkinArt.front(of, SkinArt.slim(patient));
		int[] at = FIGURE[of.ordinal()];
		int shift = of == BodyPart.RIGHT_ARM ? 4 - front.width() : 0; // slim arms touch the body too
		return new Box(left + FIGURE_X + (at[0] + shift) * SCALE, top + FIGURE_Y + at[1] * SCALE, front.width() * SCALE, front.height() * SCALE);
	}

	private BodyPart partAt(double x, double y) {
		for (BodyPart each : BodyPart.values()) {
			if (box(each).has(x, y)) {
				return each;
			}
		}
		return null;
	}

	private Box button(int row, int i) {
		return new Box(left + LIST_X + 7 + i * 21, top + LIST_Y + row * ROW + 24, 18, 18);
	}

	/** Below the figure: to feel the pulse. */
	private Box pulse() {
		return new Box(left + 10, top + BODY - 27, 17, 17);
	}

	/** Its middle, for the pictures. */
	public int[] findPulse() {
		return new int[] {pulse().x + 8, pulse().y + 8};
	}

	/** A heart, that beats as fast as was felt. */
	private void renderPulse(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		Box box = pulse();
		Pulse felt = TreatingClient.felt(patient);
		boolean over = box.has(mouseX, mouseY);
		graphics.fill(box.x - 1, box.y - 1, box.x + box.width + 1, box.y + box.height + 1, over ? 0xFFD8D2C4 : 0xFF141210);
		graphics.fill(box.x, box.y, box.x + box.width, box.y + box.height, over ? 0xFF7A7368 : 0xFF4E4942);
		float phase = felt == null || felt.beats() == 0 ? 1 : (ticks + partialTick) * felt.beats() / 1200 % 1;
		int colour = ARGB.lerp((float) Math.exp(-5 * phase), 0xFFB03028, 0xFFFF7060);
		for (int row = 0; row < HEART.length; row++) {
			for (int column = 0; column < HEART[row].length(); column++) {
				if (HEART[row].charAt(column) == '#') {
					graphics.fill(box.x + 4 + column, box.y + 5 + row, box.x + 5 + column, box.y + 6 + row, colour);
				}
			}
		}
		if (felt != null && felt.beats() > 0) {
			graphics.drawString(font, "~" + felt.beats(), box.x + box.width + 4, box.y + 5, felt.reads() == Pulse.Reads.CALM ? 0xFFA8C890 : 0xFFF0B060);
		}
		if (over) {
			List<Component> lines = new ArrayList<>();
			lines.add(Component.translatable("malady.treat.pulse"));
			lines.add(Component.translatable("malady.treat.pulse.hint").withColor(0xB0AAA0));
			if (felt != null) {
				lines.add(felt.text().copy().withColor(GOLD & 0xFFFFFF));
			}
			graphics.setComponentTooltipForNextFrame(font, lines, mouseX, mouseY);
		}
	}

	/** Where the button of a treatment is, for the pictures: its middle, or null if it is not there. */
	public int[] find(BodyPart of, Treatment treatment) {
		part = of;
		scroll = 0;
		List<Row> rows = rows();
		for (int row = 0; row < Math.min(ROWS, rows.size()); row++) {
			int i = treatments(rows.get(row).injury).indexOf(treatment);
			if (i >= 0) {
				Box button = button(row, i);
				return new int[] {button.x + 9, button.y + 9};
			}
		}
		return null;
	}

	@Override
	public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		Panel.draw(graphics, left, top, WIDTH, HEIGHT);
		Panel.inset(graphics, left + 8, top + 26, 92, BODY - 34, 0xFF1F2628);
		for (int line = 10; line < BODY - 34; line += 12) {
			graphics.fill(left + 8, top + 26 + line, left + 100, top + 27 + line, 0xFF263032);
		}
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float sinceLast) {
		super.render(graphics, mouseX, mouseY, sinceLast);
		float partialTick = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false); // the game only tells the time since the last frame
		Injuries injuries = Trauma.injuries(patient);
		Body body = Bodies.get(patient);
		graphics.drawString(font, title, left + 8, top + 6, Panel.TEXT);
		String state = state(body, injuries);
		Component stateName = Component.translatable("malady.body.state." + state);
		int stateColour = switch (state) {
			case "critical" -> ticks / 8 % 2 == 0 ? 0xFFFF6050 : 0xFFC04038;
			case "care" -> 0xFFF0B060;
			case "stable" -> 0xFFD8D890;
			default -> 0xFFA0D890;
		};
		graphics.drawString(font, stateName, left + WIDTH - 8 - font.width(stateName), top + 6, stateColour);

		renderFigure(graphics, injuries, mouseX, mouseY, partialTick);
		renderPulse(graphics, mouseX, mouseY, partialTick);
		renderConditions(graphics, injuries, mouseX, mouseY);
		renderClimate(graphics, body, mouseX, mouseY);

		List<Row> rows = rows();
		graphics.drawString(font, name(part), left + LIST_X, top + LIST_Y - 11, Panel.TEXT);
		if (rows.isEmpty()) {
			graphics.drawString(font, Component.translatable("malady.body.healthy"), left + LIST_X, top + LIST_Y + 6, Panel.FAINT);
		}
		if (rows.size() > ROWS) {
			Component more = Component.literal((scroll + 1) + "-" + (scroll + ROWS) + " / " + rows.size());
			graphics.drawString(font, more, left + WIDTH - 10 - font.width(more), top + LIST_Y - 11, Panel.FAINT);
			int length = ROWS * ROW - 4;
			int bar = length * ROWS / rows.size();
			int from = top + LIST_Y + (length - bar) * scroll / (rows.size() - ROWS);
			graphics.fill(left + WIDTH - 5, from, left + WIDTH - 3, from + bar, 0xFF8C857A);
		}
		for (int row = 0; row < Math.min(ROWS, rows.size()); row++) {
			renderRow(graphics, row, rows.get(row + scroll).injury, mouseX, mouseY);
		}
		if (rows.size() < ROWS && TreatingClient.justFelt(patient)) {
			graphics.drawWordWrap(font, TreatingClient.felt(patient).text(), left + LIST_X, top + BODY - 26, WIDTH - LIST_X - 8, GOLD);
		} else if (!rows.isEmpty() && rows.size() < ROWS) {
			graphics.drawWordWrap(font, Component.translatable("malady.body.hint"), left + LIST_X, top + BODY - 26, WIDTH - LIST_X - 8, 0xFF7C766C);
		}
	}

	private static String state(Body body, Injuries injuries) {
		if (injuries.bleeding() > 12 || injuries.infection() >= 70 || Condition.BLOOD_LOSS.severity(body) == 3 || Condition.HURT.severity(body) == 3
				|| Condition.COLD.severity(body) == 3 || Condition.HOT.severity(body, injuries) == 3) {
			return "critical";
		}
		for (Injury injury : injuries.list()) {
			if (injury.flow() > 1 || injury.care().opened() || injury.infected() || injury.care().lodged() || injury.care().dirty() || injury.leftInside() || injury.type().bone() && Treatment.SPLINT.applies(injury)) {
				return "care";
			}
		}
		if (Condition.COLD.severity(body) == 2 || Condition.HOT.severity(body, injuries) == 2) {
			return "care";
		}
		return injuries.list().isEmpty() ? "fine" : "stable";
	}

	/** The player's own skin with its dressings, redder where it is worse, and small signs beside it. */
	private void renderFigure(GuiGraphics graphics, Injuries injuries, int mouseX, int mouseY, float partialTick) {
		BodyPart hovered = partAt(mouseX, mouseY);
		WoundLook look = WoundLook.of(patient, partialTick);
		ResourceLocation skin = SkinArt.texture(patient);
		boolean slim = SkinArt.slim(patient);
		for (BodyPart each : BodyPart.values()) {
			Box box = box(each);
			SkinArt.Region front = SkinArt.front(each, slim);
			SkinArt.draw(graphics, skin, box.x, box.y, box.width, box.height, front);
			SkinArt.draw(graphics, skin, box.x, box.y, box.width, box.height, SkinArt.clothes(each, slim));
			float bad = badness(injuries, each);
			if (bad > 0) {
				float beat = 0.85f + 0.15f * Mth.sin(ticks * 0.2f);
				graphics.fill(box.x, box.y, box.x + box.width, box.y + box.height, ARGB.color(Math.round((20 + 95 * bad) * beat), 0xD01010));
			}
			for (WoundLook.Layer layer : look.layers()) {
				if (layer.part() == each) {
					SkinArt.draw(graphics, layer.texture(), box.x, box.y, box.width, box.height, front);
				}
			}
			graphics.submitOutline(box.x, box.y, box.width, box.height, 0x50000000);
		}
		for (BodyPart each : BodyPart.values()) {
			if (each == part || each == hovered) {
				Box box = box(each);
				graphics.submitOutline(box.x - 1, box.y - 1, box.width + 2, box.height + 2, each == part ? 0xFFFFFFFF : 0xFFB8B2A6);
			}
			signs(graphics, injuries, each);
		}
		if (hovered != null && hovered != part) {
			graphics.setTooltipForNextFrame(name(hovered), mouseX, mouseY);
		}
	}

	private void signs(GuiGraphics graphics, Injuries injuries, BodyPart of) {
		boolean bleeds = false;
		boolean infected = false;
		boolean broken = false;
		boolean frozen = false;
		boolean inside = false;
		for (Injury injury : injuries.list()) {
			if (injury.part() == of) {
				bleeds |= !injury.type().hidden() && injury.flow() > 0.05f;
				inside |= injury.type().hidden();
				infected |= injury.known() && injury.infected();
				broken |= injury.type().bone();
				frozen |= injury.type().closing() == InjuryType.Closing.WARMTH && !injury.care().closed();
			}
		}
		Box box = box(of);
		int y = box.y + 1;
		for (String sign : new String[] {bleeds ? "bleeding" : null, inside ? "hurt_inside" : null, infected ? "infected" : null, broken ? "broken_bone" : null, frozen ? "cold" : null}) {
			if (sign != null) {
				graphics.blitSprite(RenderPipelines.GUI_TEXTURED, Malady.id("condition/" + sign), box.x + (box.width - 12) / 2, y, 12, 12);
				y += 12;
			}
		}
	}

	/** Everything that is wrong with the body as a whole, as in the corner of the eye. */
	private void renderConditions(GuiGraphics graphics, Injuries injuries, int mouseX, int mouseY) {
		int x = left + LIST_X;
		int y = top + 24;
		for (Icon icon : Icon.of(patient)) {
			if (x > left + WIDTH - 22) {
				break;
			}
			graphics.fill(x, y, x + 16, y + 16, 0xFF101010);
			graphics.fill(x + 1, y + 1, x + 15, y + 15, ARGB.lerp(icon.intensity(), 0xFF807C78, 0xFFD01010));
			graphics.blitSprite(RenderPipelines.GUI_TEXTURED, icon.sprite(), x + 1, y + 1, 14, 14);
			if (new Box(x, y, 16, 16).has(mouseX, mouseY)) {
				List<Component> tooltip = new ArrayList<>();
				tooltip.add(icon.name());
				if (icon.id().equals(Malady.id(Condition.BLEEDING.id()))) {
					tooltip.add(Component.translatable("malady.body.bleeding", String.format(Locale.ROOT, "%.1f", injuries.bleeding())).withColor(0xE06050));
				}
				graphics.setComponentTooltipForNextFrame(font, tooltip, mouseX, mouseY);
			}
			x += 18;
		}
	}

	private Box climate() {
		return new Box(left + 8, top + BODY - 5, WIDTH - 16, 16);
	}

	/** The temperature of the body and of the air. */
	private void renderClimate(GuiGraphics graphics, Body body, int mouseX, int mouseY) {
		Box box = climate();
		Surroundings around = Climate.around(patient);
		boolean over = box.has(mouseX, mouseY);
		Panel.inset(graphics, box.x, box.y, box.width, box.height, over ? 0xFF3A3632 : 0xFF2B2825);
		float core = body.get(BodyStat.TEMPERATURE);
		float off = core < 37 ? Mth.clamp((37 - core) / 4, 0, 1) : Mth.clamp((core - 37.2f) / 3, 0, 1);
		int x = box.x + 6;
		x = entry(graphics, x, Component.translatable("malady.climate.body", Settings.temperature(core, 1)), ARGB.lerp(off, 0xFFA8C890, core < 37 ? 0xFF80B0FF : 0xFFFF7050));
		x = entry(graphics, x, Component.translatable("malady.climate.air", Settings.temperature(around.air(), 0)), 0xFFD8D2C4);
		float comfort = around.comfort();
		int feeling = ARGB.lerp(Mth.clamp(Math.abs(comfort) * 1.6f, 0, 1), 0xFFD8D2C4, comfort < 0 ? 0xFF70A8FF : 0xFFFF8048);
		entry(graphics, x, Component.translatable("malady.climate.feels", Settings.temperature(around.feels(), 0)), feeling);
		if (!around.shelter().equals("outside")) {
			graphics.blitSprite(RenderPipelines.GUI_TEXTURED, Malady.id("condition/" + around.shelter()), box.x + box.width - 17, box.y, 16, 16);
		}
		if (over) {
			List<Component> lines = new ArrayList<>();
			lines.add(Component.translatable("malady.climate.shelter." + around.shelter(), around.room()));
			lines.add(Component.translatable("malady.climate.comfort." + (comfort == 0 ? "fine" : comfort < -0.2f ? "cold" : comfort < 0 ? "cool" : comfort > 0.2f ? "hot" : "warm")).withColor(feeling & 0xFFFFFF));
			lines.add(Component.translatable("malady.climate.wind", Settings.wind(around.wind())));
			lines.add(Component.translatable("malady.climate.wet", Math.round(body.get(BodyStat.WETNESS))));
			lines.add(Component.translatable("malady.climate.unit").withColor(0x9A948A));
			graphics.setComponentTooltipForNextFrame(font, lines, mouseX, box.y - 44); // above the line
		}
	}

	private int entry(GuiGraphics graphics, int x, Component text, int colour) {
		graphics.drawString(font, text, x, climate().y + 4, colour);
		return x + font.width(text) + 14;
	}

	/** Where the line about the weather is, for the pictures. */
	public int[] findClimate() {
		return new int[] {climate().x + 40, climate().y + 8};
	}

	private void renderRow(GuiGraphics graphics, int row, Injury injury, int mouseX, int mouseY) {
		int x = left + LIST_X;
		int y = top + LIST_Y + row * ROW;
		int right = left + WIDTH - 8;
		int colour = ARGB.lerp(injury.known() ? injury.severity() / 100 : 0.6f, 0xFF807C78, 0xFFD01010);
		Panel.inset(graphics, x, y, right - x, ROW - 4, 0xFF2B2825);
		graphics.fill(x, y, x + 3, y + ROW - 4, colour);
		String size = injury.severity() < 30 ? "minor" : injury.severity() < 60 ? "serious" : "severe";
		graphics.drawString(font, injury.known() ? Component.translatable("malady.body.wound." + size, injury.type().title()) : injury.title(), x + 7, y + 3, Panel.TEXT);
		// How much there is still to heal
		if (injury.known()) {
			graphics.fill(right - 36, y + 5, right - 4, y + 9, 0xFF141210);
			graphics.fill(right - 35, y + 6, right - 35 + Math.max(1, Math.round(30 * injury.severity() / 100)), y + 8, colour);
		}
		renderWords(graphics, injury, x + 7, y + 13, right - 4);

		List<Treatment> treatments = treatments(injury);
		Treatment next = next(injury);
		for (int i = 0; i < treatments.size(); i++) {
			Treatment treatment = treatments.get(i);
			Box box = button(row, i);
			var obstacle = Operating.obstacle(minecraft.player, patient, treatment);
			boolean has = Treating.has(minecraft.player, treatment);
			boolean can = has && obstacle == null;
			boolean over = box.has(mouseX, mouseY);
			int border = treatment == next ? ARGB.lerp(0.5f + 0.5f * Mth.sin(ticks * 0.25f), 0xFF9A8450, GOLD) : over && can ? 0xFFD8D2C4 : 0xFF141210;
			graphics.fill(box.x - 1, box.y - 1, box.x + 19, box.y + 19, border);
			graphics.fill(box.x, box.y, box.x + 18, box.y + 18, !can ? 0xFF24211E : over ? 0xFF7A7368 : 0xFF4E4942);
			if (treatment == Treatment.WARM || treatment == Treatment.PRESS) {
				graphics.blitSprite(RenderPipelines.GUI_TEXTURED, Malady.id(treatment == Treatment.WARM ? "condition/warm" : "condition/hurt_inside"), box.x + 1, box.y + 1, 16, 16);
			} else if (treatment.item() == null) {
				graphics.drawCenteredString(font, treatment == Treatment.UNDRESS || treatment == Treatment.LOOSEN ? "×" : "↑", box.x + 9, box.y + 5, Panel.TEXT);
			} else {
				graphics.renderItem(new ItemStack(treatment.item()), box.x + 1, box.y + 1);
				int count = minecraft.player.getInventory().countItem(treatment.item());
				if (count > 1) {
					graphics.renderItemDecorations(font, new ItemStack(treatment.item(), count), box.x + 1, box.y + 1, String.valueOf(count));
				}
			}
			if (!can) {
				graphics.fill(box.x, box.y, box.x + 18, box.y + 18, 0xB024211E);
			}
			if (over) {
				tooltip(graphics, treatment, has, obstacle, treatment == next, mouseX, mouseY);
			}
		}
	}

	private void tooltip(GuiGraphics graphics, Treatment treatment, boolean has, Operating.Obstacle obstacle, boolean next, int mouseX, int mouseY) {
		List<Component> lines = new ArrayList<>();
		lines.add(Component.translatable("malady.treat." + treatment.id()));
		lines.add(Component.translatable("malady.treat." + treatment.id() + ".hint").withColor(0xB0AAA0));
		if (next) {
			lines.add(Component.translatable("malady.body.next").withColor(GOLD & 0xFFFFFF));
		}
		if (!has) {
			lines.add(Component.translatable("malady.treat.needs", treatment.item().getName()).withColor(0xFF7060));
		}
		if (obstacle != null) {
			lines.add(obstacle.text().copy().withColor(0xFF7060));
		}
		graphics.setComponentTooltipForNextFrame(font, lines, mouseX, mouseY);
	}

	/** What can be seen of a wound, the most urgent first; each word in its colour. */
	private void renderWords(GuiGraphics graphics, Injury injury, int x, int y, int right) {
		Care care = injury.care();
		int bad = 0xFFE87060;
		int good = 0xFFA8C890;
		List<Component> words = new ArrayList<>();
		List<Integer> colours = new ArrayList<>();
		if (!injury.known()) {
			words.add(Component.translatable("malady.state.unknown"));
			colours.add(0xFFF0B060);
		} else if (care.lodged()) {
			var stuck = care.stuck();
			words.add(stuck.count() == 1 ? stuck.body().title() : Component.translatable("malady.state.several", stuck.count(), stuck.body().title()));
			colours.add(bad);
		}
		if (injury.type().organ() != null && injury.known()) {
			boolean tied = care.dressing() == Dressing.TOURNIQUET;
			add(words, colours, tied && care.strain() >= 75, "tied_long", bad);
			add(words, colours, !tied && care.strain() >= 20, care.strain() >= Injury.PRESSED ? "pressed" : "air", bad);
		}
		add(words, colours, care.opened(), "opened", bad);
		add(words, colours, care.surgery() == Surgery.CLAMPED && !care.closed(), "clamped", good);
		add(words, colours, injury.leftInside(), "left_inside", bad);
		add(words, colours, injury.known() && injury.flow() > 0.05f, "bleeding", bad);
		add(words, colours, injury.known() && injury.infected(), care.infection() < Injury.SPREADING ? "infected" : "spreading", 0xFF90C850);
		add(words, colours, care.dirty(), "dirty", 0xFFC8A060);
		add(words, colours, care.dressed() && !care.dirty(), switch (care.dressing()) {
			case RAG -> "rag";
			case GAUZE -> "packed";
			case SEAL -> "sealed";
			case TOURNIQUET -> "tied";
			default -> "bandaged";
		}, good);
		add(words, colours, care.closed(), switch (injury.type().closing()) {
			case SPLINT -> "splinted";
			case BURN_SALVE -> "salved";
			case WARMTH -> "warmed";
			default -> "stitched";
		}, good);
		add(words, colours, care.cleaned() > 0, care.cleaned() == 1 ? "rinsed" : "disinfected", good);
		add(words, colours, words.isEmpty(), injury.open() || injury.type().bone() || injury.bleeding() > 1 ? "untreated" : "rest", Panel.FAINT);
		for (int i = 0; i < words.size(); i++) {
			Component word = words.get(i);
			if (x + font.width(word) > right) {
				graphics.drawString(font, "…", x, y, Panel.FAINT);
				return;
			}
			graphics.drawString(font, word, x, y, colours.get(i));
			x += font.width(word) + 6;
		}
	}

	private static void add(List<Component> words, List<Integer> colours, boolean when, String word, int colour) {
		if (when) {
			words.add(Component.translatable("malady.state." + word));
			colours.add(colour);
		}
	}

	private static Component name(BodyPart part) {
		return Component.translatable("malady.part." + part.getSerializedName());
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
		if (pulse().has(event.x(), event.y())) {
			TreatingClient.feelPulse(patient, event.hasShiftDown() || minecraft.hasShiftDown());
			return true;
		}
		BodyPart clicked = partAt(event.x(), event.y());
		if (clicked != null) {
			part = clicked;
			scroll = 0;
			return true;
		}
		if (climate().has(event.x(), event.y())) {
			Settings.setFahrenheit(!Settings.fahrenheit());
			minecraft.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.25f, 1);
			return true;
		}
		List<Row> rows = rows();
		for (int row = 0; row < Math.min(ROWS, rows.size()); row++) {
			Row at = rows.get(row + scroll);
			List<Treatment> treatments = treatments(at.injury);
			for (int i = 0; i < treatments.size(); i++) {
				if (button(row, i).has(event.x(), event.y()) && Treating.has(minecraft.player, treatments.get(i))
						&& Operating.obstacle(minecraft.player, patient, treatments.get(i)) == null) {
					TreatingClient.treat(patient, at.index, treatments.get(i), event.hasShiftDown() || minecraft.hasShiftDown());
					return true;
				}
			}
		}
		return super.mouseClicked(event, twice);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
		scroll -= (int) Math.signum(vertical);
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (TreatingClient.isKey(event) || minecraft.options.keyInventory.matches(event)) {
			onClose();
			return true;
		}
		return super.keyPressed(event);
	}
}
