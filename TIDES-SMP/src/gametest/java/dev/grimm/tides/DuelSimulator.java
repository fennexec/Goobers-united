package dev.grimm.tides;

import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.patron.Resonance;
import dev.grimm.tides.patron.TotemItem;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.commands.arguments.EntityAnchorArgument;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Two scripted players trade sword blows at close range while using their abilities as soon as they
 * can. The fighters never move apart; this tests what abilities do to a straight fight, not
 * movement. A third of a minute of cooldowns would not show, so the run lasts a minute.
 */
final class DuelSimulator {

	enum Kit { IRON, DIAMOND, NETHERITE }

	private static final int SWING_TICKS = 12;
	/** How many Thunderstep dashes the simulations managed: zero would mean the script is broken. */
	private static final java.util.Set<String> DEBUG = java.util.concurrent.ConcurrentHashMap.newKeySet();
	static final java.util.concurrent.atomic.AtomicInteger STEPS = new java.util.concurrent.atomic.AtomicInteger();
	private static final int LIMIT = 1200;
	private static final Path RESULTS = FabricLoader.getInstance().getGameDir().resolve("combat-sim.csv");

	static {
		// A fresh file for every run.
		try {
			Files.deleteIfExists(RESULTS);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private DuelSimulator() {}

	static void run(GameTestHelper context, Item first, Item second, Kit kit) {
		Arena arena = new Arena(context, 60);
		ServerPlayer a = arena.player(0, 0);
		ServerPlayer b = arena.player(0, 2);
		b.setYRot(180);
		b.setYHeadRot(180);
		a.removeAttached(dev.grimm.tides.equipment.TidesAttachments.COMBAT_UNTIL);
		if (first != null) {
			Arena.equip(a, first, 3);
		}
		if (second != null) {
			Arena.equip(b, second, 3);
		}
		gear(a, kit);
		gear(b, kit);
		if (a.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR) < (kit == Kit.IRON ? 14 : 19)) {
			arena.check(false, "The armor did not take: " + a.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR));
		}
		a.setHealth(a.getMaxHealth());
		b.setHealth(b.getMaxHealth());
		String name = (first == null ? "none" : ((TotemItem) first).patron().id().getPath()) + ","
				+ (second == null ? "none" : ((TotemItem) second).patron().id().getPath()) + "," + kit;
		double[] damageDealt = new double[2];
		float[] lastHealth = {a.getHealth(), b.getHealth()};
		boolean[] done = {false};

		context.onEachTick(() -> {
			if (done[0]) {
				return;
			}
			long tick = context.getTick();
			for (ServerPlayer p : new ServerPlayer[] {a, b}) {
				// Mock players do not tick, so run the timers that matter by hand.
				p.hurtTime = Math.max(0, p.hurtTime - 1);
				set(p, "invulnerableTime", Math.max(0, (int) get(p, "invulnerableTime") - 1));
			}
			if (!a.isAlive() || !b.isAlive() || tick >= LIMIT) {
				done[0] = true;
				finish(arena, name, a, b, tick, damageDealt);
				return;
			}
			// Back to arm's length after knockback, dashes and the like.
			arena.place(a, 0, 0);
			arena.place(b, 0, 2);
			a.lookAt(EntityAnchorArgument.Anchor.EYES, b.getEyePosition());
			b.lookAt(EntityAnchorArgument.Anchor.EYES, a.getEyePosition());
			abilities(a, tick);
			abilities(b, tick);
			if (tick % SWING_TICKS == 0) {
				// Whoever strikes first alternates, so nobody gets the first blow every time.
				boolean aFirst = (tick / SWING_TICKS) % 2 == 0;
				swing(aFirst ? a : b, aFirst ? b : a);
				swing(aFirst ? b : a, aFirst ? a : b);
			}
			damageDealt[0] += Math.max(0, lastHealth[1] - b.getHealth());
			damageDealt[1] += Math.max(0, lastHealth[0] - a.getHealth());
			lastHealth[0] = a.getHealth();
			lastHealth[1] = b.getHealth();
		});
	}

	private static void swing(ServerPlayer from, ServerPlayer to) {
		if (!from.isAlive() || !to.isAlive()) {
			return;
		}
		set(from, "attackStrengthTicker", 100);
		from.attack(to);
	}

	/** Skill whenever it is ready, ultimate whenever the gauge is full. */
	private static void abilities(ServerPlayer player, long tick) {
		if (!player.isAlive()) {
			return;
		}
		AbilityService.activate(player, AbilitySlot.UTILITY);
		if (dev.grimm.tides.equipment.EquipmentService.equipment(player).totem().getItem() instanceof TotemItem) {
			AbilityService.activate(player, AbilitySlot.ACTIVE);
		}
	}

	private static void gear(ServerPlayer player, Kit kit) {
		var registry = player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
		boolean enchanted = kit != Kit.IRON;
		Item[][] pieces = {
				{Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS},
				{Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS},
				{Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS}};
		EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
		for (int i = 0; i < 4; i++) {
			ItemStack piece = new ItemStack(pieces[kit.ordinal()][i]);
			if (enchanted) {
				piece.enchant(registry.getOrThrow(Enchantments.PROTECTION), 4);
			}
			player.setItemSlot(slots[i], piece);
		}
		ItemStack sword = new ItemStack(new Item[] {Items.IRON_SWORD, Items.DIAMOND_SWORD, Items.NETHERITE_SWORD}[kit.ordinal()]);
		sword.enchant(registry.getOrThrow(Enchantments.SHARPNESS), 5);
		player.setItemSlot(EquipmentSlot.MAINHAND, sword);
		// A mock player never ticks, which is when armor and weapon attributes would be applied.
		try {
			var method = LivingEntity.class.getDeclaredMethod("detectEquipmentUpdates");
			method.setAccessible(true);
			method.invoke(player);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static void finish(Arena arena, String name, ServerPlayer a, ServerPlayer b, long tick, double[] dealt) {
		String winner = !a.isAlive() && !b.isAlive() ? "both" : !a.isAlive() ? "second" : !b.isAlive() ? "first" : "none";
		String line = String.format("%s,%s,%d,%.1f,%.1f,%.0f,%.0f,%d%n", name, winner, tick, a.isAlive() ? a.getHealth() : 0,
				b.isAlive() ? b.getHealth() : 0, dealt[0], dealt[1], STEPS.get());
		synchronized (DuelSimulator.class) {
			try {
				Files.writeString(RESULTS, line, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			} catch (IOException e) {
				arena.context.assertTrue(false, Component.literal("Could not write results: " + e));
			}
		}
		arena.finish();
	}

	private static Object get(Object target, String field) {
		try {
			Field f = find(target.getClass(), field);
			return f.get(target);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static void set(Object target, String field, Object value) {
		try {
			find(target.getClass(), field).set(target, value);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static Field find(Class<?> type, String name) throws NoSuchFieldException {
		for (Class<?> c = type; c != null; c = c.getSuperclass()) {
			try {
				Field f = c.getDeclaredField(name);
				f.setAccessible(true);
				return f;
			} catch (NoSuchFieldException ignored) {
				// try the parent class
			}
		}
		throw new NoSuchFieldException(name);
	}
}
