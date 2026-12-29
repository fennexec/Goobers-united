package dev.grimm.tides.gametest;

import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.ally.AllyService;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.patron.AbilitySlot;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * A stage for one ability test: real server players in open air, at a height of their own so that
 * tests running side by side cannot reach each other.
 */
final class Arena {

	final GameTestHelper context;
	private final int height;
	private final List<ServerPlayer> players = new ArrayList<>();
	private final List<Mob> mobs = new ArrayList<>();

	Arena(GameTestHelper context, int height) {
		this.context = context;
		this.height = height;
		holdChunks(context);
	}

	/**
	 * The test server force-loads only a test's own chunks, and the ones around come in their own time;
	 * a creature put into a chunk that is still loading is invisible to the world and never ticks. So
	 * every chunk an arena can reach is held loaded, and this waits until each one ticks creatures.
	 */
	private static void holdChunks(GameTestHelper context) {
		var level = context.getLevel();
		var a = context.absolutePos(new net.minecraft.core.BlockPos(-24, 0, -24));
		var b = context.absolutePos(new net.minecraft.core.BlockPos(32, 0, 40));
		List<net.minecraft.core.BlockPos> centres = new ArrayList<>();
		for (int x = Math.min(a.getX(), b.getX()) >> 4; x <= Math.max(a.getX(), b.getX()) >> 4; x++) {
			for (int z = Math.min(a.getZ(), b.getZ()) >> 4; z <= Math.max(a.getZ(), b.getZ()) >> 4; z++) {
				level.setChunkForced(x, z, true);
				centres.add(new net.minecraft.core.BlockPos((x << 4) + 8, a.getY(), (z << 4) + 8));
			}
		}
		long deadline = System.nanoTime() + 30_000_000_000L;
		while (!centres.stream().allMatch(level::isPositionEntityTicking) && System.nanoTime() < deadline) {
			if (!level.getChunkSource().pollTask()) {
				java.util.concurrent.locks.LockSupport.parkNanos(200_000);
			}
		}
	}

	ServerPlayer player(double x, double z) {
		ServerPlayer player = TestPlayers.join(context);
		place(player, x, z);
		player.setYRot(0);
		player.setYHeadRot(0);
		player.setXRot(0);
		players.add(player);
		return player;
	}

	Vec3 at(double x, double z) {
		return context.absoluteVec(new Vec3(1.5 + x, height, 1.5 + z));
	}

	void place(ServerPlayer player, double x, double z) {
		Vec3 position = at(x, z);
		player.moveTo(position.x, position.y, position.z);
	}

	<T extends Mob> T mob(EntityType<T> type, double x, double z) {
		T mob = context.spawnWithNoFreeWill(type, new Vec3(1.5 + x, height, 1.5 + z));
		mob.setNoGravity(true);
		mobs.add(mob);
		return mob;
	}

	/** Learn and choose all of a patron's abilities, as {@code /tides class} does. */
	static void equip(ServerPlayer player, dev.grimm.tides.patron.Patron patron) {
		// Choosing is refused in combat, and these tests are not about that.
		dev.grimm.tides.platform.Attach.remove(player, dev.grimm.tides.equipment.TidesAttachments.COMBAT_UNTIL);
		// Test players are kept between runs, with whatever cooldowns the last run left.
		dev.grimm.tides.platform.Attach.remove(player, dev.grimm.tides.equipment.TidesAttachments.COOLDOWNS);
		dev.grimm.tides.command.AdminCommands.equipKit(player, patron);
		AbilityService.tickPassive(player);
	}

	void ally(ServerPlayer first, ServerPlayer second) {
		AllyService allies = AllyService.get(context.getLevel().getServer());
		allies.sendRequest(first.getUUID(), second.getUUID());
		allies.acceptRequest(second.getUUID(), first.getUUID());
	}

	AbilityService.Result use(ServerPlayer player, AbilitySlot slot) {
		return AbilityService.activate(player, slot);
	}

	void check(boolean condition, String message) {
		context.assertTrue(condition, message);
	}

	void near(double expected, double actual, String what) {
		check(Math.abs(expected - actual) < 0.01, what + ": expected " + expected + " but was " + actual);
	}

	void finish() {
		mobs.forEach(Mob::discard);
		TestPlayers.remove(context, players.toArray(ServerPlayer[]::new));
		context.succeed();
	}
}
