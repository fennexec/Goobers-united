package dev.malady.client.hunting;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.anatomy.Anatomy;
import dev.malady.anatomy.Organ;
import dev.malady.client.anatomy.AnatomyView;
import dev.malady.hearth.Work;
import dev.malady.hunting.Carcass;
import dev.malady.hunting.Hunting;
import dev.malady.hunting.Shot;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Whoever looks at a dead animal from near sees the way of each shot, what it went through, and is told how it died. */
public final class CarcassView {
	private static final int FADE = 8;
	private static final int WIDTH = 130;

	private static LivingEntity seen;
	private static int shown;
	private static int before;

	private CarcassView() {
	}

	static void tick(Minecraft client) {
		before = shown;
		LivingEntity now = client.player != null && client.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof LivingEntity body && Hunting.carcass(body) != null && body.deathTime >= 12
				&& Work.of(client.player) == null ? body : null;
		if (now != null && now != seen && shown == 0) {
			seen = now;
		}
		shown = Mth.clamp(shown + (now != null && now == seen ? 1 : -1), 0, FADE);
		if (shown == 0 && before == 0 || seen != null && seen.isRemoved()) {
			seen = null;
			shown = before = 0;
		}
	}

	private static float weight(float partialTick) {
		return Mth.lerp(partialTick, before, shown) / FADE;
	}

	/** 0 to 1: how much one looks into this one now, while its hide fades. */
	public static float into(LivingEntity body, float partialTick) {
		return body == seen ? weight(partialTick) : 0;
	}

	private static Set<Organ> hit(Carcass carcass) {
		Set<Organ> hit = EnumSet.noneOf(Organ.class);
		carcass.shots().forEach(shot -> hit.addAll(shot.organs()));
		return hit;
	}

	/** Through its skin: bones pale, organs faint, and strong what was hit. */
	public static void submit(PoseStack poses, Vec3 camera, SubmitNodeCollector collector) {
		LivingEntity body = seen;
		Carcass carcass = body == null ? null : Hunting.carcass(body);
		Anatomy anatomy = carcass == null ? null : Anatomy.of(body);
		if (anatomy == null) {
			return;
		}
		float partialTick = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
		AnatomyView.inside(poses, collector, anatomy, body, body.getPosition(partialTick).subtract(camera), hit(carcass), carcass.shots(), weight(partialTick));
	}

	public static void render(GuiGraphics graphics, DeltaTracker delta) {
		Minecraft client = Minecraft.getInstance();
		LivingEntity body = seen;
		Carcass carcass = body == null ? null : Hunting.carcass(body);
		if (carcass == null || client.options.hideGui) {
			return;
		}
		int alpha = (int) (255 * weight(delta.getGameTimeDeltaPartialTick(true)));
		if (alpha < 8) {
			return;
		}
		List<Line> lines = new ArrayList<>();
		lines.add(new Line(body.getType().getDescription(), 0xFFFFFF));
		for (Shot shot : carcass.shots().subList(0, Math.min(4, carcass.shots().size()))) {
			lines.add(new Line(organs(shot).append(" \u00b7 ").append(Component.translatable("malady.hunting.far", Math.round(shot.far()))), 0xE8A090));
		}
		lines.add(new Line(carcass.lived() < 1 ? Component.translatable("malady.hunting.dropped") : Component.translatable("malady.hunting.ran", Math.round(carcass.ran()), carcass.lived()), 0xB8B4B0));
		if (carcass.clean()) {
			lines.add(new Line(Component.translatable("malady.hunting.clean"), 0x9CD08C));
		}
		if (carcass.meat() < 1) {
			lines.add(new Line(Component.translatable("malady.hunting.spoiled", Math.round(100 * carcass.meat())), 0xD8B060));
		}
		if (!carcass.hide()) {
			lines.add(new Line(Component.translatable("malady.hunting.hide"), 0xD8B060));
		}
		panel(graphics, client, lines, alpha);
	}

	/** A line of the panel beside an animal. */
	record Line(Component text, int colour) {
	}

	static void panel(GuiGraphics graphics, Minecraft client, List<Line> lines, int alpha) {
		int wide = 0;
		for (Line line : lines) {
			wide = Math.max(wide, Math.min(WIDTH, client.font.width(line.text)));
		}
		int high = 8;
		for (Line line : lines) {
			high += 10 * client.font.split(line.text, WIDTH).size();
		}
		int x = graphics.guiWidth() - wide - 24; // beside the animal, not on it
		int y = graphics.guiHeight() / 2 - high / 2;
		graphics.fill(x, y, x + wide + 12, y + high, alpha * 2 / 3 << 24 | 0x14110F);
		graphics.fill(x, y, x + 1, y + high, alpha << 24 | 0xB03028);
		int down = y + 5;
		for (Line line : lines) {
			for (var row : client.font.split(line.text, WIDTH)) {
				graphics.drawString(client.font, row, x + 6, down, alpha << 24 | line.colour);
				down += 10;
			}
		}
	}

	/** Bones around an organ say nothing new. */
	private static MutableComponent organs(Shot shot) {
		List<Organ> soft = shot.organs().stream().filter(organ -> !organ.bone()).toList();
		List<Organ> told = soft.isEmpty() ? shot.organs() : soft;
		if (told.isEmpty()) {
			return Component.translatable("malady.hunting.muscle");
		}
		MutableComponent text = Component.empty();
		for (Organ organ : told) {
			text.append(text.getSiblings().isEmpty() ? "" : ", ").append(Component.translatable("malady.organ." + organ.getSerializedName()));
		}
		return text;
	}
}
