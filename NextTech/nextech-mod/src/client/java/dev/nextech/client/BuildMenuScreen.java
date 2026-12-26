package dev.nextech.client;

import com.mojang.blaze3d.platform.cursor.CursorTypes;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** What can be built, each with a picture that turns: machines and ideas of every mod. A click leads to its guide. */
public final class BuildMenuScreen extends Screen {
	private static final int TOP = 24;
	private static final int BOTTOM = 8;
	private static final int WIDE = 128;
	private static final int HIGH = 86;
	private static final int GAP = 6;
	private static final int HEADING = 13;

	private record Heading(String text, int y) {
	}

	private final @Nullable Screen parent;
	private final List<Guide> guides;
	private final net.minecraft.core.@Nullable BlockPos frame;
	private final List<Card> cards = new ArrayList<>();
	private final List<Heading> headings = new ArrayList<>();
	private int left;
	private int full;
	private double scroll;
	private final long opened = System.nanoTime();

	/**
	 * A menu.
	 *
	 * @param guides what to choose from
	 * @param parent where Escape leads back to
	 * @param frame  the machine frame it was opened at, if any: machines can be begun there
	 */
	BuildMenuScreen(List<Guide> guides, @Nullable Screen parent, net.minecraft.core.@Nullable BlockPos frame) {
		super(Component.literal("What do you want to build?"));
		this.guides = List.copyOf(guides);
		this.parent = parent;
		this.frame = frame;
	}

	/** @return how many builds there are to choose from */
	public int count() {
		return guides.size();
	}

	@Override
	protected void init() {
		cards.clear();
		headings.clear();
		int columns = Math.clamp((width - 20 + GAP) / (WIDE + GAP), 1, 5);
		left = (width - columns * (WIDE + GAP) + GAP) / 2;
		int y = 0;
		for (boolean machines : new boolean[] {true, false}) {
			List<Guide> some = guides.stream().filter(g -> g.kit() != null == machines).toList();
			if (some.isEmpty()) {
				continue;
			}
			headings.add(new Heading(machines ? "Machines" : "Building ideas", y));
			y += HEADING;
			for (int i = 0; i < some.size(); i++) {
				cards.add(addRenderableWidget(new Card(some.get(i), left + i % columns * (WIDE + GAP), y + i / columns * (HIGH + GAP))));
			}
			y += (some.size() + columns - 1) / columns * (HIGH + GAP);
		}
		full = y - GAP;
		scroll(0);
	}

	private void scroll(double by) {
		scroll = Math.clamp(scroll + by, 0, Math.max(0, full - (height - TOP - BOTTOM)));
		cards.forEach(c -> c.setY(TOP + c.place - (int) scroll));
	}

	@Override
	public boolean mouseScrolled(double x, double y, double dx, double dy) {
		scroll(-dy * 24);
		return true;
	}

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
		super.renderBackground(g, mouseX, mouseY, partial);
		g.fill(0, 0, width, height, 0x90101114);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
		g.enableScissor(0, TOP, width, height - BOTTOM);
		for (Heading heading : headings) {
			g.drawString(font, heading.text, left + 1, TOP + 2 + heading.y - (int) scroll, DevicePanel.AMBER_HI);
		}
		super.render(g, mouseX, mouseY, partial);
		g.disableScissor();
		g.drawCenteredString(font, title, width / 2, 9, DevicePanel.TEXT);
		int seen = height - TOP - BOTTOM;
		if (full > seen) {
			int size = Math.max(12, seen * seen / full);
			int at = TOP + (int) ((seen - size) * scroll / (full - seen));
			g.fill(width - 5, TOP, width - 2, TOP + seen, DevicePanel.HOLE);
			g.fill(width - 5, at, width - 2, at + size, DevicePanel.METAL_HI);
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (minecraft.options.keyInventory.matches(event)) {
			onClose();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		GuideScreen.back(parent);
	}

	/** An entry. */
	private final class Card extends AbstractButton {
		private final Guide guide;
		private final int place;
		private float yaw = 28;
		private long seenAt = System.nanoTime();

		Card(Guide guide, int x, int place) {
			super(x, 0, WIDE, HIGH, guide.name());
			this.guide = guide;
			this.place = place;
			if (!guide.text().getString().isEmpty()) {
				setTooltip(Tooltip.create(guide.text()));
			}
		}

		@Override
		public void onPress(InputWithModifiers input) {
			minecraft.setScreen(new GuideScreen(guides, guides.indexOf(guide), BuildMenuScreen.this, frame));
		}

		@Override
		protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
			long now = System.nanoTime();
			float ticks = Math.min(5, (now - seenAt) / 50e6f);
			seenAt = now;
			int x = getX();
			int y = getY();
			if (y >= BuildMenuScreen.this.height - BOTTOM || y + HIGH <= TOP) {
				return;
			}
			boolean aimed = isHoveredOrFocused();
			yaw += ticks * (aimed ? 3.5f : 0.7f);
			g.fill(x, y, x + WIDE, y + HIGH, aimed ? DevicePanel.AMBER : DevicePanel.EDGE);
			g.fill(x + 1, y + 1, x + WIDE - 1, y + HIGH - 1, DevicePanel.METAL);
			g.fill(x + 1, y + 1, x + WIDE - 1, y + 2, DevicePanel.METAL_HI);
			g.fillGradient(x + 2, y + 2, x + WIDE - 2, y + HIGH - 24, 0xFF3A4048, 0xFF1C1F24);
			g.fill(x + 2, y + HIGH - 24, x + WIDE - 2, y + HIGH - 2, DevicePanel.BODY);
			float around = guide.radius() - 0.6f; // without the ground of the guide
			float scale = Math.min((WIDE - 8) / (2 * around), (HIGH - 28) / (1.7f * around));
			float turned = yaw;
			float runs = (now - opened) / 50e6f;
			ScreenRectangle clip = new ScreenRectangle(0, TOP, BuildMenuScreen.this.width, BuildMenuScreen.this.height - TOP - BOTTOM);
			GuideView.show(g, new GuideView.State(x + 2, y + 3, x + WIDE - 2, y + HIGH - 24, clip, scale, turned, 24, (pose, out) -> guide.picture(runs, pose, out)));
			g.drawString(font, font.plainSubstrByWidth(guide.name().getString(), WIDE - 10), x + 5, y + HIGH - 22, aimed ? DevicePanel.AMBER_HI : DevicePanel.TEXT);
			g.drawString(font, guide.detail(), x + 5, y + HIGH - 12, DevicePanel.DIM);
			if (isHovered()) {
				g.requestCursor(CursorTypes.POINTING_HAND);
			}
		}

		@Override
		public boolean isMouseOver(double x, double y) {
			return super.isMouseOver(x, y) && y >= TOP && y < BuildMenuScreen.this.height - BOTTOM;
		}

		/** What is chosen with the keyboard is brought into view. */
		@Override
		public void setFocused(boolean focused) {
			super.setFocused(focused);
			if (focused && minecraft.getLastInputType().isKeyboard()) {
				scroll(Math.min(0, getY() - HEADING - TOP));
				scroll(Math.max(0, getY() + HIGH - (BuildMenuScreen.this.height - BOTTOM)));
			}
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput out) {
			defaultButtonNarrationText(out);
		}
	}
}
