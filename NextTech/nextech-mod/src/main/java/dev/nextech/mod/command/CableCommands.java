package dev.nextech.mod.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.network.NetworkWorld;
import dev.nextech.core.network.cable.CableChunkIndex;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.io.IOException;

/**
 * {@code /nextech cable ...}: inspection and operator edits of hidden network cables.
 *
 * <pre>
 * /nextech cable info &lt;pos&gt;      cable, chunk state and, at a device, what each port's cable traces to
 * /nextech cable place &lt;pos&gt;     lays a cable cell (same rules as the item)
 * /nextech cable remove &lt;pos&gt;    removes a cable cell
 * /nextech cable stats            reconciliation backlog and index state of this dimension
 * /nextech cable reset-index      explains what a reset does (changes nothing)
 * /nextech cable reset-index confirm   recovery: backs up the index file, then replaces it with an empty one
 * </pre>
 */
final class CableCommands {
	private static final SimpleCommandExceptionType NOT_RUNNING =
			new SimpleCommandExceptionType(Component.literal("The NexTech network is not running"));

	private CableCommands() {
	}

	static LiteralArgumentBuilder<CommandSourceStack> build() {
		return Commands.literal("cable")
				.then(Commands.literal("info").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(CableCommands::info)))
				.then(Commands.literal("place").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(ctx -> edit(ctx, true))))
				.then(Commands.literal("remove").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(ctx -> edit(ctx, false))))
				.then(Commands.literal("stats").executes(CableCommands::stats))
				.then(Commands.literal("reset-index").executes(CableCommands::resetWarning)
						.then(Commands.literal("confirm").executes(CableCommands::resetIndex)));
	}

	private static CableService service(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		return NexTechRuntime.network().flatMap(NetworkWorld::cables).map(c -> c.service(ctx.getSource().getLevel()))
				.orElseThrow(NOT_RUNNING::create);
	}

	private static CablePos pos(CommandContext<CommandSourceStack> ctx) {
		BlockPos p = BlockPosArgument.getBlockPos(ctx, "pos");
		return new CablePos(p.getX(), p.getY(), p.getZ());
	}

	private static void send(CommandContext<CommandSourceStack> ctx, String text) {
		ctx.getSource().sendSuccess(() -> Component.literal(text), false);
	}

	private static int info(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		CablePos pos = pos(ctx);
		send(ctx, "Cable at " + pos.x() + " " + pos.y() + " " + pos.z() + ":");
		service(ctx).describe(pos, (label, value) -> send(ctx, " " + label + ": " + value));
		return 1;
	}

	private static int edit(CommandContext<CommandSourceStack> ctx, boolean place) throws CommandSyntaxException {
		CableService service = service(ctx);
		CableService.Result result = place ? service.place(pos(ctx), null) : service.remove(pos(ctx));
		if (!result.done()) {
			ctx.getSource().sendFailure(Component.literal(result.message()));
			return 0;
		}
		ctx.getSource().sendSuccess(() -> Component.literal(result.message()), true);
		return 1;
	}

	private static int stats(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		CableService service = service(ctx);
		send(ctx, "Cables in " + ctx.getSource().getLevel().dimension().location() + ": index " + service.index().state() + " ("
				+ service.index().problem() + "), " + service.index().anchoredCount() + " chunks listed; backlog "
				+ service.reconciler().backlog() + ", waiting for chunks " + service.reconciler().waitingForChunks()
				+ (service.reconciler().suspended() ? "; SUSPENDED (see the server log)" : ""));
		return 1;
	}

	private static int resetWarning(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		CableService service = service(ctx);
		ctx.getSource().sendSuccess(() -> Component.literal("Cable chunk index of this dimension: " + service.index().state() + " ("
				+ service.index().problem() + "), " + service.index().anchoredCount() + " chunks listed.").withStyle(ChatFormatting.YELLOW), false);
		ctx.getSource().sendSuccess(() -> Component.literal("WARNING: a reset is a last-resort recovery. It forgets which chunks hold cables. "
				+ "Chunks whose cable data is intact re-list themselves when they load, but a chunk whose cable data was lost will then "
				+ "read as having no cables, and cable links through it will be removed. The current index file is copied to "
				+ CableChunkIndex.FILE + ".bak-<time> first. Back up the world before you continue.").withStyle(ChatFormatting.RED), false);
		ctx.getSource().sendSuccess(() -> Component.literal("To reset: /nextech cable reset-index confirm").withStyle(ChatFormatting.YELLOW), false);
		return 0;
	}

	private static int resetIndex(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		CableService service = service(ctx);
		java.nio.file.Path backup;
		try {
			backup = service.backupAndResetIndex();
		} catch (IOException e) {
			ctx.getSource().sendFailure(Component.literal("Nothing was reset: could not back up or write the cable index: " + e.getMessage()));
			return 0;
		}
		String saved = backup == null ? "there was no index file to back up" : "the previous file was saved as " + backup.getFileName();
		ctx.getSource().sendSuccess(() -> Component.literal("Cable chunk index reset (" + saved + "). Chunks with intact cable data re-list "
				+ "themselves when they load; a chunk that lost its cable data now reads as empty."), true);
		return 1;
	}
}
