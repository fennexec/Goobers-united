package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.mod.api.machine.BuildPlan;
import dev.nextech.mod.api.machine.MachineKit;
import dev.nextech.mod.api.machine.MachinePanelItem;
import dev.nextech.mod.api.machine.MachineSize;
import dev.nextech.mod.content.kit.KitContent;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** How a machine is built, from its build plan: the frames, each part, and what to know of the finished machine. */
final class MachineGuide extends Guide {
	/** Ticks the outline of a part is seen before it comes, and that it takes to its place. */
	private static final int HINT = 14;
	private static final int SLIDE = 14;
	private static final int LOOK = 22;

	private final MachineKit<?> kit;
	private final BuildPlan plan;
	private final List<BlockPos> cells;
	private final int each;

	MachineGuide(MachineKit<?> kit, BuildPlan plan) {
		super(new BlockPos(kit.size().width(), kit.size().height(), kit.size().depth()));
		this.kit = kit;
		this.plan = plan;
		MachineSize size = kit.size();
		cells = size.cells().stream().sorted(Comparator.comparingInt((BlockPos c) -> c.getY()).thenComparingInt(c -> -c.getZ()).thenComparingInt(c -> -c.getX())).toList();
		each = Math.clamp(BLOCKS / cells.size(), 1, 8);
		if (kit.framed()) {
			add(cells.size() * each + DROP + REST, new ItemStack(kit.item(), size.blocks()), Component.literal(size.blocks() == 1 ? "Place a Machine Frame" : "Put up a box of " + size.blocks() + " Machine Frames"),
					Component.literal(size.blocks() == 1 ? "Use it with an empty hand and choose what to build. Stand where its front shall be." : size.width() + " wide, " + size.depth() + " deep, " + size.height() + " high. Stand where its front shall be."), -1, null, false);
		} else {
			add(DROP + REST, new ItemStack(kit.item()), Component.literal("Place the ").append(kit.block().getName()), Component.empty(), -1, null, false);
		}
		for (int i = 0; i < plan.steps().size(); i++) {
			BuildPlan.Step step = plan.steps().get(i);
			BuildPlan.Part part = step.parts().getFirst();
			MutableComponent more = Component.empty();
			for (int n = 0; n < part.needs().size(); n++) {
				more.append(n == 0 ? "Takes " : ", ").append(part.needs().get(n).count() + " ").append(part.needs().get(n).shown().getHoverName());
			}
			more.append(part.needs().isEmpty() ? "" : ". ");
			for (int p = 1; p < step.parts().size(); p++) {
				more.append(p == 1 ? "Better, now or later: " : ", ").append(step.parts().get(p).name());
			}
			add(HINT + SLIDE + (step.parts().size() > 1 ? REST : LOOK), part.icon(), Component.literal(step.optional() ? "If you like: " : i + 1 + ". ").append(part.name()), more, i, null, step.from().z > 0); // what slides in from the back
		}
		int done = plan.steps().size();
		Component finished = Component.empty().append(kit.block().getName()).append(" is finished");
		boolean gives = kit.deviceType().declares(NexTechCapabilities.ENERGY_PRODUCER);
		boolean takes = kit.deviceType().declares(NexTechCapabilities.ENERGY_CONSUMER);
		if (gives || takes) {
			add(NOTE, ItemStack.EMPTY, finished, Component.literal(size.blocks() == 1 ? "Lead an energy cable to it." : "Lead the energy cable to the marked block: only this one takes it."), done, BlockPos.ZERO, false);
		}
		for (BuildPlan.Note note : plan.notes()) {
			add(NOTE, ItemStack.EMPTY, finished, note.text(), done, note.cell().orElse(null), false);
		}
		if (kit.framed() && size.blocks() > 1) {
			add(NOTE + 30, new ItemStack(KitContent.PANEL), Component.literal("Cover it with panels, if you like"),
					Component.literal("Machine Panels are plain, Vented Panels have slots. Sneak-use a panel with an empty hand to take it off."), done + 1, null, false);
		}
		if (chapters().getLast().step() < done) {
			add(NOTE, ItemStack.EMPTY, finished, Component.empty(), done, null, false);
		}
	}

	@Override
	int finished() {
		return plan.steps().size();
	}

	@Override
	Component name() {
		return kit.block().getName();
	}

	@Override
	Component text() {
		return plan.text();
	}

	@Override
	Component detail() {
		MachineSize size = kit.size();
		return Component.literal((size.blocks() > 1 ? size.width() + "×" + size.depth() + "×" + size.height() + ", " : "") + plan.pieces() + (plan.pieces() == 1 ? " piece" : " pieces"));
	}

	@Override
	MachineKit<?> kit() {
		return kit;
	}

	@Override
	boolean uses(ItemStack stack) {
		return stack.is(kit.item()) || kit.size().blocks() > 1 && stack.getItem() instanceof MachinePanelItem || plan.steps().stream().flatMap(s -> s.parts().stream()).flatMap(p -> p.needs().stream()).anyMatch(n -> n.item().test(stack));
	}

	@Override
	List<ItemStack> needed() {
		List<ItemStack> out = new java.util.ArrayList<>();
		if (kit.framed()) {
			out.add(new ItemStack(kit.item(), kit.size().blocks()));
		}
		for (BuildPlan.Step step : plan.steps().stream().filter(s -> !s.optional()).toList()) {
			for (BuildPlan.Need need : step.parts().getFirst().needs()) {
				ItemStack item = need.shown();
				ItemStack there = out.stream().filter(i -> ItemStack.isSameItemSameComponents(i, item)).findFirst().orElse(null);
				if (there == null) {
					out.add(item);
				} else {
					there.grow(need.count());
				}
			}
		}
		return out;
	}

	@Override
	boolean uses(Chapter chapter, ItemStack item) {
		return chapter.step() < 0 ? ItemStack.isSameItem(item, chapter.item())
				: chapter.step() < finished() && plan.steps().get(chapter.step()).parts().getFirst().needs().stream().anyMatch(n -> n.item().test(item));
	}

	@Override
	void scene(int building, float in, float runs, PoseStack pose, SubmitNodeCollector out) {
		boolean begun = building > 0 || building == 0 && (in >= HINT || !kit.framed());
		if (!begun) {
			frames(building < 0 ? in : Float.MAX_VALUE, pose, out);
		} else {
			still(plan.frame(), Vec3.ZERO, pose, out);
			for (BuildPlan.Moving moving : plan.moving()) {
				pose.pushPose();
				KitModels.turn(pose, moving, turned(runs));
				KitModels.move(pose, moving.at());
				KitModels.draw(moving.model(), pose, out, LIGHT);
				pose.popPose();
			}
		}
		for (int i = 0; i < plan.steps().size() && i <= building; i++) {
			BuildPlan.Step step = plan.steps().get(i);
			BuildPlan.Part part = step.parts().getFirst();
			if (i == building && in < HINT) {
				float glow = 0.4f + 0.2f * Mth.sin(in * 0.45f);
				part.models().forEach(m -> ghost(m.model(), m.at(), glow, pose, out));
				part.moving().forEach(m -> KitRenderer.ghost(m, glow, pose, out));
				continue;
			}
			float way = i < building ? 0 : Math.clamp(1 - (in - HINT) / SLIDE, 0, 1);
			Vec3 away = step.from().scale(way * way * (3 - 2 * way));
			still(part.models(), away, pose, out);
			if (part.moving().isEmpty() && (i < building || in >= HINT + SLIDE)) {
				for (int n = 0; n < step.spots().size(); n++) {
					step.done(n).ifPresent(m -> still(List.of(m), Vec3.ZERO, pose, out));
				}
			}
			for (BuildPlan.Moving moving : part.moving()) {
				pose.pushPose();
				KitModels.move(pose, away);
				KitModels.turn(pose, moving, turned(runs));
				KitModels.move(pose, moving.at());
				KitModels.draw(moving.model(), pose, out, LIGHT);
				pose.popPose();
			}
		}
		if (building > finished()) {
			panels(in, pose, out);
		}
	}

	/** Panels that go on one after the other: all but the front, so that something is still seen. */
	private void panels(float in, PoseStack pose, SubmitNodeCollector out) {
		int number = 0;
		for (Direction side : new Direction[] {Direction.EAST, Direction.UP, Direction.WEST, Direction.SOUTH}) {
			for (BlockPos cell : cells) {
				if (kit.size().contains(cell.relative(side))) {
					continue;
				}
				float way = square(1 - Math.clamp((in - 10 - number++ * 3) / DROP, 0, 1));
				if (way < 1) {
					boolean vented = side.getAxis() == Direction.Axis.X;
					pose.pushPose();
					pose.translate(side.getStepX() * way, side.getStepY() * way, side.getStepZ() * way);
					KitModels.panel(((MachinePanelItem) (vented ? KitContent.VENTED_PANEL : KitContent.PANEL)).model(), kit.size(), cell, side, pose, shape -> KitModels.draw(shape, pose, out, LIGHT));
					pose.popPose();
				}
			}
		}
	}

	/** Turns made since the machine started: it takes two seconds to its full speed. */
	private static float turned(float ticks) {
		float up = Math.min(ticks, 40);
		return (up * up / 80 + Math.max(0, ticks - 40)) / 20;
	}

	private void frames(float in, PoseStack pose, SubmitNodeCollector out) {
		if (!kit.framed()) {
			still(plan.frame(), new Vec3(0, 14 * square(1 - Math.min(1, in / DROP)), 0), pose, out);
			return;
		}
		int there = in == Float.MAX_VALUE ? cells.size() : (int) Math.clamp((in - DROP) / each + 1, 0, cells.size());
		Set<BlockPos> placed = Set.copyOf(cells.subList(0, there));
		for (int i = 0; i < cells.size() && i * each <= in; i++) {
			BlockPos cell = cells.get(i);
			boolean lands = !placed.contains(cell);
			float way = lands ? square(1 - Math.clamp((in - i * each) / DROP, 0, 1)) : 0;
			pose.pushPose();
			pose.translate(cell.getX(), cell.getY() + way * 0.9f, cell.getZ());
			KitModels.draw(KitModels.shape(KitContent.FRAME.joined((Direction side) -> !lands && placed.contains(cell.relative(side)))), pose, out, LIGHT);
			pose.popPose();
		}
	}

	private static void still(List<BuildPlan.Model> models, Vec3 away, PoseStack pose, SubmitNodeCollector out) {
		for (BuildPlan.Model model : models) {
			pose.pushPose();
			KitModels.move(pose, model.at().add(away));
			KitModels.draw(model.model(), pose, out, LIGHT);
			pose.popPose();
		}
	}

	private static void ghost(net.minecraft.resources.ResourceLocation model, Vec3 at, float glow, PoseStack pose, SubmitNodeCollector out) {
		pose.pushPose();
		KitModels.move(pose, at);
		KitModels.ghost(model, pose, out, 0.55f, 0.95f, 1, glow);
		pose.popPose();
	}
}
