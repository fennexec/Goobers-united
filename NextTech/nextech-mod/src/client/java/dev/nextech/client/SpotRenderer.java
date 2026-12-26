package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.nextech.mod.api.machine.BuildPlan;
import dev.nextech.mod.api.machine.Fastening;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.content.kit.Assembly;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Draws what is still to be done on a loose piece: bolts that stick out, hoses that hang, seams that wait for the torch. */
final class SpotRenderer {
	private static final ResourceLocation HOSE = id("hose");
	private static final ResourceLocation WIRE = id("wire");
	private static final ResourceLocation SEAM = id("seam");
	private static final int BENDS = 10;

	/**
	 * A spot as it is drawn.
	 *
	 * @param kind  the work
	 * @param place where
	 * @param done  how far it is, 0 to 1
	 * @param aimed whether the player aims at it
	 * @param end   where the end of the hose is
	 * @param held  whether it is in somebody's hand
	 */
	record View(Fastening kind, HandWork.Place place, float done, boolean aimed, Vec3 end, boolean held) {
	}

	private SpotRenderer() {
	}

	private static ResourceLocation id(String name) {
		return ResourceLocation.fromNamespaceAndPath("nextech", "machine_part/" + name);
	}

	/** What there is to draw for a machine with a loose piece. */
	static List<View> extract(MachineKitBlockEntity machine, BuildPlan.Step step, float partial) {
		List<View> out = new ArrayList<>();
		List<HandWork.Place> places = HandWork.places(step, machine.part(step.id()).orElse(step.parts().getFirst()));
		LocalPlayer player = Minecraft.getInstance().player;
		boolean mine = HandWork.machine() == machine;
		for (int i = 0; i < places.size(); i++) {
			if (!HandWork.open(machine, i)) {
				continue;
			}
			HandWork.Place place = places.get(i);
			float done = 0;
			boolean held = false;
			Vec3 end = place.end();
			if (mine && player != null && HandWork.spot() == i) {
				done = HandWork.progress();
				held = HandWork.carries();
				if (held) {
					Vec3 socket = place.at().add(place.out(1.5));
					Vec3 eye = player.getEyePosition(partial);
					double far = Math.clamp(KitClient.world(machine, socket).distanceTo(eye), 0.6, 4);
					end = HandWork.atSocket(player) ? socket : KitClient.inside(machine, eye.add(player.getViewVector(partial).scale(far)));
				}
			} else if (machine.getLevel() != null) { // how far others are is not told: about as far as one is after that time
				for (Player other : machine.getLevel().players()) {
					Assembly.Work work = other.getAttached(Assembly.WORK);
					if (work != null && other != player && work.spot() == i && work.machine().equals(machine.getBlockPos())) {
						float ticks = machine.getLevel().getGameTime() - work.since() + partial;
						done = Math.clamp(ticks / (work.kind() == Fastening.WELD ? 24 : 14), 0, 0.95f);
						held = work.kind() == Fastening.PIPES || work.kind() == Fastening.WIRES;
						end = held ? end.lerp(place.at().add(place.out(2)), done) : end;
					}
				}
			}
			out.add(new View(step.fasten(), place, done, mine && HandWork.aimed() == i, end, held));
		}
		return out;
	}

	/** Draws one, in the machine's pixels. */
	static void draw(View view, double time, PoseStack pose, SubmitNodeCollector out, int light) {
		HandWork.Place place = view.place;
		float glow = view.aimed ? 0.75f : 0.35f + 0.2f * Mth.sin((float) (time * 0.25));
		switch (view.kind) {
			case BOLTS -> bolt(place, view.done, view.done * 900, glow, view.aimed, pose, out, light);
			case HAMMER -> {
				bolt(place, view.done, 0, glow, view.aimed, pose, out, light);
				if (view.aimed) {
					float closed = HandWork.ring(time);
					boolean now = closed > 0.68f;
					pose.pushPose();
					KitModels.move(pose, place.at().add(place.out(2)));
					float size = 2.6f - 1.7f * closed;
					pose.scale(size, size, size);
					KitModels.ghost(id("ring_" + place.side().getSerializedName()), pose, out, now ? 0.4f : 1, now ? 1 : 0.8f, 0.35f, 0.9f);
					pose.popPose();
				}
			}
			case WELD -> {
				Vec3 bead = place.from().lerp(place.at(), view.done);
				line(SEAM, place.from(), bead, 1, pose, out, light, null);
				line(SEAM, bead, place.at(), 1, pose, out, light, new float[] {1, view.aimed ? 0.75f : 0.5f, 0.2f, glow});
				Vec3 half = place.at().subtract(place.from()).normalize().scale(0.8);
				line(SEAM, bead.subtract(half), bead.add(half), view.done > 0 ? 2.6f : 2, pose, out, light, new float[] {1, 0.95f, 0.6f, 0.95f});
			}
			case PIPES, WIRES -> hose(view, glow, pose, out, light);
			default -> {
			}
		}
	}

	private static void bolt(HandWork.Place place, float done, float turned, float glow, boolean aimed, PoseStack pose, SubmitNodeCollector out, int light) {
		Direction side = place.side();
		ResourceLocation model = id("bolt_" + side.getSerializedName());
		pose.pushPose();
		KitModels.move(pose, place.at().add(place.out(2.4 * (1 - done))));
		pose.mulPose((switch (side.getAxis()) {
			case X -> Axis.XP;
			case Y -> Axis.YP;
			case Z -> Axis.ZP;
		}).rotationDegrees(turned));
		KitModels.draw(model, pose, out, light);
		pose.scale(1.35f, 1.35f, 1.35f);
		KitModels.ghost(model, pose, out, aimed ? 1 : 0.55f, aimed ? 0.8f : 0.95f, aimed ? 0.3f : 1, glow);
		pose.popPose();
	}

	private static void hose(View view, float glow, PoseStack pose, SubmitNodeCollector out, int light) {
		boolean wire = view.kind == Fastening.WIRES;
		ResourceLocation model = wire ? WIRE : HOSE;
		HandWork.Place place = view.place;
		Vec3 a = place.from();
		Vec3 d = view.end;
		Vec3 b = a.add(place.out(3));
		Vec3 c = view.held ? d.add(place.out(3)) : d.add(0, 3, 0);
		Vec3 last = a;
		for (int i = 1; i <= BENDS; i++) {
			double t = i / (double) BENDS;
			double u = 1 - t;
			Vec3 next = a.scale(u * u * u).add(b.scale(3 * u * u * t)).add(c.scale(3 * u * t * t)).add(d.scale(t * t * t));
			line(model, last, next, 1, pose, out, light, null);
			last = next;
		}
		// the plug at its end
		Vec3 way = last.subtract(c).lengthSqr() < 1e-4 ? new Vec3(0, -1, 0) : last.subtract(c).normalize();
		line(SEAM, last, last.add(way.scale(1.4)), wire ? 1.6f : 2.8f, pose, out, light, null);
		if (!view.held) {
			line(SEAM, last, last.add(way.scale(1.5)), wire ? 2 : 3.2f, pose, out, light, new float[] {view.aimed ? 1 : 0.55f, view.aimed ? 0.8f : 0.95f, view.aimed ? 0.3f : 1, glow});
		}
		// its socket
		pose.pushPose();
		KitModels.move(pose, place.at().add(place.out(0.3)));
		float size = wire ? 0.7f : 1;
		pose.scale(size, size, size);
		KitModels.ghost(id("ring_" + place.side().getSerializedName()), pose, out, 0.4f, 1, 0.5f, view.held ? 0.9f : glow * 0.7f);
		pose.popPose();
	}

	/** Stretches a model that is 16 pixels long from one place to another. */
	private static void line(ResourceLocation model, Vec3 from, Vec3 to, float thick, PoseStack pose, SubmitNodeCollector out, int light, float[] tint) {
		Vec3 way = to.subtract(from);
		double length = way.length();
		if (length < 1e-3) {
			return;
		}
		pose.pushPose();
		KitModels.move(pose, from);
		pose.mulPose(new Quaternionf().rotationTo(new Vector3f(0, 0, 1), way.toVector3f().normalize()));
		pose.scale(thick, thick, (float) (length / 16));
		if (tint == null) {
			KitModels.draw(model, pose, out, light);
		} else {
			KitModels.ghost(model, pose, out, tint[0], tint[1], tint[2], tint[3]);
		}
		pose.popPose();
	}
}
