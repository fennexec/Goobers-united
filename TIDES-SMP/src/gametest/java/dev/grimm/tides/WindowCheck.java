package dev.grimm.tides;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import org.lwjgl.sdl.SDLVideo;

/**
 * Development only: reports where the game window really is, and stops the game if the window
 * manager left it on the primary monitor when a secondary one was asked for.
 */
public class WindowCheck implements ClientModInitializer {

	private boolean checked;

	@Override
	public void onInitializeClient() {
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (checked || client.getWindow() == null || client.level == null) {
				return;
			}
			checked = true;
			int x = client.getWindow().getX();
			int y = client.getWindow().getY();
			int display = SDLVideo.SDL_GetDisplayForWindow(client.getWindow().handle());
			String name = SDLVideo.SDL_GetDisplayName(display);
			dev.grimm.tides.TidesSMP.LOGGER.info("WindowCheck: window at {},{} on display {} ({})", x, y, display, name);
			if (System.getProperty("tides.monitor", "secondary").equals("secondary")
					&& display == SDLVideo.SDL_GetPrimaryDisplay()) {
				throw new IllegalStateException("The game window is on the primary monitor, not the second one");
			}
		});
	}
}
