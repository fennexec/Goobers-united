package dev.bellum.client.bench;

import dev.bellum.bench.Act;
import dev.bellum.bench.Bench;
import dev.bellum.bench.BenchEntity;
import dev.bellum.bench.Material;
import dev.bellum.gun.Dirt;
import dev.bellum.gun.GunItem;
import dev.bellum.gun.GunState;
import dev.bellum.net.BenchC2S;
import dev.malady.api.Health;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** One looks down on the bench and works with the mouse. What is seen is the world itself; here are only the words above it. */
public final class BenchScreen extends Screen {
	/** Degrees from the top of the picture to its bottom. */
	public static final float FOV = 52;
	private static final int REPORTS = 4;

	/** Where the camera is. */
	public record Eyes(Vec3 at, float yaw, float pitch) {
	}

	private final BenchEntity bench;
	private Work work;
	private boolean held;
	private boolean clicked;
	private boolean sent;
	private int told;
	private Button begin;
	private boolean hadWork;
	private final Vector3f eye = new Vector3f();
	private final Vector3f focus = new Vector3f();
	/** Whether the hotbar and all that was hidden already. */
	private final boolean bare;
	private Vec3 cameFrom;

	BenchScreen(BenchEntity bench) {
		super(Component.translatable("block.bellum.gunsmith_bench"));
		this.bench = bench;
		bare = Minecraft.getInstance().options.hideGui;
	}

	BenchEntity bench() {
		return bench;
	}

	@Override
	protected void init() {
		minecraft.options.hideGui = true;
		begin = addRenderableWidget(Button.builder(Component.translatable("bellum.bench.begin"), button -> tell(BenchC2S.What.BEGIN, cleans() ? BenchC2S.CLEAN : BenchC2S.MAKE)).bounds(width / 2 - 60, height / 2 + 34, 120, 20).build());
		begin.visible = bench.act() == null;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	/** Whether a gun is in the hand, to be cleaned. */
	private boolean cleans() {
		return minecraft.player.getMainHandItem().getItem() instanceof GunItem;
	}

	private void tell(BenchC2S.What what, int value) {
		ClientPlayNetworking.send(new BenchC2S(bench.getBlockPos(), what, bench.act() == null ? -1 : bench.act().ordinal(), value));
	}

	@Override
	public void removed() {
		minecraft.options.hideGui = bare;
		if (minecraft.getConnection() != null) {
			tell(BenchC2S.What.LEAVE, 0);
		}
	}

	@Override
	public void tick() {
		LocalPlayer player = minecraft.player;
		if (player == null || bench.isRemoved() || Health.collapsed(player) || bench.getBlockPos().getCenter().distanceToSqr(player.position()) > 20) {
			onClose();
			return;
		}
		Act act = bench.act();
		if (act == null && hadWork) { // it is done
			onClose();
			return;
		}
		hadWork |= act != null;
		begin.visible = act == null;
		begin.active = act == null && (cleans() || Material.all(player));
		begin.setMessage(Component.translatable(cleans() ? "bellum.bench.clean" : "bellum.bench.begin"));
		if (act == null) {
			work = null;
		} else if (work == null || work.act != act) {
			work = new Work(act);
			sent = false;
			told = 0;
		}
		if (work != null && work.finished() && !sent) {
			sent = true;
			tell(BenchC2S.What.DONE, work.quality());
		} else if (work != null && !sent && player.tickCount % REPORTS == 0) {
			int now = Math.min(99, (int) (100 * work.motion().done()));
			if (now != told) {
				told = now;
				tell(BenchC2S.What.PROGRESS, now);
			}
		}
		stand(player, act);
	}

	/** Goes along the bench to where the work is, and looks at it. */
	private void stand(LocalPlayer player, Act act) {
		Vec3 to = BenchClient.world(bench, new Vector3f(act == null ? Layout.WIDE / 2 : Layout.stands(act), 0, 330 + 135)).subtract(player.position()).multiply(1, 0, 1);
		Vec3 step = to.scale(0.25);
		if (step.length() > 0.12) {
			step = step.normalize().scale(0.12);
		}
		player.setDeltaMovement(step.x, player.getDeltaMovement().y, step.z);
		float yaw = bench.getBlockState().getValue(Bench.FACING).getOpposite().toYRot();
		player.setYRot(player.getYRot() + Mth.clamp(Mth.wrapDegrees(yaw - player.getYRot()), -20, 20));
		player.setXRot(Mth.approach(player.getXRot(), 35, 6));
		player.yBodyRot = player.getYRot();
	}

	// ------------------------------------------------------------------ eyes and mouse

	/** Once a frame, before the world is drawn. */
	Eyes eyes() {
		float seconds = Math.min(0.1f, minecraft.getDeltaTracker().getGameTimeDeltaTicks() / 20);
		Act act = bench.act();
		Vector3f from = act == null ? new Vector3f(330, 330, 600) : Layout.eye(act);
		Vector3f to = act == null ? new Vector3f(330, 90, 165) : Layout.focus(act);
		if (cameFrom == null) { // from one's own eyes
			cameFrom = minecraft.player.getEyePosition();
			Matrix4f back = BenchClient.toWorld(bench).invert();
			Vector3f own = back.transformPosition(cameFrom.subtract(Vec3.atLowerCornerOf(bench.getBlockPos())).toVector3f());
			eye.set(own);
			focus.set(own).add(back.transformDirection(minecraft.player.getLookAngle().toVector3f()).normalize(300));
		}
		float by = 1 - (float) Math.exp(-7 * seconds);
		eye.lerp(from, by);
		focus.lerp(to, by);
		if (work != null && work.act == act && !sent && bench.ticks() >= BenchClient.CHANGES) {
			work.move(minecraft.player, new Vector3f(eye), ray(minecraft.mouseHandler.xpos(), minecraft.mouseHandler.ypos()), held, clicked, seconds);
		}
		clicked = false;
		Vec3 at = BenchClient.world(bench, eye);
		Vec3 way = BenchClient.world(bench, focus).subtract(at);
		return new Eyes(at, (float) (Mth.atan2(-way.x, way.z) * Mth.RAD_TO_DEG), (float) (Mth.atan2(-way.y, way.horizontalDistance()) * Mth.RAD_TO_DEG));
	}

	private Vector3f[] axes() {
		Vector3f ahead = new Vector3f(focus).sub(eye).normalize();
		Vector3f right = new Vector3f(ahead).cross(0, 1, 0).normalize();
		return new Vector3f[] {ahead, right, new Vector3f(right).cross(ahead)};
	}

	/** Where the mouse points, on the bench. */
	private Vector3f ray(double x, double y) {
		Vector3f[] axes = axes();
		var window = minecraft.getWindow();
		float high = (float) Math.tan(FOV / 2 * Mth.DEG_TO_RAD);
		float up = (float) (1 - 2 * y / window.getScreenHeight()) * high;
		float aside = (float) (2 * x / window.getScreenWidth() - 1) * high * window.getScreenWidth() / window.getScreenHeight();
		return axes[0].add(axes[1].mul(aside)).add(axes[2].mul(up)).normalize();
	}

	/** Where a place on the bench is on the window, for the tests. */
	public double[] onWindow(float x, float y, float z) {
		Vector3f[] axes = axes();
		Vector3f at = new Vector3f(x, y, z).sub(eye);
		var window = minecraft.getWindow();
		double half = window.getScreenHeight() / 2.0 / Math.tan(FOV / 2 * Mth.DEG_TO_RAD);
		double far = at.dot(axes[0]);
		return new double[] {window.getScreenWidth() / 2.0 + half * at.dot(axes[1]) / far, window.getScreenHeight() / 2.0 - half * at.dot(axes[2]) / far};
	}

	Motion motion() {
		Act act = bench.act();
		return act == null ? null : work == null || work.act != act ? Motion.of(act, 0) : work.motion();
	}

	boolean tooFast() {
		return work != null && work.fault() == Work.Fault.FAST;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
		if (super.mouseClicked(event, twice)) {
			return true;
		}
		if (event.button() == 0) {
			held = clicked = true;
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (event.button() == 0) {
			held = false;
		}
		return super.mouseReleased(event);
	}

	// ------------------------------------------------------------------ words

	@Override
	public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		// one looks at the bench itself
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		Act act = bench.act();
		if (act == null && cleans()) {
			dirt(graphics);
		} else if (act == null) {
			materials(graphics);
		} else {
			int middle = width / 2;
			Component name = Component.translatable(act.key());
			Component hint = Component.translatable("bellum.gesture." + (act == Act.RIFLE ? "pull" : act == Act.OIL ? "drop" : act == Act.BRUSH_BARREL || act == Act.BRUSH_SLIDE || act == Act.BRUSH_FRAME ? "brush" : act.gesture().name().toLowerCase(java.util.Locale.ROOT)));
			int wide = Math.max(font.width(name), font.width(hint)) + 20;
			int top = height - 46;
			graphics.fill(middle - wide / 2, top, middle + wide / 2, top + 33, 0xA0101214);
			graphics.drawCenteredString(font, name, middle, top + 5, 0xFFF2E6CC);
			graphics.drawCenteredString(font, hint, middle, top + 18, 0xFFA8ADB4);
			graphics.fill(middle - wide / 2, top + 33, middle + wide / 2, top + 36, 0xA0303338);
			graphics.fill(middle - wide / 2, top + 33, middle - wide / 2 + (int) (wide * motion().done()), top + 36, 0xFFD9A441);
			if (work != null && work.fault() != Work.Fault.NONE) {
				graphics.drawCenteredString(font, Component.translatable("bellum.fault." + work.fault().name().toLowerCase(java.util.Locale.ROOT)), middle, top - 12, 0xFFFF7A5C);
			}
			if (act == Act.OIL && work != null) { // where the next drop is wanted
				Vector3f spot = Layout.pin(act, motion().done());
				double[] at = onWindow(spot.x, spot.y, spot.z);
				int x = (int) (at[0] * width / minecraft.getWindow().getScreenWidth());
				int y = (int) (at[1] * height / minecraft.getWindow().getScreenHeight());
				for (int side = -1; side <= 1; side += 2) {
					graphics.fill(x - 5, y + 5 * side, x + 6, y + 5 * side + 1, 0xFFD9A441);
					graphics.fill(x + 5 * side, y - 5, x + 5 * side + 1, y + 6, 0xFFD9A441);
				}
			}
			Component count = Component.translatable("bellum.bench.step", act.step(), act.steps());
			graphics.drawString(font, count, width - font.width(count) - 8, height - 16, 0xFFA8ADB4);
		}
		super.render(graphics, mouseX, mouseY, partialTick);
	}

	private void dirt(GuiGraphics graphics) {
		int top = height / 2 - 18;
		graphics.fill(width / 2 - 90, top - 10, width / 2 + 90, top + 82, 0xB0101214);
		GunState state = GunItem.state(minecraft.player.getMainHandItem());
		graphics.drawCenteredString(font, minecraft.player.getMainHandItem().getHoverName(), width / 2, top - 2, 0xFFF2E6CC);
		graphics.renderItem(minecraft.player.getMainHandItem(), width / 2 - 8, top + 12);
		graphics.drawCenteredString(font, Component.translatable("bellum.dirt." + Dirt.grade(state.dirt())), width / 2, top + 34, 0xFFD8DADD);
	}

	/** What is needed, and what one has. */
	private void materials(GuiGraphics graphics) {
		int left = width / 2 - 80;
		int top = height / 2 - 52;
		graphics.fill(left - 10, top - 10, left + 170, top + 116, 0xB0101214);
		graphics.drawCenteredString(font, Component.translatable("bellum.bench.needs", Component.translatable("item.bellum.corvus")), width / 2, top - 2, 0xFFF2E6CC);
		int y = top + 14;
		for (Material material : Material.CORVUS) {
			int has = material.carried(minecraft.player);
			boolean enough = has >= material.many() || minecraft.player.hasInfiniteMaterials();
			graphics.renderItem(new ItemStack(material.shown()), left, y);
			graphics.drawString(font, Component.translatable("bellum.material." + Material.CORVUS.indexOf(material)), left + 22, y + 4, 0xFFD8DADD);
			String many = has + " / " + material.many();
			graphics.drawString(font, many, left + 158 - font.width(many), y + 4, enough ? 0xFF8FC46A : 0xFFE0694F);
			y += 20;
		}
	}
}
