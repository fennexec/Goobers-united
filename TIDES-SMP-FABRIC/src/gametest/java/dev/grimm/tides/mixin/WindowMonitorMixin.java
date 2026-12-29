package dev.grimm.tides.mixin;

import com.mojang.blaze3d.platform.Window;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Development only: the game window opens on the chosen monitor instead of the primary one
 * ({@code -Dtides.monitor=secondary}, the default, {@code primary}, or a 1-based number). A window
 * manager honours that only for X11 windows, which is what Minecraft 1.21.9 opens on Linux.
 * {@link dev.grimm.tides.WindowCheck} confirms it.
 */
@Mixin(Window.class)
public abstract class WindowMonitorMixin {
	@Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwGetPrimaryMonitor()J", remap = false))
	private long tides$chosenMonitor() {
		long primary = GLFW.glfwGetPrimaryMonitor();
		String wanted = System.getProperty("tides.monitor", "secondary");
		org.lwjgl.PointerBuffer monitors = GLFW.glfwGetMonitors();
		if (monitors == null || monitors.remaining() == 0 || wanted.equals("primary")) {
			return primary;
		}
		if (wanted.matches("\\d+")) {
			int index = Integer.parseInt(wanted) - 1;
			return index >= 0 && index < monitors.remaining() ? monitors.get(index) : primary;
		}
		for (int i = 0; i < monitors.remaining(); i++) {
			if (monitors.get(i) != primary) {
				return monitors.get(i);
			}
		}
		return primary;
	}
}
