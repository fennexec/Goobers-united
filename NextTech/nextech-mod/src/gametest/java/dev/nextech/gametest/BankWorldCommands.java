package dev.nextech.gametest;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.energy.EnergyWorld;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Battery-bank commands of the world-level harness (scripts/bank-world-test.sh, docs/BATTERY_BANKS.md
 * §12 E1, E5), registered only with {@code -Dnextech.claimcrash=true}. Every command reads; none loads
 * a chunk (positions are looked up with {@code getChunkNow}).
 *
 * <pre>
 * /nextechbank cell &lt;x&gt; &lt;y&gt; &lt;z&gt;      a battery cell: id, ownership, charge, mode, group status, its bank
 * /nextechbank record &lt;id&gt;            a device's record status and stored charge in F (also when unloaded)
 * /nextechbank chunk &lt;cx&gt; &lt;cz&gt;        whether a chunk is FULL in memory
 * /nextechbank loads                  chunk load and unload events since the server started
 * /nextechbank region &lt;x0&gt; &lt;z0&gt; &lt;x1&gt; &lt;z1&gt; &lt;y&gt;   group status counts and stored total of the cells in a box
 * </pre>
 */
final class BankWorldCommands {
	private static final AtomicLong LOADS = new AtomicLong();
	private static final AtomicLong UNLOADS = new AtomicLong();

	private BankWorldCommands() {
	}

	static void register() {
		if (!Boolean.getBoolean("nextech.claimcrash")) {
			return;
		}
		ServerChunkEvents.CHUNK_LOAD.register((level, chunk) -> LOADS.incrementAndGet());
		ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> UNLOADS.incrementAndGet());
		CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(Commands.literal("nextechbank")
				.requires(Commands.hasPermission(2))
				.then(Commands.literal("cell").then(Commands.argument("x", IntegerArgumentType.integer())
						.then(Commands.argument("y", IntegerArgumentType.integer()).then(Commands.argument("z", IntegerArgumentType.integer())
								.executes(BankWorldCommands::cell)))))
				.then(Commands.literal("record").then(Commands.argument("id", StringArgumentType.word()).executes(BankWorldCommands::record)))
				.then(Commands.literal("chunk").then(Commands.argument("cx", IntegerArgumentType.integer())
						.then(Commands.argument("cz", IntegerArgumentType.integer()).executes(ctx -> say(ctx, "chunk "
								+ IntegerArgumentType.getInteger(ctx, "cx") + " " + IntegerArgumentType.getInteger(ctx, "cz") + " full "
								+ (ctx.getSource().getServer().overworld().getChunkSource().getChunkNow(IntegerArgumentType.getInteger(ctx, "cx"),
								IntegerArgumentType.getInteger(ctx, "cz")) != null))))))
				.then(Commands.literal("loads").executes(ctx -> say(ctx, "loads " + LOADS.get() + " unloads " + UNLOADS.get())))
				.then(Commands.literal("region").then(Commands.argument("x0", IntegerArgumentType.integer())
						.then(Commands.argument("z0", IntegerArgumentType.integer()).then(Commands.argument("x1", IntegerArgumentType.integer())
								.then(Commands.argument("z1", IntegerArgumentType.integer()).then(Commands.argument("y", IntegerArgumentType.integer())
										.executes(BankWorldCommands::region)))))))));
	}

	private static int say(CommandContext<CommandSourceStack> ctx, String text) {
		ctx.getSource().sendSuccess(() -> Component.literal("nb: " + text), false);
		return 1;
	}

	private static BatteryBlockEntity battery(ServerLevel level, BlockPos pos) {
		LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
		return chunk != null && chunk.getBlockEntity(pos) instanceof BatteryBlockEntity b ? b : null;
	}

	private static int cell(CommandContext<CommandSourceStack> ctx) {
		ServerLevel level = ctx.getSource().getServer().overworld();
		BlockPos pos = new BlockPos(IntegerArgumentType.getInteger(ctx, "x"), IntegerArgumentType.getInteger(ctx, "y"),
				IntegerArgumentType.getInteger(ctx, "z"));
		String at = pos.getX() + "," + pos.getY() + "," + pos.getZ();
		BatteryBlockEntity b = battery(level, pos);
		if (b == null || b.deviceId().isEmpty()) {
			return say(ctx, "cell " + at + " none");
		}
		DeviceId id = b.deviceId().get();
		EnergyWorld w = NexTechRuntime.energy().orElseThrow();
		String own = NexTechRuntime.devices().orElseThrow().registry().get(id)
				.map(r -> r.ownership() + " " + (r.ownerId() == null ? "-" : r.ownerId())).orElse("? -");
		SimpleEnergyStorage s = b.capabilities().get(NexTechCapabilities.ENERGY_STORAGE).map(SimpleEnergyStorage.class::cast).orElse(null);
		String bank = w.bank(id).map(v -> v.members().size() + " " + v.stored() + " " + v.status()).orElse("0 0 -");
		return say(ctx, "cell " + at + " id " + id + " own " + own + " stored " + (s == null ? -1 : s.stored()) + " mode "
				+ (s == null ? "-" : s.mode()) + " status " + w.groupStatus(id) + " bank " + bank);
	}

	private static int record(CommandContext<CommandSourceStack> ctx) {
		DeviceId id = DeviceId.parse(StringArgumentType.getString(ctx, "id"));
		var devices = NexTechRuntime.devices().orElseThrow();
		String status = devices.find(id).map(i -> i.status().name()).orElse("NONE");
		return say(ctx, "record " + id + " " + status + " stored " + devices.states().get(id, BatteryBlockEntity.STATE).stored());
	}

	private static int region(CommandContext<CommandSourceStack> ctx) {
		ServerLevel level = ctx.getSource().getServer().overworld();
		int x0 = IntegerArgumentType.getInteger(ctx, "x0");
		int z0 = IntegerArgumentType.getInteger(ctx, "z0");
		int x1 = IntegerArgumentType.getInteger(ctx, "x1");
		int z1 = IntegerArgumentType.getInteger(ctx, "z1");
		int y = IntegerArgumentType.getInteger(ctx, "y");
		EnergyWorld w = NexTechRuntime.energy().orElseThrow();
		Map<EnergyWorld.GroupStatus, Integer> counts = new EnumMap<>(EnergyWorld.GroupStatus.class);
		long stored = 0;
		int cells = 0;
		for (int x = x0; x <= x1; x++) {
			for (int z = z0; z <= z1; z++) {
				BatteryBlockEntity b = battery(level, new BlockPos(x, y, z));
				if (b == null || b.deviceId().isEmpty()) {
					continue;
				}
				cells++;
				counts.merge(w.groupStatus(b.deviceId().get()), 1, Integer::sum);
				stored += b.capabilities().get(NexTechCapabilities.ENERGY_STORAGE).map(s -> s.stored()).orElse(0L);
			}
		}
		return say(ctx, "region cells " + cells + " stored " + stored + " " + counts);
	}
}
