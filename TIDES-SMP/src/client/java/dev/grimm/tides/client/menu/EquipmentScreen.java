package dev.grimm.tides.client.menu;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.equipment.EquipmentMenu;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesEquipment;
import dev.grimm.tides.patron.TotemItem;
import dev.grimm.tides.patron.TotemStage;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The Totem menu: a stone tablet with the Totem on an altar at its centre. The patron's seal,
 * colours and atmosphere come from its {@link TotemTheme}; all art is in
 * {@code textures/gui/container/equipment}. The seal grows stronger with each stage.
 *
 * <p>Slots are recognised by their index: Totem, Soul, Seed, Heart, then Frames.</p>
 */
public class EquipmentScreen extends AbstractContainerScreen<EquipmentMenu> {

	private static final int TOTEM = 0;
	private static final int SOUL = 1;
	private static final int SEED = 2;
	private static final int HEART = 3;

	private static final int CENTRE_X = EquipmentMenu.TOTEM_X + 8;
	private static final int CENTRE_Y = EquipmentMenu.TOTEM_Y + 8;
	private static final int MEDAL_Y = 119;
	private static final int MEDAL_SPACING = 34;
	private static final int MUTED = 0xFF9C93A8;

	private static final long OPENING_MILLIS = 320;
	private static final int GUIDE_WIDTH = 210;
	private static final long FLASH_MILLIS = 700;

	private final long opened = Util.getMillis();
	private long changed;
	private @Nullable String lastState;

	public EquipmentScreen(EquipmentMenu menu, Inventory inventory, Component title) {
		super(menu, inventory, title, EquipmentMenu.WIDTH, EquipmentMenu.HEIGHT);
	}

	/** What the menu is currently showing, read from the synchronised equipment. */
	private record View(TidesEquipment equipment, @Nullable TotemItem totem, int stage, TotemTheme theme) {
	}

	private View view() {
		TidesEquipment equipment = EquipmentService.equipment(minecraft.player);
		TotemItem totem = equipment.totem().getItem() instanceof TotemItem item ? item : null;
		// 0 with no Totem, 1 to 3 for the stored stages, 4 in Avatar.
		int stage = totem == null ? 0 : equipment.avatar() ? 4 : TotemItem.stageOf(equipment.totem()).ordinal() + 1;
		return new View(equipment, totem, stage, TotemThemes.of(totem == null ? null : totem.patron().id()));
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		super.extractBackground(graphics);
		View view = view();
		long now = Util.getMillis();
		String state = view.totem() + "/" + view.stage();
		if (lastState != null && !lastState.equals(state)) {
			changed = now;
		}
		lastState = state;
		float opening = Math.min(1, (now - opened) / (float) OPENING_MILLIS);
		opening = 1 - (1 - opening) * (1 - opening);
		float flash = changed == 0 ? 0 : Math.max(0, 1 - (now - changed) / (float) FLASH_MILLIS);

		image(graphics, texture("panel"), 0, 0, EquipmentMenu.WIDTH, EquipmentMenu.HEIGHT, 0xFFFFFFFF);
		image(graphics, view.theme().backdrop(), 4, 4, 204, 136, ARGB.white(opening));
		seal(graphics, view, now, opening, flash);
		channels(graphics, view, now);
		sockets(graphics, view);
		medallions(graphics, view);
		heading(graphics, view, opening);
	}

	private void seal(GuiGraphicsExtractor graphics, View view, long now, float opening, float flash) {
		float strength = switch (view.stage()) {
			case 0 -> 0.22F;
			case 1 -> 0.38F;
			case 2 -> 0.55F;
			case 3 -> 0.75F;
			default -> 0.95F;
		};
		// A slow breath; stronger stages breathe more visibly.
		float breath = (float) Math.sin(now / 900.0) * 0.06F * view.stage() / 4;
		float alpha = Math.clamp((strength + breath + flash * 0.4F) * opening, 0, 1);
		float scale = 0.6F + 0.4F * opening + flash * 0.12F;
		int colour = view.stage() >= 4 ? view.theme().glow() : view.theme().accent();
		spun(graphics, view.theme().seal(), now / 9000F, scale, ARGB.color(Math.round(alpha * 255), colour));
		if (view.stage() == 4) {
			// Avatar adds a second, counter-turning seal around the first.
			spun(graphics, view.theme().seal(), -now / 6000F, scale * 1.3F,
					ARGB.color(Math.round(alpha * 90), view.theme().glow()));
		}
	}

	private void spun(GuiGraphicsExtractor graphics, Identifier seal, float radians, float scale, int colour) {
		var pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(leftPos + CENTRE_X, topPos + CENTRE_Y);
		pose.rotate(radians);
		pose.scale(scale, scale);
		graphics.blit(GuiPipeline.TEXTURED, seal, -48, -48, 0, 0, 96, 96, 96, 96, colour);
		pose.popMatrix();
	}

	/** Grooves from the relics to the altar, which fill with light once the relic is in place. */
	private void channels(GuiGraphicsExtractor graphics, View view, long now) {
		int lit = ARGB.color(190 + (int) (50 * Math.sin(now / 350.0)), view.theme().glow());
		int groove = 0x90000000;
		for (int i = 0; i < 2; i++) {
			int y = EquipmentMenu.UPGRADE_Y + i * EquipmentMenu.UPGRADE_SPACING + 8;
			int colour = view.stage() >= i + 2 ? lit : groove;
			fill(graphics, 46, y, 60, y + 2, colour);
			fill(graphics, 60, Math.min(y, CENTRE_Y - 1), 62, Math.max(y + 2, CENTRE_Y + 1), colour);
			fill(graphics, 60, CENTRE_Y - 1, CENTRE_X - 15, CENTRE_Y + 1, colour);
		}
		fill(graphics, CENTRE_X + 15, CENTRE_Y - 1, EquipmentMenu.SOUL_X - 6, CENTRE_Y + 1,
				view.stage() == 4 ? lit : groove);
	}

	private void sockets(GuiGraphicsExtractor graphics, View view) {
		for (Slot slot : menu.slots) {
			boolean relic = slot.index < menu.slots.size() - 36;
			switch (relic ? Math.min(slot.index, HEART + 1) : -1) {
				case TOTEM -> socket(graphics, "socket_totem", slot, 30);
				case SOUL -> socket(graphics, "socket_soul", slot, 28);
				case SEED, HEART -> socket(graphics, "socket_relic", slot, 24);
				case -1 -> socket(graphics, "slot", slot, 18);
				default -> socket(graphics, "socket_frame", slot, 22);
			}
			Item ghost = relic && !slot.hasItem() ? ghost(slot.index) : null;
			if (ghost != null) {
				Identifier id = BuiltInRegistries.ITEM.getKey(ghost);
				image(graphics, id.withPath("textures/item/" + id.getPath() + ".png"), slot.x, slot.y, 16, 16,
						0x48FFFFFF);
			}
		}
	}

	private static @Nullable Item ghost(int slot) {
		return switch (slot) {
			case TOTEM -> TidesContent.ARBITER_TOTEM;
			case SOUL -> TidesContent.SOUL_OF_THE_END;
			case SEED -> TidesContent.SEED_OF_LIFE;
			case HEART -> TidesContent.DEMON_HEART;
			default -> null;
		};
	}

	/** Four marks for the four stages, joined by a line, with the reached ones lit. */
	private void medallions(GuiGraphicsExtractor graphics, View view) {
		for (int i = 0; i < 4; i++) {
			int x = medalX(i);
			boolean reached = view.stage() > i;
			if (i < 3) {
				fill(graphics, x + 8, MEDAL_Y - 1, x + MEDAL_SPACING - 8, MEDAL_Y + 1,
						view.stage() > i + 1 ? ARGB.opaque(view.theme().accent()) : 0x90000000);
			}
			image(graphics, texture(reached ? "medallion_lit" : "medallion"), x - 8, MEDAL_Y - 8, 16, 16,
					reached ? ARGB.opaque(i == 3 ? view.theme().glow() : view.theme().accent()) : 0xFFFFFFFF);
		}
		Component label = view.stage() == 0 ? Component.translatable("screen.tides.stage.none")
				: Component.translatable("screen.tides.stage", roman(view.stage()), view.stage() == 4
						? Component.translatable("stage.tides.avatar")
						: TotemStage.values()[view.stage() - 1].displayName());
		graphics.centeredText(font, label, leftPos + CENTRE_X, topPos + 130, MUTED);
	}

	private static int medalX(int index) {
		return CENTRE_X - MEDAL_SPACING * 3 / 2 + index * MEDAL_SPACING;
	}

	private static String roman(int stage) {
		return List.of("I", "II", "III", "IV").get(stage - 1);
	}

	private void heading(GuiGraphicsExtractor graphics, View view, float opening) {
		Component name = view.totem() == null ? Component.translatable("screen.tides.empty_name")
				: view.totem().patron().displayName();
		String key = view.totem() == null ? null
				: "patron." + view.totem().patron().id().getNamespace() + "." + view.totem().patron().id().getPath();
		Component epithet = Component.translatable(key == null ? "screen.tides.empty_epithet" : key + ".epithet");

		// Spaced capitals, like an inscription.
		String inscription = String.join(" ", name.getString().toUpperCase(Locale.ROOT).split(""));
		graphics.centeredText(font, Component.literal(inscription), leftPos + CENTRE_X, topPos + 10,
				ARGB.color(Math.round(opening * 255), view.theme().accent()));
		graphics.centeredText(font, epithet, leftPos + CENTRE_X, topPos + 21,
				ARGB.color(Math.round(opening * 255), MUTED));

		// Maximum health, whatever it is made of.
		String hearts = String.valueOf((int) (minecraft.player.getMaxHealth() / 2));
		graphics.text(font, Component.literal(hearts), leftPos + heartsX(), topPos + MEDAL_Y - 4, 0xFFE8DDE8, true);
		graphics.blitSprite(GuiPipeline.TEXTURED, Identifier.withDefaultNamespace("hud/heart/full"),
				leftPos + heartsX() + font.width(hearts) + 2, topPos + MEDAL_Y - 5, 9, 9);
	}

	private static int heartsX() {
		return 12;
	}

	@Override
	protected void extractLabels(GuiGraphicsExtractor graphics) {
		// The vanilla title and "Inventory" labels do not belong on the tablet.
	}

	/**
	 * Explain what each stage gives (over its socket or mark, filled or not), the empty sockets and
	 * the hearts. Other items bring their own tooltips.
	 */
	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		if (!menu.getCarried().isEmpty()) {
			return;
		}
		int x = graphics.mouseX() - leftPos;
		int y = graphics.mouseY() - topPos;
		List<Component> lines = null;
		View view = view();
		// The stage being pointed at, 1 to 4, or 0.
		int about = 0;
		for (Slot slot : menu.slots) {
			if (slot.index < menu.slots.size() - 36 && x >= slot.x - 2 && x < slot.x + 18
					&& y >= slot.y - 2 && y < slot.y + 18) {
				about = switch (slot.index) {
					case TOTEM -> 1;
					case SEED -> 2;
					case HEART -> 3;
					case SOUL -> 4;
					default -> 0;
				};
				if (slot.hasItem()) {
					continue;
				}
				String name = switch (slot.index) {
					case TOTEM -> "totem";
					case SOUL -> "soul";
					case SEED -> "seed";
					case HEART -> "heart";
					default -> "frame";
				};
				lines = List.of(Component.translatable("screen.tides.slot." + name),
						Component.translatable("screen.tides.slot." + name + ".hint").withColor(MUTED));
			}
		}
		for (int i = 0; i < 4; i++) {
			if (Math.abs(x - medalX(i)) <= 8 && Math.abs(y - MEDAL_Y) <= 8) {
				about = i + 1;
				lines = List.of(Component.translatable("screen.tides.medal." + (i + 1)),
						Component.translatable(view.stage() > i ? "screen.tides.medal.reached"
								: "screen.tides.medal.locked").withColor(MUTED));
			}
		}
		if (x >= heartsX() && x < heartsX() + 26 && Math.abs(y - MEDAL_Y) <= 6) {
			lines = List.of(Component.translatable("screen.tides.hearts", (int) (minecraft.player.getMaxHealth() / 2)));
		}
		if (about > 0 && view.totem() != null) {
			List<Component> guide = AbilityGuide.lines(view.totem(), about, view.stage());
			lines = guide != null ? guide : lines;
		}
		if (lines != null) {
			// Wrapped, and put in place of the tooltip of any item in the socket.
			graphics.setTooltipForNextFrame(font, lines.stream().flatMap(line -> font.split(line, GUIDE_WIDTH).stream())
					.toList(), Optional.empty(), DefaultTooltipPositioner.INSTANCE, graphics.mouseX(), graphics.mouseY(),
					true, null);
		}
	}

	private static Identifier texture(String name) {
		return TidesSMP.id("textures/gui/container/equipment/" + name + ".png");
	}

	private void socket(GuiGraphicsExtractor graphics, String name, Slot slot, int size) {
		image(graphics, texture(name), slot.x + 8 - size / 2, slot.y + 8 - size / 2, size, size, 0xFFFFFFFF);
	}

	/** A whole texture at menu coordinates. */
	private void image(GuiGraphicsExtractor graphics, Identifier texture, int x, int y, int width, int height,
			int colour) {
		graphics.blit(GuiPipeline.TEXTURED, texture, leftPos + x, topPos + y, 0, 0, width, height, width, height,
				colour);
	}

	private void fill(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, int colour) {
		graphics.fill(leftPos + x0, topPos + y0, leftPos + x1, topPos + y1, colour);
	}
}
