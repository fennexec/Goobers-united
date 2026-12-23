package dev.nextech.gametest;

import com.mojang.brigadier.context.CommandContext;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.machine.MachineContent;
import dev.nextech.mod.content.machine.ProcessorBlockEntity;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import dev.nextech.mod.network.NetworkWorld;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One very large base for scripts/large-base-test.sh, only with {@code -Dnextech.claimcrash=true}: a 64 by 64 plane of
 * copper cable at y -60, rows of devices on it at y -59, and 31 routers and an access point at y -56.
 *
 * <pre>
 * /nextechload build     builds it (chunks 0..3 must be loaded)
 * /nextechload start     fuels the generators, fills the machines, switches the laptops on
 * /nextechload count     how many devices exist, machines work and laptops are on
 * /nextechload ticks     mean, 95 % and longest of the last 200 whole ticks
 * /nextechload laptop    what the screen and every app of one laptop cost the server, µs
 * </pre>
 */
final class LargeBaseCommands {
	private static final int SIZE = 64;
	private static final int CABLES = -60;
	private static final int DEVICES = -59;
	private static final int NETWORK = -56;

	/** The last 200 ticks from first to last work, NexTech's included: vanilla's own figure ends before END_SERVER_TICK. */
	private static final long[] TICKS = new long[200];
	private static long tickStart;

	private LargeBaseCommands() {
	}

	static void register() {
		if (!Boolean.getBoolean("nextech.claimcrash")) {
			return;
		}
		ServerTickEvents.START_SERVER_TICK.register(server -> tickStart = System.nanoTime());
		ResourceLocation late = ResourceLocation.fromNamespaceAndPath("nextech-gametest", "after_everything");
		ServerTickEvents.END_SERVER_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, late);
		ServerTickEvents.END_SERVER_TICK.register(late, server -> TICKS[server.getTickCount() % TICKS.length] = System.nanoTime() - tickStart);
		CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(Commands.literal("nextechload")
				.requires(Commands.hasPermission(2))
				.then(Commands.literal("build").executes(LargeBaseCommands::build))
				.then(Commands.literal("start").executes(LargeBaseCommands::start))
				.then(Commands.literal("count").executes(LargeBaseCommands::count))
				.then(Commands.literal("ticks").executes(LargeBaseCommands::ticks))
				.then(Commands.literal("laptop").executes(LargeBaseCommands::laptop))));
	}

	private static int say(CommandContext<CommandSourceStack> ctx, String text) {
		ctx.getSource().sendSuccess(() -> Component.literal("nl: " + text), false);
		return 1;
	}

	/** What stands in each second row of the plane. */
	private static List<Block> rows() {
		return List.of(EnergyContent.GENERATOR, EnergyContent.GENERATOR, EnergyContent.GENERATOR, EnergyContent.GENERATOR, EnergyContent.SOLAR_PANEL,
				EnergyContent.SOLAR_PANEL, EnergyContent.BATTERY, EnergyContent.BATTERY, EnergyContent.BATTERY, EnergyContent.BATTERY,
				MachineContent.ELECTRIC_FURNACE, MachineContent.ELECTRIC_FURNACE, MachineContent.ELECTRIC_FURNACE, MachineContent.CRUSHER,
				MachineContent.CRUSHER, MachineContent.CRUSHER, EnergyContent.ELECTRIC_LAMP, EnergyContent.ELECTRIC_LAMP, EnergyContent.ELECTRIC_LAMP,
				EnergyContent.POWER_SWITCH, EnergyContent.CIRCUIT_BREAKER, NetworkContent.TERMINAL, NetworkContent.TERMINAL, NetworkContent.SERVER,
				NetworkContent.LAPTOP);
	}

	private static int build(CommandContext<CommandSourceStack> ctx) {
		ServerLevel level = ctx.getSource().getServer().overworld();
		long t = System.nanoTime();
		for (int x = 0; x < SIZE; x++) {
			for (int z = 0; z < SIZE; z++) {
				level.setBlockAndUpdate(new BlockPos(x, CABLES, z), EnergyContent.COPPER_CABLE.defaultBlockState());
			}
		}
		int devices = 0;
		for (int row = 0; row < rows().size(); row++) {
			for (int x = 0; x < SIZE; x++) {
				level.setBlockAndUpdate(new BlockPos(x, DEVICES, row * 2), rows().get(row).defaultBlockState());
				devices++;
			}
		}
		for (int i = 0; i < 16; i++) { // two routers each (the first pair: a router and the access point every laptop joins), above the free end of the plane, on their own generators
			BlockPos router = new BlockPos(i * 4, NETWORK, 56);
			level.setBlockAndUpdate(router, NetworkContent.ROUTER.defaultBlockState());
			level.setBlockAndUpdate(router.east(2), (i == 0 ? NetworkContent.ACCESS_POINT : NetworkContent.ROUTER).defaultBlockState());
			for (BlockPos p : List.of(router.above(), router.east(2).above())) {
				level.setBlockAndUpdate(p, EnergyContent.GENERATOR.defaultBlockState());
				level.getBlockEntity(p, EnergyContent.GENERATOR_BLOCK_ENTITY).orElseThrow().addFuel(1_000_000);
			}
			devices += 4;
		}
		return say(ctx, String.format(Locale.ROOT, "built %d cables and %d devices in %d ms", SIZE * SIZE, devices, (System.nanoTime() - t) / 1_000_000));
	}

	private static List<DeviceHostBlockEntity> hosts(ServerLevel level) {
		List<DeviceHostBlockEntity> out = new ArrayList<>();
		for (int x = 0; x < SIZE; x++) {
			for (int z = 0; z < SIZE; z++) {
				if (level.getBlockEntity(new BlockPos(x, DEVICES, z)) instanceof DeviceHostBlockEntity h) {
					out.add(h);
				}
			}
		}
		return out;
	}

	private static int start(CommandContext<CommandSourceStack> ctx) {
		for (DeviceHostBlockEntity h : hosts(ctx.getSource().getServer().overworld())) {
			if (h instanceof GeneratorBlockEntity g) {
				g.addFuel(1_000_000);
			} else if (h instanceof ProcessorBlockEntity p) {
				p.setItem(ProcessorBlockEntity.INPUT, new ItemStack(Items.RAW_IRON, 64));
			} else if (h instanceof LaptopBlockEntity l) {
				l.setCharge(LaptopBlockEntity.CAPACITY);
				l.switchOn();
			}
		}
		CableService cables = NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow().service(ctx.getSource().getServer().overworld());
		String refused = "";
		for (int i = 0; i < 16; i++) {
			CableService.Result result = cables.place(new CablePos(i * 4 + 1, NETWORK, 56), null);
			refused = result.done() ? refused : result.message();
		}
		return say(ctx, "started" + (refused.isEmpty() ? "" : ", but a network cable was refused: " + refused));
	}

	private static int count(CommandContext<CommandSourceStack> ctx) {
		List<DeviceHostBlockEntity> hosts = hosts(ctx.getSource().getServer().overworld());
		long bound = hosts.stream().filter(h -> h.deviceId().isPresent()).count();
		long working = hosts.stream().filter(h -> h instanceof ProcessorBlockEntity p && p.permille() > 0).count();
		long on = hosts.stream().filter(h -> h instanceof LaptopBlockEntity l && l.isOn()).count();
		LaptopBlockEntity laptop = laptop(hosts);
		return say(ctx, "devices " + bound + " working " + working + " laptops " + on + " peers " + laptop.peers().size());
	}

	private static int ticks(CommandContext<CommandSourceStack> ctx) {
		long[] t = TICKS.clone();
		java.util.Arrays.sort(t);
		return say(ctx, String.format(Locale.ROOT, "ticks mean %.2f p95 %.2f max %.2f ms", java.util.Arrays.stream(t).average().orElse(0) / 1e6,
				t[t.length * 95 / 100] / 1e6, t[t.length - 1] / 1e6));
	}

	private static LaptopBlockEntity laptop(List<DeviceHostBlockEntity> hosts) {
		return hosts.stream().filter(LaptopBlockEntity.class::isInstance).map(LaptopBlockEntity.class::cast).skip(32).findFirst().orElseThrow();
	}

	private static int laptop(CommandContext<CommandSourceStack> ctx) {
		ServerLevel level = ctx.getSource().getServer().overworld();
		LaptopBlockEntity laptop = laptop(hosts(level));
		ServerPlayer player = FakePlayer.get(level);
		say(ctx, "cost screen " + micros(() -> laptop.snapshot(player, false)));
		for (LaptopApp app : LaptopApps.all()) {
			AppSession session = new AppSession(player, laptop, app.id());
			say(ctx, "cost " + app.id() + " " + micros(() -> app.view(session)));
		}
		return say(ctx, "cost end");
	}

	/** Median of 40 runs after 40 to warm up. */
	private static long micros(Runnable work) {
		long[] times = new long[40];
		for (int i = -40; i < times.length; i++) {
			long t = System.nanoTime();
			work.run();
			if (i >= 0) {
				times[i] = (System.nanoTime() - t) / 1000;
			}
		}
		java.util.Arrays.sort(times);
		return times[times.length / 2];
	}
}
