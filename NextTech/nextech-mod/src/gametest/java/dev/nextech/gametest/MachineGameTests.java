package dev.nextech.gametest;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.core.service.ControlCapability;
import dev.nextech.core.service.ControlPoint;
import dev.nextech.core.service.ServiceWire;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.automation.Automation;
import dev.nextech.mod.automation.Automations;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.RedstoneControl;
import dev.nextech.mod.content.machine.ChargingPadBlockEntity;
import dev.nextech.mod.content.machine.MachineBlockEntity;
import dev.nextech.mod.content.machine.MachineContent;
import dev.nextech.mod.content.machine.ProcessorBlockEntity;
import dev.nextech.mod.content.machine.ProcessorMenu;
import dev.nextech.mod.content.network.CarriedLaptop;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.LaptopState;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.ServerBlockEntity;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.DeviceManagerApp;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import dev.nextech.mod.service.ServerControls;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/** Electric furnace, crusher and charging pad (docs/POWER_SYSTEM.md §14.1), and that everything works on them as a {@code Machine}. */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class MachineGameTests {
	private static final BlockPos M = new BlockPos(3, 2, 3);
	private static final int IN = ProcessorBlockEntity.INPUT;
	private static final int OUT = ProcessorBlockEntity.OUTPUT;

	private static void check(GameTestHelper helper, boolean ok, String what) {
		helper.assertTrue(ok, Component.literal(what));
	}

	private static DeviceManager devices() {
		return NexTechRuntime.devices().orElseThrow();
	}

	private static ProcessorBlockEntity machine(GameTestHelper helper, BlockPos at) {
		return helper.getBlockEntity(at, ProcessorBlockEntity.class);
	}

	private static ChargingPadBlockEntity pad(GameTestHelper helper) {
		return helper.getBlockEntity(M, ChargingPadBlockEntity.class);
	}

	private static DeviceId id(GameTestHelper helper, BlockPos at) {
		Optional<DeviceId> id = helper.getBlockEntity(at, DeviceHostBlockEntity.class).deviceId();
		check(helper, id.isPresent(), "bound at " + at);
		return id.get();
	}

	private static boolean holds(Container c, int slot, Item item, int count) {
		return c.getItem(slot).is(item) && c.getItem(slot).getCount() == count;
	}

	private static String text(AppView view) {
		StringBuilder out = new StringBuilder(view.title()).append('\n');
		for (AppView.Line line : view.lines()) {
			line.spans().forEach(s -> out.append(s.text()));
			line.buttons().forEach(b -> out.append(" [").append(b.label()).append(b.enabled() ? "" : "-").append(']'));
			out.append('\n');
		}
		return out.toString();
	}

	private static void use(GameTestHelper helper, ServerPlayer player, BlockPos at) {
		BlockPos p = helper.absolutePos(at);
		player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND,
				new BlockHitResult(Vec3.atCenterOf(p), Direction.UP, p, false));
	}

	private static ServerPlayer player(GameTestHelper helper) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		Vec3 at = Vec3.atCenterOf(helper.absolutePos(M.above()));
		player.snapTo(at.x, at.y, at.z, 0, 0);
		player.getInventory().clearContent();
		return player;
	}

	// ------------------------------------------------------------------ furnace and crusher

	/** At full power an item takes half a furnace's time; two furnaces on one generator are slower, not stopped. */
	@GameTest(maxTicks = 900)
	public void theFurnaceIsTwiceAsFastAndSlowerWithLessPower(GameTestHelper helper) {
		BlockPos second = M.east(2);
		BlockPos gen = M.east();
		TestPower.powered(helper, M, MachineContent.ELECTRIC_FURNACE, gen);
		machine(helper, M).setItem(IN, new ItemStack(Items.RAW_IRON, 20));
		AtomicLong at = new AtomicLong();
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, holds(machine(helper, M), OUT, Items.IRON_INGOT, 1), "first ingot"))
				.thenExecute(() -> at.set(helper.getLevel().getGameTime()))
				.thenWaitUntil(() -> check(helper, holds(machine(helper, M), OUT, Items.IRON_INGOT, 3), "third ingot"))
				.thenExecute(() -> {
					long took = helper.getLevel().getGameTime() - at.get();
					check(helper, took >= 199 && took <= 201, "two items in 200 ticks: " + took);
					check(helper, machine(helper, M).status().startsWith("smelting Raw Iron") && machine(helper, M).received() == 96, "status: " + machine(helper, M).status());
					helper.setBlock(second, MachineContent.ELECTRIC_FURNACE);
					machine(helper, second).setItem(IN, new ItemStack(Items.RAW_GOLD, 20));
				})
				.thenWaitUntil(() -> check(helper, holds(machine(helper, second), OUT, Items.GOLD_INGOT, 1), "gold"))
				.thenExecute(() -> at.set(helper.getLevel().getGameTime()))
				.thenWaitUntil(() -> check(helper, holds(machine(helper, second), OUT, Items.GOLD_INGOT, 3), "more gold"))
				.thenExecute(() -> {
					long took = helper.getLevel().getGameTime() - at.get();
					check(helper, took >= 298 && took <= 302, "128 FE/t for two: 150 ticks each: " + took);
					check(helper, machine(helper, M).state() == ProcessorBlockEntity.State.WORKING, "both work");
					helper.setBlock(gen, Blocks.AIR);
				})
				.thenIdle(20)
				.thenExecute(() -> check(helper, machine(helper, M).state() == ProcessorBlockEntity.State.NO_POWER && machine(helper, M).status().equals("NO POWER"),
						"without power: " + machine(helper, M).status()))
				.thenSucceed();
	}

	/** Ore is doubled and the dust smelts; hoppers feed and empty; a full output stops it without a loss. */
	@GameTest(maxTicks = 900)
	public void theCrusherDoublesOreThroughHoppers(GameTestHelper helper) {
		TestPower.powered(helper, M, MachineContent.CRUSHER, M.east());
		helper.setBlock(M.above(), Blocks.HOPPER);
		HopperBlockEntity above = helper.getBlockEntity(M.above(), HopperBlockEntity.class);
		above.setItem(0, new ItemStack(Items.STICK)); // it takes only what it can crush
		above.setItem(1, new ItemStack(Items.RAW_IRON, 2));
		helper.setBlock(M.below(), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.NORTH));
		helper.startSequence()
				.thenWaitUntil(() -> {
					HopperBlockEntity below = helper.getBlockEntity(M.below(), HopperBlockEntity.class);
					check(helper, below.countItem(MachineContent.IRON_DUST) == 4, "four dusts: " + below.countItem(MachineContent.IRON_DUST));
				})
				.thenExecute(() -> {
					check(helper, holds(above, 0, Items.STICK, 1) && machine(helper, M).isEmpty(), "the stick stays out");
					helper.setBlock(M.below(), Blocks.AIR);
					helper.setBlock(M.above(), Blocks.AIR);
					machine(helper, M).setItem(IN, new ItemStack(Items.COBBLESTONE, 3));
					machine(helper, M).setItem(OUT, new ItemStack(Items.GRAVEL, 63));
				})
				.thenWaitUntil(() -> check(helper, machine(helper, M).state() == ProcessorBlockEntity.State.FULL, "full"))
				.thenIdle(20)
				.thenExecute(() -> {
					check(helper, holds(machine(helper, M), OUT, Items.GRAVEL, 64) && holds(machine(helper, M), IN, Items.COBBLESTONE, 2) && machine(helper, M).received() == 0,
							"it waits, uses nothing");
					machine(helper, M).setItem(OUT, ItemStack.EMPTY);
					machine(helper, M).setItem(IN, new ItemStack(Items.BONE));
				})
				.thenWaitUntil(() -> check(helper, holds(machine(helper, M), OUT, Items.BONE_MEAL, 5), "bone meal"))
				.thenExecute(() -> {
					helper.setBlock(M, MachineContent.ELECTRIC_FURNACE);
					machine(helper, M).setItem(IN, new ItemStack(MachineContent.COPPER_DUST));
				})
				.thenWaitUntil(() -> check(helper, holds(machine(helper, M), OUT, Items.COPPER_INGOT, 1), "dust becomes an ingot"))
				.thenSucceed();
	}

	/** Items, progress and the switch survive saving; breaking drops the items; taking the result gives experience. */
	@GameTest(maxTicks = 500)
	public void nothingInAMachineIsLost(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		TestPower.powered(helper, M, MachineContent.ELECTRIC_FURNACE, M.east());
		machine(helper, M).setItem(IN, new ItemStack(Items.RAW_GOLD, 5));
		AABB area = new AABB(helper.absolutePos(M)).inflate(4);
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, holds(machine(helper, M), OUT, Items.GOLD_INGOT, 2) && machine(helper, M).permille() > 300, "at work"))
				.thenExecute(() -> {
					ProcessorBlockEntity m = machine(helper, M);
					check(helper, m.setEnabled(false) && !m.setEnabled(false), "off once");
					int done = m.permille();
					CompoundTag saved = m.saveWithFullMetadata(helper.getLevel().registryAccess());
					ProcessorBlockEntity again = (ProcessorBlockEntity) BlockEntity.loadStatic(m.getBlockPos(), m.getBlockState(), saved, helper.getLevel().registryAccess());
					again.setLevel(helper.getLevel());
					check(helper, holds(again, IN, Items.RAW_GOLD, 3) && holds(again, OUT, Items.GOLD_INGOT, 2) && !again.isEnabled() && again.permille() == done, "saved: " + saved);
				})
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, machine(helper, M).received() == 0 && machine(helper, M).status().equals("off"), "off uses nothing");
					use(helper, player, M);
					check(helper, player.containerMenu instanceof ProcessorMenu, "its screen");
					player.containerMenu.clicked(1, 0, ClickType.QUICK_MOVE, player);
					check(helper, player.getInventory().countItem(Items.GOLD_INGOT) == 2 && machine(helper, M).getItem(OUT).isEmpty(), "taken");
					check(helper, !helper.getLevel().getEntitiesOfClass(ExperienceOrb.class, area).isEmpty(), "experience");
					check(helper, player.containerMenu.clickMenuButton(player, ProcessorMenu.TOGGLE) && machine(helper, M).isEnabled(), "its button");
					player.closeContainer();
					helper.getLevel().destroyBlock(helper.absolutePos(M), true);
				})
				.thenIdle(2)
				.thenExecute(() -> {
					int gold = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area, e -> e.getItem().is(Items.RAW_GOLD)).stream().mapToInt(e -> e.getItem().getCount()).sum();
					check(helper, gold == 3 && !helper.getLevel().getEntitiesOfClass(ItemEntity.class, area,
							e -> e.getItem().is(MachineContent.ELECTRIC_FURNACE.asItem())).isEmpty(), "dropped: " + gold);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ charging pad

	/** A blank laptop gets its own identity and fills; hoppers wait for a full one; copies are refused. */
	@GameTest(maxTicks = 900)
	public void thePadChargesLaptops(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		TestPower.powered(helper, M, MachineContent.CHARGING_PAD, M.east());
		TestPower.generator(helper, M.west()); // 256 FE/t together
		AtomicReference<ItemStack> copy = new AtomicReference<>();
		AtomicLong at = new AtomicLong();
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(NetworkContent.LAPTOP, 2));
		helper.startSequence()
				.thenWaitUntil(() -> id(helper, M))
				.thenExecute(() -> {
					use(helper, player, M);
					check(helper, player.getMainHandItem().getCount() == 1 && pad(helper).getItem(0).getCount() == 1, "one of two on it");
					at.set(helper.getLevel().getGameTime());
				})
				.thenWaitUntil(() -> check(helper, pad(helper).percent() >= 20, "charging: " + pad(helper).status()))
				.thenExecute(() -> {
					player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
					use(helper, player, M);
					ItemStack taken = player.getMainHandItem();
					CarriedLaptop c = taken.get(NetworkContent.CARRIED_LAPTOP);
					check(helper, c != null && c.percent() >= 20 && c.percent() <= 22 && pad(helper).isEmpty(), "taken off: " + c);
					DeviceInfo info = devices().find(new DeviceId(c.device())).orElseThrow();
					check(helper, info.status() == DeviceStatus.STOWED && info.owner().equals(Optional.of(player.getUUID())), "a laptop of the player: " + info);
					long stored = devices().states().get(info.id(), LaptopState.SPEC).stored();
					check(helper, stored * 100 / LaptopBlockEntity.CAPACITY == c.percent(), "the charge is real: " + stored);
					copy.set(taken.copy());
					use(helper, player, M); // back on
					helper.setBlock(M.below(), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.NORTH));
				})
				.thenIdle(30)
				.thenExecute(() -> check(helper, !pad(helper).isEmpty(), "the hopper waits until it is full"))
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(M.below(), HopperBlockEntity.class).countItem(NetworkContent.LAPTOP.asItem()) == 1, "then takes it"))
				.thenExecute(() -> {
					long took = helper.getLevel().getGameTime() - at.get();
					check(helper, took >= 460 && took <= 540, "120,000 FE at 256 FE/t: " + took);
					ItemStack full = helper.getBlockEntity(M.below(), HopperBlockEntity.class).getItem(0);
					check(helper, full.get(NetworkContent.CARRIED_LAPTOP).percent() == 100, "full: " + full);
					helper.setBlock(M.below(), Blocks.AIR);
					// placed, the laptop voids the ticket of every copy
					CarriedLaptop c = copy.get().get(NetworkContent.CARRIED_LAPTOP);
					copy.get().set(NetworkContent.CARRIED_LAPTOP, new CarriedLaptop(c.device(), UUID.randomUUID(), c.name(), c.percent(), c.desk()));
					player.setItemInHand(InteractionHand.MAIN_HAND, copy.get());
					use(helper, player, M);
					check(helper, pad(helper).isEmpty() && player.getMainHandItem().getCount() == 1, "a void copy is not charged");
					check(helper, !pad(helper).canPlaceItem(0, new ItemStack(Items.STICK)), "nor a stick");
				})
				.thenSucceed();
	}

	/** Broken in the middle of charging: the laptop drops with all it got. */
	@GameTest(maxTicks = 300)
	public void aBrokenPadDropsTheLaptopCharged(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		TestPower.powered(helper, M, MachineContent.CHARGING_PAD, M.east());
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(NetworkContent.LAPTOP));
		AABB area = new AABB(helper.absolutePos(M)).inflate(4);
		AtomicLong charged = new AtomicLong();
		helper.startSequence()
				.thenWaitUntil(() -> id(helper, M))
				.thenExecute(() -> use(helper, player, M))
				.thenWaitUntil(() -> check(helper, pad(helper).percent() >= 5, "charging"))
				.thenExecute(() -> {
					charged.set(pad(helper).percent());
					helper.getLevel().destroyBlock(helper.absolutePos(M), true);
				})
				.thenIdle(2)
				.thenExecute(() -> {
					var found = helper.getLevel().getEntitiesOfClass(ItemEntity.class, area, e -> e.getItem().is(NetworkContent.LAPTOP.asItem()));
					check(helper, found.size() == 1 && found.getFirst().getItem().get(NetworkContent.CARRIED_LAPTOP).percent() == charged.get(), "dropped with its charge: " + found);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ redstone, laptop, automation, server

	/** Every machine follows redstone, is switched in the Devices app by its owner only, by an automation and by a server's control. */
	@GameTest(maxTicks = 500)
	public void everyMachineIsControlledEverywhere(GameTestHelper helper) {
		ServerPlayer owner = player(helper);
		ServerPlayer stranger = player(helper);
		UUID me = owner.getUUID();
		Block[] blocks = {MachineContent.ELECTRIC_FURNACE, MachineContent.CRUSHER, MachineContent.CHARGING_PAD};
		BlockPos[] at = {new BlockPos(1, 1, 1), new BlockPos(3, 1, 1), new BlockPos(5, 1, 1)};
		BlockPos lap = new BlockPos(1, 1, 5);
		BlockPos srv = new BlockPos(5, 1, 5);
		for (int i = 0; i < 3; i++) {
			owned(helper, at[i], blocks[i], me);
		}
		owned(helper, lap, NetworkContent.LAPTOP, me);
		owned(helper, srv, NetworkContent.SERVER, me);
		LaptopApp dm = LaptopApps.find(DeviceManagerApp.ID).orElseThrow();
		Automation[] rules = new Automation[3];
		helper.startSequence()
				.thenWaitUntil(() -> {
					id(helper, lap);
					id(helper, srv);
					for (BlockPos p : at) {
						id(helper, p);
					}
					laptop(helper, lap).setCharge(LaptopBlockEntity.CAPACITY);
					check(helper, laptop(helper, lap).switchOn(), "laptop on");
				})
				.thenExecute(() -> {
					for (int i = 0; i < 3; i++) {
						MachineBlockEntity m = helper.getBlockEntity(at[i], MachineBlockEntity.class);
						String open = "open:" + id(helper, at[i]).uuid();
						AppSession mine = new AppSession(owner, laptop(helper, lap), DeviceManagerApp.ID);
						dm.act(mine, open, Map.of());
						String page = text(dm.view(mine));
						check(helper, page.contains("Machine on [Switch off]") && page.contains("Redstone ignore"), "page:\n" + page);
						AppSession theirs = new AppSession(stranger, laptop(helper, lap), DeviceManagerApp.ID);
						dm.act(theirs, open, Map.of());
						dm.act(theirs, "machine:off", Map.of());
						check(helper, !theirs.feedbackOk() && m.isEnabled(), "a stranger may not: " + theirs.feedback());
						dm.act(mine, "machine:off", Map.of());
						check(helper, mine.feedbackOk() && !m.isEnabled(), "the owner may: " + mine.feedback());
						dm.act(mine, "rs:ON_WHEN_POWERED", Map.of());
						check(helper, mine.feedbackOk() && m.getBlockState().getValue(RedstoneControl.PROPERTY) == RedstoneControl.ON_WHEN_POWERED, "redstone set");
						helper.setBlock(at[i].south(), Blocks.REDSTONE_BLOCK);
						check(helper, m.isEnabled(), "on while powered");
						helper.setBlock(at[i].south(), Blocks.AIR);
						check(helper, !m.isEnabled(), "off without");

						ServerBlockEntity server = helper.getBlockEntity(srv, ServerBlockEntity.class);
						UUID target = id(helper, at[i]).uuid();
						check(helper, ServerControls.exposable(server, target, ControlCapability.MACHINE).isPresent(), "can be exposed");
						ServerControls.Result r = ServerControls.execute(server, new ControlPoint(UUID.randomUUID(), target, ControlCapability.MACHINE, "m"), "on");
						check(helper, r.code() == ServiceWire.Code.OK && m.isEnabled(), "server: " + r);
						r = ServerControls.execute(server, new ControlPoint(UUID.randomUUID(), target, ControlCapability.REDSTONE, "m"), "ignore");
						check(helper, r.code() == ServiceWire.Code.OK, "server redstone: " + r);
						m.setEnabled(true);
						check(helper, m.capabilities().get(NexTechCapabilities.MACHINE).orElseThrow() == m, "through the capability");
						rules[i] = new Automation(UUID.randomUUID(), me, "test", id(helper, at[i]), 0, Automation.Mode.ONCE, 0, 10, true, Automation.State.SCHEDULED,
								helper.getLevel().getServer().overworld().getGameTime() + 2, 0, -1, "", Optional.empty(),
								Optional.of(new Automation.Action(Automation.ActionKind.MACHINE, false)));
						Automations.get().orElseThrow().put(rules[i]);
					}
				})
				.thenWaitUntil(() -> {
					for (int i = 0; i < 3; i++) {
						check(helper, !helper.getBlockEntity(at[i], MachineBlockEntity.class).isEnabled(), "the automation switches it off: "
								+ Automations.get().orElseThrow().find(rules[i].id()));
					}
				})
				.thenExecute(() -> {
					for (Automation a : rules) {
						Automations.get().orElseThrow().delete(a.id());
					}
				})
				.thenSucceed();
	}

	private static LaptopBlockEntity laptop(GameTestHelper helper, BlockPos at) {
		return helper.getBlockEntity(at, LaptopBlockEntity.class);
	}

	private static void owned(GameTestHelper helper, BlockPos pos, Block block, UUID owner) {
		helper.setBlock(pos, block);
		helper.getBlockEntity(pos, DeviceHostBlockEntity.class).setPendingOwner(owner);
	}

	/** A lamp is no machine, and is not offered as one. */
	@GameTest
	public void onlyMachinesAreMachines(GameTestHelper helper) {
		check(helper, Automations.machineTypes().size() >= 3 && Automations.machineTypes().contains(MachineContent.CRUSHER_TYPE.id()), "registered: " + Automations.machineTypes());
		helper.setBlock(M, EnergyContent.ELECTRIC_LAMP);
		check(helper, helper.getBlockEntity(M, DeviceHostBlockEntity.class).capabilities().get(NexTechCapabilities.MACHINE).isEmpty(), "a lamp is none");
		helper.succeed();
	}
}
