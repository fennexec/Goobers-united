package dev.nextech.client;

import dev.nextech.mod.content.network.LaptopState;
import dev.nextech.mod.sync.LaptopActionPayload;
import dev.nextech.mod.sync.LaptopActionPayload.Action;
import dev.nextech.mod.sync.LaptopScreenPayload;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Optional;

/** The built-in Status application: power, battery, address, connection; the owner renames the laptop here. */
final class StatusWindow implements WindowContent {
	private final LaptopHost host;
	private @Nullable EditBox hostname;
	private @Nullable Button rename;
	/** What the player typed, kept while the window is unfocused; null follows the server. */
	private @Nullable String typed;

	StatusWindow(LaptopHost host) {
		this.host = host;
	}

	@Override
	public void init(Rect r) {
		Font font = host.font();
		hostname = host.add(new EditBox(font, r.x0() + 70, r.y0() + 92, 130, 16, Component.literal("Hostname")));
		hostname.setMaxLength(LaptopState.MAX_HOSTNAME);
		hostname.setValue(typed != null ? typed : host.data().hostname());
		hostname.setResponder(v -> typed = v);
		rename = host.add(Button.builder(Component.literal("Rename"), b -> {
			host.act(new LaptopActionPayload(host.data().pos(), Action.RENAME, Optional.empty(), 0, hostname.getValue()));
			typed = null;
		}).bounds(r.x0() + 204, r.y0() + 92, 56, 16).build());
	}

	@Override
	public void detach() {
		hostname = null;
		rename = null;
	}

	@Override
	public void refresh() {
		if (hostname != null && rename != null) {
			boolean may = host.data().canConfigure();
			hostname.visible = may;
			rename.visible = may;
		}
	}

	@Override
	public void dispose() {
		typed = null;
	}

	@Override
	public void render(GuiGraphics g, Rect r) {
		Font font = host.font();
		LaptopScreenPayload data = host.data();
		int x = r.x0();
		int y = r.y0();
		int width = r.width() - 80;
		LaptopHost.label(g, font, x, y, "Power", "on, using " + data.draw() + " FE/t", LaptopScreen.TEXT);
		LaptopHost.label(g, font, x, y + 12, "Battery", String.format(Locale.ROOT, "%d%%  (%,d / %,d FE)", LaptopScreen.percent(data),
				data.stored(), data.capacity()), LaptopScreen.batteryColor(data));
		LaptopHost.label(g, font, x, y + 24, "Supply", supply(data), data.gridIn() >= data.draw() ? LaptopScreen.GREEN
				: data.stored() > 0 ? LaptopScreen.AMBER : LaptopScreen.RED);
		LaptopHost.label(g, font, x, y + 44, "Address", font.plainSubstrByWidth(data.address(), width),
				!data.address().isEmpty() && Character.isDigit(data.address().charAt(0)) ? LaptopScreen.CYAN : LaptopScreen.AMBER);
		LaptopHost.label(g, font, x, y + 56, "Connection", font.plainSubstrByWidth(data.connection(), width),
				LaptopScreen.isDown(data.connection()) ? LaptopScreen.RED : LaptopScreen.TEXT);
		LaptopHost.label(g, font, x, y + 68, "Reachable", data.devices().size() + " device(s)", LaptopScreen.TEXT);
		if (data.canConfigure()) {
			g.drawString(font, "Hostname", x, y + 96, LaptopScreen.DIM, false);
		} else {
			LaptopHost.label(g, font, x, y + 96, "Hostname", data.hostname(), LaptopScreen.TEXT);
		}
		LaptopHost.drawLog(g, font, data.log(), x, y + 116, Math.max(1, (r.y1() - y - 116) / 10), r.width());
	}

	private static String supply(LaptopScreenPayload data) {
		if (data.gridIn() >= data.draw() && data.gridIn() > 0) {
			long spare = data.gridIn() - data.draw();
			return "cables, " + data.gridIn() + " FE/t" + (spare > 0 ? " (charging +" + spare + ")" : "");
		}
		if (data.stored() <= 0) {
			return "none";
		}
		long perTick = data.draw() - data.gridIn();
		long seconds = perTick <= 0 ? 0 : data.stored() / perTick / 20;
		return "battery, about " + (seconds >= 60 ? seconds / 60 + " min" : seconds + " s") + " left";
	}
}
