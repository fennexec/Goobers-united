package dev.grimm.tides;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import org.lwjgl.glfw.GLFW;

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
			long monitor = monitorAt(x + client.getWindow().getScreenWidth() / 2, y + client.getWindow().getScreenHeight() / 2);
			String name = monitor == 0 ? "none" : GLFW.glfwGetMonitorName(monitor);
			dev.grimm.tides.TidesSMP.LOGGER.info("WindowCheck: window at {},{} on monitor {}", x, y, name);
			if (System.getProperty("tides.monitor", "secondary").equals("secondary")
					&& monitor == GLFW.glfwGetPrimaryMonitor()) {
				throw new IllegalStateException("The game window is on the primary monitor, not the second one");
			}
		});
	}

	/** The monitor that shows this point of the desktop, or 0. */
	private static long monitorAt(int x, int y) {
		org.lwjgl.PointerBuffer monitors = GLFW.glfwGetMonitors();
		for (int i = 0; monitors != null && i < monitors.remaining(); i++) {
			int[] left = {0};
			int[] top = {0};
			GLFW.glfwGetMonitorPos(monitors.get(i), left, top);
			var mode = GLFW.glfwGetVideoMode(monitors.get(i));
			if (mode != null && x >= left[0] && x < left[0] + mode.width() && y >= top[0] && y < top[0] + mode.height()) {
				return monitors.get(i);
			}
		}
		return 0;
	}
}
