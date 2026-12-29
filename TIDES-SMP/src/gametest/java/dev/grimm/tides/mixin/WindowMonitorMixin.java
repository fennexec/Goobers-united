package dev.grimm.tides.mixin;

import com.mojang.blaze3d.platform.Window;
import org.lwjgl.sdl.SDLVideo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Development only: the game window opens on the chosen monitor instead of the primary one
 * ({@code -Dtides.monitor=secondary}, the default, {@code primary}, or a 1-based number). The window
 * is created hidden and placed before it is shown, which a window manager honours only for X11
 * windows: run with {@code SDL_VIDEO_DRIVER=x11}. {@link dev.grimm.tides.WindowCheck} confirms it.
 */
@Mixin(Window.class)
public abstract class WindowMonitorMixin {

	@Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/sdl/SDLVideo;SDL_GetPrimaryDisplay()I"))
	private int tides$chosenMonitor() {
		int primary = SDLVideo.SDL_GetPrimaryDisplay();
		String wanted = System.getProperty("tides.monitor", "secondary");
		java.nio.IntBuffer displays = SDLVideo.SDL_GetDisplays();
		if (displays == null || displays.remaining() == 0 || wanted.equals("primary")) {
			return primary;
		}
		if (wanted.matches("\\d+")) {
			int index = Integer.parseInt(wanted) - 1;
			return index >= 0 && index < displays.remaining() ? displays.get(index) : primary;
		}
		for (int i = 0; i < displays.remaining(); i++) {
			if (displays.get(i) != primary) {
				return displays.get(i);
			}
		}
		return primary;
	}
}
