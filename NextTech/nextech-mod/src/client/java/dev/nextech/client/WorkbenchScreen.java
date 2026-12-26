package dev.nextech.client;

import dev.nextech.mod.api.machine.BuildPlan;
import dev.nextech.mod.content.kit.Materials;
import dev.nextech.mod.content.workbench.BenchPlanner;
import dev.nextech.mod.content.workbench.BenchRecipe;
import dev.nextech.mod.content.workbench.WorkbenchBlockEntity;
import dev.nextech.mod.content.workbench.WorkbenchContent;
import dev.nextech.mod.content.workbench.WorkbenchMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The workbench's screen: what it can make on the left, what is chosen on the right, below them its upgrades and what it is doing. */
public final class WorkbenchScreen extends DevicePanel<WorkbenchMenu> {
	private static final int COLUMNS = 5;
	private static final int ROWS = 3;
	private static final int GRID_X = 9;
	private static final int GRID_Y = 19;
	private static final int INFO_X = 108;
	private static final int UPGRADES_Y = 77;
	private static final int QUEUE_X = 121;
	private static final int QUEUE_Y = 98;
	private static final Map<String, String> HELP = Map.of("press", "Presses plates, rods and bolts, eight at once. Turbochargers need it.",
			"winder", "Winds wire and coils, eight at once. Heavy Coils need it.", "soldering", "For Circuit Boards and Solar Cells.",
			"motor", "The bench works by itself with power, and can repeat something for as long as there is stock.", "drawers", "Twice as many slots for materials.");

	/** What was chosen last, for the next time. */
	private static @Nullable String lastChosen;
	private int chosen;
	private int runs = 1;
	private int row;
	private BenchPlanner.Plan plan = new BenchPlanner.Plan(List.of(), List.of(), List.of());
	private boolean[] possible = {};
	private int age;
	private @Nullable AbstractButton make;
	private @Nullable AbstractButton repeat;

	WorkbenchScreen(WorkbenchMenu menu, Inventory inventory, Component title) {
		super(menu, inventory, title, WorkbenchMenu.INVENTORY_Y);
		imageWidth = 248;
		for (int i = 0; i < menu.recipes().size(); i++) {
			if (menu.recipes().get(i).id().toString().equals(lastChosen)) {
				chosen = i;
				row = Math.clamp(i / COLUMNS - ROWS + 1, 0, last());
			}
		}
	}

	private int last() {
		return Math.max(0, Math.ceilDiv(menu.recipes().size(), COLUMNS) - ROWS);
	}

	private BenchRecipe.@Nullable Entry entry() {
		return chosen < menu.recipes().size() ? menu.recipes().get(chosen) : null;
	}

	private List<BuildPlan.Step> upgrades() {
		return minecraft == null || minecraft.level == null ? List.of() : dev.nextech.mod.content.kit.FrameSite.plan(minecraft.level, WorkbenchContent.WORKBENCH).steps().stream().filter(BuildPlan.Step::optional).toList();
	}

	@Override
	protected void init() {
		super.init();
		button(INFO_X, 58, 18, "-", "Fewer (Shift: by eight)", () -> amount(-1));
		button(INFO_X + 45, 58, 18, "+", "More (Shift: by eight)", () -> amount(1));
		button(INFO_X + 64, 58, 32, "Max", "As many as your materials allow", this::most);
		make = button(INFO_X + 97, 58, 36, "Make", "Takes the materials out of the bench and your inventory. Then hold the use key on the bench, or let its motor do it.", this::make);
		repeat = toggle(135, UPGRADES_Y + 1, 65, () -> press(WorkbenchMenu.REPEAT + chosen), "The motor makes this again and again, of what is in the bench's slots. Hoppers can fill them, and take out what is finished.",
				() -> repeats() ? "Repeating" : "Repeat", this::repeats);
		button(202, UPGRADES_Y + 1, 38, "Stop", "Gives up what lies ahead. The materials come back.", () -> press(WorkbenchMenu.CANCEL));
		toggle(103, UPGRADES_Y + 1, 30, () -> press(WorkbenchMenu.TOGGLE), "Switch the bench on or off.", () -> menu.view().enabled() ? "On" : "Off", () -> menu.view().enabled());
		check();
	}

	private void amount(int by) {
		int step = minecraft.hasShiftDown() ? 8 : 1;
		runs = Math.clamp(runs == 1 && by * step == 8 ? 8 : runs + by * step, 1, WorkbenchBlockEntity.MOST);
		check();
	}

	private void most() {
		BenchRecipe.Entry entry = entry();
		if (entry == null) {
			return;
		}
		int good = 0;
		for (int step = WorkbenchBlockEntity.MOST; step > 0; step /= 2) {
			if (good + step <= WorkbenchBlockEntity.MOST && menu.plan(entry, good + step).possible()) {
				good += step;
			}
		}
		runs = Math.max(1, good);
		check();
	}

	private void make() {
		if (!plan.possible()) {
			return;
		}
		press(WorkbenchMenu.ORDER + chosen * WorkbenchMenu.STEP + runs);
		if (menu.view().maxEnergy() == 0) {
			onClose(); // to work
		}
	}

	/** Chooses what to make. */
	private void choose(int which) {
		chosen = which;
		lastChosen = menu.recipes().get(which).id().toString();
		runs = 1;
		check();
	}

	/** Works out what is possible with what there is now. */
	private void check() {
		BenchRecipe.Entry entry = entry();
		plan = entry == null ? new BenchPlanner.Plan(List.of(), List.of(), List.of()) : menu.plan(entry, runs);
		possible = new boolean[menu.recipes().size()];
		for (int i = 0; i < possible.length; i++) {
			possible[i] = menu.plan(menu.recipes().get(i), 1).possible();
		}
		if (make != null && repeat != null) {
			make.active = plan.possible();
			repeat.active = menu.view().maxEnergy() > 0;
		}
	}

	@Override
	protected void containerTick() {
		super.containerTick();
		if (age++ % 5 == 0) {
			check();
		}
	}

	private int recipeAt(double x, double y) {
		int column = (int) Math.floor((x - leftPos - GRID_X) / 18);
		int line = (int) Math.floor((y - topPos - GRID_Y) / 18);
		int which = (row + line) * COLUMNS + column;
		return column >= 0 && column < COLUMNS && line >= 0 && line < ROWS && which < menu.recipes().size() ? which : -1;
	}

	private int upgradeAt(double x, double y) {
		int which = (int) Math.floor((x - leftPos - GRID_X) / 18);
		return y >= topPos + UPGRADES_Y && y < topPos + UPGRADES_Y + 16 && which >= 0 && which < upgrades().size() ? which : -1;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
		int recipe = recipeAt(event.x(), event.y());
		if (recipe >= 0) {
			choose(recipe);
			return true;
		}
		int upgrade = upgradeAt(event.x(), event.y());
		if (upgrade >= 0) {
			if (!has(upgrades().get(upgrade).id())) {
				press(WorkbenchMenu.MOUNT + upgrade);
			}
			return true;
		}
		return super.mouseClicked(event, twice);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double dx, double dy) {
		if (x < leftPos + INFO_X && y < topPos + UPGRADES_Y) {
			row = Math.clamp(row - (int) Math.signum(dy), 0, last());
			return true;
		}
		return super.mouseScrolled(x, y, dx, dy);
	}

	private boolean has(String upgrade) {
		return menu.view().upgrades().contains(upgrade);
	}

	private boolean locked(BenchRecipe recipe) {
		return recipe.required() && !has(recipe.station());
	}

	@Override
	protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
		WorkbenchMenu.View view = menu.view();
		int x = leftPos;
		int y = topPos;
		panel(g, !view.enabled() ? RED : view.working() ? GREEN : AMBER);
		for (var slot : menu.slots) {
			if (slot.isActive()) {
				well(g, x + slot.x, y + slot.y, 16, 16);
				g.fill(x + slot.x, y + slot.y, x + slot.x + 16, y + slot.y + 16, SLOT);
			}
		}
		for (int i = 0; i < COLUMNS * ROWS; i++) {
			int which = row * COLUMNS + i;
			int px = x + GRID_X + 18 * (i % COLUMNS);
			int py = y + GRID_Y + 18 * (i / COLUMNS);
			well(g, px, py, 16, 16);
			if (which >= menu.recipes().size()) {
				continue;
			}
			BenchRecipe recipe = menu.recipes().get(which).recipe();
			g.fill(px, py, px + 16, py + 16, which == chosen ? AMBER : which < possible.length && possible[which] ? SLOT : DEEP);
			g.renderItem(recipe.result(), px, py);
			if (locked(recipe)) {
				g.fill(px, py, px + 16, py + 16, 0xA0212327);
			}
		}
		if (last() > 0) {
			int high = 18 * ROWS - 2;
			int size = high * ROWS / (last() + ROWS);
			g.fill(x + 100, y + GRID_Y, x + 102, y + GRID_Y + high, HOLE);
			g.fill(x + 100, y + GRID_Y + (high - size) * row / last(), x + 102, y + GRID_Y + (high - size) * row / last() + size, METAL_HI);
		}
		List<BuildPlan.Step> upgrades = upgrades();
		for (int i = 0; i < upgrades.size(); i++) {
			boolean there = has(upgrades.get(i).id());
			int px = x + GRID_X + 18 * i;
			well(g, px, y + UPGRADES_Y, 16, 16);
			g.fill(px, y + UPGRADES_Y, px + 16, y + UPGRADES_Y + 16, there ? SLOT : DEEP);
			g.renderItem(upgrades.get(i).parts().getFirst().icon(), px, y + UPGRADES_Y);
			if (!there) {
				g.fill(px, y + UPGRADES_Y, px + 16, y + UPGRADES_Y + 16, 0xB0212327);
				g.drawString(font, "+", px + 10, y + UPGRADES_Y + 8, AMBER_HI, true);
			}
		}
		chosen(g, x + INFO_X, y + GRID_Y);
		// what is being made
		for (int i = 0; i < 3; i++) {
			int px = x + QUEUE_X + 18 * i;
			well(g, px, y + QUEUE_Y, 16, 16);
			if (i < view.ahead().size()) {
				WorkbenchMenu.Queued queued = view.ahead().get(i);
				g.renderItem(queued.item(), px, y + QUEUE_Y);
				g.renderItemDecorations(font, queued.item(), px, y + QUEUE_Y, queued.count() > 1 ? String.valueOf(queued.count()) : "");
			}
		}
		g.drawString(font, "→", x + 176, y + QUEUE_Y + 4, DIM, false);
		well(g, x + QUEUE_X, y + QUEUE_Y + 19, 119, 3);
		g.fill(x + QUEUE_X, y + QUEUE_Y + 19, x + QUEUE_X + Math.round(119 * view.progress()), y + QUEUE_Y + 22, GREEN);
		if (view.maxEnergy() > 0) {
			well(g, x + QUEUE_X, y + QUEUE_Y + 24, 119, 3);
			g.fill(x + QUEUE_X, y + QUEUE_Y + 24, x + QUEUE_X + (int) Math.min(119, 119 * view.energy() / view.maxEnergy()), y + QUEUE_Y + 27, AMBER);
		}
	}

	private void chosen(GuiGraphics g, int x, int y) {
		BenchRecipe.Entry entry = entry();
		if (entry == null) {
			return;
		}
		BenchRecipe recipe = entry.recipe();
		int count = runs * recipe.result().getCount();
		g.drawString(font, font.plainSubstrByWidth(recipe.result().getHoverName().getString(), 132), x, y, AMBER_HI, false);
		for (int i = 0; i < recipe.needs().size(); i++) {
			ItemStack need = recipe.needs().get(i).shown();
			int px = x + 22 * i;
			g.renderItem(need, px, y + 10);
			String text = String.valueOf(need.getCount() * runs);
			g.drawString(font, text, px + 18 - font.width(text), y + 19, TEXT, true);
		}
		String line = locked(recipe) ? "Needs the upgrade: " + name(recipe.station()) : !plan.missing().isEmpty() ? "Missing: " + missing()
				: plan.stages().size() > 1 ? "Makes its parts, too" : "";
		g.drawString(font, font.width(line) <= 132 ? line : font.plainSubstrByWidth(line, 126) + "…", x, y + 29, locked(recipe) || !plan.missing().isEmpty() ? RED : GREEN, false);
		g.drawCenteredString(font, String.valueOf(count), x + 32, y + 42, TEXT);
	}

	private String name(String station) {
		return upgrades().stream().filter(s -> s.id().equals(station)).findFirst().map(s -> s.parts().getFirst().name().getString()).orElse(station);
	}

	private String missing() {
		return String.join(", ", plan.missing().stream().filter(s -> !s.isEmpty()).map(s -> s.getCount() + " " + s.getHoverName().getString()).toList());
	}

	@Override
	protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
		g.drawString(font, title, 8, 6, TEXT, false);
		String text = menu.view().text();
		g.drawString(font, text, imageWidth - 16 - font.width(text), 6, menu.view().working() ? GREEN : DIM, false);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
		super.render(g, mouseX, mouseY, partial);
		int recipe = recipeAt(mouseX, mouseY);
		int upgrade = upgradeAt(mouseX, mouseY);
		if (recipe >= 0) {
			BenchRecipe shown = menu.recipes().get(recipe).recipe();
			List<Component> lines = new ArrayList<>(List.of(shown.result().getHoverName()));
			shown.needs().forEach(n -> lines.add(Component.literal(n.count() + " ").append(n.shown().getHoverName()).withColor(DIM)));
			lines.add(Component.literal("Makes " + shown.result().getCount()).withColor(DIM));
			if (!shown.station().isEmpty() && !has(shown.station())) {
				lines.add(Component.literal((shown.required() ? "Needs: " : "Faster with: ") + name(shown.station())).withColor(shown.required() ? RED : AMBER));
			}
			g.setComponentTooltipForNextFrame(font, lines, mouseX, mouseY);
		} else if (upgrade >= 0) {
			BuildPlan.Step step = upgrades().get(upgrade);
			BuildPlan.Part part = step.parts().getFirst();
			List<Component> lines = new ArrayList<>(List.of(part.name()));
			lines.add(Component.literal(HELP.getOrDefault(step.id(), "")).withColor(TEXT));
			if (has(step.id())) {
				lines.add(Component.literal("Installed").withColor(GREEN));
			} else if (minecraft.player != null) {
				int[] have = Materials.count(minecraft.player.getInventory(), part.needs());
				for (int i = 0; i < have.length; i++) {
					BuildPlan.Need need = part.needs().get(i);
					lines.add(Component.literal(have[i] + "/" + need.count() + " ").append(need.shown().getHoverName()).withColor(have[i] >= need.count() || minecraft.player.isCreative() ? GREEN : RED));
				}
				lines.add(Component.literal("Click to mount it, then fasten it on the bench.").withColor(AMBER));
			}
			g.setComponentTooltipForNextFrame(font, lines.stream().flatMap(l -> font.getSplitter().splitLines(l, 190, l.getStyle()).stream()
					.map(t -> (Component) Component.literal(t.getString()).withStyle(l.getStyle()))).toList(), mouseX, mouseY);
		} else if (isHovering(INFO_X, GRID_Y + 28, 132, 10, mouseX, mouseY) && !plan.missing().isEmpty()) {
			g.setTooltipForNextFrame(font, Component.literal("Missing: " + missing()), mouseX, mouseY);
		} else if (menu.view().maxEnergy() > 0 && isHovering(QUEUE_X, QUEUE_Y + 23, 119, 5, mouseX, mouseY)) {
			g.setTooltipForNextFrame(font, Component.literal(String.format(Locale.ROOT, "%,d of %,d FE/t", menu.view().energy(), menu.view().maxEnergy())), mouseX, mouseY);
		}
	}

	private boolean repeats() {
		BenchRecipe.Entry entry = entry();
		return entry != null && entry.id().toString().equals(menu.view().repeat());
	}
}
