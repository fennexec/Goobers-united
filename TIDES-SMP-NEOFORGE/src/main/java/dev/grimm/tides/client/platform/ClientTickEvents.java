package dev.grimm.tides.client.platform;

import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Once per client tick, after the game has ticked. */
public final class ClientTickEvents {

	@FunctionalInterface
	public interface EndTick {
		void onEndTick(Minecraft client);
	}

	public static final Registrar END_CLIENT_TICK = new Registrar();

	private ClientTickEvents() {}

	public static final class Registrar {
		public void register(EndTick listener) {
			NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> listener.onEndTick(Minecraft.getInstance()));
		}
	}
}
