package dev.nextech.client;

import dev.nextech.mod.api.machine.BuildPlan;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.content.kit.Assembly;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector2d;

import java.util.List;

/** The board on which a part is fastened ({@link FastenGame}). It closes by itself when the server says the part holds. */
public final class FastenScreen extends Screen {
	private static final int AGAIN = 10;

	private final Assembly.Work work;
	private final FastenGame game;
	private final BuildPlan.Part part;
	private final Component title;
	private Button itself;
	private int done;
	private long itselfSince;

	FastenScreen(Assembly.Work work, BuildPlan.Step step, MachineKitBlockEntity machine) {
		super(Component.literal("Fasten"));
		this.work = work;
		part = machine.part(step.id()).orElse(step.parts().getFirst());
		title = Component.literal("Fasten: ").append(new ItemStack(part.item()).getHoverName());
		game = FastenGame.of(work.kind(), work.since());
	}

	/** @return how much is done, 0 to 1 */
	public float progress() {
		return game.progress();
	}

	/** @return where to press, move and let go next, in the screen's coordinates; empty when all is done */
	public List<Vector2d> next() {
		return game.next().stream().map(p -> new Vector2d(p.x + left(), p.y + top())).toList();
	}

	private int left() {
		return (width - FastenGame.WIDE) / 2;
	}

	private int top() {
		return (height - FastenGame.HIGH) / 2 - 4;
	}

	@Override
	protected void init() {
		itself = addRenderableWidget(Button.builder(Component.literal("Do it for me"), b -> {
			itselfSince = System.nanoTime();
			b.active = false;
			Assembling.say(work, Assembly.Word.ITSELF);
		}).bounds(width / 2 - 45, top() + FastenGame.HIGH + 26, 90, 18).tooltip(Tooltip.create(Component.literal("Takes four seconds"))).build());
		itself.active = itselfSince == 0;
	}

	@Override
	public void tick() {
		game.tick();
		if (game.done() && itselfSince == 0 && done++ % AGAIN == 0) { // again, if the server found it too fast
			Assembling.say(work, Assembly.Word.DONE);
		}
	}

	private boolean plays() {
		return itselfSince == 0 && !game.done();
	}

	// ------------------------------------------------------------------ the board

	/** The world stays bright: one's own hands are seen beside the board. */
	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
		g.fill(0, 0, width, height, 0x38000000);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
		int x = left();
		int y = top();
		int wide = FastenGame.WIDE;
		int high = FastenGame.HIGH;
		g.fill(x - 6, y - 20, x + wide + 6, y + high + 22, DevicePanel.EDGE);
		g.fill(x - 5, y - 19, x + wide + 5, y + high + 21, DevicePanel.METAL);
		g.fill(x - 5, y - 19, x + wide + 5, y - 18, DevicePanel.METAL_HI);
		g.fill(x - 4, y - 18, x + wide + 4, y + high + 20, DevicePanel.BODY);
		g.drawCenteredString(font, title, width / 2, y - 13, DevicePanel.AMBER_HI);
		g.fill(x - 1, y - 1, x + wide + 1, y + high + 1, DevicePanel.HOLE);
		g.fillGradient(x, y, x + wide, y + high, 0xFF3F454E, 0xFF23272D);
		Shape.Box box = Shape.box(part);
		if (box != null) { // the part itself, behind what is to be done
			float scale = Math.min(wide * 0.62f, high * 0.95f) / Math.max(0.5f, box.longest());
			GuideView.show(g, new GuideView.State(x, y, x + wide, y + high, null, scale, 24, 18, (pose, out) -> {
				pose.pushPose();
				pose.translate(-box.x(), -box.y(), -box.z());
				for (BuildPlan.Model m : part.models()) {
					pose.pushPose();
					KitModels.move(pose, m.at());
					KitModels.draw(m.model(), pose, out, 0xF000F0);
					pose.popPose();
				}
				for (BuildPlan.Moving m : part.moving()) {
					pose.pushPose();
					KitModels.turn(pose, m, 0);
					KitModels.move(pose, m.at());
					KitModels.draw(m.model(), pose, out, 0xF000F0);
					pose.popPose();
				}
				pose.popPose();
			}));
			g.nextStratum();
			g.fill(x, y, x + wide, y + high, 0x902A2F36);
		}
		g.enableScissor(x, y, x + wide, y + high);
		g.pose().pushMatrix();
		g.pose().translate(x, y);
		game.render(g, mouseX - x, mouseY - y, partial);
		g.pose().popMatrix();
		g.disableScissor();
		float full = itselfSince == 0 ? game.progress() : Math.min(1, (System.nanoTime() - itselfSince) / 50e6f / Assembly.BY_ITSELF);
		DevicePanel.well(g, x, y + high + 4, wide, 3);
		g.fill(x, y + high + 4, x + Math.round(wide * full), y + high + 7, full >= 1 ? DevicePanel.GREEN : DevicePanel.AMBER);
		g.drawCenteredString(font, itselfSince != 0 ? "Working…" : game.done() ? "It holds" : game.hint(), width / 2, y + high + 10, DevicePanel.TEXT);
		super.render(g, mouseX, mouseY, partial);
	}

	// ------------------------------------------------------------------ hands on

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
		if (super.mouseClicked(event, twice)) {
			return true;
		}
		if (plays()) {
			game.press(event.x() - left(), event.y() - top());
		}
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (plays()) {
			game.drag(event.x() - left(), event.y() - top());
		}
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (plays()) {
			game.release();
		}
		return super.mouseReleased(event);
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
	public void removed() {
		if (minecraft.player != null && minecraft.player.hasAttached(Assembly.WORK)) {
			Assembling.say(work, Assembly.Word.STOP);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
