package dev.grimm.tides.client.ability;

import dev.grimm.tides.ability.AbilityRegistry;
import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.ability.AbilityState;
import dev.grimm.tides.ability.LoadoutService;
import dev.grimm.tides.combat.CombatTracker;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.patron.abilities.Arbiter;
import dev.grimm.tides.patron.abilities.Hermit;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * What a player needs to see at a glance: a row of slots at the bottom right (passive, skill,
 * ultimate), each with its icon, key and state, plus charges, wounds and the combat timer.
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
		return net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("tides-client.json");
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

	/** The key of the skill or the ultimate, as bound now. */
	public static Component keyLabel(AbilitySlot slot) {
		return i(keys.get(), slot == AbilitySlot.UTILITY ? 0 : 1);
	}

	public static void draw(GuiGraphics graphics) {
		Minecraft client = Minecraft.getInstance();
		LocalPlayer player = client.player;
		if (player == null || player.isSpectator() || client.getDebugOverlay().showDebugScreen() || client.options.hideGui) {
			return;
		}
		if (hidden || !LoadoutService.hasAny(player)) {
			return;
		}
		drawSlots(graphics, client, player, !chargesOnly, chargesAtCrosshair);
		if (chargesAtCrosshair) {
			drawCrosshairCharges(graphics, player);
		}
	}

	/** The longest wait seen for each ability, to draw how much of it is left. */
	private static final Map<ResourceLocation, Long> LONGEST = new java.util.HashMap<>();

	/** A charge count shown with the passive: how many, at most, and in which colour. */
	private record Charges(int held, int max, int colour) {}

	/** Keen Guard's parry charges, or the Cocktail's residue, whichever is equipped (Keen Guard first). */
	private static @Nullable Charges charges(LocalPlayer player) {
		if (LoadoutService.has(player, Arbiter.KEEN_GUARD)) {
			return new Charges(dev.grimm.tides.platform.Attach.get(player, AbilityState.PARRIES, 0), parryMax, 0xE0B84A);
		}
		if (LoadoutService.has(player, Hermit.COCKTAIL)) {
			return new Charges(dev.grimm.tides.platform.Attach.get(player, AbilityState.RESIDUES, 0), 3, 0x6A78E0);
		}
		return null;
	}

	/** The colour of a patron's frames on the HUD. */
	private static int accent(AbilityRegistry.Entry entry) {
		return switch (entry.patron().id().getPath()) {
			case "arbiter" -> 0xE0B84A;
			case "bulwark" -> 0x7FA8C9;
			case "drifter" -> 0x7FBF6A;
			case "marauder" -> 0xC8553D;
			case "farsight" -> 0x4FB8B0;
			case "hermit" -> 0x6A78E0;
			case "wraith" -> 0xA8B0BC;
			default -> 0xB07CE0;
		};
	}

	/**
	 * The Nightfarer-style display: a row of square slots at the bottom right, one for each chosen
	 * ability (passive, skill, ultimate), each with its icon, its key and its state.
	 */
	private static void drawSlots(GuiGraphics graphics, Minecraft client, LocalPlayer player, boolean showSlots,
			boolean cross) {
		long now = player.level().getGameTime();
		Map<ResourceLocation, Long> cooldowns = dev.grimm.tides.platform.Attach.get(player, TidesAttachments.COOLDOWNS, Map.of());
		int size = 30;
		int gap = 5;
		int total = 3 * size + 2 * gap;
		int x = graphics.guiWidth() - total - 8;
		int y = graphics.guiHeight() - size - 24;
		int value = Math.min(resonanceMax, dev.grimm.tides.patron.Resonance.value(player));
		boolean full = resonanceMax > 0 && value >= resonanceMax;
		int index = 0;
		for (AbilitySlot slot : AbilitySlot.values()) {
			AbilityRegistry.Entry entry = LoadoutService.equipped(player, slot);
			if (entry == null || !showSlots) {
				continue;
			}
			Ability ability = entry.ability();
			int accent = accent(entry);
			int sx = x + index * (size + gap);
			index++;
			boolean ultimate = ability.usesGauge();
			long wait = AbilityService.unlimited(player) ? 0 : cooldowns.getOrDefault(ability.id(), 0L) - now;
			if (wait > 0) {
				LONGEST.merge(ability.id(), wait, Math::max);
			} else {
				LONGEST.remove(ability.id());
			}
			boolean ready = slot != AbilitySlot.PASSIVE && (ultimate ? full || AbilityService.unlimited(player) : wait <= 0);
			int border = ready ? FastColor.ARGB32.opaque(accent) : slot == AbilitySlot.PASSIVE
					? FastColor.ARGB32.opaque(accent) & 0xFFB0B0B0 : 0xFF6A6478;
			graphics.fill(sx - 1, y - 1, sx + size + 1, y + size + 1, border);
			graphics.fill(sx, y, sx + size, y + size, 0xE0120E18);
			AbilityIcons.draw(graphics, entry, sx + 7, y + 7, 16, wait > 0 ? 0xAAFFFFFF : 0xFFFFFFFF);
			if (ultimate && resonanceMax > 0 && !full) {
				// The Art gauge fills from the bottom of the ultimate's slot.
				int fill = (size * value) / resonanceMax;
				graphics.fill(sx, y + size - fill, sx + size, y + size, 0x6050A0FF);
			}
			if (wait > 0) {
				long longest = Math.max(wait, LONGEST.getOrDefault(ability.id(), wait));
				int cover = (int) (size * wait / longest);
				graphics.fill(sx, y, sx + size, y + cover, 0xB0000000);
				graphics.drawCenteredString(client.font, Component.literal(time(wait)), sx + size / 2, y + size / 2 - 4, 0xFFFFFFFF);
			}
			if (ready && (now / 6) % 2 == 0 && ultimate) {
				graphics.fill(sx, y, sx + size, y + 2, FastColor.ARGB32.opaque(accent));
			}
			Component label = slot == AbilitySlot.PASSIVE ? Component.translatable("hud.tides.passive") : keyLabel(slot);
			graphics.drawCenteredString(client.font, label, sx + size / 2, y + size + 3, 0xFFD8D0E8);
		}
		Charges charges = charges(player);
		if (!cross && showSlots && charges != null) {
			// Charges as pips over the first slot.
			int pip = Math.max(4, Math.min(7, (size - charges.max()) / charges.max()));
			for (int i = 0; i < charges.max(); i++) {
				int px = x + 1 + i * (pip + 1);
				graphics.fill(px, y - 7, px + pip, y - 2, i < charges.held() ? FastColor.ARGB32.opaque(charges.colour()) : 0xA0201A28);
			}
		}
		int wounds = dev.grimm.tides.patron.Wounds.get(player);
		int top = y - 12;
		if (showSlots && wounds > 0) {
			Component text = Component.translatable("hud.tides.wounds", wounds);
			graphics.drawString(client.font, text, x + total - client.font.width(text), top, 0xFFFF7A6A, true);
			top -= 10;
		}
		if (showSlots && CombatTracker.inCombat(player)) {
			Component text = Component.translatable("hud.tides.combat", time(CombatTracker.secondsLeft(player) * 20));
			graphics.drawString(client.font, text, x + total - client.font.width(text), top, 0xFFFF7A6A, true);
		}
	}

	/** The charge count (parry charges, residue) as small pips just above the crosshair. */
	private static void drawCrosshairCharges(GuiGraphics graphics, LocalPlayer player) {
		Charges charges = charges(player);
		if (charges == null) {
			return;
		}
		int pip = 3;
		int gap = 2;
		int width = charges.max() * pip + (charges.max() - 1) * gap;
		int x = graphics.guiWidth() / 2 - width / 2;
		int y = graphics.guiHeight() / 2 - 16;
		for (int i = 0; i < charges.max(); i++) {
			int px = x + i * (pip + gap);
			graphics.fill(px - 1, y - 1, px + pip + 1, y + pip + 1, 0x90000000);
			graphics.fill(px, y, px + pip, y + pip, i < charges.held() ? FastColor.ARGB32.opaque(charges.colour()) : 0xA0302A38);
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
