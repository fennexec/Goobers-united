package dev.bellum.ballistics;

import dev.bellum.gun.Cartridge;
import dev.bellum.net.ImpactS2C;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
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
	private static final int REMEMBERED = 6;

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
	public static void fire(ServerPlayer shooter, Cartridge cartridge, Vec3 from, Vec3 speed) {
		Bullet bullet = new Bullet(shooter, cartridge, from, speed, Math.min(REMEMBERED - 1, shooter.connection == null ? 0 : shooter.connection.latency() / 50));
		if (bullet.tick()) {
			FLYING.add(bullet);
		}
	}

	/** Where something was some ticks ago. Only players are remembered; others move slowly enough. */
	static AABB box(Entity entity, int ago) {
		AABB now = entity.getBoundingBox();
		Vec3[] were = ago > 0 && entity instanceof Player player ? WERE.get(player) : null;
		if (were == null) {
			return now;
		}
		Vec3 was = were[Math.floorMod(entity.level().getServer().getTickCount() - ago, REMEMBERED)];
		return was == null || was.distanceToSqr(entity.position()) > 36 ? now : now.move(was.subtract(entity.position())); // farther is a teleport
	}

	static void tell(ServerLevel level, ImpactS2C impact) {
		for (ServerPlayer player : PlayerLookup.around(level, impact.place(), SEEN)) {
			ServerPlayNetworking.send(player, impact);
		}
	}
}
