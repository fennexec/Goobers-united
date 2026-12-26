package dev.nextech.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.api.machine.MachineKitBlock;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.content.diesel.DieselContent;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.fluid.FluidContent;
import dev.nextech.mod.content.fluid.FluidMachineBlockEntity;
import dev.nextech.mod.content.fluid.PumpBlockEntity;
import dev.nextech.mod.content.fluid.TankBlockEntity;
import dev.nextech.mod.content.machine.MachineBlock;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.fluid.FluidData;
import dev.nextech.mod.fluid.TankBanks;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import dev.nextech.mod.network.NetworkWorld;
import dev.nextech.mod.sync.LaptopActionPayload;
import dev.nextech.mod.sync.LaptopActions;
import dev.nextech.mod.sync.LaptopAppActionPayload;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.Connection;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.BundlePacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundChunkBatchFinishedPacket;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Many big magma cream factories with players and open laptops, for scripts/factory-load-test.sh, only with
 * {@code -Dnextech.factoryload=true}. One factory takes 4 by 4 chunks: 40 lines (chest, hopper, melter, pump on lava, mixer, two
 * bottlers, two chests, 10 pipes), 560 solar panels, 64 generators, 64 batteries, 8 laptops, a router and an access point,
 * all on one floor of reinforced cable; and a power hall: 32 diesel generators in two rows on one pipe, fed from 4 tanks, and 64 machines that
 * want 400 to 600 FE/t each, another amount every second.
 *
 * <pre>
 * /nextechfactory grow n      builds factories until there are n
 * /nextechfactory players n   logs in players until there are n; each stands at a laptop and has an app open
 * /nextechfactory edits 0|1   a cable is broken or placed every 4 ticks, in one factory after the other
 * /nextechfactory bytes 0|1   whether packets are also written out to count their bytes (costs time: not while measuring ticks)
 * /nextechfactory reset       starts a new measurement
 * /nextechfactory report      ticks, processor, memory, packets and production since then
 * </pre>
 */
final class FactoryLoadCommands {
	private static final int PITCH = 80;
	private static final int WIDE = 5;
	private static final int SIZE = 64;
	private static final int CABLES = -60;
	private static final int FLOOR = -59;
	private static final int COLUMNS = 8;
	private static final int ROWS = 5;
	private static final int LAPTOPS = 8;
	private static final int GENERATORS = 32;
	private static final boolean HALL = !Boolean.getBoolean("nextech.factoryload.nohall");
	/** How often an open screen asks, as LaptopScreen does. */
	private static final int ASK_TICKS = 20;

	private static final List<BlockPos> FACTORIES = new ArrayList<>();
	private static final List<Bot> BOTS = new ArrayList<>();
	private static long[] ticks = new long[20 * 600];
	private static int counted;
	private static long tickStart;
	private static long cpuStart;
	private static long wallStart;
	private static long gcStart;
	private static long packets;
	private static long bytes;
	private static long creamStart;
	private static boolean writeOut;
	/** Packets and bytes by kind, while they are written out. */
	private static final Map<String, long[]> KINDS = new java.util.HashMap<>();
	private static boolean edits;
	private static int switchedOn;

	private FactoryLoadCommands() {
	}

	static void register() {
		if (!Boolean.getBoolean("nextech.factoryload")) {
			return;
		}
		ServerTickEvents.START_SERVER_TICK.register(server -> {
			tickStart = System.nanoTime();
			BOTS.forEach(Bot::tick);
			if (HALL && server.getTickCount() % 200 == 0) {
				FACTORIES.forEach(at -> refuel(server.overworld(), at));
			}
			if (edits && server.getTickCount() % 4 == 0 && !FACTORIES.isEmpty()) {
				int n = server.getTickCount() / 4;
				BlockPos at = FACTORIES.get(n / 2 % FACTORIES.size()).offset(SIZE, CABLES, 20);
				if (n % 2 == 0) {
					server.overworld().setBlockAndUpdate(at, EnergyContent.REINFORCED_CABLE.defaultBlockState());
				} else {
					server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
							"nextech cable remove " + at.getX() + " " + at.getY() + " " + at.getZ());
				}
			}
		});
		ResourceLocation late = ResourceLocation.fromNamespaceAndPath("nextech-gametest", "factory_after_everything");
		ServerTickEvents.END_SERVER_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, late);
		ServerTickEvents.END_SERVER_TICK.register(late, server -> {
			if (counted < ticks.length) {
				ticks[counted++] = System.nanoTime() - tickStart;
			}
		});
		CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(Commands.literal("nextechfactory")
				.requires(Commands.hasPermission(2))
				.then(Commands.literal("grow").then(Commands.argument("n", IntegerArgumentType.integer(0, 200)).executes(FactoryLoadCommands::grow)))
				.then(Commands.literal("players").then(Commands.argument("n", IntegerArgumentType.integer(0, 200)).executes(FactoryLoadCommands::players)))
				.then(Commands.literal("edits").then(Commands.argument("n", IntegerArgumentType.integer(0, 1)).executes(ctx -> {
					edits = IntegerArgumentType.getInteger(ctx, "n") == 1;
					return say(ctx, "edits " + edits);
				})))
				.then(Commands.literal("bytes").then(Commands.argument("n", IntegerArgumentType.integer(0, 1)).executes(ctx -> {
					writeOut = IntegerArgumentType.getInteger(ctx, "n") == 1;
					return say(ctx, "bytes " + writeOut);
				})))
				.then(Commands.literal("reset").executes(FactoryLoadCommands::reset))
				.then(Commands.literal("report").executes(FactoryLoadCommands::report))));
	}

	private static int say(CommandContext<CommandSourceStack> ctx, String text) {
		ctx.getSource().sendSuccess(() -> Component.literal("nf: " + text), false);
		return 1;
	}

	// ------------------------------------------------------------------ factories

	private static int grow(CommandContext<CommandSourceStack> ctx) {
		ServerLevel level = ctx.getSource().getServer().overworld();
		long t = System.nanoTime();
		while (FACTORIES.size() < IntegerArgumentType.getInteger(ctx, "n")) {
			int i = FACTORIES.size();
			BlockPos at = new BlockPos(i % WIDE * PITCH, 0, i / WIDE * PITCH);
			for (int x = 0; x < SIZE; x += 16) {
				for (int z = 0; z < SIZE; z += 16) {
					level.setChunkForced(at.getX() + x >> 4, at.getZ() + z >> 4, true);
					level.getChunk(at.getX() + x >> 4, at.getZ() + z >> 4);
				}
			}
			build(level, at);
			FACTORIES.add(at);
		}
		return say(ctx, "factories " + FACTORIES.size() + " after " + (System.nanoTime() - t) / 1_000_000 + " ms");
	}

	private static void put(ServerLevel level, BlockPos pos, Block block) {
		BlockState state = block.defaultBlockState();
		level.setBlockAndUpdate(pos, state.hasProperty(MachineBlock.FACING) ? state.setValue(MachineBlock.FACING, Direction.NORTH) : state);
	}

	private static void build(ServerLevel level, BlockPos at) {
		for (int x = 0; x < SIZE; x++) {
			for (int z = 0; z < SIZE; z++) {
				put(level, at.offset(x, CABLES, z), Boolean.getBoolean("nextech.factoryload.copper") ? EnergyContent.COPPER_CABLE : EnergyContent.REINFORCED_CABLE);
			}
		}
		for (int c = 0; c < COLUMNS; c++) {
			for (int r = 0; r < ROWS; r++) {
				line(level, at.offset(c * 7, 0, r * 9));
			}
		}
		for (int x = 0; x < SIZE; x++) {
			TestPowerAt.single(level, at.offset(x, FLOOR, 46));
			put(level, at.offset(x, FLOOR, 48), EnergyContent.BATTERY);
		}
		if (HALL) {
			hall(level, at);
		}
		BlockPos router = at.offset(20, FLOOR, 54);
		put(level, router, NetworkContent.ROUTER);
		put(level, router.east(2), NetworkContent.ACCESS_POINT);
		for (int i = 0; i < LAPTOPS; i++) {
			put(level, laptop(at, i), NetworkContent.LAPTOP);
		}
	}

	/** Diesel generators back to back along one pipe; the tanks are filled up from outside. */
	private static void hall(ServerLevel level, BlockPos at) {
		for (int x = 0; x < SIZE; x++) {
			put(level, at.offset(x, FLOOR, 58), FluidContent.METAL_PIPE);
			put(level, at.offset(x, FLOOR, 62), TestMachineKitContent.load.block());
		}
		for (int i = 0; i < GENERATORS; i++) {
			BlockPos pos = generator(at, i);
			level.setBlockAndUpdate(pos, DieselContent.GENERATOR.block().defaultBlockState().setValue(MachineKitBlock.FACING, i % 2 == 0 ? Direction.NORTH : Direction.SOUTH));
			if (level.getBlockEntity(pos) instanceof MachineKitBlockEntity machine) {
				for (String part : new String[] {"diesel_engine", "electrical_generator", "drive_shaft", "fuel_line", "exhaust_pipe", "control_panel"}) {
					machine.fit(new ItemStack(BuiltInRegistries.ITEM.getValue(ResourceLocation.fromNamespaceAndPath("nextech", part))));
				}
			}
		}
		for (int i = 0; i < 4; i++) {
			put(level, at.offset(i * 16 + 3, FLOOR, 57), FluidContent.TANK);
		}
		refuel(level, at);
	}

	private static BlockPos generator(BlockPos at, int i) {
		return i % 2 == 0 ? at.offset(i * 2, FLOOR, 56) : at.offset(i / 2 * 4 + 2, FLOOR, 60);
	}

	private static void refuel(ServerLevel level, BlockPos at) {
		for (int i = 0; i < 4; i++) {
			var tank = FluidStorage.SIDED.find(level, at.offset(i * 16 + 3, FLOOR, 57), Direction.UP); // through the bank, as a pump would
			if (tank != null) {
				try (Transaction transaction = Transaction.openOuter()) {
					tank.insert(FluidVariant.of(DieselContent.DIESEL), TankBanks.CAPACITY, transaction);
					transaction.commit();
				}
			}
		}
	}

	private static BlockPos laptop(BlockPos at, int i) {
		return at.offset(10 + i * 4, FLOOR, 51);
	}

	/** One line: slime from a chest and lava from a tank below a pump, mixed, bottled and put into two chests. Its corner is north-west. */
	private static void line(ServerLevel level, BlockPos at) {
		for (int x = 0; x < 7; x++) {
			put(level, at.offset(x, FLOOR, 0), EnergyContent.SOLAR_PANEL);
			put(level, at.offset(x, FLOOR, 8), EnergyContent.SOLAR_PANEL);
		}
		put(level, at.offset(5, FLOOR, 1), FluidContent.MELTER);
		put(level, at.offset(5, FLOOR + 1, 1), Blocks.HOPPER);
		put(level, at.offset(5, FLOOR + 2, 1), Blocks.CHEST);
		if (level.getBlockEntity(at.offset(5, FLOOR + 2, 1)) instanceof ChestBlockEntity chest) {
			for (int i = 0; i < chest.getContainerSize(); i++) {
				chest.setItem(i, new ItemStack(Items.SLIME_BALL, 64));
			}
		}
		for (int y : new int[] {CABLES - 1, CABLES}) {
			put(level, at.offset(0, y, 3), FluidContent.TANK);
			if (level.getBlockEntity(at.offset(0, y, 3)) instanceof TankBlockEntity tank) {
				tank.hold(FluidVariant.of(Fluids.LAVA), TankBanks.CAPACITY);
			}
		}
		put(level, at.offset(0, FLOOR, 4), EnergyContent.REINFORCED_CABLE);
		put(level, at.offset(0, FLOOR, 3), FluidContent.PUMP);
		put(level, at.offset(3, FLOOR, 3), FluidContent.MIXER);
		put(level, at.offset(2, FLOOR, 6), FluidContent.BOTTLER);
		put(level, at.offset(4, FLOOR, 6), FluidContent.BOTTLER);
		put(level, at.offset(2, FLOOR, 7), Blocks.CHEST);
		put(level, at.offset(4, FLOOR, 7), Blocks.CHEST);
		for (int[] p : new int[][] {{1, 3}, {2, 3}, {5, 2}, {5, 3}, {4, 3}, {3, 4}, {3, 5}, {3, 6}}) {
			put(level, at.offset(p[0], FLOOR, p[1]), p[0] == 5 ? FluidContent.GLASS_PIPE : FluidContent.METAL_PIPE);
		}
	}

	/** A full generator that stays a single one: every second looks the other way. */
	private static final class TestPowerAt {
		private static void single(ServerLevel level, BlockPos pos) {
			level.setBlockAndUpdate(pos, EnergyContent.GENERATOR.defaultBlockState().setValue(dev.nextech.mod.content.energy.GeneratorBlock.FACING,
					pos.getX() % 2 == 0 ? Direction.NORTH : Direction.SOUTH));
			if (level.getBlockEntity(pos) instanceof GeneratorBlockEntity generator) {
				generator.addFuel(GeneratorBlockEntity.MAX_FUEL);
			}
		}
	}

	/** {lines working: melters, mixers, bottlers, pumps; magma creams in the chests; laptops on; laptops that reach another}. */
	private static long[] count(ServerLevel level) {
		long[] n = new long[9];
		for (BlockPos at : FACTORIES) {
			for (int c = 0; c < COLUMNS; c++) {
				for (int r = 0; r < ROWS; r++) {
					BlockPos l = at.offset(c * 7, FLOOR, r * 9);
					int[][] machines = {{5, 1, 0}, {3, 3, 1}, {2, 6, 2}, {4, 6, 2}};
					for (int[] m : machines) {
						n[m[2]] += level.getBlockEntity(l.offset(m[0], 0, m[1])) instanceof FluidMachineBlockEntity f && f.working() ? 1 : 0;
					}
					n[3] += level.getBlockEntity(l.offset(0, 0, 3)) instanceof PumpBlockEntity p && p.working() ? 1 : 0;
					for (int x : new int[] {2, 4}) {
						n[4] += level.getBlockEntity(l.offset(x, 0, 7)) instanceof ChestBlockEntity chest ? chest.countItem(Items.MAGMA_CREAM) : 0;
					}
				}
			}
			for (int i = 0; HALL && i < GENERATORS; i++) {
				if (level.getBlockEntity(generator(at, i)) instanceof MachineKitBlockEntity machine && machine.energy() > 0) {
					n[7]++;
					n[8] += machine.energy();
				}
			}
			for (int i = 0; i < LAPTOPS; i++) {
				if (level.getBlockEntity(laptop(at, i)) instanceof LaptopBlockEntity laptop && laptop.isOn()) {
					n[5]++;
					n[6] += laptop.peers().isEmpty() ? 0 : 1;
				}
			}
		}
		return n;
	}

	// ------------------------------------------------------------------ players

	/** A player as the server sees one: logged in, ticked, sent chunks, entities and block changes; only the wire is missing. */
	private static final class Bot extends ChannelOutboundHandlerAdapter {
		private final ServerPlayer player;
		private final BlockPos laptop;
		private final ProtocolInfo<ClientGamePacketListener> protocol;
		private final List<Packet<?>> answers = new ArrayList<>();
		private final int index;

		private Bot(MinecraftServer server, int index, BlockPos laptop) {
			this.index = index;
			this.laptop = laptop;
			this.protocol = GameProtocols.CLIENTBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(server.registryAccess()));
			String name = "Bot" + index;
			CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), name), false);
			this.player = new ServerPlayer(server, server.overworld(), cookie.gameProfile(), cookie.clientInformation());
			Connection connection = new Connection(PacketFlow.SERVERBOUND);
			new EmbeddedChannel(connection).pipeline().addFirst("sink", this);
			server.getPlayerList().placeNewPlayer(connection, player, cookie);
			player.setGameMode(GameType.CREATIVE);
			player.teleportTo(laptop.getX() + 0.5, laptop.getY(), laptop.getZ() + 1.6);
		}

		@Override
		public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
			if (message instanceof Packet<?> packet) {
				took(packet);
			}
			promise.setSuccess();
		}

		private void took(Packet<?> packet) {
			if (packet instanceof BundlePacket<?> bundle) {
				bundle.subPackets().forEach(this::took);
				return;
			}
			packets++;
			if (packet instanceof ClientboundKeepAlivePacket || packet instanceof ClientboundChunkBatchFinishedPacket) {
				answers.add(packet);
			}
			if (writeOut) {
				io.netty.buffer.ByteBuf buffer = Unpooled.buffer();
				@SuppressWarnings("unchecked")
				Packet<? super ClientGamePacketListener> typed = (Packet<? super ClientGamePacketListener>) packet;
				protocol.codec().encode(buffer, typed);
				bytes += buffer.readableBytes();
				String kind = packet instanceof net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket own ? own.payload().type().id().toString() : packet.type().id().toString();
				KINDS.merge(kind, new long[] {1, buffer.readableBytes()}, (a, b) -> new long[] {a[0] + b[0], a[1] + b[1]});
				buffer.release();
			}
		}

		private void tick() {
			for (Packet<?> packet : List.copyOf(answers)) {
				if (packet instanceof ClientboundKeepAlivePacket alive) {
					player.connection.handleKeepAlive(new ServerboundKeepAlivePacket(alive.getId()));
				} else {
					player.connection.chunkSender.onChunkBatchReceivedByClient(25);
				}
			}
			answers.clear();
			player.connection.tick();
			int now = player.level().getServer().getTickCount() + index;
			if (now % 20 == 10 && player.level().getBlockEntity(laptop) instanceof LaptopBlockEntity l && !l.isOn()) {
				l.setCharge(LaptopBlockEntity.CAPACITY);
				if (l.switchOn()) {
					switchedOn++;
				}
			}
			if (now % 100 == 0) { // another app every five seconds
				List<LaptopApp> apps = LaptopApps.all();
				String app = apps.get((now / 100 + index) % apps.size()).id();
				LaptopActions.handleApp(player, new LaptopAppActionPayload(laptop, app, LaptopAppActionPayload.OPEN, Map.of()));
			} else if (now % ASK_TICKS == 0) {
				LaptopActions.handle(player, LaptopActionPayload.of(laptop, LaptopActionPayload.Action.REFRESH));
			}
		}
	}

	private static int players(CommandContext<CommandSourceStack> ctx) {
		int want = IntegerArgumentType.getInteger(ctx, "n");
		for (BlockPos at : FACTORIES) { // not while building: this takes devices that are known already
			NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow().service(ctx.getSource().getLevel())
					.place(new CablePos(at.getX() + 21, FLOOR, at.getZ() + 54), null); // refused if it is there
			for (int i = 0; i < LAPTOPS; i++) {
				if (ctx.getSource().getLevel().getBlockEntity(laptop(at, i)) instanceof LaptopBlockEntity laptop && !laptop.isOn()) {
					laptop.setCharge(LaptopBlockEntity.CAPACITY);
					laptop.switchOn();
				}
			}
		}
		while (BOTS.size() < want) {
			int i = BOTS.size();
			// without a factory yet: where the laptops of the first ones will be
			BlockPos at = FACTORIES.isEmpty() ? new BlockPos(i % WIDE * PITCH, 0, 0) : FACTORIES.get(i % FACTORIES.size());
			BOTS.add(new Bot(ctx.getSource().getServer(), i, laptop(at, i / Math.max(1, FACTORIES.isEmpty() ? WIDE : FACTORIES.size()) % LAPTOPS)));
		}
		return say(ctx, "players " + ctx.getSource().getServer().getPlayerCount());
	}

	// ------------------------------------------------------------------ measuring

	private static long cpu() {
		return ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os ? os.getProcessCpuTime() : 0;
	}

	private static long gc() {
		return ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(GarbageCollectorMXBean::getCollectionTime).sum();
	}

	private static int reset(CommandContext<CommandSourceStack> ctx) {
		counted = 0;
		packets = 0;
		bytes = 0;
		KINDS.clear();
		creamStart = count(ctx.getSource().getServer().overworld())[4];
		cpuStart = cpu();
		gcStart = gc();
		wallStart = System.nanoTime();
		return say(ctx, "reset");
	}

	private static int report(CommandContext<CommandSourceStack> ctx) {
		double seconds = (System.nanoTime() - wallStart) / 1e9;
		double cores = (cpu() - cpuStart) / 1e9 / seconds;
		long gc = gc() - gcStart;
		long[] t = Arrays.copyOf(ticks, counted);
		Arrays.sort(t);
		long[] n = count(ctx.getSource().getServer().overworld());
		Runtime vm = Runtime.getRuntime();
		System.gc();
		long live = vm.totalMemory() - vm.freeMemory() >> 20;
		int[] pipes = NexTechRuntime.fluids().orElseThrow().of(ctx.getSource().getServer().overworld()).counts();
		KINDS.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue()[1], a.getValue()[1])).limit(6).forEach(e -> say(ctx, String.format(Locale.ROOT,
				"kind %s: %.0f/s, %.1f kB/s per player", e.getKey(), e.getValue()[0] / seconds / BOTS.size(), e.getValue()[1] / 1024.0 / seconds / BOTS.size())));
		if (HALL && !FACTORIES.isEmpty()) {
			StringBuilder rows = new StringBuilder("hall:");
			for (int i = 0; i < GENERATORS; i++) {
				if (ctx.getSource().getServer().overworld().getBlockEntity(generator(FACTORIES.getFirst(), i)) instanceof MachineKitBlockEntity machine) {
					rows.append(' ').append(machine.energy()).append('@').append(machine.tanks().getFirst().percent()).append(machine.finished() ? "%" : "% unfinished");
				}
			}
			long wanted = 0;
			long got = 0;
			for (int x = 0; x < SIZE; x++) {
				if (ctx.getSource().getServer().overworld().getBlockEntity(FACTORIES.getFirst().offset(x, FLOOR, 62)) instanceof MachineKitBlockEntity load) {
					var status = NexTechRuntime.energy().flatMap(e -> load.deviceId().flatMap(e::node).map(e::status)).orElse(null);
					wanted += status == null ? 0 : status.requested();
					got += status == null ? 0 : status.received();
				}
			}
			say(ctx, rows + "; loads got " + got + " of " + wanted + " FE/t");
		}
		return say(ctx, String.format(Locale.ROOT, "report factories %d players %d | tick mean %.2f p50 %.2f p95 %.2f p99 %.2f max %.2f ms tps %.1f | cores %.2f gc %d ms live %d MB of %d | "
						+ "packets/s/player %.0f kB/s/player %.1f | melters %d mixers %d bottlers %d pumps %d laptops %d online %d switched on %d times pipes %d busy %d cream/min %.0f diesel %d of %d making %d FE/t", FACTORIES.size(), BOTS.size(),
				Arrays.stream(t).average().orElse(0) / 1e6, at(t, 50), at(t, 95), at(t, 99), at(t, 100), counted / seconds, cores, gc, live, vm.maxMemory() >> 20,
				BOTS.isEmpty() ? 0 : packets / seconds / BOTS.size(), BOTS.isEmpty() ? 0 : bytes / 1024.0 / seconds / BOTS.size(),
				n[0], n[1], n[2], n[3], n[5], n[6], switchedOn, pipes[0], pipes[1], (n[4] - creamStart) * 60 / seconds, n[7], HALL ? FACTORIES.size() * GENERATORS : 0, n[8]));
	}

	private static double at(long[] sorted, int percent) {
		return sorted.length == 0 ? 0 : sorted[Math.min(sorted.length - 1, sorted.length * percent / 100)] / 1e6;
	}
}
