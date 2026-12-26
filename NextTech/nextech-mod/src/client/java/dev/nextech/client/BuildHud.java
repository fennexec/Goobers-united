package dev.nextech.client;

import dev.nextech.mod.api.machine.BuildPlan;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.content.kit.Materials;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** Beside the crosshair, for whoever looks at an unfinished machine: the next piece and what it takes, or how to fasten the loose one. */
public final class BuildHud {
	private static @Nullable MachineKitBlockEntity machine;
	private static BuildPlan.@Nullable Part part;
	private static int[] have = {};
	private static boolean ready;

	private BuildHud() {
	}

	static void register() {
		HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, ResourceLocation.fromNamespaceAndPath("nextech", "building"), BuildHud::draw);
	}

	/** @return the unfinished machine the player looks at, or {@code null} */
	public static @Nullable MachineKitBlockEntity machine() {
		return machine;
	}

	/** @return whether the player carries all that the next piece takes */
	public static boolean ready() {
		return ready;
	}

	/** @return the next piece of that machine as it would be made now, or {@code null} if one is loose */
	static BuildPlan.@Nullable Part part() {
		return part;
	}

	static void tick(Minecraft client) {
		MachineKitBlockEntity seen = client.player == null ? null : HandWork.machine() != null ? HandWork.machine() : HandWork.seen();
		machine = seen == null || seen.finished() ? null : seen;
		part = null;
		ready = false;
		if (machine == null || machine.loose().isPresent()) {
			return;
		}
		ItemStack held = client.player.getMainHandItem();
		part = machine.nextStep().map(s -> s.better(held).orElse(s.parts().getFirst())).orElse(null);
		if (part != null) {
			have = Materials.count(client.player.getInventory(), part.needs());
			ready = true;
			for (int i = 0; i < have.length; i++) {
				ready &= have[i] >= part.needs().get(i).count();
			}
			ready |= client.player.isCreative();
		}
	}

	private static void draw(GuiGraphics g, DeltaTracker delta) {
		Minecraft client = Minecraft.getInstance();
		MachineKitBlockEntity shown = machine;
		if (shown == null || client.screen != null || client.options.hideGui || shown.isRemoved()) {
			return;
		}
		Font font = client.font;
		int all = shown.plan().steps().size();
		BuildPlan.Step loose = shown.loose().orElse(null);
		int room = g.guiWidth() / 2 - 24; // at the edge: the hands work in the middle
		if (loose != null) {
			Component name = shown.part(loose.id()).orElse(loose.parts().getFirst()).name();
			int done = 0;
			for (int i = 0; i < loose.work(); i++) {
				done += HandWork.open(shown, i) ? 0 : 1;
			}
			Component text = Component.literal(HandWork.machine() == shown ? loose.fasten().text() : "");
			int wide = Math.min(room, 150);
			List<net.minecraft.util.FormattedCharSequence> lines = font.split(text, wide - 8);
			int x = g.guiWidth() - wide - 8;
			int high = 27 + 10 * lines.size();
			int y = g.guiHeight() / 2 - high / 2;
			box(g, x, y, wide, high);
			g.drawString(font, name, x + 4, y + 4, DevicePanel.AMBER_HI);
			dots(g, x + 4, y + 16, loose.work(), done, HandWork.machine() == shown && HandWork.spot() >= 0 ? HandWork.progress() : 0);
			for (int i = 0; i < lines.size(); i++) {
				g.drawString(font, lines.get(i), x + 4, y + 25 + 10 * i, DevicePanel.TEXT);
			}
			return;
		}
		BuildPlan.Part next = part;
		if (next == null) {
			return;
		}
		int number = 1 + (int) shown.plan().steps().stream().filter(s -> shown.part(s.id()).isPresent()).count();
		String foot = "Piece " + number + " of " + all + (ready ? ": use to add" : "");
		int wide = Math.max(font.width(foot), font.width(next.name())) + 8;
		for (BuildPlan.Need need : next.needs()) {
			wide = Math.max(wide, font.width(need.shown().getHoverName()) + 62);
		}
		wide = Math.min(wide, room);
		int x = g.guiWidth() - wide - 8;
		int high = 28 + 17 * next.needs().size();
		int y = g.guiHeight() / 2 - high / 2;
		box(g, x, y, wide, high);
		g.drawString(font, next.name(), x + 4, y + 4, DevicePanel.AMBER_HI);
		for (int i = 0; i < next.needs().size() && i < have.length; i++) {
			BuildPlan.Need need = next.needs().get(i);
			boolean enough = client.player != null && client.player.isCreative() || have[i] >= need.count();
			int row = y + 15 + 17 * i;
			ItemStack stack = need.shown();
			g.renderItem(stack, x + 3, row);
			g.drawString(font, have[i] + "/" + need.count(), x + 22, row + 4, enough ? DevicePanel.GREEN : DevicePanel.RED);
			g.drawString(font, font.plainSubstrByWidth(stack.getHoverName().getString(), wide - 56), x + 52, row + 4, enough ? DevicePanel.TEXT : DevicePanel.DIM);
		}
		g.drawString(font, foot, x + 4, y + high - 11, ready ? DevicePanel.TEXT : DevicePanel.DIM);
	}

	private static void box(GuiGraphics g, int x, int y, int wide, int high) {
		g.fill(x, y, x + wide, y + high, 0xB8101114);
		g.fill(x, y, x + 1, y + high, DevicePanel.AMBER);
	}

	/** A box for each spot: done, in work, open. */
	private static void dots(GuiGraphics g, int x, int y, int count, int done, float now) {
		for (int i = 0; i < count; i++) {
			g.fill(x + i * 8, y, x + i * 8 + 6, y + 5, 0xFF3A4048);
			float full = i < done ? 1 : i == done ? now : 0;
			g.fill(x + i * 8, y, x + i * 8 + Math.round(6 * full), y + 5, i < done ? DevicePanel.GREEN : DevicePanel.AMBER);
		}
	}
}
