package dev.bellum.ballistics;

import dev.bellum.gun.Cartridge;
import dev.bellum.net.FireC2S;
import dev.bellum.net.ImpactS2C;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** All bullets in the air. */
public final class Bullets {
	/** 520 joules, all of a 9 mm at the muzzle, are 9.5: three such hits for a zombie. */
	static final float JOULES_PER_DAMAGE = 55;
	static final float HEAD = 2.3f;
	private static final double SEEN = 96;
	/** How long the server remembers where players were, in ticks. */
	private static final int REMEMBERED = 12;
	/** Nobody walks so far in that time, squared. */
	private static final double TELEPORT = 36;
	/** Mobs are not remembered: they may be seen so far from where they are, squared. */
	private static final double MOB_BEHIND = 4;

	private static final List<Bullet> FLYING = new ArrayList<>();
	private static final Map<Player, Vec3[]> WERE = new WeakHashMap<>();

	private Bullets() {
	}

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				WERE.computeIfAbsent(player, key -> new Vec3[REMEMBERED])[server.getTickCount() % REMEMBERED] = player.position();
			}
			if (!FLYING.isEmpty()) {
				FLYING.removeIf(bullet -> !bullet.tick());
			}
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			FLYING.clear();
			WERE.clear();
		});
	}

	/** Its first tick is now: at close range nobody waits for a bullet. */
	public static void fire(ServerPlayer shooter, Cartridge cartridge, Vec3 from, Vec3 speed, List<FireC2S.Seen> seen) {
		Bullet bullet = new Bullet(shooter, cartridge, from, speed, behind(shooter, seen));
		if (bullet.tick()) {
			FLYING.add(bullet);
		}
	}

	/**
	 * How far from their real places those stand that the shooter sees. Everyone is seen where they were some ticks ago: the net takes its time, and games smooth how others walk.
	 * What the shooter's game says is not trusted: a player has to have been there.
	 */
	private static Map<Entity, Vec3> behind(ServerPlayer shooter, List<FireC2S.Seen> seen) {
		Map<Entity, Vec3> behind = new HashMap<>();
		for (FireC2S.Seen one : seen) {
			Entity entity = shooter.level().getEntity(one.entity());
			if (entity == null || entity == shooter || !Double.isFinite(one.place().lengthSqr())) {
				continue;
			}
			Vec3 place = entity instanceof Player player ? onTheirWay(player, one.place()) : one.place();
			if (place.distanceToSqr(entity.position()) < (entity instanceof Player ? TELEPORT : MOB_BEHIND)) {
				behind.put(entity, place.subtract(entity.position()));
			}
		}
		return behind;
	}

	/** The place nearest to this one where a player has been lately. */
	private static Vec3 onTheirWay(Player player, Vec3 place) {
		Vec3 later = player.position();
		Vec3 best = later;
		Vec3[] were = WERE.get(player);
		int now = player.level().getServer().getTickCount();
		for (int ago = 1; were != null && ago < REMEMBERED; ago++) {
			Vec3 was = were[Math.floorMod(now - ago, REMEMBERED)];
			if (was == null || was.distanceToSqr(later) > TELEPORT) {
				break;
			}
			Vec3 step = later.subtract(was);
			double along = step.lengthSqr() < 1.0E-8 ? 0 : Mth.clamp(place.subtract(was).dot(step) / step.lengthSqr(), 0, 1);
			Vec3 near = was.add(step.scale(along));
			if (near.distanceToSqr(place) < best.distanceToSqr(place)) {
				best = near;
			}
			later = was;
		}
		return best;
	}

	static void tell(ServerLevel level, ImpactS2C impact) {
		for (ServerPlayer player : PlayerLookup.around(level, impact.place(), SEEN)) {
			ServerPlayNetworking.send(player, impact);
		}
	}
}
