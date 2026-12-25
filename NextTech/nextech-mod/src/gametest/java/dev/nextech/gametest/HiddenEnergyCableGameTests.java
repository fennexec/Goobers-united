package dev.nextech.gametest;

import com.mojang.authlib.GameProfile;
import dev.nextech.core.network.cable.CableCell;
import dev.nextech.core.network.cable.CableFace;
import dev.nextech.core.network.cable.CableLayer;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.NexTechContent;

import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.energy.EnergyWorld;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/** Hidden energy cables (H4, docs/POWER_SYSTEM.md §13.9): laying, connecting, cutting and converting old cable blocks. */
public final class HiddenEnergyCableGameTests {
	private static final class Tester extends ServerPlayer {
		private String last = "";

		Tester(GameTestHelper helper, CommonListenerCookie cookie) {
			super(helper.getLevel().getServer(), helper.getLevel(), cookie.gameProfile(), cookie.clientInformation());
		}

		@Override
		public void displayClientMessage(Component component, boolean actionBar) {
			last = component.getString();
			super.displayClientMessage(component, actionBar);
		}
	}

	private static Tester tester(GameTestHelper helper, Item hand, int copper) {
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "hidden-cable-test"), false);
		Tester player = new Tester(helper, cookie);
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
		player.setGameMode(GameType.SURVIVAL);
		player.getInventory().clearContent();
		Vec3 at = Vec3.atCenterOf(helper.absolutePos(new BlockPos(4, 6, 6)));
		player.snapTo(at.x, at.y, at.z, 0, -90);
		ItemStack held = new ItemStack(hand);
		if (hand == NexTechContent.CABLE_TOOL) {
			held.set(NexTechContent.CABLE_LAYER, "energy_copper");
		}
		player.setItemInHand(InteractionHand.MAIN_HAND, held);
		if (copper > 0) {
			player.getInventory().setItem(5, new ItemStack(copper(), copper));
		}
		return player;
	}

	private static void leave(GameTestHelper helper, ServerPlayer player) {
		helper.getLevel().getServer().getPlayerList().remove(player);
	}

	private static Item copper() {
		return EnergyContent.COPPER_CABLE.asItem();
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static BlockPos p(int x, int y, int z) {
		return new BlockPos(x, y, z);
	}

	private static EnergyWorld energy() {
		return NexTechRuntime.energy().orElseThrow();
	}

	private static long received(GameTestHelper helper, BlockPos rel) {
		return energy().nodeAt(helper.getLevel(), helper.absolutePos(rel)).map(n -> energy().status(n).received()).orElse(-1L);
	}

	private static void sound(GameTestHelper helper) {
		List<String> problems = energy().verify();
		check(helper, problems.isEmpty(), "energy invariants violated: " + problems);
	}

	private static boolean use(GameTestHelper helper, ServerPlayer player, BlockPos rel, Direction face) {
		BlockPos abs = helper.absolutePos(rel);
		Vec3 at = Vec3.atCenterOf(abs).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
		InteractionResult r = player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND,
				new BlockHitResult(at, face, abs, false));
		return r instanceof InteractionResult.Success;
	}

	/** A stone floor at y 0 (the test's own floor level), so cables have something to hide in. */
	private static void floor(GameTestHelper helper) {
		for (int x = 0; x < 8; x++) {
			for (int z = 0; z < 8; z++) {
				helper.setBlock(p(x, 1, z), Blocks.STONE);
			}
		}
	}

	private static void clear(GameTestHelper helper) {
		for (BlockPos rel : BlockPos.betweenClosed(p(0, 0, 0), p(7, 5, 7))) {
			if (HiddenCables.cell(helper, rel) != null) {
				HiddenCables.cut(helper, rel);
			}
		}
	}

	private static List<BlockPos> cells(GameTestHelper helper) {
		return BlockPos.betweenClosedStream(p(0, 0, 0), p(7, 5, 7)).filter(rel -> HiddenCables.cell(helper, rel) != null).map(BlockPos::immutable).toList();
	}

	/**
	 * The tool on a generator, then on a lamp: the cable goes through the floor, uses its items, feeds the
	 * lamp and touches nothing else on its way; a cut darkens it and gives the cable back.
	 */
	@GameTest(maxTicks = 200)
	public void theToolLaysACableFromDeviceToDevice(GameTestHelper helper) {
		BlockPos gen = p(1, 2, 1);
		BlockPos lamp = p(6, 2, 1);
		BlockPos bystander = p(4, 2, 1);
		floor(helper);
		TestPower.generator(helper, gen);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		helper.setBlock(bystander, EnergyContent.ELECTRIC_LAMP);
		AtomicReference<Tester> player = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, received(helper, lamp) == 0 && received(helper, bystander) == 0, "lamps in the grid, dark"))
				.thenExecute(() -> {
					Tester t = tester(helper, NexTechContent.CABLE_TOOL, 5);
					player.set(t);
					check(helper, use(helper, t, gen, Direction.UP) && t.last.startsWith("From Generator"), "start: " + t.last);
					check(helper, cells(helper).isEmpty(), "a start lays nothing");
				})
				.thenIdle(8)
				.thenExecute(() -> {
					Tester t = player.get();
					check(helper, !use(helper, t, lamp, Direction.UP) && t.last.equals("This needs 6 copper cables, you have 5"), "too few: " + t.last);
					check(helper, cells(helper).isEmpty() && t.getInventory().countItem(copper()) == 5, "nothing laid, nothing used");
					t.getInventory().setItem(6, new ItemStack(copper(), 3));
				})
				.thenIdle(8)
				.thenExecute(() -> {
					Tester t = player.get();
					check(helper, use(helper, t, lamp, Direction.UP) && t.last.equals("Laid 6 copper cables, connected"), "laid: " + t.last);
					check(helper, t.getInventory().countItem(copper()) == 2, "six used: " + t.getInventory().countItem(copper()));
					check(helper, cells(helper).stream().allMatch(c -> c.getY() == 1 && c.getZ() == 1), "through the floor: " + cells(helper));
					check(helper, helper.getBlockState(p(3, 1, 1)).is(Blocks.STONE), "the floor is still there");
				})
				.thenWaitUntil(() -> check(helper, received(helper, lamp) == 32, "the lamp is fed"))
				.thenExecute(() -> {
					check(helper, received(helper, bystander) == 0, "the lamp it passes under stays dark");
					sound(helper);
					Tester t = player.get();
					t.setShiftKeyDown(true);
					check(helper, use(helper, t, p(3, 1, 1), Direction.UP) && t.last.equals("Cable removed"), "cut: " + t.last);
					check(helper, t.getInventory().countItem(copper()) == 3, "the cable comes back");
				})
				.thenWaitUntil(() -> check(helper, received(helper, lamp) == 0, "dark again"))
				.thenExecute(() -> {
					sound(helper);
					leave(helper, player.get());
					clear(helper);
				})
				.thenSucceed();
	}

	/** A cable from a slanted solar panel hides in the stairs the panel lies on, as in a roof. */
	@GameTest(maxTicks = 200)
	public void aRoofPanelsCableHidesInTheStairsUnderIt(GameTestHelper helper) {
		BlockPos panel = p(1, 2, 1);
		BlockPos lamp = p(6, 2, 1);
		floor(helper);
		helper.setBlock(panel.below(), Blocks.OAK_STAIRS);
		helper.setBlock(panel, EnergyContent.SOLAR_PANEL.defaultBlockState()
				.setValue(dev.nextech.mod.content.energy.SolarSlope.PROPERTY, dev.nextech.mod.content.energy.SolarSlope.NORTH));
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		AtomicReference<Tester> player = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, received(helper, lamp) >= 0 && received(helper, panel) >= 0, "in the grid"))
				.thenExecute(() -> {
					player.set(tester(helper, NexTechContent.CABLE_TOOL, 64));
					use(helper, player.get(), panel, Direction.UP);
				})
				.thenIdle(8)
				.thenExecute(() -> {
					Tester t = player.get();
					check(helper, use(helper, t, lamp, Direction.UP) && t.last.endsWith("connected"), "laid: " + t.last);
					check(helper, HiddenCables.cell(helper, panel.below()) != null, "it is in the stairs: " + cells(helper));
				})
				.thenWaitUntil(() -> {
					EnergyWorld e = energy();
					var a = e.nodeAt(helper.getLevel(), helper.absolutePos(panel)).orElseThrow();
					var b = e.nodeAt(helper.getLevel(), helper.absolutePos(lamp)).orElseThrow();
					check(helper, e.networkOf(a) == e.networkOf(b), "one grid");
				})
				.thenExecute(() -> {
					sound(helper);
					leave(helper, player.get());
					clear(helper);
				})
				.thenSucceed();
	}

	/** By way of a block, then into an existing cable (a branch); a click on the start again and sneak-use in air stop. */
	@GameTest(maxTicks = 200)
	public void aRouteGoesByWayOfBlocksAndBranchesFromACable(GameTestHelper helper) {
		BlockPos gen = p(1, 2, 1);
		BlockPos lamp = p(6, 2, 1);
		BlockPos second = p(6, 2, 6);
		floor(helper);
		TestPower.generator(helper, gen);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		helper.setBlock(second, EnergyContent.ELECTRIC_LAMP);
		AtomicReference<Tester> player = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, received(helper, second) == 0, "in the grid"))
				.thenExecute(() -> {
					player.set(tester(helper, NexTechContent.CABLE_TOOL, 64));
					use(helper, player.get(), gen, Direction.UP);
				})
				.thenIdle(8)
				.thenExecute(() -> {
					Tester t = player.get();
					check(helper, use(helper, t, p(3, 1, 3), Direction.UP) && t.last.contains("Go on from here"), "to a block: " + t.last);
					check(helper, HiddenCables.cell(helper, p(3, 1, 3)) != null, "it ends there");
				})
				.thenIdle(8)
				.thenExecute(() -> {
					Tester t = player.get();
					check(helper, use(helper, t, lamp, Direction.UP) && t.last.endsWith("connected"), "on to the lamp: " + t.last);
				})
				.thenWaitUntil(() -> check(helper, received(helper, lamp) == 32, "fed by way of the block"))
				.thenIdle(8)
				.thenExecute(() -> use(helper, player.get(), second, Direction.UP))
				.thenIdle(8)
				.thenExecute(() -> {
					Tester t = player.get();
					check(helper, use(helper, t, p(3, 1, 3), Direction.UP) && t.last.endsWith("connected"), "into the cable: " + t.last);
					check(helper, CableCell.links(HiddenCables.cell(helper, p(3, 1, 3)).mask()) == 3, "a branch");
				})
				.thenWaitUntil(() -> check(helper, received(helper, second) == 32 && received(helper, lamp) == 32, "both fed"))
				.thenIdle(8)
				.thenExecute(() -> use(helper, player.get(), gen, Direction.UP))
				.thenIdle(8)
				.thenExecute(() -> {
					Tester t = player.get();
					check(helper, use(helper, t, gen, Direction.UP) && t.last.equals("Stopped"), "the start again stops: " + t.last);
				})
				.thenIdle(8)
				.thenExecute(() -> use(helper, player.get(), gen, Direction.UP))
				.thenIdle(8)
				.thenExecute(() -> {
					Tester t = player.get();
					t.setShiftKeyDown(true);
					t.gameMode.useItem(t, helper.getLevel(), t.getMainHandItem(), InteractionHand.MAIN_HAND);
					check(helper, t.last.equals("Stopped") && "energy_copper".equals(t.getMainHandItem().get(NexTechContent.CABLE_LAYER)),
							"sneak-use in air stops first: " + t.last);
					sound(helper);
					leave(helper, t);
					clear(helper);
				})
				.thenSucceed();
	}

	/** A T out of the middle of a cable by the tool; two cables side by side connected afterwards, by the tool and by the item. */
	@GameTest(maxTicks = 300)
	public void energyCablesBranchAnywhere(GameTestHelper helper) {
		BlockPos gen = p(0, 2, 1);
		BlockPos lamp = p(6, 2, 1);
		BlockPos branch = p(3, 2, 6);
		BlockPos third = p(5, 1, 2);
		floor(helper);
		TestPower.generator(helper, gen);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		helper.setBlock(branch, EnergyContent.ELECTRIC_LAMP);
		AtomicReference<Tester> player = new AtomicReference<>();
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, received(helper, branch) == 0 && received(helper, lamp) == 0, "in the grid"))
				.thenExecute(() -> {
					player.set(tester(helper, NexTechContent.CABLE_TOOL, 64));
					use(helper, player.get(), gen, Direction.UP);
				}).thenIdle(8)
				.thenExecute(() -> check(helper, use(helper, player.get(), lamp, Direction.UP), "the line: " + player.get().last)).thenIdle(8)
				.thenExecute(() -> check(helper, use(helper, player.get(), p(3, 1, 1), Direction.UP) && player.get().last.startsWith("From this cable"),
						"a start in the middle of it: " + player.get().last)).thenIdle(8)
				.thenExecute(() -> check(helper, use(helper, player.get(), branch, Direction.UP) && player.get().last.endsWith("connected"),
						"the branch: " + player.get().last))
				.thenWaitUntil(() -> check(helper, received(helper, branch) == 32 && received(helper, lamp) == 32, "both lamps fed"))
				.thenExecute(() -> {
					check(helper, CableCell.links(HiddenCables.cell(helper, p(3, 1, 1)).mask()) == 3, "a T");
					// a loose cable beside the line, not linked to it
					var plan = HiddenCables.service(helper).energyPlan();
					plan.set(HiddenCables.pos(helper, third), CableLayer.ENERGY_COPPER, 0);
					check(helper, plan.commit() == null, "a loose cable");
				}).thenIdle(8)
				.thenExecute(() -> use(helper, player.get(), third, Direction.UP)).thenIdle(8)
				.thenExecute(() -> {
					Tester t = player.get();
					int held = t.getInventory().countItem(copper());
					check(helper, use(helper, t, p(5, 1, 1), Direction.UP) && t.last.equals("Connected"), "side by side: " + t.last);
					check(helper, t.getInventory().countItem(copper()) == held && CableCell.links(HiddenCables.cell(helper, third).mask()) == 1, "linked, none used");
					var plan = HiddenCables.service(helper).energyPlan();
					plan.set(HiddenCables.pos(helper, p(1, 1, 2)), CableLayer.ENERGY_COPPER, 0);
					check(helper, plan.commit() == null, "another");
					t.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(copper(), 9));
					// on the line's block, toward the loose one: both hold a cable
					check(helper, use(helper, t, p(1, 1, 1), Direction.SOUTH) && t.last.equals("Cables connected") && t.getMainHandItem().getCount() == 9,
							"by the item: " + t.last);
					sound(helper);
					leave(helper, t);
					clear(helper);
				})
				.thenSucceed();
	}

	/** Network cable does not branch: a third neighbour is said plainly (it used to throw and leave a dead cell), and loose ends can be connected. */
	@GameTest(maxTicks = 200)
	public void networkCablesSayThatTheyDoNotBranch(GameTestHelper helper) {
		floor(helper);
		AtomicReference<Tester> player = new AtomicReference<>();
		CableService service = HiddenCables.service(helper);
		helper.startSequence().thenExecute(() -> {
			for (int x = 1; x < 6; x++) {
				check(helper, service.place(HiddenCables.pos(helper, p(x, 1, 1)), null).done(), "a run");
			}
			Tester t = tester(helper, NexTechContent.CABLE_TOOL, 0);
			t.getMainHandItem().set(NexTechContent.CABLE_LAYER, "network");
			t.getInventory().setItem(5, new ItemStack(NexTechContent.NETWORK_CABLE, 20));
			player.set(t);
			check(helper, !use(helper, t, p(3, 1, 1), Direction.UP) && t.last.equals(CableService.NO_BRANCH), "no start in the middle: " + t.last);
			// a cell between three open ends
			for (BlockPos end : new BlockPos[] {p(3, 1, 4), p(2, 1, 5), p(4, 1, 5)}) {
				check(helper, service.place(HiddenCables.pos(helper, end), null).done(), "an end");
			}
			CableService.Result middle = service.place(HiddenCables.pos(helper, p(3, 1, 5)), null);
			check(helper, middle.done() && middle.message().contains(CableService.NO_BRANCH), "said, not thrown: " + middle.message());
		}).thenIdle(8).thenExecute(() -> {
			Tester t = player.get();
			check(helper, use(helper, t, p(3, 1, 5), Direction.UP) && t.last.startsWith("From this cable"), "the loose cell: " + t.last);
		}).thenIdle(8).thenExecute(() -> {
			Tester t = player.get();
			check(helper, use(helper, t, p(2, 1, 5), Direction.UP) && t.last.equals("Connected"), "connected afterwards: " + t.last);
			check(helper, t.getInventory().countItem(NexTechContent.NETWORK_CABLE) == 20, "none used");
			leave(helper, t);
			for (BlockPos rel : BlockPos.betweenClosed(p(0, 1, 0), p(7, 1, 7))) {
				if (service.world().cellAt(HiddenCables.pos(helper, rel)) >= 0) {
					service.remove(HiddenCables.pos(helper, rel));
				}
			}
		}).thenSucceed();
	}

	/** Cable blocks of an older world become hidden cables: same tiers and connections, no block, no device, no drop. */
	@GameTest(maxTicks = 200)
	public void oldCableBlocksBecomeHiddenCables(GameTestHelper helper) {
		BlockPos gen = p(1, 1, 1);
		BlockPos lamp = p(5, 1, 1);
		BlockPos side = p(3, 1, 3);
		TestPower.generator(helper, gen);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		helper.setBlock(side, EnergyContent.ELECTRIC_LAMP);
		helper.setBlock(p(2, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(p(3, 1, 1), EnergyContent.REINFORCED_CABLE);
		// the sides saved with the block count too, where nothing answers now (an unloaded chunk next door)
		helper.setBlock(p(4, 1, 1), EnergyContent.COPPER_CABLE.defaultBlockState().setValue(PipeBlock.UP, true));
		helper.setBlock(p(3, 1, 2), EnergyContent.COPPER_CABLE);
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, received(helper, lamp) == 32 && received(helper, side) == 32, "both lamps fed"))
				.thenExecute(() -> {
					for (BlockPos c : new BlockPos[] {p(2, 1, 1), p(3, 1, 1), p(4, 1, 1), p(3, 1, 2)}) {
						check(helper, helper.getBlockState(c).isAir(), "no block at " + c + ": " + helper.getBlockState(c));
						EnergyWorld.Node node = energy().nodeAt(helper.getLevel(), helper.absolutePos(c)).orElseThrow();
						check(helper, node.hiddenCable() && NexTechRuntime.devices().orElseThrow().find(node.id()).isEmpty(), "a cell, not a device");
						check(helper, NexTechRuntime.devices().orElseThrow().findAt(dev.nextech.mod.platform.Ids.location(helper.getLevel().dimension(),
								helper.absolutePos(c))).isEmpty(), "the block's device is gone");
					}
					CableService.EnergyCell branch = HiddenCables.cell(helper, p(3, 1, 1));
					check(helper, branch.layer() == CableLayer.ENERGY_REINFORCED && CableCell.links(branch.mask()) == 3, "tier and branch kept: " + branch);
					check(helper, CableCell.has(HiddenCables.cell(helper, p(4, 1, 1)).mask(), CableFace.UP), "the saved side is kept");
					BlockPos at = helper.absolutePos(p(3, 1, 1));
					try {
						check(helper, helper.getLevel().getServer().getCommands().getDispatcher().execute("nextech energy node " + at.getX() + " " + at.getY() + " "
								+ at.getZ(), helper.getLevel().getServer().createCommandSourceStack().withLevel(helper.getLevel()).withSuppressedOutput()) == 1,
								"the node command reads a hidden cable");
					} catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
						throw new IllegalStateException(e);
					}
					check(helper, helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(helper.absolutePos(p(3, 1, 1))).inflate(4)).isEmpty(),
							"nothing dropped");
					sound(helper);
					clear(helper);
				})
				.thenSucceed();
	}

	/** More blocks than one tick converts: those that wait work as blocks first, and every one ends up in the grid. */
	@GameTest(maxTicks = 200, environment = "nextech-gametest:isolated_hidden_cable_field")
	public void aBigFieldOfOldCableBlocksConvertsCompletely(GameTestHelper helper) {
		BlockPos lamp = p(7, 6, 7);
		TestPower.generator(helper, p(0, 0, 0));
		for (BlockPos c : BlockPos.betweenClosed(p(0, 1, 0), p(7, 5, 7))) {
			helper.setBlock(c, EnergyContent.COPPER_CABLE); // 320
		}
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		helper.startSequence().thenIdle(10)
				.thenWaitUntil(() -> check(helper, received(helper, lamp) == 32, "fed"))
				.thenExecute(() -> {
					for (BlockPos c : BlockPos.betweenClosed(p(0, 1, 0), p(7, 5, 7))) {
						check(helper, helper.getBlockState(c).isAir() && energy().nodeAt(helper.getLevel(), helper.absolutePos(c))
								.filter(EnergyWorld.Node::hiddenCable).isPresent(), "a hidden cable in the grid at " + c.toShortString());
					}
					sound(helper);
					clear(helper);
				})
				.thenSucceed();
	}

	/** Loading never connects anything new, placing does: a device put beside a cable joins it, one put on it takes its place. */
	@GameTest(maxTicks = 200)
	public void aPlacedDeviceJoinsTheCablesItTouches(GameTestHelper helper) {
		BlockPos gen = p(1, 1, 1);
		BlockPos beside = p(3, 2, 1);
		BlockPos on = p(4, 1, 1);
		TestPower.generator(helper, gen);
		for (int x = 2; x < 7; x++) {
			helper.setBlock(p(x, 1, 1), EnergyContent.COPPER_CABLE);
		}
		helper.setBlock(p(7, 1, 1), EnergyContent.ELECTRIC_LAMP);
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, received(helper, p(7, 1, 1)) == 32, "fed"))
				.thenExecute(() -> {
					helper.setBlock(beside, EnergyContent.ELECTRIC_LAMP);
					helper.setBlock(on, EnergyContent.POWER_SWITCH);
				})
				.thenWaitUntil(() -> check(helper, received(helper, beside) == 32, "the lamp beside the cable is fed"))
				.thenWaitUntil(() -> check(helper, received(helper, p(7, 1, 1)) == 0, "the open switch interrupts the cable it stands on"))
				.thenExecute(() -> {
					check(helper, HiddenCables.cell(helper, on) == null, "the cell under the switch is gone");
					check(helper, helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(helper.absolutePos(on)).inflate(1.5)).stream()
							.anyMatch(e -> e.getItem().is(copper())), "and dropped");
					dev.nextech.mod.content.energy.PowerSwitchBlock.setClosed(helper.getLevel(), helper.absolutePos(on), true);
				})
				.thenWaitUntil(() -> check(helper, received(helper, p(7, 1, 1)) == 32, "closed, it conducts"))
				.thenExecute(() -> {
					sound(helper);
					clear(helper);
				})
				.thenSucceed();
	}

	/** The cable item lays one hidden cable per click, linked to what it touches, and never places a block. */
	@GameTest(maxTicks = 200)
	public void theCableItemLaysSingleCells(GameTestHelper helper) {
		BlockPos gen = p(1, 2, 1);
		BlockPos lamp = p(3, 2, 1);
		floor(helper);
		TestPower.generator(helper, gen);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, received(helper, lamp) == 0, "dark"))
				.thenExecute(() -> {
					Tester t = tester(helper, copper(), 0);
					t.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(copper(), 9));
					for (int x = 1; x < 4; x++) {
						check(helper, use(helper, t, p(x, 1, 1), Direction.NORTH), "laid at " + x + ": " + t.last);
						check(helper, helper.getBlockState(p(x, 1, 1)).is(Blocks.STONE) && helper.getBlockState(p(x, 1, 0)).is(Blocks.STONE), "no block changed");
					}
					check(helper, t.getMainHandItem().getCount() == 6, "one each");
					use(helper, t, p(3, 1, 1), Direction.EAST);
					check(helper, HiddenCables.cell(helper, p(4, 1, 1)) != null, "a block that holds one: beside it");
					t.setShiftKeyDown(true);
					check(helper, use(helper, t, p(4, 1, 1), Direction.UP) && t.getMainHandItem().getCount() == 6, "sneak-use takes it out: " + t.last);
					leave(helper, t);
				})
				.thenWaitUntil(() -> check(helper, received(helper, lamp) == 32, "fed"))
				.thenExecute(() -> {
					sound(helper);
					clear(helper);
				})
				.thenSucceed();
	}

	/** A network cable is laid the same way: from a terminal to a router, one run, not joined to what it passes. */
	@GameTest(maxTicks = 200)
	public void theToolLaysANetworkCable(GameTestHelper helper) {
		BlockPos router = p(1, 2, 1);
		BlockPos terminal = p(6, 2, 1);
		floor(helper);
		TestPower.powered(helper, router, dev.nextech.mod.content.network.NetworkContent.ROUTER, p(1, 2, 2));
		TestPower.powered(helper, terminal, dev.nextech.mod.content.network.NetworkContent.TERMINAL, p(6, 2, 2));
		AtomicReference<Tester> player = new AtomicReference<>();
		helper.startSequence().thenIdle(10)
				.thenExecute(() -> {
					Tester t = tester(helper, NexTechContent.CABLE_TOOL, 0);
					t.getMainHandItem().set(NexTechContent.CABLE_LAYER, "network");
					t.getInventory().setItem(5, new ItemStack(NexTechContent.NETWORK_CABLE, 20));
					player.set(t);
					check(helper, use(helper, t, router, Direction.UP) && t.last.startsWith("From Router"), "start: " + t.last);
				})
				.thenIdle(8)
				.thenExecute(() -> {
					Tester t = player.get();
					check(helper, use(helper, t, terminal, Direction.UP) && t.last.endsWith("connected"), "laid: " + t.last);
				})
				.thenIdle(20)
				.thenExecute(() -> {
					StringBuilder told = new StringBuilder();
					HiddenCables.service(helper).describe(HiddenCables.pos(helper, terminal), (label, value) -> told.append(label).append(": ").append(value).append('\n'));
					check(helper, told.toString().contains("connected to router"), "the terminal's port reaches the router: " + told);
					leave(helper, player.get());
					for (BlockPos rel : BlockPos.betweenClosed(p(0, 0, 0), p(7, 5, 7))) {
						CablePos at = HiddenCables.pos(helper, rel);
						if (HiddenCables.service(helper).world().cellAt(at) >= 0) {
							HiddenCables.service(helper).remove(at);
						}
					}
				})
				.thenSucceed();
	}

	/** A cable over six chunks: converted across every border, cut off where chunks unload (none is loaded for it), whole again after. */
	@GameTest(maxTicks = 1200, environment = "nextech-gametest:isolated_hidden_cable_unload")
	public void aLongCableSurvivesUnloadedChunks(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		ChunkPos first = new ChunkPos(new ChunkPos(helper.absolutePos(BlockPos.ZERO)).x, new ChunkPos(helper.absolutePos(BlockPos.ZERO)).z + 200);
		BlockPos gen = first.getBlockAt(8, 100, 8);
		int length = 80;
		BlockPos lamp = gen.east(length + 1);
		ChunkPos last = new ChunkPos(lamp);
		force(level, first, last, true);
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, loaded(level, last), "chunks there"))
				.thenExecute(() -> {
					level.setBlockAndUpdate(gen, EnergyContent.GENERATOR.defaultBlockState());
					((dev.nextech.mod.content.energy.GeneratorBlockEntity) level.getBlockEntity(gen)).addFuel(1_000_000);
					for (int i = 1; i <= length; i++) {
						level.setBlockAndUpdate(gen.east(i), EnergyContent.COPPER_CABLE.defaultBlockState());
					}
					level.setBlockAndUpdate(lamp, EnergyContent.ELECTRIC_LAMP.defaultBlockState());
				})
				.thenWaitUntil(() -> check(helper, fed(level, lamp) == 32, "fed through " + length + " cables"))
				.thenExecute(() -> {
					check(helper, level.getBlockState(gen.east(40)).isAir(), "converted");
					sound(helper);
					force(level, new ChunkPos(first.x + 1, first.z), last, false);
				})
				.thenWaitUntil(() -> check(helper, !loaded(level, last), "the far end unloads"))
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, energy().nodeAt(level, lamp).isEmpty() && energy().nodeAt(level, lamp.west()).isEmpty(), "nothing of it in the grid");
					check(helper, energy().nodeAt(level, gen.east()).isPresent(), "the near end still is");
					check(helper, !loaded(level, last), "nothing loaded it");
					sound(helper);
					force(level, new ChunkPos(first.x + 1, first.z), last, true);
				})
				.thenWaitUntil(() -> check(helper, fed(level, lamp) == 32, "fed again"))
				.thenExecute(() -> {
					sound(helper);
					level.setBlockAndUpdate(gen, Blocks.AIR.defaultBlockState());
					level.setBlockAndUpdate(lamp, Blocks.AIR.defaultBlockState());
					for (int i = 1; i <= length; i++) {
						BlockPos at = gen.east(i);
						check(helper, HiddenCables.service(helper).removeEnergy(new CablePos(at.getX(), at.getY(), at.getZ())).done(), "removed " + i);
					}
					force(level, first, last, false);
				})
				.thenSucceed();
	}

	private static long fed(ServerLevel level, BlockPos pos) {
		return energy().nodeAt(level, pos).map(n -> energy().status(n).received()).orElse(-1L);
	}

	private static boolean loaded(ServerLevel level, ChunkPos chunk) {
		return level.getChunkSource().getChunkNow(chunk.x, chunk.z) != null;
	}

	private static void force(ServerLevel level, ChunkPos from, ChunkPos to, boolean on) {
		for (int x = from.x; x <= to.x; x++) {
			level.setChunkForced(x, from.z, on);
		}
	}
}
