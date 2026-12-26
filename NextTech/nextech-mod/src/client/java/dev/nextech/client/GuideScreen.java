package dev.nextech.client;

import dev.nextech.mod.api.machine.MachineKit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/** Shows how machines and other things are built: a film that plays by itself and can be stopped, wound, turned and zoomed ({@link Guide}). */
public final class GuideScreen extends Screen {
	private static final int TOP = 26;
	private static final int BOTTOM = 74;
	private static final int YAW = 28;
	private static final int PITCH = 24;

	private static net.minecraft.resources.@Nullable ResourceLocation last;
	private final @Nullable Screen parent;
	private final List<Guide> guides;
	private int shown;
	private float time;
	private boolean playing = true;
	private boolean winding;
	private boolean turning;
	private float yaw = YAW;
	private float pitch = PITCH;
	private float zoom = 1;
	/** Degrees the camera has gone round to what is at the back. */
	private float round;
	private long seenAt = -1;
	private Button play;
	private Button where;
	private Button here;
	private final net.minecraft.core.@Nullable BlockPos frame;

	/**
	 * Some guides, one at a time.
	 *
	 * @param guides the guides, at least one
	 * @param shown  the number of the first one to show
	 * @param parent where Escape leads back to
	 * @param frame  the machine frame it was opened at, if any: the machine can be begun there
	 */
	GuideScreen(List<Guide> guides, int shown, @Nullable Screen parent, net.minecraft.core.@Nullable BlockPos frame) {
		super(Component.literal("Build guide"));
		this.parent = parent;
		this.guides = List.copyOf(guides);
		this.shown = shown;
		this.frame = frame;
	}

	private Guide guide() {
		return guides.get(shown);
	}

	/** @return the number of the chapter that is seen */
	public int chapter() {
		return guide().chapter(time);
	}

	/** @return how many chapters it has */
	public int chapters() {
		return guide().chapters().size();
	}

	/** Goes to a chapter's beginning. */
	public void chapter(int number) {
		time = guide().chapters().get(Math.clamp(number, 0, chapters() - 1)).start();
	}

	/** @return whether the film plays */
	public boolean playing() {
		return playing;
	}

	@Override
	protected void init() {
		int y = height - 23;
		int middle = width / 2;
		addRenderableWidget(Button.builder(Component.literal("⏮"), b -> back()).bounds(middle - 46, y, 28, 18).tooltip(Tooltip.create(Component.literal("Previous step"))).build());
		play = addRenderableWidget(Button.builder(Component.empty(), b -> toggle()).bounds(middle - 14, y, 28, 18).tooltip(Tooltip.create(Component.literal("Play or stop (space)"))).build());
		addRenderableWidget(Button.builder(Component.literal("⏭"), b -> chapter(chapter() + 1)).bounds(middle + 18, y, 28, 18).tooltip(Tooltip.create(Component.literal("Next step"))).build());
		where = addRenderableWidget(Button.builder(Component.literal("Show me where"), b -> where()).bounds(width - 98, y, 90, 18)
				.tooltip(Tooltip.create(Component.literal("Closes this and shows in the world where the frames go, while you hold Machine Frames"))).build());
		here = addRenderableWidget(Button.builder(Component.literal("Build it here"), b -> here()).bounds(8, y, 90, 18)
				.tooltip(Tooltip.create(Component.literal("The box of frames becomes this machine. Then add its pieces one by one."))).build());
		where.visible = framed();
		here.visible = framed() && frame != null;
		if (guides.size() > 1) {
			addRenderableWidget(Button.builder(Component.literal("<"), b -> other(-1)).bounds(middle - 110, 4, 18, 18).tooltip(Tooltip.create(Component.literal("Previous"))).build());
			addRenderableWidget(Button.builder(Component.literal(">"), b -> other(1)).bounds(middle + 92, 4, 18, 18).tooltip(Tooltip.create(Component.literal("Next"))).build());
		}
	}

	private boolean framed() {
		MachineKit<?> kit = guide().kit();
		return kit != null && kit.framed();
	}

	/** @return what was chosen last to be built, {@code null} for nothing yet */
	static net.minecraft.resources.@Nullable ResourceLocation last() {
		return last;
	}

	/** Has the frames become the machine; if some are missing, shows where they go. */
	private void here() {
		MachineKit<?> kit = guide().kit();
		if (frame == null || kit == null) {
			return;
		}
		last = kit.id();
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.nextech.mod.content.kit.Assembly.Choice(frame, kit.id()));
		if (minecraft.level != null && minecraft.player != null && !dev.nextech.mod.content.kit.FrameSite.find(minecraft.level, frame, kit, minecraft.player).missing().isEmpty()) {
			KitSite.want(kit);
		}
		minecraft.setScreen(null);
	}

	private void where() {
		KitSite.want(guide().kit());
		if (minecraft.player != null) {
			minecraft.player.closeContainer();
		}
		minecraft.setScreen(null);
	}

	/** @return the name of what is shown */
	public String subject() {
		return guide().name().getString();
	}

	private void other(int way) {
		shown = Math.floorMod(shown + way, guides.size());
		where.visible = framed();
		here.visible = framed() && frame != null;
		time = 0;
		playing = true;
	}

	/** To the beginning of this step, or of the one before when it has only just begun. */
	private void back() {
		int now = chapter();
		chapter(time - guide().chapters().get(now).start() > 12 ? now : now - 1);
	}

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
		super.renderBackground(g, mouseX, mouseY, partial);
		g.fill(0, 0, width, height, 0x90101114);
	}

	private void toggle() {
		playing = !playing;
		if (playing && time >= guide().length()) {
			time = 0;
		}
	}

	// ------------------------------------------------------------------ the picture

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
		long now = System.nanoTime();
		float ticks = seenAt < 0 ? 0 : Math.min(5, (now - seenAt) / 50e6f);
		round += ((guide().chapters().get(chapter()).behind() ? 180 : 0) - round) * Math.min(1, ticks * 0.14f);
		if (playing && !winding) {
			time += ticks;
			if (time >= guide().length()) {
				time = guide().length();
				playing = false;
			}
		}
		seenAt = now;
		play.setMessage(Component.literal(playing ? "⏸" : "▶"));
		super.render(g, mouseX, mouseY, partial);
		g.fillGradient(0, height - BOTTOM, width, height - 26, 0x00101114, 0x90101114);
		Guide guide = guide();
		Guide.Chapter chapter = guide.chapters().get(chapter());

		int high = height - TOP - BOTTOM;
		float scale = Math.min(width * 0.8f, high) / (1.5f * guide.radius()) * zoom;
		float at = time;
		GuideView.show(g, new GuideView.State(0, TOP, width, TOP + high, null, scale, yaw + round, pitch, (pose, out) -> guide.draw(at, pose, out)));

		g.drawCenteredString(font, Component.literal("How to build: ").append(guide.name()), width / 2, 9, DevicePanel.TEXT);
		needed(g, guide, chapter, mouseX, mouseY);
		int y = height - BOTTOM + 4;
		int icon = chapter.item().isEmpty() ? 0 : 20;
		int x = (width - font.width(chapter.title()) - icon) / 2;
		if (icon > 0) {
			g.renderItem(chapter.item(), x, y - 4);
		}
		g.drawString(font, chapter.title(), x + icon, y, DevicePanel.AMBER_HI);
		int line = y + 13;
		for (var text : font.split(chapter.text(), Math.min(width - 40, 340)).stream().limit(2).toList()) {
			g.drawCenteredString(font, text, width / 2, line, DevicePanel.TEXT);
			line += 10;
		}
		bar(g, guide);
	}

	/** Everything the machine takes, on the right; what is used now is marked. */
	private void needed(GuiGraphics g, Guide guide, Guide.Chapter chapter, int mouseX, int mouseY) {
		List<ItemStack> items = guide.needed();
		int rows = Math.max(1, (height - TOP - BOTTOM) / 20);
		int columns = Math.ceilDiv(items.size(), rows);
		if (columns > 1) {
			rows = Math.ceilDiv(items.size(), columns);
		}
		int top = TOP + (height - TOP - BOTTOM - 20 * Math.min(rows, items.size())) / 2;
		for (int i = 0; i < items.size(); i++) {
			ItemStack item = items.get(i);
			int x = width - 6 - 20 * (columns - i / rows);
			int y = top + i % rows * 20;
			g.fill(x - 1, y - 1, x + 17, y + 17, guide.uses(chapter, item) ? DevicePanel.AMBER : 0x60000000);
			g.fill(x, y, x + 16, y + 16, DevicePanel.SLOT);
			g.renderItem(item, x, y);
			g.renderItemDecorations(font, item, x, y);
			if (mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16) {
				g.setTooltipForNextFrame(font, item, mouseX, mouseY);
			}
		}
	}

	private int barX() {
		return width / 2 - barWidth() / 2;
	}

	private int barWidth() {
		return Math.min(width - 60, 300);
	}

	private int barY() {
		return height - 32;
	}

	private void bar(GuiGraphics g, Guide guide) {
		int x = barX();
		int y = barY();
		int wide = barWidth();
		DevicePanel.well(g, x, y, wide, 4);
		g.fill(x, y, x + Math.round(wide * time / guide.length()), y + 4, DevicePanel.AMBER);
		for (Guide.Chapter chapter : guide.chapters()) {
			int at = x + wide * chapter.start() / guide.length();
			if (chapter.start() > 0) {
				g.fill(at, y - 1, at + 1, y + 5, DevicePanel.METAL_HI);
			}
		}
	}

	// ------------------------------------------------------------------ hands on

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
		if (super.mouseClicked(event, twice)) {
			return true;
		}
		if (event.x() >= barX() - 2 && event.x() <= barX() + barWidth() + 2 && Math.abs(event.y() - barY() - 2) <= 5) {
			winding = true;
			wind(event.x());
		} else if (event.y() > TOP && event.y() < height - BOTTOM) {
			turning = true;
		}
		return true;
	}

	private void wind(double x) {
		time = (float) Math.clamp((x - barX()) / barWidth(), 0, 1) * guide().length();
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (winding) {
			wind(event.x());
		} else if (turning) {
			yaw += (float) dx;
			pitch = Math.clamp(pitch + (float) dy, -10, 90);
		}
		return winding || turning || super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		winding = false;
		turning = false;
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double dx, double dy) {
		zoom = Math.clamp(zoom * (dy > 0 ? 1.12f : 1 / 1.12f), 0.5f, 2.5f);
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		switch (event.key()) {
			case GLFW.GLFW_KEY_SPACE -> toggle();
			case GLFW.GLFW_KEY_LEFT -> back();
			case GLFW.GLFW_KEY_RIGHT -> chapter(chapter() + 1);
			default -> {
				if (minecraft.options.keyInventory.matches(event)) {
					onClose();
					return true;
				}
				return super.keyPressed(event);
			}
		}
		return true;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		back(parent);
	}

	/** Back to the screen another one was opened from, if that is still open for the server. */
	static void back(@Nullable Screen parent) {
		Minecraft client = Minecraft.getInstance();
		boolean open = !(parent instanceof AbstractContainerScreen<?> screen) || client.player != null && client.player.containerMenu == screen.getMenu();
		client.setScreen(open ? parent : null);
	}
}
