package dev.grimm.tides;

import dev.grimm.tides.ally.AllyService;
import dev.grimm.tides.combat.CombatTracker;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.equipment.EquipmentMenu;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.equipment.TidesEquipment;
import dev.grimm.tides.patron.TotemItem;
import dev.grimm.tides.patron.TotemStage;
import dev.grimm.tides.world.SoulOfTheEndDrop;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import java.util.List;

/** Totem equipment, progression, Avatar, combat lock, death and the Soul of the End. */
public class TotemGameTest {

	@GameTest
	public void recipes(GameTestHelper context) {
		expectCraft(context, TidesContent.SEED_OF_LIFE,
				Items.MOSS_BLOCK, Items.GLOW_BERRIES, Items.MOSS_BLOCK,
				Items.GLOW_BERRIES, Items.GOLDEN_APPLE, Items.GLOW_BERRIES,
				Items.MOSS_BLOCK, Items.GLOW_BERRIES, Items.MOSS_BLOCK);
		expectCraft(context, TidesContent.DEMON_HEART,
				Items.MAGMA_CREAM, Items.BLAZE_POWDER, Items.MAGMA_CREAM,
				Items.BLAZE_POWDER, Items.NETHER_STAR, Items.BLAZE_POWDER,
				Items.MAGMA_CREAM, Items.BLAZE_POWDER, Items.MAGMA_CREAM);
		context.succeed();
	}

	private static void expectCraft(GameTestHelper context, Item result, Item... grid) {
		CraftingInput input = CraftingInput.of(3, 3, java.util.Arrays.stream(grid).map(ItemStack::new).toList());
		var recipe = context.getLevel().recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, context.getLevel());
		check(context, recipe.isPresent(), "No recipe for " + result);
		check(context, recipe.get().value().assemble(input).is(holder -> holder.value() == result),
				"Wrong result for " + result);
	}

	@GameTest
	public void progressionAndAvatar(GameTestHelper context) {
		ServerPlayer first = TestPlayers.join(context);
		ServerPlayer second = TestPlayers.join(context);

		ItemStack held = TestPlayers.use(first, new ItemStack(TidesContent.BULWARK_TOTEM));
		check(context, held.isEmpty(), "Equipping kept the item in hand");
		check(context, stage(first) == TotemStage.PASSIVE, "A new Totem is not Passive");
		ItemStack spare = TestPlayers.use(first, new ItemStack(TidesContent.MIRAGE_TOTEM));
		check(context, spare.getCount() == 1 && equipped(first).getItem() == TidesContent.BULWARK_TOTEM,
				"A second Totem replaced the first");

		check(context, TestPlayers.use(first, new ItemStack(TidesContent.DEMON_HEART)).getCount() == 1,
				"Demon Heart skipped a stage");
		check(context, TestPlayers.use(first, new ItemStack(TidesContent.SOUL_OF_THE_END)).getCount() == 1,
				"The Soul was accepted by a Passive Totem");
		check(context, TestPlayers.use(first, new ItemStack(TidesContent.SEED_OF_LIFE)).isEmpty(), "Seed kept");
		check(context, stage(first) == TotemStage.UTILITY, "Seed did not reach Utility");
		check(context, TestPlayers.use(first, new ItemStack(TidesContent.SEED_OF_LIFE)).getCount() == 1,
				"Seed consumed twice");
		check(context, TestPlayers.use(first, new ItemStack(TidesContent.DEMON_HEART)).isEmpty(), "Heart kept");
		check(context, stage(first) == TotemStage.ACTIVE, "Heart did not reach Active");
		check(context, !EquipmentService.equipment(first).avatar(), "Avatar without the Soul");

		ItemStack soul = TestPlayers.use(first, new ItemStack(TidesContent.SOUL_OF_THE_END));
		check(context, soul.isEmpty() && EquipmentService.equipment(first).avatar(), "No Avatar with the Soul");

		// Taking the Soul out through the menu ends Avatar at once; it stays a physical item.
		EquipmentMenu.open(first);
		var menu = first.containerMenu;
		menu.clicked(1, 0, ContainerInput.PICKUP, first);
		check(context, menu.getCarried().getItem() == TidesContent.SOUL_OF_THE_END, "Soul not picked up");
		check(context, !EquipmentService.equipment(first).avatar() && stage(first) == TotemStage.ACTIVE,
				"Totem did not revert to Active");
		ItemStack carried = menu.getCarried().copy();
		menu.setCarried(ItemStack.EMPTY);
		first.closeContainer();

		// It can be handed to someone else.
		TestPlayers.use(second, new ItemStack(TidesContent.ARBITER_TOTEM));
		TestPlayers.use(second, new ItemStack(TidesContent.SEED_OF_LIFE));
		TestPlayers.use(second, new ItemStack(TidesContent.DEMON_HEART));
		TestPlayers.use(second, carried);
		check(context, EquipmentService.equipment(second).avatar(), "Transferred Soul gave no Avatar");

		// Equipment survives serialisation with its stage.
		var ops = context.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
		var saved = TidesEquipment.CODEC.encodeStart(ops, EquipmentService.equipment(second)).getOrThrow();
		TidesEquipment loaded = TidesEquipment.CODEC.parse(ops, saved).getOrThrow();
		check(context, loaded.avatar() && loaded.totem().getItem() == TidesContent.ARBITER_TOTEM,
				"Equipment changed when saved and loaded");

		TestPlayers.remove(context, first, second);
		context.succeed();
	}

	@GameTest
	public void totemIsSealedDuringCombat(GameTestHelper context) {
		ServerPlayer player = TestPlayers.join(context);
		ServerPlayer enemy = TestPlayers.join(context);
		ServerPlayer friend = TestPlayers.join(context);
		AllyService allies = AllyService.get(context.getLevel().getServer());
		allies.sendRequest(player.getUUID(), friend.getUUID());
		allies.acceptRequest(friend.getUUID(), player.getUUID());
		TestPlayers.use(player, new ItemStack(TidesContent.DRIFTER_TOTEM));
		player.getInventory().clearContent();
		var damage = context.getLevel().damageSources();

		friend.hurtServer(context.getLevel(), damage.playerAttack(player), 1);
		player.hurtServer(context.getLevel(), damage.fall(), 1);
		check(context, !CombatTracker.inCombat(player), "An ally or a fall started combat");

		var zombie = context.spawn(EntityTypes.ZOMBIE, new BlockPos(1, 2, 1));
		zombie.hurtServer(context.getLevel(), damage.playerAttack(player), 1);
		check(context, CombatTracker.secondsLeft(player) == TidesConfig.get().combat.mobSeconds,
				"A hostile mob should lock for the short time");

		player.setAttached(TidesAttachments.COMBAT_UNTIL, 0L);
		EquipmentMenu.open(player);
		var menu = player.containerMenu;
		check(context, menu instanceof EquipmentMenu && menu.stillValid(player), "Menu did not open");
		enemy.hurtServer(context.getLevel(), damage.playerAttack(player), 1);
		long full = TidesConfig.get().combat.playerSeconds;
		check(context, CombatTracker.secondsLeft(player) == full && CombatTracker.secondsLeft(enemy) == full,
				"Both players of a fight should be locked for the long time");
		check(context, !menu.stillValid(player), "The open menu survived the start of a fight");
		menu.clicked(0, 0, ContainerInput.QUICK_MOVE, player);
		check(context, equipped(player).getItem() == TidesContent.DRIFTER_TOTEM, "Totem left the slot in combat");
		player.closeContainer();
		EquipmentMenu.open(player);
		check(context, !(player.containerMenu instanceof EquipmentMenu), "The menu opened in combat");
		check(context, TestPlayers.use(player, new ItemStack(TidesContent.SEED_OF_LIFE)).getCount() == 1
				&& stage(player) == TotemStage.PASSIVE, "A Seed could be used in combat");

		// One tick short of the end, then at it.
		long now = context.getLevel().getGameTime();
		player.setAttached(TidesAttachments.COMBAT_UNTIL, now + 1);
		check(context, CombatTracker.inCombat(player), "Unlocked early");
		player.setAttached(TidesAttachments.COMBAT_UNTIL, now);
		check(context, !CombatTracker.inCombat(player), "Still locked when the time ran out");

		// A harder hit gets through the hurt immunity of the last one.
		enemy.hurtServer(context.getLevel(), damage.playerAttack(player), 3);
		player.die(damage.generic());
		check(context, !CombatTracker.inCombat(player), "Death did not end combat");

		zombie.discard();
		allies.removeAlly(player.getUUID(), friend.getUUID());
		TestPlayers.remove(context, player, enemy, friend);
		context.succeed();
	}

	@GameTest
	public void equipmentDropsOnDeathUnlessKept(GameTestHelper context) {
		var rules = context.getLevel().getGameRules();
		ServerPlayer keeper = TestPlayers.join(context);
		ServerPlayer loser = TestPlayers.join(context);
		TestPlayers.use(keeper, new ItemStack(TidesContent.MIRAGE_TOTEM));
		TestPlayers.use(loser, new ItemStack(TidesContent.ARBITER_TOTEM));

		boolean before = rules.get(GameRules.KEEP_INVENTORY);
		rules.set(GameRules.KEEP_INVENTORY, true, context.getLevel().getServer());
		keeper.die(context.getLevel().damageSources().generic());
		rules.set(GameRules.KEEP_INVENTORY, false, context.getLevel().getServer());
		loser.die(context.getLevel().damageSources().generic());
		rules.set(GameRules.KEEP_INVENTORY, before, context.getLevel().getServer());

		check(context, !equipped(keeper).isEmpty(), "keepInventory lost the Totem");
		check(context, !equipped(loser).isEmpty(), "Death took the Totem");
		List<ItemEntity> drops = context.getLevel().getEntitiesOfClass(ItemEntity.class,
				new AABB(loser.blockPosition()).inflate(4),
				item -> item.getItem().getItem() == TidesContent.ARBITER_TOTEM);
		check(context, drops.isEmpty(), "The equipped Totem dropped");
		drops.forEach(ItemEntity::discard);
		TestPlayers.remove(context, keeper, loser);
		context.succeed();
	}

	@GameTest
	public void onlyOneSoulPerWorld(GameTestHelper context) {
		var state = SoulOfTheEndDrop.state(context.getLevel().getServer());
		// The test world is kept between runs.
		state.setDropped(false);
		AABB around = new AABB(context.absolutePos(new BlockPos(1, 2, 1))).inflate(8);

		for (int i = 0; i < 2; i++) {
			var dragon = EntityTypes.ENDER_DRAGON.create(context.getLevel(), EntitySpawnReason.COMMAND);
			var position = context.absoluteVec(new net.minecraft.world.phys.Vec3(1.5, 3, 1.5));
			dragon.snapTo(position.x, position.y, position.z);
			context.getLevel().addFreshEntity(dragon);
			dragon.kill(context.getLevel());
		}

		List<ItemEntity> souls = context.getLevel().getEntitiesOfClass(ItemEntity.class, around,
				item -> item.getItem().getItem() == TidesContent.SOUL_OF_THE_END);
		check(context, souls.size() == 1, "Expected one Soul, found " + souls.size());
		check(context, state.dropped(), "The drop was not recorded");
		souls.forEach(ItemEntity::discard);
		context.succeed();
	}

	private static ItemStack equipped(ServerPlayer player) {
		return EquipmentService.equipment(player).totem();
	}

	private static TotemStage stage(ServerPlayer player) {
		return TotemItem.stageOf(equipped(player));
	}

	private static void check(GameTestHelper context, boolean condition, String message) {
		context.assertTrue(condition, Component.literal(message));
	}
}
