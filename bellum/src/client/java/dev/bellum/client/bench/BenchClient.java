package dev.bellum.client.bench;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.bellum.bench.Act;
import dev.bellum.bench.Bench;
import dev.bellum.bench.BenchEntity;
import dev.bellum.bench.Benches;
import dev.bellum.client.effect.Effects;
import dev.bellum.gun.BellumSounds;
import dev.bellum.net.BenchS2C;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;

/** The benches in sight: what moves on them, who works there, and what is to be heard. */
public final class BenchClient {
	/** Ticks in which things change their places between two acts. */
	static final float CHANGES = 12;
	/** Blocks for a millimetre. */
	static final float SCALE = 2 / Layout.WIDE;

	/** What is seen of a bench that someone else works at: it runs after what the server says. */
	private static final class Shown {
		private Act act;
		private float done;
		private float before;
		private float heard;
	}

	/** Where someone's hands are, in the world. */
	public record Reach(Vec3 right, Vec3 left, long tick) {
	}

	public static final RenderStateDataKey<Reach> KEY = RenderStateDataKey.create(() -> "bellum bench");
	private static final Map<BenchEntity, Shown> SHOWN = new WeakHashMap<>();
	private static final Map<Integer, Reach> WORKERS = new HashMap<>();

	private BenchClient() {
	}

	public static void register() {
		BlockEntityRenderers.register(Benches.ENTITY, context -> new BenchRenderer());
		ClientPlayNetworking.registerGlobalReceiver(BenchS2C.TYPE, (payload, context) -> {
			if (context.player().level().getBlockEntity(payload.pos()) instanceof BenchEntity bench) {
				context.client().setScreen(new BenchScreen(bench));
			}
		});
		ClientTickEvents.END_CLIENT_TICK.register(BenchClient::tick);
	}

	/** From the bench's millimetres to the world, around the block of its left half. */
	static void enter(PoseStack poses, BenchEntity bench) {
		poses.translate(0.5, 15 / 16.0, 0.5);
		poses.mulPose(Axis.YP.rotationDegrees(-bench.getBlockState().getValue(Bench.FACING).toYRot()));
		poses.translate(-0.5, 0, -0.5);
		poses.scale(SCALE, SCALE, SCALE);
	}

	static Matrix4f toWorld(BenchEntity bench) {
		PoseStack poses = new PoseStack();
		enter(poses, bench);
		return poses.last().pose();
	}

	static Vec3 world(BenchEntity bench, Vector3f at) {
		return new Vec3(toWorld(bench).transformPosition(new Vector3f(at))).add(Vec3.atLowerCornerOf(bench.getBlockPos()));
	}

	/** Null if nothing is being made. */
	@Nullable
	static Motion motion(BenchEntity bench, float partialTick) {
		Act act = bench.act();
		if (act == null) {
			return null;
		}
		if (Minecraft.getInstance().screen instanceof BenchScreen screen && screen.bench() == bench) {
			return screen.motion();
		}
		Shown shown = SHOWN.get(bench);
		return Motion.of(act, shown == null || shown.act != act ? 0 : Mth.lerp(partialTick, shown.before, shown.done));
	}

	/** The renderer says where the hands of a worker are. */
	static void reaches(Player player, BenchEntity bench, Vector3f right, Vector3f left) {
		WORKERS.put(player.getId(), new Reach(world(bench, right), world(bench, left), player.level().getGameTime()));
	}

	/** Null if that player does not work at a bench. */
	@Nullable
	public static Reach reach(Player player) {
		Reach reach = WORKERS.get(player.getId());
		return reach == null || Math.abs(player.level().getGameTime() - reach.tick) > 2 ? null : reach;
	}

	static void seen(BenchEntity bench) {
		SHOWN.computeIfAbsent(bench, key -> new Shown());
	}

	private static void tick(Minecraft client) {
		if (client.level == null) {
			SHOWN.clear();
			WORKERS.clear();
			return;
		}
		if (client.isPaused()) {
			return;
		}
		WORKERS.values().removeIf(reach -> Math.abs(client.level.getGameTime() - reach.tick) > 20);
		for (Iterator<Map.Entry<BenchEntity, Shown>> all = SHOWN.entrySet().iterator(); all.hasNext();) {
			Map.Entry<BenchEntity, Shown> entry = all.next();
			BenchEntity bench = entry.getKey();
			if (bench.isRemoved() || bench.getLevel() != client.level) {
				all.remove();
				continue;
			}
			Shown shown = entry.getValue();
			Act act = bench.act();
			if (shown.act != act) {
				if (shown.act != null && shown.heard < shown.act.times() && act != null && shown.act.next() == act) {
					ends(bench, shown.act); // the last of it was too quick to be sent
				}
				shown.act = act;
				shown.done = shown.before = shown.heard = 0;
			}
			if (act == null) {
				continue;
			}
			boolean own = client.screen instanceof BenchScreen screen && screen.bench() == bench;
			shown.before = shown.done;
			float to = own ? motion(bench, 1).done() : bench.progress() / 100f;
			shown.done = own ? to : to < shown.done ? to : Math.min(to, shown.done + Math.max(0.01f, (to - shown.done) * 0.3f));
			works(bench, act, shown);
		}
	}

	private static void hear(BenchEntity bench, SoundEvent sound, Vector3f at, float volume) {
		Vec3 place = world(bench, at);
		bench.getLevel().playLocalSound(place.x, place.y, place.z, sound, SoundSource.PLAYERS, volume, 0.94f + 0.12f * bench.getLevel().random.nextFloat(), false);
	}

	private static void ends(BenchEntity bench, Act act) {
		if (act.gesture() == Act.Gesture.PLACE) {
			hear(bench, act == Act.SPRING_OUT || act == Act.BARREL_OUT || act == Act.SLIDE_OFF || act == Act.MAGAZINE_OUT ? BellumSounds.BENCH_LAY : BellumSounds.BENCH_CLICK, new Vector3f(552, 20, 190), 0.8f);
		}
	}

	/** Sounds and filings that come with the work, for the worker as for all who stand around. */
	private static void works(BenchEntity bench, Act act, Shown shown) {
		float now = shown.done * act.times();
		if (act.gesture() == Act.Gesture.PLACE) {
			if (shown.done >= 0.995f && shown.heard < 1) {
				shown.heard = 1;
				ends(bench, act);
			} else if (shown.done > 0.12f && shown.heard < 0.1f) {
				shown.heard = 0.1f;
				hear(bench, act == Act.MAGAZINE_OUT ? BellumSounds.MAGAZINE_OUT : act == Act.SLIDE_OFF ? BellumSounds.SLIDE_BACK : BellumSounds.BENCH_LAY, Layout.grip(act), 0.5f);
			}
			return;
		}
		Motion motion = motion(bench, 1);
		Vector3f at = switch (act) {
			case DRILL -> new Vector3f(95, 128, 165);
			case RIFLE -> new Vector3f(388, 77, 194);
			case BRUSH_BARREL -> new Vector3f(262, 77, 192);
			case BRUSH_SLIDE, BRUSH_FRAME -> Layout.held(act, motion).of(-104, -3, 0);
			case OIL -> Layout.pin(act, Math.max(0, motion.done() - 0.25f));
			case SAW -> new Vector3f(395, 98 - 36 * shown.done, 206);
			case FILE_SLIDE, FILE_FRAME, FILE_GRIPS -> new Vector3f(Layout.held(act, motion).at()).sub(0, 3, 0).setComponent(2, 206);
			default -> Layout.hand(act, motion, true);
		};
		if (now > shown.before * act.times() + 1.0E-4f) {
			switch (act) {
				case DRILL, RIFLE, SAW, FILE_SLIDE, FILE_FRAME -> Effects.filings(world(bench, at), 1, 0xB9BEC6, SCALE);
				case FILE_GRIPS -> Effects.filings(world(bench, at), 2, 0x9A6A3C, SCALE);
				case BRUSH_BARREL, BRUSH_SLIDE, BRUSH_FRAME -> Effects.filings(world(bench, at), bench.dirt() > 200 ? 2 : 0, 0x3A332B, SCALE);
				case OIL -> Effects.oil(world(bench, at), SCALE);
				default -> {
				}
			}
			if (act == Act.DRILL && motion.own() && ((BenchScreen) Minecraft.getInstance().screen).tooFast()) {
				Effects.hot(world(bench, at));
			}
		}
		float each = act.gesture() == Act.Gesture.CRANK ? 0.5f : 1;
		// A stroke is heard as it begins, a blow when it lands
		float next = act.gesture() == Act.Gesture.TAP ? now + 0.02f : now + each - 0.08f;
		int count = Mth.floor(next / each);
		if (count > shown.heard && now < act.times() + 0.01f && (act.gesture() == Act.Gesture.TAP || now > 0 && shown.heard * each < act.times())) {
			shown.heard = count;
			hear(bench, switch (act) {
				case DRILL -> BellumSounds.BENCH_DRILL;
				case RIFLE -> BellumSounds.BENCH_RIFLE;
				case SAW -> BellumSounds.BENCH_SAW;
				case FILE_SLIDE, FILE_FRAME -> BellumSounds.BENCH_FILE;
				case FILE_GRIPS -> BellumSounds.BENCH_RASP;
				case SPRING -> BellumSounds.BENCH_WIND;
				case SCREWS -> BellumSounds.BENCH_SCREW;
				case BRUSH_BARREL, BRUSH_SLIDE, BRUSH_FRAME -> BellumSounds.BENCH_BRUSH;
				case OIL -> BellumSounds.BENCH_OIL;
				default -> BellumSounds.BENCH_TAP;
			}, at, 0.8f);
		}
	}

	/** Whether the bench is all one sees: no hands, no gun, no swaying. */
	public static boolean works() {
		return Minecraft.getInstance().screen instanceof BenchScreen;
	}

	/** Where the camera is while one works, with yaw and pitch, or null. */
	@Nullable
	public static BenchScreen.Eyes eyes() {
		return Minecraft.getInstance().screen instanceof BenchScreen screen ? screen.eyes() : null;
	}

	static BlockPos above(BenchEntity bench) {
		return bench.getBlockPos().above();
	}
}
