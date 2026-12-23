package dev.nextech.client;

import dev.nextech.mod.sync.LaptopActionPayload;
import dev.nextech.mod.sync.LaptopActionPayload.Action;
import dev.nextech.mod.sync.LaptopScreenPayload;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The built-in Network application: the reachable devices, with ping. Scrolls with the wheel or ▲▼. */
final class NetworkWindow implements WindowContent {
	private static final int ROW = 14;

	private final LaptopHost host;
	private final List<Button> pings = new ArrayList<>();
	private Button pingAll;
	private Button up;
	private Button down;
	private int rows = 6;
	private int scroll;

	NetworkWindow(LaptopHost host) {
		this.host = host;
	}

	@Override
	public void init(Rect r) {
		pings.clear();
		rows = Math.max(1, (r.height() - 18 - 24) / ROW);
		for (int i = 0; i < rows; i++) {
			int row = i;
			pings.add(host.add(Button.builder(Component.literal("Ping"), b -> {
				int index = scroll + row;
				List<LaptopScreenPayload.Peer> devices = host.data().devices();
				if (index < devices.size()) {
					host.act(new LaptopActionPayload(host.data().pos(), Action.PING, Optional.of(devices.get(index).id()), 0, ""));
				}
			}).bounds(r.x1() - 40, r.y0() + 16 + i * ROW, 40, 13).build()));
		}
		pingAll = host.add(Button.builder(Component.literal("Ping all"), b -> host.act(LaptopActionPayload.of(host.data().pos(), Action.PING)))
				.bounds(r.x1() - 60, r.y0() - 1, 60, 13).build());
		up = host.add(Button.builder(Component.literal("▲"), b -> scroll(1)).bounds(r.x1() - 82, r.y0() - 1, 18, 13).build());
		down = host.add(Button.builder(Component.literal("▼"), b -> scroll(-1)).bounds(r.x1() - 102, r.y0() - 1, 18, 13).build());
	}

	@Override
	public void detach() {
		pings.clear();
		pingAll = null;
	}

	@Override
	public boolean scroll(double amount) {
		int size = host.data().devices().size();
		int next = Math.max(0, Math.min(Math.max(0, size - rows), scroll - (int) Math.signum(amount)));
		boolean moved = next != scroll;
		scroll = next;
		refresh();
		return moved;
	}

	@Override
	public void refresh() {
		List<LaptopScreenPayload.Peer> devices = host.data().devices();
		scroll = Math.max(0, Math.min(scroll, devices.size() - rows));
		if (pingAll == null) {
			return;
		}
		pingAll.active = !devices.isEmpty();
		up.visible = devices.size() > rows;
		down.visible = devices.size() > rows;
		for (int i = 0; i < pings.size(); i++) {
			pings.get(i).visible = scroll + i < devices.size();
		}
	}

	@Override
	public void dispose() {
		scroll = 0;
	}

	@Override
	public void render(GuiGraphics g, Rect r) {
		Font font = host.font();
		LaptopScreenPayload data = host.data();
		int x = r.x0();
		int y = r.y0();
		g.drawString(font, "Reachable devices (" + data.devices().size() + ")", x, y + 2, LaptopScreen.DIM, false);
		if (data.devices().isEmpty()) {
			g.drawString(font, "Nothing reachable. Cable the laptop to a router,", x, y + 18, LaptopScreen.TEXT, false);
			g.drawString(font, "or move it near an access point.", x, y + 30, LaptopScreen.TEXT, false);
			g.drawString(font, "Connection: " + font.plainSubstrByWidth(data.connection(), r.width() - 70), x, y + 48,
					LaptopScreen.isDown(data.connection()) ? LaptopScreen.RED : LaptopScreen.DIM, false);
		} else {
			for (int i = 0; i < rows && scroll + i < data.devices().size(); i++) {
				LaptopScreenPayload.Peer peer = data.devices().get(scroll + i);
				int ry = y + 19 + i * ROW;
				g.drawString(font, peer.laptop() ? "▣" : "□", x, ry, peer.laptop() ? LaptopScreen.GREEN : LaptopScreen.CYAN, false);
				g.drawString(font, font.plainSubstrByWidth(peer.name(), 130), x + 10, ry, LaptopScreen.TEXT, false);
				g.drawString(font, peer.address(), x + 146, ry, LaptopScreen.CYAN, false);
				g.drawString(font, peer.routers() == 0 ? "local" : peer.routers() + " hop" + (peer.routers() > 1 ? "s" : ""), x + 226, ry,
						LaptopScreen.DIM, false);
			}
		}
		LaptopHost.drawLog(g, font, data.log(), x, r.y1() - 20, 2, r.width());
	}
}
