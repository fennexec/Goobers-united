package dev.grimm.tides.devtools;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import com.mojang.logging.LogUtils;
import dev.grimm.tides.devtools.mixin.MouseHandlerAccessor;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.PointerBuffer;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWVidMode;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * Development-only client helpers, never shipped in the TIDES jar.
 *
 * <p>The game window opens on the chosen monitor: {@code -Dtides.monitor=secondary} (the default),
 * {@code primary}, or a 1-based monitor number.
 *
 * <p>A script written to {@code <game dir>/devtools/requests} is run line by line, one step per tick
 * (write it elsewhere and move it there, so that it is never read half written):
 * <ul>
 * <li>{@code wait <ticks>}</li>
 * <li>{@code until joined|noscreen|screen <SimpleClassName> [<ticks>]}: waits for that, at most
 * {@code ticks} (default 600)</li>
 * <li>{@code shot <name>}: saves {@code screenshots/<name>.png}</li>
 * <li>{@code cmd <command>}: sends a command as the player, without the slash</li>
 * <li>{@code tap <key>} or {@code hold <key> <ticks>}: a key mapping such as {@code key.tides.equipment},
 * or a key such as {@code key.keyboard.escape}, pressed as if on the keyboard</li>
 * <li>{@code camera first|back|front}</li>
 * <li>{@code mouse <x> <y>}: puts the pointer at a point of the GUI, in GUI pixels</li>
 * <li>{@code click <x> <y>}: there, and a left click on the open screen</li>
 * <li>{@code slot <index> [quick]}: a left click (or shift-click) on that slot of the open container</li>
 * <li>{@code clean}: clears the chat and the toasts</li>
 * <li>{@code mark <name>}: writes {@code devtools/marks/<name>} with the state of the client</li>
 * <li>{@code quit}</li>
 * </ul>
 * Lines starting with {@code #} are skipped.
 */
@Mod(value = "tides_devtools", dist = Dist.CLIENT)
public class DevTools {

	private static final Logger LOGGER = LogUtils.getLogger();

	private final Deque<String> script = new ArrayDeque<>();
	private final List<Release> releases = new ArrayList<>();
	private int waiting;
	private java.util.function.Predicate<Minecraft> until;
	private String untilText;

	private record Release(InputConstants.Key key, int[] ticks) {}

	public DevTools() {
		NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> tick(Minecraft.getInstance()));
	}

	/** The monitor the window opens on. */
	public static long monitor() {
		long primary = GLFW.glfwGetPrimaryMonitor();
		PointerBuffer monitors = GLFW.glfwGetMonitors();
		String wanted = System.getProperty("tides.monitor", "secondary");
		if (monitors == null || monitors.limit() == 0 || wanted.equals("primary")) {
			return primary;
		}
		if (wanted.matches("\\d+")) {
			int index = Integer.parseInt(wanted) - 1;
			return index >= 0 && index < monitors.limit() ? monitors.get(index) : primary;
		}
		for (int i = 0; i < monitors.limit(); i++) {
			if (monitors.get(i) != primary) {
				return monitors.get(i);
			}
		}
		return primary;
	}

	/**
	 * Checks that the window manager left the shown window on the chosen monitor, moving it back if
	 * not. If it will not stay there, the window is hidden again and the game stops.
	 */
	public static void keepOnMonitor(long window, int x, int y) {
		long monitor = monitor();
		int[] left = new int[1];
		int[] top = new int[1];
		GLFW.glfwGetMonitorPos(monitor, left, top);
		GLFWVidMode mode = GLFW.glfwGetVideoMode(monitor);
		for (int attempt = 0; attempt < 20; attempt++) {
			int[] wx = new int[1];
			int[] wy = new int[1];
			GLFW.glfwGetWindowPos(window, wx, wy);
			if (mode == null || wx[0] >= left[0] && wx[0] < left[0] + mode.width()
					&& wy[0] >= top[0] && wy[0] < top[0] + mode.height()) {
				LOGGER.info("DevTools: window at {},{} on {}", wx[0], wy[0], GLFW.glfwGetMonitorName(monitor));
				return;
			}
			GLFW.glfwSetWindowPos(window, x, y);
			try {
				Thread.sleep(50);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
		GLFW.glfwHideWindow(window);
		throw new IllegalStateException("DevTools: the window manager keeps the game window off "
				+ GLFW.glfwGetMonitorName(monitor));
	}

	private void tick(Minecraft client) {
		releases.removeIf(release -> {
			if (--release.ticks[0] > 0) {
				return false;
			}
			press(client, release.key, false);
			return true;
		});
		read(client);
		if (until != null) {
			if (!until.test(client) && --waiting > 0) {
				return;
			}
			if (waiting <= 0) {
				LOGGER.warn("DevTools: gave up waiting until {}", untilText);
			}
			until = null;
			waiting = 0;
		}
		if (waiting > 0) {
			waiting--;
			return;
		}
		while (!script.isEmpty() && waiting == 0 && until == null) {
			String line = script.poll();
			try {
				run(client, line);
			} catch (RuntimeException e) {
				LOGGER.error("DevTools: could not run '{}'", line, e);
			}
		}
	}

	private void read(Minecraft client) {
		Path file = client.gameDirectory.toPath().resolve("devtools/requests");
		if (!Files.exists(file)) {
			return;
		}
		try {
			List<String> lines = Files.readAllLines(file);
			Files.delete(file);
			lines.stream().map(String::strip).filter(line -> !line.isEmpty() && !line.startsWith("#"))
					.forEach(script::add);
		} catch (IOException e) {
			LOGGER.error("DevTools: could not read {}", file, e);
		}
	}

	private void run(Minecraft client, String line) {
		LOGGER.info("DevTools: {}", line);
		String[] parts = line.split("\\s+", 2);
		String rest = parts.length > 1 ? parts[1] : "";
		switch (parts[0]) {
			case "wait" -> waiting = Integer.parseInt(rest);
			case "until" -> {
				String[] args = rest.split("\\s+");
				int ticks = args[args.length - 1].matches("\\d+") ? Integer.parseInt(args[args.length - 1]) : 600;
				until = switch (args[0]) {
					case "joined" -> c -> c.player != null && c.level != null && c.screen == null;
					case "noscreen" -> c -> c.screen == null;
					case "screen" -> c -> c.screen != null && c.screen.getClass().getSimpleName().equals(args[1]);
					default -> throw new IllegalArgumentException("until " + rest);
				};
				untilText = rest;
				waiting = ticks;
			}
			case "shot" -> Screenshot.grab(client.gameDirectory, rest.isEmpty() ? null : rest + ".png",
					client.getMainRenderTarget(), message -> {});
			case "cmd" -> {
				if (client.player != null) {
					client.player.connection.sendCommand(rest.startsWith("/") ? rest.substring(1) : rest);
				}
			}
			case "tap" -> hold(client, rest, 1);
			case "hold" -> {
				String[] args = rest.split("\\s+");
				hold(client, args[0], Integer.parseInt(args[1]));
			}
			case "camera" -> client.options.setCameraType(switch (rest) {
				case "back" -> CameraType.THIRD_PERSON_BACK;
				case "front" -> CameraType.THIRD_PERSON_FRONT;
				default -> CameraType.FIRST_PERSON;
			});
			case "mouse" -> {
				String[] args = rest.split("\\s+");
				pointAt(client, Double.parseDouble(args[0]), Double.parseDouble(args[1]));
			}
			case "click" -> {
				String[] args = rest.split("\\s+");
				pointAt(client, Double.parseDouble(args[0]), Double.parseDouble(args[1]));
				if (client.screen != null) {
					double x = Double.parseDouble(args[0]) + 0.5;
					double y = Double.parseDouble(args[1]) + 0.5;
					client.screen.mouseClicked(x, y, 0);
					client.screen.mouseReleased(x, y, 0);
				}
			}
			case "slot" -> {
				String[] args = rest.split("\\s+");
				if (client.player != null && client.gameMode != null) {
					var menu = client.player.containerMenu;
					client.gameMode.handleInventoryMouseClick(menu.containerId, Integer.parseInt(args[0]), 0,
							args.length > 1 && args[1].equals("quick") ? net.minecraft.world.inventory.ClickType.QUICK_MOVE
									: net.minecraft.world.inventory.ClickType.PICKUP, client.player);
				}
			}
			case "clean" -> {
				client.gui.getChat().clearMessages(false);
				client.getToasts().clear();
			}
			case "mark" -> mark(client, rest);
			case "quit" -> client.stop();
			default -> LOGGER.warn("DevTools: unknown request '{}'", line);
		}
	}

	private static void pointAt(Minecraft client, double x, double y) {
		Window window = client.getWindow();
		MouseHandlerAccessor mouse = (MouseHandlerAccessor) client.mouseHandler;
		mouse.tides$setXpos((x + 0.5) * window.getScreenWidth() / window.getGuiScaledWidth());
		mouse.tides$setYpos((y + 0.5) * window.getScreenHeight() / window.getGuiScaledHeight());
	}

	/** Presses a key now and lets go of it {@code ticks} ticks later. */
	private void hold(Minecraft client, String name, int ticks) {
		InputConstants.Key key = Arrays.stream(client.options.keyMappings).filter(mapping -> mapping.getName().equals(name))
				.findFirst().map(KeyMapping::getKey).orElseGet(() -> InputConstants.getKey(name));
		press(client, key, true);
		releases.add(new Release(key, new int[] {Math.max(1, ticks)}));
	}

	private static void press(Minecraft client, InputConstants.Key key, boolean down) {
		if (key.getType() == InputConstants.Type.KEYSYM) {
			client.keyboardHandler.keyPress(client.getWindow().getWindow(), key.getValue(), 0,
					down ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE, 0);
		} else {
			if (down) {
				KeyMapping.click(key);
			}
			KeyMapping.set(key, down);
		}
	}

	private static void mark(Minecraft client, String name) {
		StringBuilder state = new StringBuilder();
		state.append("screen=").append(client.screen == null ? "none" : client.screen.getClass().getName()).append('\n');
		state.append("camera=").append(client.options.getCameraType().name().toLowerCase(Locale.ROOT)).append('\n');
		state.append("fps=").append(client.getFps()).append('\n');
		if (client.player != null) {
			state.append("player=").append(client.player.getName().getString()).append(' ')
					.append(client.player.position()).append('\n');
		}
		Window window = client.getWindow();
		state.append("window=").append(window.getX()).append(',').append(window.getY()).append(' ')
				.append(window.getScreenWidth()).append('x').append(window.getScreenHeight())
				.append(" gui ").append(window.getGuiScaledWidth()).append('x').append(window.getGuiScaledHeight())
				.append('\n');
		try {
			Path file = client.gameDirectory.toPath().resolve("devtools/marks/" + name);
			Files.createDirectories(file.getParent());
			Files.writeString(file, state);
		} catch (IOException e) {
			LOGGER.error("DevTools: could not write mark {}", name, e);
		}
	}
}
