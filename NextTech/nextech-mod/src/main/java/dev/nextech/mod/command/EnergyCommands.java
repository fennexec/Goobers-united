package dev.nextech.mod.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import dev.nextech.core.energy.EnergyTickReport;
import dev.nextech.core.energy.NetworkReport;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.GeneratorBlock;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.PowerSwitchBlock;
import dev.nextech.mod.energy.EnergyDescriber;
import dev.nextech.mod.energy.EnergyWorld;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * {@code /nextech energy} debug commands. Inspection subcommands are strictly read-only. The two
 * mutating subcommands use exactly the paths a player uses (switch block state, breaker actions
 * through {@link EnergyWorld}), so they cannot bypass validation, and they are logged to operators.
 */
final class EnergyCommands {
	private static final int PAGE_SIZE = 8;
	private static final SimpleCommandExceptionType NOT_RUNNING =
			new SimpleCommandExceptionType(Component.literal("The NexTech energy world is not running"));

	private EnergyCommands() {
	}

	static LiteralArgumentBuilder<CommandSourceStack> build() {
		return Commands.literal("energy")
				.then(Commands.literal("stats").executes(EnergyCommands::stats))
				.then(Commands.literal("networks")
						.executes(ctx -> networks(ctx, 1))
						.then(Commands.argument("page", IntegerArgumentType.integer(1))
								.executes(ctx -> networks(ctx, IntegerArgumentType.getInteger(ctx, "page")))))
				.then(Commands.literal("network")
						.then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(EnergyCommands::network)))
				.then(Commands.literal("node")
						.then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(EnergyCommands::node)))
				.then(Commands.literal("verify").executes(EnergyCommands::verify))
				.then(Commands.literal("switch")
						.then(Commands.argument("pos", BlockPosArgument.blockPos())
								.then(Commands.literal("open").executes(ctx -> setSwitch(ctx, false)))
								.then(Commands.literal("close").executes(ctx -> setSwitch(ctx, true)))))
				.then(Commands.literal("fuel")
						.then(Commands.argument("pos", BlockPosArgument.blockPos())
								.executes(ctx -> fuel(ctx, 0))
								.then(Commands.argument("fe", com.mojang.brigadier.arguments.LongArgumentType.longArg(1))
										.executes(ctx -> fuel(ctx, com.mojang.brigadier.arguments.LongArgumentType.getLong(ctx, "fe"))))))
				.then(Commands.literal("breaker")
						.then(Commands.argument("pos", BlockPosArgument.blockPos())
								.then(Commands.literal("trip").executes(ctx -> breaker(ctx, true)))
								.then(Commands.literal("reset").executes(ctx -> breaker(ctx, false)))));
	}

	private static EnergyWorld world() throws CommandSyntaxException {
		return NexTechRuntime.energy().orElseThrow(NOT_RUNNING::create);
	}

	private static void send(CommandContext<CommandSourceStack> ctx, String text) {
		ctx.getSource().sendSuccess(() -> Component.literal(text), false);
	}

	private static Optional<EnergyWorld.Node> nodeAt(CommandContext<CommandSourceStack> ctx, EnergyWorld world) {
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		ServerLevel level = ctx.getSource().getLevel();
		Optional<EnergyWorld.Node> node = world.nodeAt(level, pos);
		if (node.isEmpty()) {
			ctx.getSource().sendFailure(Component.literal("No active energy node at " + pos.toShortString()));
		}
		return node;
	}

	private static int stats(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		EnergyWorld w = world();
		EnergyTickReport r = w.lastReport();
		send(ctx, String.format(Locale.ROOT, "Energy: %d nodes, %d networks (%d simulated last tick), %d pending, %d storages cached",
				w.nodeCount(), w.networkCount(), r.networks().size(), w.pendingCount(), w.cachedStorageCount()));
		send(ctx, String.format(Locale.ROOT, "Last tick #%d: produced %d, consumed %d, storage in %d, out %d, losses %d FE; %d rebuilt; %d degraded",
				r.tick(), r.total(NetworkReport::produced), r.total(NetworkReport::consumed), r.total(NetworkReport::storageIn),
				r.total(NetworkReport::storageOut), r.total(NetworkReport::losses), r.rebuilt(),
				r.networks().stream().filter(NetworkReport::degraded).count()));
		send(ctx, String.format(Locale.ROOT, "Timing (last 200 ticks, mean/max us): topology %.1f/%.1f, power %.1f/%.1f, sync %.1f/%.1f",
				w.topologyTimer().meanMicros(), w.topologyTimer().windowMaxMicros(), w.powerTimer().meanMicros(), w.powerTimer().windowMaxMicros(),
				w.syncTimer().meanMicros(), w.syncTimer().windowMaxMicros()));
		send(ctx, String.format(Locale.ROOT, "Since start: max topology %.1f us, max power %.1f us; %d topology changes, %d automatic trips, %d endpoint faults",
				w.topologyTimer().maxMicros(), w.powerTimer().maxMicros(), w.topologyChanges(), w.automaticTrips(), w.faultCount()));
		return w.nodeCount();
	}

	private static int networks(CommandContext<CommandSourceStack> ctx, int page) throws CommandSyntaxException {
		List<NetworkReport> all = world().lastReport().networks();
		int pages = Math.max(1, (all.size() + PAGE_SIZE - 1) / PAGE_SIZE);
		int p = Math.min(page, pages);
		send(ctx, "Networks simulated last tick (page " + p + "/" + pages + ", " + all.size() + " total):");
		for (NetworkReport n : all.subList((p - 1) * PAGE_SIZE, Math.min(all.size(), p * PAGE_SIZE))) {
			send(ctx, String.format(Locale.ROOT, " #%d: %d nodes, %s, produced %d, consumed %d/%d, storage +%d/-%d, losses %d FE",
					n.networkId(), n.nodes(), EnergyDescriber.solverPath(n), n.produced(), n.consumed(), n.requested(),
					n.storageIn(), n.storageOut(), n.losses()));
		}
		return all.size();
	}

	private static int network(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		EnergyWorld w = world();
		Optional<EnergyWorld.Node> node = nodeAt(ctx, w);
		if (node.isEmpty()) {
			return 0;
		}
		int id = w.networkOf(node.get());
		if (id < 0) {
			send(ctx, "Node is not conducting (open switch or tripped breaker); it is in no network");
			return 0;
		}
		EnergyDescriber.network(w, id).forEach(line -> send(ctx, line));
		return id;
	}

	private static int node(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		EnergyWorld w = world();
		Optional<EnergyWorld.Node> node = nodeAt(ctx, w);
		if (node.isEmpty()) {
			return 0;
		}
		send(ctx, "Energy node " + (node.get().hiddenCable() ? "(hidden cable)" : node.get().id() + " (" + node.get().host().deviceType().id() + ")") + " at " + node.get().pos().toShortString());
		EnergyDescriber.node(w, node.get()).forEach(line -> send(ctx, " " + line));
		return 1;
	}

	private static int verify(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		EnergyWorld w = world();
		List<String> problems = w.verify();
		if (problems.isEmpty()) {
			send(ctx, "Energy verify: OK (" + w.nodeCount() + " nodes, " + w.liveEnergyHostCount() + " live energy hosts, "
					+ w.cachedStorageCount() + " storages)");
		} else {
			ctx.getSource().sendFailure(Component.literal("Energy verify: " + problems.size() + " problem(s)"));
			problems.stream().limit(20).forEach(p -> ctx.getSource().sendFailure(Component.literal(" " + p)));
		}
		return problems.size();
	}

	/** Shows a generator's fuel, or adds fuel (FE). Never loads the chunk. */
	private static int fuel(CommandContext<CommandSourceStack> ctx, long fe) {
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		ServerLevel level = ctx.getSource().getLevel();
		if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof GeneratorBlockEntity generator)) {
			ctx.getSource().sendFailure(Component.literal("No loaded generator at " + pos.toShortString()));
			return 0;
		}
		long added = generator.addFuel(fe);
		ctx.getSource().sendSuccess(() -> Component.literal("Generator at " + pos.toShortString() + ": "
				+ (fe > 0 ? "added " + added + " FE, " : "") + GeneratorBlock.describe(generator)), fe > 0);
		return (int) Math.min(Integer.MAX_VALUE, generator.fuel());
	}

	private static int setSwitch(CommandContext<CommandSourceStack> ctx, boolean closed) {
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		if (!(ctx.getSource().getLevel().getBlockState(pos).getBlock() instanceof PowerSwitchBlock)) {
			ctx.getSource().sendFailure(Component.literal("No power switch at " + pos.toShortString()));
			return 0;
		}
		boolean changed = PowerSwitchBlock.setClosed(ctx.getSource().getLevel(), pos, closed);
		ctx.getSource().sendSuccess(() -> Component.literal("Switch at " + pos.toShortString() + (changed ? " is now " : " was already ")
				+ (closed ? "closed" : "open")), true);
		return changed ? 1 : 0;
	}

	private static int breaker(CommandContext<CommandSourceStack> ctx, boolean trip) throws CommandSyntaxException {
		EnergyWorld w = world();
		Optional<EnergyWorld.Node> node = nodeAt(ctx, w);
		if (node.isEmpty()) {
			return 0;
		}
		EnergyWorld.ActionResult result = trip ? w.tripBreaker(node.get().id()) : w.resetBreaker(node.get().id());
		String pos = node.get().pos().toShortString();
		switch (result) {
			case DONE -> ctx.getSource().sendSuccess(() -> Component.literal("Breaker at " + pos + (trip ? " tripped" : " reset")), true);
			case UNCHANGED -> send(ctx, "Breaker at " + pos + " was already " + (trip ? "tripped" : "closed"));
			case NOT_A_BREAKER -> ctx.getSource().sendFailure(Component.literal("No active breaker at " + pos));
		}
		return result == EnergyWorld.ActionResult.DONE ? 1 : 0;
	}
}
