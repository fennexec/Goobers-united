package dev.grimm.tides.client.ability;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.combat.CombatTracker;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.equipment.TidesEquipment;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.patron.TotemItem;
import dev.grimm.tides.patron.TotemStage;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * What a bearer needs to see at a glance: a row of slots at the bottom right (passive, skill,
 * ultimate), each with its icon, key and state, plus wounds and the combat timer.
 */
public final class AbilityHud {

	private static Supplier<List<KeyMapping>> keys = List::of;
	/** The server's Art gauge maximum, or 0 when it is off. */
	private static int resonanceMax;

	/** Largest parry charge count, from the server's settings. */
	private static int parryMax = 5;

	/** How the HUD is shown. Client-only, kept in config/tides-client.json. */
	private static boolean chargesAtCrosshair = true;
	private static boolean hidden;
	private static boolean chargesOnly;

	private AbilityHud() {}

	static void parryMax(int max) {
		parryMax = Math.max(1, max);
	}

	public static boolean chargesAtCrosshair() {
		return chargesAtCrosshair;
	}

	public static boolean hidden() {
		return hidden;
	}

	public static boolean chargesOnly() {
		return chargesOnly;
	}

	public static void toggleChargePlace() {
		chargesAtCrosshair = !chargesAtCrosshair;
		save();
	}

	public static void toggleHidden() {
		hidden = !hidden;
		save();
	}

	public static void toggleChargesOnly() {
		chargesOnly = !chargesOnly;
		save();
	}

	private static java.nio.file.Path file() {
		return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("tides-client.json");
	}

	public static void load() {
		try {
			if (java.nio.file.Files.exists(file())) {
				var json = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(file())).getAsJsonObject();
				chargesAtCrosshair = !json.has("chargesAtCrosshair") || json.get("chargesAtCrosshair").getAsBoolean();
				hidden = json.has("hidden") && json.get("hidden").getAsBoolean();
				chargesOnly = json.has("chargesOnly") && json.get("chargesOnly").getAsBoolean();
			}
		} catch (java.io.IOException | RuntimeException e) {
			// A broken file just means the defaults.
		}
	}

	private static void save() {
		var json = new com.google.gson.JsonObject();
		json.addProperty("chargesAtCrosshair", chargesAtCrosshair);
		json.addProperty("hidden", hidden);
		json.addProperty("chargesOnly", chargesOnly);
		try {
			java.nio.file.Files.writeString(file(), json.toString());
		} catch (java.io.IOException e) {
			// Not saving is not worth a crash.
		}
	}

	static void resonanceMax(int max) {
		resonanceMax = max;
	}

	static void keys(Supplier<List<KeyMapping>> mappings) {
		keys = mappings;
	}

	static void draw(GuiGraphicsExtractor graphics) {
		Minecraft client = Minecraft.getInstance();
		LocalPlayer player = client.player;
		if (player == null || player.isSpectator() || client.debugEntries.isOverlayVisible()) {
			return;
		}
		if (hidden) {
			return;
		}
		if (EquipmentService.equipment(player).totem().getItem() instanceof TotemItem current) {
			drawSlots(graphics, client, player, current, !chargesOnly, chargesAtCrosshair);
			if (chargesAtCrosshair) {
				drawCrosshairCharges(graphics, player, current);
			}
		}
	}

	/** The longest wait seen for each ability, to draw how much of it is left. */
	private static final Map<Identifier, Long> LONGEST = new java.util.HashMap<>();

	/**
	 * The Nightfarer-style display: a row of square slots at the bottom right, one for the passive,
	 * the skill and the ultimate, each with its icon, its key and its state.
	 */
	private static void drawSlots(GuiGraphicsExtractor graphics, Minecraft client, LocalPlayer player,
			TotemItem totem, boolean showSlots, boolean cross) {
		TidesEquipment equipment = EquipmentService.equipment(player);
		TotemStage stage = TotemItem.stageOf(equipment.totem());
		String patron = totem.patron().id().getPath();
		int accent = switch (patron) {
			case "arbiter" -> 0xE0B84A;
			case "bulwark" -> 0x7FA8C9;
			case "drifter" -> 0x7FBF6A;
			case "marauder" -> 0xC8553D;
			case "farsight" -> 0x4FB8B0;
			case "hermit" -> 0x6A78E0;
			case "wraith" -> 0xA8B0BC;
			default -> 0xB07CE0;
		};
		long now = player.level().getGameTime();
		Map<Identifier, Long> cooldowns = player.getAttachedOrElse(TidesAttachments.COOLDOWNS, Map.of());
		int size = 30;
		int gap = 5;
		int total = 3 * size + 2 * gap;
		int x = graphics.guiWidth() - total - 8;
		int y = graphics.guiHeight() - size - 24;
		int value = Math.min(resonanceMax, dev.grimm.tides.patron.Resonance.value(player));
		boolean full = resonanceMax > 0 && value >= resonanceMax;
		int index = 0;
		for (AbilitySlot slot : AbilitySlot.values()) {
			Ability ability = totem.ability(slot);
			if (ability == null || !showSlots) {
				continue;
			}
			int sx = x + index * (size + gap);
			index++;
			var required = ability.unlocksAt() != null ? ability.unlocksAt() : slot.requiredStage();
			boolean locked = !stage.atLeast(required);
			String name = slot == AbilitySlot.PASSIVE ? "passive" : slot == AbilitySlot.UTILITY ? "skill" : "ultimate";
			boolean ultimate = ability.usesGauge();
			long wait = AbilityService.unlimited(player) ? 0 : cooldowns.getOrDefault(ability.id(), 0L) - now;
			if (wait > 0) {
				LONGEST.merge(ability.id(), wait, Math::max);
			} else {
				LONGEST.remove(ability.id());
			}
			boolean ready = !locked && slot != AbilitySlot.PASSIVE && (ultimate ? full || AbilityService.unlimited(player)
					: wait <= 0);
			int border = locked ? 0xFF4A4458 : ready ? ARGB.opaque(accent) : slot == AbilitySlot.PASSIVE
					? ARGB.opaque(accent) & 0xFFB0B0B0 : 0xFF6A6478;
			graphics.fill(sx - 1, y - 1, sx + size + 1, y + size + 1, border);
			graphics.fill(sx, y, sx + size, y + size, 0xE0120E18);
			Identifier icon = TidesSMP.id("textures/gui/sprites/hud/ability/" + patron + "_" + name + ".png");
			int tint = locked ? 0x66FFFFFF : wait > 0 ? 0xAAFFFFFF : 0xFFFFFFFF;
			graphics.blit(GuiPipeline.TEXTURED, icon, sx + 7, y + 7, 0, 0, 16, 16, 16, 16, tint);
			if (ultimate && !locked && resonanceMax > 0 && !full) {
				// The Art gauge fills from the bottom of the ultimate's slot.
				int fill = (size * value) / resonanceMax;
				graphics.fill(sx, y + size - fill, sx + size, y + size, 0x6050A0FF);
			}
			if (wait > 0 && !locked) {
				long longest = Math.max(wait, LONGEST.getOrDefault(ability.id(), wait));
				int cover = (int) (size * wait / longest);
				graphics.fill(sx, y, sx + size, y + cover, 0xB0000000);
				String text = time(wait);
				graphics.centeredText(client.font, Component.literal(text), sx + size / 2, y + size / 2 - 4, 0xFFFFFFFF);
			}
			if (ready && (now / 6) % 2 == 0 && ultimate) {
				graphics.fill(sx, y, sx + size, y + 2, ARGB.opaque(accent));
			}
			if (locked) {
				graphics.centeredText(client.font, Component.literal("II"), sx + size / 2, y + size / 2 - 4, 0xFF9C93A8);
			}
			Component label = slot == AbilitySlot.PASSIVE ? Component.translatable("hud.tides.passive")
					: i(keys.get(), slot == AbilitySlot.UTILITY ? 0 : 1);
			graphics.centeredText(client.font, label, sx + size / 2, y + size + 3, locked ? 0xFF6A6478 : 0xFFD8D0E8);
		}
		if (!cross && patron.equals("arbiter")) {
			// Sword-block charges: five pips over the passive slot.
			int held = player.getAttachedOrElse(dev.grimm.tides.ability.AbilityState.PARRIES, 0);
			for (int pip = 0; pip < parryMax; pip++) {
				int px = x + 1 + pip * 6;
				graphics.fill(px, y - 7, px + 5, y - 2, pip < held ? ARGB.opaque(accent) : 0xA0201A28);
			}
		}
		if (!cross && patron.equals("hermit")) {
			// Residue: three pips over the passive slot.
			int held = player.getAttachedOrElse(dev.grimm.tides.ability.AbilityState.RESIDUES, 0);
			for (int pip = 0; pip < 3; pip++) {
				int px = x + 1 + pip * 8;
				graphics.fill(px, y - 7, px + 7, y - 2, pip < held ? ARGB.opaque(accent) : 0xA0201A28);
			}
		}
		int wounds = dev.grimm.tides.patron.Wounds.get(player);
		int top = y - 12;
		if (showSlots && wounds > 0) {
			Component text = Component.translatable("hud.tides.wounds", wounds);
			graphics.text(client.font, text, x + total - client.font.width(text), top, 0xFFFF7A6A, true);
			top -= 10;
		}
		if (showSlots && CombatTracker.inCombat(player)) {
			Component text = Component.translatable("hud.tides.combat", time(CombatTracker.secondsLeft(player) * 20));
			graphics.text(client.font, text, x + total - client.font.width(text), top, 0xFFFF7A6A, true);
		}
	}

	/** The class's charge count (parry charges, residue) as small pips just above the crosshair. */
	private static void drawCrosshairCharges(GuiGraphicsExtractor graphics, LocalPlayer player, TotemItem totem) {
		String patron = totem.patron().id().getPath();
		int held;
		int max;
		int colour;
		if (patron.equals("arbiter")) {
			held = player.getAttachedOrElse(dev.grimm.tides.ability.AbilityState.PARRIES, 0);
			max = parryMax;
			colour = 0xE0B84A;
		} else if (patron.equals("hermit")) {
			held = player.getAttachedOrElse(dev.grimm.tides.ability.AbilityState.RESIDUES, 0);
			max = 3;
			colour = 0x6A78E0;
		} else {
			return;
		}
		int pip = 3;
		int gap = 2;
		int width = max * pip + (max - 1) * gap;
		int x = graphics.guiWidth() / 2 - width / 2;
		int y = graphics.guiHeight() / 2 - 16;
		for (int i = 0; i < max; i++) {
			int px = x + i * (pip + gap);
			graphics.fill(px - 1, y - 1, px + pip + 1, y + pip + 1, 0x90000000);
			graphics.fill(px, y, px + pip, y + pip, i < held ? ARGB.opaque(colour) : 0xA0302A38);
		}
	}

	private static Component i(List<KeyMapping> keys, int index) {
		return index < keys.size() ? keys.get(index).getTranslatedKeyMessage() : Component.empty();
	}


	private static String time(long ticks) {
		long seconds = Math.max(0, (ticks + 19) / 20);
		return seconds >= 60 ? String.format("%d:%02d", seconds / 60, seconds % 60) : seconds + "s";
	}
}
