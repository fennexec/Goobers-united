package dev.nextech.client;

import dev.nextech.mod.content.network.TerminalState;
import dev.nextech.mod.sync.LaptopActionPayload;
import dev.nextech.mod.sync.LaptopActionPayload.Action;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/** The built-in Redstone application: a pulse to every reachable terminal on a channel. */
final class RedstoneWindow implements WindowContent {
	private final LaptopHost host;
	private int channel;
	private @Nullable Button channelButton;

	RedstoneWindow(LaptopHost host) {
		this.host = host;
	}

	@Override
	public void init(Rect r) {
		channelButton = host.add(Button.builder(Component.empty(), b -> {
			channel = (channel + 1) % TerminalState.CHANNELS;
			refresh();
		}).bounds(r.x0(), r.y0() + 44, 100, 18).build());
		host.add(Button.builder(Component.literal("Send pulse"),
				b -> host.act(new LaptopActionPayload(host.data().pos(), Action.SIGNAL, Optional.empty(), channel, "")))
				.bounds(r.x0() + 106, r.y0() + 44, 100, 18).build());
	}

	@Override
	public void detach() {
		channelButton = null;
	}

	@Override
	public void dispose() {
		channel = 0;
	}

	@Override
	public void refresh() {
		if (channelButton != null) {
			channelButton.setMessage(Component.literal("Channel: " + channel));
		}
	}

	@Override
	public void render(GuiGraphics g, Rect r) {
		Font font = host.font();
		int x = r.x0();
		int y = r.y0();
		g.drawString(font, "Remote redstone", x, y + 2, LaptopScreen.DIM, false);
		g.drawString(font, "Send a pulse to every reachable terminal on a channel.", x, y + 16, LaptopScreen.TEXT, false);
		g.drawString(font, "Sneak-use a terminal to change its channel.", x, y + 28, LaptopScreen.DIM, false);
		long terminals = host.data().devices().stream().filter(p -> !p.laptop()).count();
		g.drawString(font, terminals + " terminal(s) reachable", x, y + 70, terminals > 0 ? LaptopScreen.TEXT : LaptopScreen.AMBER, false);
		LaptopHost.drawLog(g, font, host.data().log(), x, r.y1() - 20, 2, r.width());
	}
}
