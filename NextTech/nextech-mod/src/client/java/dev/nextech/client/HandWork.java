package dev.nextech.client;

import dev.nextech.mod.api.machine.BuildPlan;
import dev.nextech.mod.api.machine.Fastening;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.content.kit.Assembly;
import dev.nextech.mod.content.kit.MachineSpaceBlock;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The work on a loose piece, done on the real machine with the use key: bolts are turned in, hoses led to their sockets, seams welded, things
 * knocked into place. Aiming at a spot is fast; holding the key anywhere else on the machine works at the next spot too, only slowly.
 */
public final class HandWork {
	/** How far from the eye spots are reached, blocks. */
	private static final double REACH = 5.5;
	/** Ticks a spot takes when the player does not aim at it. */
	private static final float SLOW = 34;
	private static final float BOLT = 12;
	private static final float SEAM = 24;
	/** Ticks between two moments at which the ring around a hammer's spot is closed. */
	static final int RING = 16;
	/** Ticks a spot counts as done before the server has said so. */
	private static final int TRUST = 20;

	/**
	 * A spot, in the machine's own pixels.
	 *
	 * @param at   the place
	 * @param side the side it is reached from
	 * @param from where the hose comes from or the seam begins
	 */
	record Place(Vec3 at, Direction side, Vec3 from) {
		Vec3 out(double by) {
			return Vec3.atLowerCornerOf(side.getUnitVec3i()).scale(by);
		}

		/** Where the loose end of a hose hangs. */
		Vec3 end() {
			return from.add(out(3)).add(0, -4, 0);
		}
	}

	private static @Nullable MachineKitBlockEntity machine;
	private static BuildPlan.@Nullable Step step;
	private static List<Place> places = List.of();
	private static @Nullable Object placesOf;
	private static int aimed = -1;
	private static int spot = -1;
	private static float progress;
	private static int worked;
	private static long began;
	private static boolean slow;
	/** What was reported as done, and until when that is trusted. */
	private static int reported;
	private static long trusted;
	private static boolean wasDown;
	/** The key was used since the last tick, perhaps so shortly that it is up again: a quick blow counts too. */
	private static boolean clicked;
	/** The key was used for work: until it is let go it does nothing else. */
	private static boolean latched;

	private HandWork() {
	}

	static void register() {
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> level.isClientSide() && player == Minecraft.getInstance().player && takesUse(player) ? InteractionResult.FAIL : InteractionResult.PASS);
		UseItemCallback.EVENT.register((player, level, hand) -> level.isClientSide() && player == Minecraft.getInstance().player && takesUse(player) ? InteractionResult.FAIL : InteractionResult.PASS);
	}

	private static boolean takesUse(Player player) {
		if (!latched && (machine == null || player.isShiftKeyDown())) {
			return false;
		}
		clicked = true;
		return true;
	}

	// ------------------------------------------------------------------ what others ask

	/** @return the machine whose loose piece the player can work on now, or {@code null} */
	public static @Nullable MachineKitBlockEntity machine() {
		return machine;
	}

	/** @return the spot the player aims at, -1 for none */
	public static int aimed() {
		return aimed;
	}

	/** @return the spot the player works at, -1 for none */
	public static int spot() {
		return spot;
	}

	/** @return how far the work at that spot is, 0 to 1 */
	public static float progress() {
		return Math.min(1, progress);
	}

	/** @return whether a spot is still to be done, as far as this client knows */
	static boolean open(MachineKitBlockEntity which, int number) {
		return !which.worked(number) && !(which == machine && (reported & 1 << number) != 0);
	}

	/**
	 * Where to aim for a spot, for tests: at a hose first at its loose end, then at its socket.
	 *
	 * @param number the spot
	 * @param end    whether the work there has begun
	 * @return the place in the world
	 */
	public static @Nullable Vec3 target(int number, boolean end) {
		return machine == null || step == null || number >= places.size() ? null : KitClient.world(machine, point(places.get(number), step.fasten(), end, end && number == spot ? progress : 0));
	}

	/** @return how near the ring around a hammer's spot is to closing: 1 when it is closed */
	static float ring(double time) {
		double t = time % RING / RING;
		return (float) (t < 0.8 ? t / 0.8 : 1 - (t - 0.8) / 0.2);
	}

	/** @return whether a blow would count double now */
	public static boolean strong() {
		Minecraft client = Minecraft.getInstance();
		return client.level != null && ring(client.level.getGameTime()) > 0.68f;
	}

	// ------------------------------------------------------------------ where the spots are

	/** The spots of a piece: those of the plan, or else places on its front. */
	static List<Place> places(BuildPlan.Step step, BuildPlan.Part part) {
		if (!step.spots().isEmpty()) {
			return step.spots().stream().map(s -> new Place(s.at(), s.side(), s.from().orElse(s.at()))).toList();
		}
		Shape.Box box = Shape.box(part);
		if (box == null) {
			box = new Shape.Box(0.5f, 0.5f, 0.5f, 1, 1, 1);
		}
		boolean back = step.from().z > 0;
		Direction side = back ? Direction.SOUTH : Direction.NORTH;
		double z = 16 * (box.z() + (back ? 0.5 : -0.5) * box.depth());
		int count = step.work();
		List<Place> out = new ArrayList<>();
		boolean flat = box.height() < 0.2f && box.depth() > 0.3f; // a lid is worked at from above
		if (flat) {
			side = Direction.UP;
		}
		for (int i = 0; i < count; i++) {
			boolean seam = step.fasten() == Fastening.WELD;
			boolean corners = count == 4 && !seam;
			double u = seam ? 0.4 : corners ? (i % 2 == 0 ? -0.38 : 0.38) : count == 1 ? 0 : -0.3 + 0.6 * i / (count - 1);
			double v = seam ? (i % 2 == 0 ? 0.35 : -0.35) : corners ? (i < 2 ? 0.38 : -0.38) : 0.1;
			Vec3 at = flat ? new Vec3(16 * (box.x() + u * box.width()), 16 * (box.y() + 0.5 * box.height()), 16 * (box.z() + v * box.depth()))
					: new Vec3(16 * (box.x() + u * box.width()), 16 * (box.y() + v * box.height()), z);
			Vec3 low = flat ? new Vec3(0, 0, -4) : new Vec3(0, -4, 0);
			out.add(new Place(at, side, seam ? new Vec3(at.x - 12.8 * box.width(), at.y, at.z) : at.add(low)));
		}
		return out;
	}

	/** Where the player has to aim. */
	private static Vec3 point(Place place, Fastening kind, boolean begun, float done) {
		return switch (kind) {
			case WELD -> place.from.lerp(place.at, done);
			case PIPES, WIRES -> begun ? place.at : place.end();
			default -> place.at.add(place.out(1));
		};
	}

	/** How far a place is from where the player looks, blocks; more than anything if it is behind them or too far away. */
	private static double off(LocalPlayer player, Vec3 at) {
		Vec3 way = at.subtract(player.getEyePosition());
		Vec3 look = player.getViewVector(1);
		double along = way.dot(look);
		return along < 0.05 || along > REACH ? 1000 : way.subtract(look.scale(along)).length() - 0.02 * along;
	}

	// ------------------------------------------------------------------ the work

	private static @Nullable MachineKitBlockEntity looksAt(Minecraft client) {
		if (client.level == null || !(client.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
			return null;
		}
		BlockState state = client.level.getBlockState(hit.getBlockPos());
		return state.getBlock() instanceof MachineSpaceBlock ? MachineSpaceBlock.machine(client.level, hit.getBlockPos(), state)
				: client.level.getBlockEntity(hit.getBlockPos()) instanceof MachineKitBlockEntity m ? m : null;
	}

	/** @return the machine the player looks at, or {@code null} */
	static @Nullable MachineKitBlockEntity seen() {
		return looksAt(Minecraft.getInstance());
	}

	private static boolean workable(LocalPlayer player, @Nullable MachineKitBlockEntity which) {
		return which != null && !which.isRemoved() && which.loose().isPresent() && player.getAbilities().mayBuild && !player.isSpectator()
				&& which.getLevel() == player.level() && arrived(which, which.loose().get().id());
	}

	/** Whether the player looks just past the edge of a machine: bolts on its far edges are seen over its top. */
	private static boolean along(LocalPlayer player, MachineKitBlockEntity which) {
		var size = which.kit().size();
		var far = dev.nextech.mod.api.machine.MachineSize.place(which.getBlockPos(), which.facing(), new net.minecraft.core.BlockPos(size.width() - 1, size.height() - 1, size.depth() - 1));
		Vec3 eye = player.getEyePosition();
		return net.minecraft.world.phys.AABB.encapsulatingFullBlocks(which.getBlockPos(), far).inflate(0.15).clip(eye, eye.add(player.getViewVector(1).scale(REACH))).isPresent();
	}

	static boolean arrived(MachineKitBlockEntity which, String id) {
		Long since = which.arriving().get(id);
		return since == null || which.getLevel() == null || which.getLevel().getGameTime() - since >= MachineKitBlockEntity.SLIDE_TICKS;
	}

	static void tick(Minecraft client) {
		boolean held = client.options.keyUse.isDown() && client.screen == null;
		boolean down = held || clicked && client.screen == null;
		boolean pressed = down && !wasDown;
		wasDown = held;
		clicked = false;
		if (!down) {
			latched = false;
		}
		LocalPlayer player = client.player;
		if (player == null || client.level == null) {
			forget();
			return;
		}
		sparks(client);
		MachineKitBlockEntity now = looksAt(client);
		if (!workable(player, now)) {
			now = workable(player, machine) && (spot >= 0 || nearest(player, machine) >= 0 || along(player, machine)) ? machine : null;
		}
		if (now != machine || now != null && now.loose().orElse(null) != step) {
			latched |= machine != null && down;
			leave();
			machine = now;
			step = now == null ? null : now.loose().orElse(null);
			reported = 0;
		}
		if (machine == null || step == null) {
			aimed = -1;
			return;
		}
		if (placesOf != step) {
			places = places(step, machine.part(step.id()).orElse(step.parts().getFirst()));
			placesOf = step;
		}
		if (client.level.getGameTime() > trusted) {
			reported = 0; // the server did not believe it: once more
		}
		if (spot >= 0 && !open(machine, spot)) {
			spot = -1; // somebody else was faster
		}
		latched |= down;
		aimed = nearest(player, machine);
		if (spot >= 0 && progress >= 0.999f) { // done, as soon as the server can believe it
			finish(client, player);
		} else if (down && !player.isShiftKeyDown()) {
			work(client, player, pressed);
		} else if (spot >= 0 && step.fasten() != Fastening.HAMMER) {
			letGo(client, player);
		}
	}

	private static int nearest(LocalPlayer player, MachineKitBlockEntity which) {
		if (step == null) {
			return -1;
		}
		int best = -1;
		double least = 0.17;
		for (int i = 0; i < places.size(); i++) {
			if (open(which, i)) {
				double off = off(player, KitClient.world(which, point(places.get(i), step.fasten(), i == spot, i == spot ? progress : 0)));
				if (off < least) {
					least = off;
					best = i;
				}
			}
		}
		return best;
	}

	private static boolean hose() {
		return step != null && (step.fasten() == Fastening.PIPES || step.fasten() == Fastening.WIRES);
	}

	private static void work(Minecraft client, LocalPlayer player, boolean pressed) {
		if (step == null || machine == null) {
			return;
		}
		Fastening kind = step.fasten();
		if (spot < 0 || kind != Fastening.PIPES && kind != Fastening.WIRES && aimed >= 0 && aimed != spot) {
			boolean goesOn = kind == Fastening.BOLTS || kind == Fastening.WELD || slow;
			if (!pressed && !(goesOn && worked > 0)) {
				return;
			}
			int next = aimed;
			for (int i = 0; next < 0 && i < places.size() && (pressed || slow); i++) {
				next = open(machine, i) ? i : -1;
			}
			if (next < 0) {
				return;
			}
			slow = aimed < 0;
			begin(next);
		}
		worked++;
		if (slow && aimed == spot && !hose()) {
			slow = false;
		}
		if (slow) {
			progress += 1 / SLOW;
			if (worked % 8 == 0) {
				sound(client, player, Assembly.sound(kind), kind == Fastening.HAMMER ? 0.1f : 0.25f, 1.3f);
			}
		} else {
			switch (kind) {
				case BOLTS -> {
					if (aimed == spot) {
						progress += 1 / BOLT;
						if (worked % 3 == 0) {
							sound(client, player, SoundEvents.CHAIN_STEP, 0.4f, 1.2f + 0.6f * progress);
						}
					}
				}
				case WELD -> {
					if (aimed == spot) {
						progress += 1 / SEAM;
						if (worked % 4 == 0) {
							sound(client, player, SoundEvents.FIRE_EXTINGUISH, 0.12f, 2);
						}
					}
				}
				case HAMMER -> {
					if (pressed && aimed == spot) {
						boolean strong = strong();
						progress += strong ? 0.5f : 0.25f;
						player.swing(net.minecraft.world.InteractionHand.MAIN_HAND, false);
						sound(client, player, strong ? SoundEvents.ANVIL_LAND : SoundEvents.ANVIL_HIT, strong ? 0.25f : 0.15f, 1.5f + 0.3f * progress);
					}
				}
				default -> { // it hangs on the hand until it is let go
				}
			}
		}
	}

	private static void begin(int number) {
		spot = number;
		progress = 0;
		worked = 0;
		if (machine != null && machine.getLevel() != null && step != null) {
			began = machine.getLevel().getGameTime();
			Place place = places.get(number);
			say(Assembly.Word.BEGIN, number, KitClient.world(machine, step.fasten() == Fastening.WELD ? place.from.lerp(place.at, 0.5) : place.at));
		}
	}

	/** Whether the end of the hose in the hand is at its socket. */
	static boolean atSocket(LocalPlayer player) {
		return machine != null && spot >= 0 && hose() && !slow && off(player, KitClient.world(machine, places.get(spot).at)) < 0.2;
	}

	/** Whether the player holds the end of a hose. */
	static boolean carries() {
		return spot >= 0 && hose() && !slow;
	}

	private static void letGo(Minecraft client, LocalPlayer player) {
		if (atSocket(player)) {
			finish(client, player);
			return;
		}
		if (carries()) {
			sound(client, player, SoundEvents.CHAIN_FALL, 0.4f, 0.8f);
		}
		leave();
	}

	private static void finish(Minecraft client, LocalPlayer player) {
		if (step == null || player.level().getGameTime() - began <= step.fasten().least()) {
			if (hose()) {
				leave(); // let go too soon
			}
			return;
		}
		say(Assembly.Word.DONE, spot, Vec3.ZERO);
		reported |= 1 << spot;
		trusted = player.level().getGameTime() + TRUST;
		sound(client, player, hose() ? SoundEvents.CRAFTER_CRAFT : SoundEvents.IRON_TRAPDOOR_CLOSE, 0.5f, 1.7f);
		spot = -1;
		progress = 0;
	}

	private static void leave() {
		if (spot >= 0 && machine != null) {
			say(Assembly.Word.STOP, spot, Vec3.ZERO);
		}
		spot = -1;
		progress = 0;
		worked = 0;
		slow = false;
	}

	private static void forget() {
		machine = null;
		step = null;
		spot = -1;
		aimed = -1;
		placesOf = null;
	}

	private static void say(Assembly.Word word, int number, Vec3 place) {
		if (machine != null && Minecraft.getInstance().getConnection() != null) {
			ClientPlayNetworking.send(new Assembly.Payload(machine.getBlockPos(), word, number, place));
		}
	}

	private static void sound(Minecraft client, LocalPlayer player, SoundEvent sound, float volume, float pitch) {
		if (client.level != null) {
			Vec3 at = machine == null || spot < 0 ? player.position() : KitClient.world(machine, places.get(spot).at);
			client.level.playLocalSound(at.x, at.y, at.z, sound, SoundSource.BLOCKS, volume, pitch, false);
		}
	}

	/** Sparks fly where anybody welds. */
	private static void sparks(Minecraft client) {
		if (client.level == null) {
			return;
		}
		for (Player other : client.level.players()) {
			Assembly.Work work = other.getAttached(Assembly.WORK);
			if (work == null || work.kind() != Fastening.WELD) {
				continue;
			}
			boolean mine = other == client.player && machine != null && spot >= 0;
			Vec3 at = mine ? KitClient.world(machine, point(places.get(spot), Fastening.WELD, true, progress)) : work.place();
			for (int i = 0; i < 2; i++) {
				client.level.addParticle(ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z, client.level.random.nextGaussian() * 0.6, client.level.random.nextDouble() * 0.8, client.level.random.nextGaussian() * 0.6);
			}
			if (client.level.getGameTime() % 5 == 0) {
				client.level.addParticle(ParticleTypes.SMOKE, at.x, at.y, at.z, 0, 0.03, 0);
			}
		}
	}
}
