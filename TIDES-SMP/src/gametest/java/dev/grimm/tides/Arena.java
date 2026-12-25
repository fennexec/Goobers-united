package dev.grimm.tides;

import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.ally.AllyService;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.patron.AbilitySlot;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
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
		player.snapTo(position.x, position.y, position.z);
	}

	<T extends Mob> T mob(EntityType<T> type, double x, double z) {
		T mob = context.spawnWithNoFreeWill(type, new Vec3(1.5 + x, height, 1.5 + z));
		mob.setNoGravity(true);
		mobs.add(mob);
		return mob;
	}

	/** Equip a Totem and raise it through the items, as far as {@code stage}; 4 adds the Soul. */
	static void equip(ServerPlayer player, Item totem, int stage) {
		// Upgrades are refused in combat, and these tests are not about that.
		player.removeAttached(dev.grimm.tides.equipment.TidesAttachments.COMBAT_UNTIL);
		// Test players are kept between runs, with whatever cooldowns the last run left.
		player.removeAttached(dev.grimm.tides.equipment.TidesAttachments.COOLDOWNS);
		EquipmentService.setTotem(player, new ItemStack(totem));
		if (stage >= 2) {
			TestPlayers.use(player, new ItemStack(TidesContent.SEED_OF_LIFE));
		}
		if (stage >= 3) {
			TestPlayers.use(player, new ItemStack(TidesContent.DEMON_HEART));
		}
		if (stage >= 4) {
			TestPlayers.use(player, new ItemStack(TidesContent.SOUL_OF_THE_END));
		}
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
		context.assertTrue(condition, Component.literal(message));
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
