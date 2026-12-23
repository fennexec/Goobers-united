package dev.nextech.gametest;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.nextech.core.network.cable.CableChunkData;
import dev.nextech.core.network.cable.CableLayer;
import dev.nextech.mod.cable.CableTestAccess;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Test-only commands for scripts/cable-compat-test.sh (gametest source set, registered only with
 * {@code -Dnextech.compat=true}). They write a typed cell that no production path writes in H1, so
 * the harness can produce version 2 attachments with the new build's own encoder.
 *
 * <pre>
 * /nextechtest cable put &lt;pos&gt; &lt;layer id 1-2&gt; &lt;mask&gt;
 * /nextechtest cable fields &lt;pos&gt;
 * /nextechtest cable thin &lt;pos&gt;      lays the test addon's cable, as its item does
 * </pre>
 */
final class CableCompatCommands {
	private CableCompatCommands() {
	}

	static void register() {
		if (!Boolean.getBoolean("nextech.compat")) {
			return;
		}
		CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(Commands.literal("nextechtest")
				.requires(Commands.hasPermission(2))
				.then(Commands.literal("cable")
						.then(Commands.literal("put").then(Commands.argument("pos", BlockPosArgument.blockPos())
								.then(Commands.argument("layer", IntegerArgumentType.integer(1, 2))
										.then(Commands.argument("mask", IntegerArgumentType.integer(0, 63)).executes(CableCompatCommands::put)))))
						.then(Commands.literal("thin").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(CableCompatCommands::thin)))
						.then(Commands.literal("fields").then(Commands.argument("pos", BlockPosArgument.blockPos())
								.executes(CableCompatCommands::fields))))));
	}

	private static int put(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
		ServerLevel level = ctx.getSource().getLevel();
		BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
		LevelChunk chunk = level.getChunkAt(pos);
		CableChunkData data = CableTestAccess.read(chunk);
		if (data == null) {
			ctx.getSource().sendFailure(Component.literal("compat: no cable data in this chunk (place a network cable first)"));
			return 0;
		}
		CableLayer layer = CableLayer.byId(IntegerArgumentType.getInteger(ctx, "layer"));
		int key = CableChunkData.localKey(pos.getX() & 15, pos.getZ() & 15, pos.getY() - level.getMinY());
		CableTestAccess.write(chunk, data.withCell(key, layer, IntegerArgumentType.getInteger(ctx, "mask")));
		ctx.getSource().sendSuccess(() -> Component.literal("compat: put " + layer.label() + " at " + pos.toShortString()), false);
		return 1;
	}

	private static int thin(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
		BlockPos p = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
		CableLayer layer = dev.nextech.mod.cable.CableTypes.layer(TestFeatureContent.THIN.id().toString());
		String said = layer == null ? "no such cable here" : dev.nextech.mod.NexTechRuntime.network().orElseThrow().cables().orElseThrow()
				.service(ctx.getSource().getLevel()).placeEnergy(new dev.nextech.core.network.cable.CablePos(p.getX(), p.getY(), p.getZ()), layer).message();
		ctx.getSource().sendSuccess(() -> Component.literal("compat thin: " + said), false);
		return 1;
	}

	private static int fields(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
		BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
		CableChunkData.Fields f = CableTestAccess.raw(ctx.getSource().getLevel().getChunkAt(pos));
		ctx.getSource().sendSuccess(() -> Component.literal("compat fields: " + (f == null ? "none" : "version=" + f.version() + " gen=" + f.gen()
				+ " crc=" + f.crc() + " cells=" + f.cells().length + " damaged=" + f.damaged().length)), false);
		return 1;
	}
}
