package dev.malady.herbs;

import dev.malady.Malady;
import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import dev.malady.hearth.Work;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.treatment.Treatment;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Herbs, the mortar and what is ground in it. */
public final class HerbGameTests {
	private static final BlockPos AT = new BlockPos(3, 2, 3);

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	@SuppressWarnings("removal")
	private static ServerPlayer player(GameTestHelper helper) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		player.setGameMode(GameType.SURVIVAL);
		player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
		player.setNoGravity(true);
		Vec3 at = helper.absoluteVec(new Vec3(3.5, 2, 2));
		player.snapTo(at.x, at.y, at.z, 0, 0);
		return player;
	}

	private static void remove(ServerPlayer player) {
		player.level().getServer().getPlayerList().remove(player);
	}

	private static void hold(ServerPlayer player, ItemStack stack) {
		player.setItemInHand(InteractionHand.MAIN_HAND, stack);
	}

	private static void use(GameTestHelper helper, ServerPlayer player) {
		BlockPos pos = helper.absolutePos(AT);
		player.gameMode.useItemOn(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
	}

	/** Uses the mortar and waits until that is done. */
	private static void work(GameTestHelper helper, ServerPlayer player, Work.Kind kind, Runnable then) {
		use(helper, player);
		Work.Doing doing = Work.of(player);
		check(helper, doing != null && doing.kind() == kind, "at work: " + kind);
		helper.runAfterDelay(kind.ticks + 2, () -> {
			check(helper, Work.of(player) == null, "done: " + kind);
			then.run();
		});
	}

	private static Mortar.Entity mortar(GameTestHelper helper) {
		return helper.getBlockEntity(AT, Mortar.Entity.class);
	}

	private static void fill(GameTestHelper helper, ServerPlayer player, Runnable then) {
		work(helper, player, Work.Kind.PUT, () -> work(helper, player, Work.Kind.PUT, () -> work(helper, player, Work.Kind.PUT, then)));
	}

	@GameTest(maxTicks = 300)
	public void threeHerbsMakeTwoRemedies(GameTestHelper helper) {
		helper.setBlock(AT, Herbs.MORTAR);
		ServerPlayer player = player(helper);
		hold(player, new ItemStack(Herbs.FEVERFEW, 5));
		fill(helper, player, () -> {
			check(helper, mortar(helper).count() == 3 && player.getMainHandItem().getCount() == 2, "three are in it");
			use(helper, player);
			check(helper, Work.of(player) == null, "no fourth one");
			hold(player, ItemStack.EMPTY);
			work(helper, player, Work.Kind.GRIND, () -> {
				check(helper, mortar(helper).done(), "ground");
				work(helper, player, Work.Kind.SCOOP, () -> {
					check(helper, player.getMainHandItem().is(Herbs.FEVERFEW_PASTE) && player.getMainHandItem().getCount() == 2, "two remedies, not " + player.getMainHandItem());
					check(helper, mortar(helper).herb() == null, "empty again");
					remove(player);
					helper.succeed();
				});
			});
		});
	}

	@GameTest(maxTicks = 300)
	public void disturbedWorkIsNotLost(GameTestHelper helper) {
		helper.setBlock(AT, Herbs.MORTAR);
		ServerPlayer player = player(helper);
		hold(player, new ItemStack(Herbs.THYME, 3));
		fill(helper, player, () -> {
			use(helper, player);
			helper.runAfterDelay(45, () -> {
				check(helper, mortar(helper).ground() == 2, "half ground, not " + mortar(helper).ground());
				hold(player, new ItemStack(Items.STICK));
			});
			helper.runAfterDelay(50, () -> {
				check(helper, Work.of(player) == null, "stopped");
				hold(player, ItemStack.EMPTY);
				use(helper, player);
			});
			helper.runAfterDelay(95, () -> {
				check(helper, mortar(helper).done() && Work.of(player) == null, "the other half takes half as long");
				remove(player);
				helper.succeed();
			});
		});
	}

	@GameTest(maxTicks = 200)
	public void herbsDoNotMixAndComeOutAgain(GameTestHelper helper) {
		helper.setBlock(AT, Herbs.MORTAR);
		ServerPlayer player = player(helper);
		hold(player, new ItemStack(Herbs.YARROW));
		work(helper, player, Work.Kind.PUT, () -> {
			hold(player, new ItemStack(Herbs.CALENDULA));
			use(helper, player);
			check(helper, Work.of(player) == null, "no other herb");
			hold(player, ItemStack.EMPTY);
			use(helper, player);
			check(helper, Work.of(player) == null, "one is not enough");
			player.setShiftKeyDown(true);
			work(helper, player, Work.Kind.SCOOP, () -> {
				check(helper, player.getMainHandItem().is(Herbs.YARROW.asItem()), "the herb comes out");
				player.setShiftKeyDown(false);
				Vec3 away = helper.absoluteVec(new Vec3(3.5, 2, 0));
				player.snapTo(away.x, away.y, away.z);
				use(helper, player);
				check(helper, Work.of(player) == null, "too far away");
				remove(player);
				helper.succeed();
			});
		});
	}

	@GameTest
	public void remediesAreWeakerThanMedicine(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		Bodies.update(player, body -> body.with(BodyStat.TEMPERATURE, 38.5f));
		ItemStack left = new ItemStack(Herbs.FEVERFEW_PASTE, 2).finishUsingItem(helper.getLevel(), player);
		new ItemStack(Herbs.THYME_PASTE).finishUsingItem(helper.getLevel(), player);
		var body = Bodies.get(player);
		check(helper, left.getCount() == 1, "one is eaten");
		check(helper, body.get(BodyStat.PAIN_RELIEF) > 15 && body.get(BodyStat.PAIN_RELIEF) < 30, "eases pain");
		check(helper, body.get(BodyStat.ANTIBIOTICS) > 5 && body.get(BodyStat.ANTIBIOTICS) < 20, "against infections");
		check(helper, body.get(BodyStat.TEMPERATURE) < 38.4f, "cools");
		Bodies.update(player, cold -> cold.with(BodyStat.TEMPERATURE, 35));
		new ItemStack(Herbs.FEVERFEW_PASTE).finishUsingItem(helper.getLevel(), player);
		check(helper, Bodies.get(player).get(BodyStat.TEMPERATURE) == 35, "makes nobody colder who is cold");
		remove(player);

		Injury cut = Injury.fresh(InjuryType.LACERATION, BodyPart.LEFT_ARM, 50);
		cut = cut.withCare(cut.care().withInfection(40));
		check(helper, Treatment.POULTICE.applies(cut) && !Treatment.HERB_SALVE.applies(cut), "a poultice for a cut");
		Injury dressed = Treatment.POULTICE.apply(cut);
		check(helper, dressed.bleeding() < cut.bleeding() && dressed.bleeding() > Treatment.STITCH.apply(cut).bleeding(), "slows bleeding");
		check(helper, dressed.care().infection() < 40 && dressed.care().infection() > Treatment.DISINFECT.apply(cut).care().infection(), "cleans less than disinfectant");
		Injury burn = Injury.fresh(InjuryType.BURN, BodyPart.LEFT_ARM, 50);
		check(helper, Treatment.HERB_SALVE.applies(burn), "a salve for a burn");
		Injury salved = Treatment.HERB_SALVE.apply(burn);
		check(helper, salved.care().closed() && salved.care().closedWell() < Treatment.SALVE.apply(burn).care().closedWell(), "worse than burn salve");
		helper.succeed();
	}

	@GameTest
	public void herbsGrowWild(GameTestHelper helper) {
		var biomes = helper.getLevel().registryAccess().lookupOrThrow(Registries.BIOME);
		for (String[] each : new String[][] {{"feverfew", "plains"}, {"yarrow", "meadow"}, {"calendula", "savanna"}, {"thyme", "taiga"}}) {
			var biome = biomes.getValueOrThrow(ResourceKey.create(Registries.BIOME, ResourceLocation.withDefaultNamespace(each[1])));
			var plants = biome.getGenerationSettings().features().get(GenerationStep.Decoration.VEGETAL_DECORATION.ordinal());
			check(helper, plants.stream().anyMatch(feature -> feature.is(Malady.id(each[0]))), each[0] + " grows in " + each[1]);
		}
		for (Herb herb : Herb.values()) {
			check(helper, new ItemStack(herb.plant()).is(net.minecraft.tags.ItemTags.SMALL_FLOWERS), herb + " is a flower");
			helper.setBlock(AT.below(), Blocks.GRASS_BLOCK);
			helper.setBlock(AT, herb.plant());
			BoneMealItem.growCrop(new ItemStack(Items.BONE_MEAL), helper.getLevel(), helper.absolutePos(AT));
			helper.assertItemEntityPresent(herb.plant().asItem(), AT, 2);
			check(helper, ((FlowerPotBlock) net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(Malady.id("potted_" + herb.getSerializedName()))).getPotted() == herb.plant(), "potted");
			helper.killAllEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class);
			helper.getLevel().destroyBlock(helper.absolutePos(AT), true);
			helper.assertItemEntityPresent(herb.plant().asItem(), AT, 2);
			helper.killAllEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class);
		}
		helper.succeed();
	}
}
