package dev.grimm.tides.client.menu;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.ability.AbilityRegistry;
import dev.grimm.tides.ability.Loadout;
import dev.grimm.tides.ability.LoadoutService;
import dev.grimm.tides.client.ability.AbilityHud;
import dev.grimm.tides.client.ability.AbilityIcons;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import dev.grimm.tides.equipment.EquipmentMenu;
import dev.grimm.tides.network.TidesNetworking;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.patron.Patron;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The abilities menu, on a stone tablet: a table of every ability (a column for each patron, a row
 * for each slot), the three chosen ones, the Frame slots and the inventory. Clicking a learned
 * ability asks the server to put it in its slot, or to take it out again. The look follows the
 * patron of the chosen ultimate ({@link PatronTheme}); the art is in {@code textures/gui/container/equipment}.
 */
public class EquipmentScreen extends AbstractContainerScreen<EquipmentMenu> {

	private static final int MUTED = 0xFF9C93A8;
	private static final long OPENING_MILLIS = 320;
	private static final long FLASH_MILLIS = 700;
	private static final int GUIDE_WIDTH = 200;
	private static final int CENTRE_X = EquipmentMenu.WIDTH / 2;
	private static final int CENTRE_Y = EquipmentMenu.GRID_Y + EquipmentMenu.CELL_SPACING + EquipmentMenu.CELL / 2;
	/** Maximum health, in the top left corner of the tablet. */
	private static final int HEARTS_X = 10;
	private static final int HEARTS_Y = 9;

	private final long opened = Util.getMillis();
	private long changed;
	private @Nullable Loadout last;

	public EquipmentScreen(EquipmentMenu menu, Inventory inventory, Component title) {
		super(menu, inventory, title);
		imageWidth = EquipmentMenu.WIDTH;
		imageHeight = EquipmentMenu.HEIGHT;
	}

	// --- Layout: the same numbers draw the table and find what the mouse is on. ---

	private static List<Patron> patrons() {
		return AbilityRegistry.patrons();
	}

	/** Columns narrow when more patrons are registered than fit. */
	private static int spacing() {
		return Math.min(EquipmentMenu.CELL_SPACING, (EquipmentMenu.WIDTH - 20) / Math.max(1, patrons().size()));
	}

	private static int cellX(int column) {
		int width = (patrons().size() - 1) * spacing() + EquipmentMenu.CELL;
		return (EquipmentMenu.WIDTH - width) / 2 + column * spacing();
	}

	private static int cellY(AbilitySlot slot) {
		return EquipmentMenu.GRID_Y + slot.ordinal() * EquipmentMenu.CELL_SPACING;
	}

	private static int loadoutX(AbilitySlot slot) {
		return EquipmentMenu.LOADOUT_X + slot.ordinal() * EquipmentMenu.LOADOUT_SPACING;
	}

	private static AbilityRegistry.@Nullable Entry at(Patron patron, AbilitySlot slot) {
		for (AbilityRegistry.Entry entry : AbilityRegistry.all()) {
			if (entry.patron().equals(patron) && entry.slot() == slot) {
				return entry;
			}
		}
		return null;
	}

	/** The ability in the table under the mouse, if any. */
	private AbilityRegistry.@Nullable Entry cellAt(double mouseX, double mouseY) {
		int x = (int) Math.floor(mouseX) - leftPos;
		int y = (int) Math.floor(mouseY) - topPos;
		List<Patron> patrons = patrons();
		for (int column = 0; column < patrons.size(); column++) {
			for (AbilitySlot slot : AbilitySlot.values()) {
				if (x >= cellX(column) && x < cellX(column) + EquipmentMenu.CELL && y >= cellY(slot)
						&& y < cellY(slot) + EquipmentMenu.CELL) {
					return at(patrons.get(column), slot);
				}
			}
		}
		return null;
	}

	/** The chosen-ability box under the mouse, if any. */
	private @Nullable AbilitySlot loadoutAt(double mouseX, double mouseY) {
		int x = (int) Math.floor(mouseX) - leftPos;
		int y = (int) Math.floor(mouseY) - topPos;
		for (AbilitySlot slot : AbilitySlot.values()) {
			if (x >= loadoutX(slot) && x < loadoutX(slot) + EquipmentMenu.LOADOUT_SIZE && y >= EquipmentMenu.LOADOUT_Y
					&& y < EquipmentMenu.LOADOUT_Y + EquipmentMenu.LOADOUT_SIZE) {
				return slot;
			}
		}
		return null;
	}

	// --- Drawing ---

	@Override
	protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
		Loadout loadout = LoadoutService.loadout(minecraft.player);
		long now = Util.getMillis();
		if (last != null && !last.equals(loadout)) {
			changed = now;
		}
		last = loadout;
		Patron themed = LoadoutService.theme(minecraft.player);
		PatronTheme theme = PatronThemes.of(themed == null ? null : themed.id());
		float opening = Math.min(1, (now - opened) / (float) OPENING_MILLIS);
		opening = 1 - (1 - opening) * (1 - opening);
		float flash = changed == 0 ? 0 : Math.max(0, 1 - (now - changed) / (float) FLASH_MILLIS);

		image(graphics, texture("panel"), 0, 0, EquipmentMenu.WIDTH, EquipmentMenu.HEIGHT, 0xFFFFFFFF);
		image(graphics, theme.backdrop(), 4, 4, 204, 136, ARGB.color(Math.round(opening * 255), 0xFFFFFF));
		// The patron's seal turns slowly behind the table, brighter for a moment after a change.
		float alpha = Math.clamp((0.22F + flash * 0.4F) * opening, 0, 1);
		spun(graphics, theme.seal(), now / 9000F, (0.6F + 0.4F * opening + flash * 0.12F) * 1.2F,
				ARGB.color(Math.round(alpha * 255), themed == null ? theme.accent() : theme.glow()));
		table(graphics, loadout, mouseX, mouseY);
		chosen(graphics, mouseX, mouseY, theme);
		for (Slot slot : menu.slots) {
			boolean frame = slot.index < menu.slots.size() - 36;
			socket(graphics, frame ? "socket_frame" : "slot", slot, frame ? 22 : 18);
		}
		heading(graphics, themed, theme, opening);
	}

	private void table(GuiGraphics graphics, Loadout loadout, int mouseX, int mouseY) {
		AbilityRegistry.Entry hovered = cellAt(mouseX, mouseY);
		List<Patron> patrons = patrons();
		for (int column = 0; column < patrons.size(); column++) {
			Patron patron = patrons.get(column);
			int accent = ARGB.opaque(PatronThemes.of(patron.id()).accent());
			int x = cellX(column);
			// A bar in the patron's colour heads its column.
			fill(graphics, x + 2, EquipmentMenu.GRID_Y - 5, x + EquipmentMenu.CELL - 2, EquipmentMenu.GRID_Y - 3, accent);
			for (AbilitySlot slot : AbilitySlot.values()) {
				int y = cellY(slot);
				AbilityRegistry.Entry entry = at(patron, slot);
				if (entry == null) {
					fill(graphics, x + 1, y + 1, x + EquipmentMenu.CELL - 1, y + EquipmentMenu.CELL - 1, 0x50000000);
					continue;
				}
				boolean known = loadout.knows(entry.id());
				boolean equipped = known && entry.id().equals(loadout.equipped(slot));
				int border = equipped ? accent : entry == hovered ? 0xFFE8DDE8 : known ? 0xFF6A6478 : 0xFF2E2838;
				fill(graphics, x, y, x + EquipmentMenu.CELL, y + EquipmentMenu.CELL, border);
				fill(graphics, x + 1, y + 1, x + EquipmentMenu.CELL - 1, y + EquipmentMenu.CELL - 1, 0xE0120E18);
				if (equipped) {
					fill(graphics, x + 1, y + 1, x + EquipmentMenu.CELL - 1, y + EquipmentMenu.CELL - 1,
							ARGB.color(0x50, accent));
				}
				AbilityIcons.draw(graphics, entry, leftPos + x + 2, topPos + y + 2, 16, known ? 0xFFFFFFFF : 0x38FFFFFF);
			}
		}
		// Which row is which.
		for (AbilitySlot slot : AbilitySlot.values()) {
			Component label = slot == AbilitySlot.PASSIVE ? Component.literal("P") : AbilityHud.keyLabel(slot);
			graphics.drawCenteredString(font, label, leftPos + cellX(0) - 8, topPos + cellY(slot) + 6, MUTED);
		}
	}

	/** The three chosen abilities, each over its key. */
	private void chosen(GuiGraphics graphics, int mouseX, int mouseY, PatronTheme theme) {
		AbilitySlot hovered = loadoutAt(mouseX, mouseY);
		int size = EquipmentMenu.LOADOUT_SIZE;
		int y = EquipmentMenu.LOADOUT_Y;
		for (AbilitySlot slot : AbilitySlot.values()) {
			int x = loadoutX(slot);
			AbilityRegistry.Entry entry = LoadoutService.equipped(minecraft.player, slot);
			int accent = entry == null ? 0xFF4A4458 : ARGB.opaque(PatronThemes.of(entry.patron().id()).accent());
			fill(graphics, x - 1, y - 1, x + size + 1, y + size + 1, slot == hovered && entry != null ? 0xFFE8DDE8 : accent);
			fill(graphics, x, y, x + size, y + size, 0xE0120E18);
			if (entry != null) {
				AbilityIcons.draw(graphics, entry, leftPos + x + 2, topPos + y + 2, size - 4, 0xFFFFFFFF);
			}
			Component label = slot == AbilitySlot.PASSIVE ? Component.translatable("hud.tides.passive")
					: AbilityHud.keyLabel(slot);
			graphics.drawCenteredString(font, label, leftPos + x + size / 2, topPos + y + size + 4,
					entry == null ? 0xFF6A6478 : 0xFFD8D0E8);
		}
		graphics.drawCenteredString(font, Component.translatable("screen.tides.frames"),
				leftPos + EquipmentMenu.FRAME_X + EquipmentMenu.FRAME_SPACING + 8, topPos + EquipmentMenu.FRAME_Y + 22, MUTED);
		// Maximum health, whatever it is made of.
		String hearts = String.valueOf((int) (minecraft.player.getMaxHealth() / 2));
		int hx = HEARTS_X;
		int hy = HEARTS_Y;
		graphics.drawString(font, Component.literal(hearts), leftPos + hx, topPos + hy, 0xFFE8DDE8, true);
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, ResourceLocation.withDefaultNamespace("hud/heart/full"),
				leftPos + hx + font.width(hearts) + 2, topPos + hy - 1, 9, 9);
	}

	private void heading(GuiGraphics graphics, @Nullable Patron themed, PatronTheme theme, float opening) {
		// Spaced capitals, like an inscription.
		String inscription = String.join(" ", Component.translatable("screen.tides.equipment").getString()
				.toUpperCase(Locale.ROOT).split(""));
		graphics.drawCenteredString(font, Component.literal(inscription), leftPos + CENTRE_X, topPos + 8,
				ARGB.color(Math.round(opening * 255), theme.accent()));
		// The patron the menu takes its look from gives its epithet; with nothing chosen, a hint.
		String epithet = themed == null ? null
				: "patron." + themed.id().getNamespace() + "." + themed.id().getPath() + ".epithet";
		Component subtitle = epithet != null && net.minecraft.locale.Language.getInstance().has(epithet)
				? Component.translatable(epithet) : Component.translatable("screen.tides.subtitle");
		graphics.drawCenteredString(font, subtitle, leftPos + CENTRE_X, topPos + 18,
				ARGB.color(Math.round(opening * 255), MUTED));
	}

	private void spun(GuiGraphics graphics, ResourceLocation seal, float radians, float scale, int colour) {
		var pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(leftPos + CENTRE_X, topPos + CENTRE_Y);
		pose.rotate(radians);
		pose.scale(scale, scale);
		graphics.blit(RenderPipelines.GUI_TEXTURED, seal, -48, -48, 0, 0, 96, 96, 96, 96, colour);
		pose.popMatrix();
	}

	@Override
	protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
		// The vanilla title and "Inventory" labels do not belong on the tablet.
	}

	// --- Explaining and choosing ---

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		// What the item in a slot is; Minecraft 1.21.9 leaves this to each screen.
		renderTooltip(graphics, mouseX, mouseY);
		if (!menu.getCarried().isEmpty()) {
			return;
		}
		List<Component> lines = null;
		Loadout loadout = LoadoutService.loadout(minecraft.player);
		AbilityRegistry.Entry cell = cellAt(mouseX, mouseY);
		AbilitySlot box = loadoutAt(mouseX, mouseY);
		if (cell != null) {
			lines = about(cell, loadout);
		} else if (box != null) {
			AbilityRegistry.Entry entry = LoadoutService.equipped(minecraft.player, box);
			lines = entry != null ? about(entry, loadout) : List.of(
					Component.translatable("screen.tides.slot.empty", box.displayName()),
					Component.translatable("screen.tides.slot.empty.hint").withColor(MUTED));
		} else {
			for (Slot slot : menu.slots) {
				if (slot.index < menu.slots.size() - 36 && !slot.hasItem() && isHovering(slot.x, slot.y, 16, 16, mouseX, mouseY)) {
					lines = List.of(Component.translatable("screen.tides.slot.frame"),
							Component.translatable("screen.tides.slot.frame.hint").withColor(MUTED));
				}
			}
			if (isHovering(HEARTS_X, HEARTS_Y - 1, 26, 10, mouseX, mouseY)) {
				lines = List.of(Component.translatable("screen.tides.hearts", (int) (minecraft.player.getMaxHealth() / 2)));
			}
		}
		if (lines != null) {
			// Wrapped, and put in place of the tooltip of any item in the socket.
			graphics.setTooltipForNextFrame(font, lines.stream().flatMap(line -> font.split(line, GUIDE_WIDTH).stream())
					.toList(), DefaultTooltipPositioner.INSTANCE, mouseX, mouseY, true);
		}
	}

	/** Name, patron and slot, what it does, and what clicking would do. */
	private static List<Component> about(AbilityRegistry.Entry entry, Loadout loadout) {
		List<Component> lines = new ArrayList<>();
		lines.add(entry.name().copy().withStyle(ChatFormatting.GOLD));
		lines.add(entry.patron().displayName().copy().append(" · ").append(entry.slot().displayName()).withColor(MUTED));
		lines.add(entry.description().copy().withStyle(ChatFormatting.GRAY));
		boolean known = loadout.knows(entry.id());
		boolean equipped = known && entry.id().equals(loadout.equipped(entry.slot()));
		lines.add(Component.translatable(equipped ? "screen.tides.ability.chosen" : known ? "screen.tides.ability.choose"
				: "screen.tides.ability.unknown").withStyle(equipped ? ChatFormatting.AQUA : known ? ChatFormatting.GREEN
				: ChatFormatting.RED));
		return lines;
	}

	@Override
	public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
		double mouseX = event.x();
		double mouseY = event.y();
		if (event.button() == 0 && menu.getCarried().isEmpty()) {
			AbilityRegistry.Entry entry = cellAt(mouseX, mouseY);
			AbilitySlot box = loadoutAt(mouseX, mouseY);
			if (entry == null && box != null) {
				entry = LoadoutService.equipped(minecraft.player, box);
			}
			if (entry != null && LoadoutService.loadout(minecraft.player).knows(entry.id())) {
				ClientPlayNetworking.send(new TidesNetworking.ChooseAbility(entry.id()));
				minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F, 1.0F));
				return true;
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	// --- Art ---

	private static ResourceLocation texture(String name) {
		return TidesSMP.id("textures/gui/container/equipment/" + name + ".png");
	}

	private void socket(GuiGraphics graphics, String name, Slot slot, int size) {
		image(graphics, texture(name), slot.x + 8 - size / 2, slot.y + 8 - size / 2, size, size, 0xFFFFFFFF);
	}

	/** A whole texture at menu coordinates. */
	private void image(GuiGraphics graphics, ResourceLocation texture, int x, int y, int width, int height, int colour) {
		graphics.blit(RenderPipelines.GUI_TEXTURED, texture, leftPos + x, topPos + y, 0, 0, width, height, width, height, colour);
	}

	private void fill(GuiGraphics graphics, int x0, int y0, int x1, int y1, int colour) {
		graphics.fill(leftPos + x0, topPos + y0, leftPos + x1, topPos + y1, colour);
	}
}
