package dev.grimm.tides.devtools.mixin;

import com.mojang.blaze3d.platform.Window;
import dev.grimm.tides.devtools.DevTools;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The window opens centred on the chosen monitor instead of the primary one. It is created hidden
 * and shown once in place, so it never appears where the window manager would first put it.
 * Development only; needs NeoForge's early loading window turned off, which would open first.
 */
@Mixin(Window.class)
public abstract class WindowMonitorMixin {

	@Shadow
	@Final
	private long window;

	@Shadow
	private int x;

	@Shadow
	private int y;

	@Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwGetPrimaryMonitor()J"))
	private long tides$chosenMonitor() {
		return DevTools.monitor();
	}

	@Inject(method = "<init>", at = @At(value = "INVOKE",
			target = "Lnet/neoforged/fml/loading/ImmediateWindowHandler;setupMinecraftWindow(Ljava/util/function/IntSupplier;Ljava/util/function/IntSupplier;Ljava/util/function/Supplier;Ljava/util/function/LongSupplier;)J"))
	private void tides$createHidden(CallbackInfo info) {
		GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
	}

	@Inject(method = "<init>", at = @At("RETURN"))
	private void tides$showInPlace(CallbackInfo info) {
		if (GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_VISIBLE) == GLFW.GLFW_FALSE) {
			// Placing a hidden window also tells the window manager to keep that place when it is shown.
			GLFW.glfwSetWindowPos(window, x, y);
			GLFW.glfwShowWindow(window);
			DevTools.keepOnMonitor(window, x, y);
		}
	}
}
