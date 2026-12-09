package dev.nextech.mod.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.Ticket;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.TicketStorage;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code /nextech chunk <pos>}: read-only diagnostics that explain why a chunk is or is not loaded.
 *
 * <p>Reports, from the server's own state, whether the chunk holding {@code pos} is loaded as a full
 * chunk, its current ticket level and full status, every force-loaded chunk in the dimension, every
 * loading ticket whose propagated level keeps this chunk at least FULL (level 33 or lower), and the
 * nearest player. Vanilla propagates a ticket of level L to the chunks around it at L + (Chebyshev
 * distance), so a FORCED ticket (level 31) keeps its 8 neighbours at level 32 (block ticking) and the
 * ring after that at 33 (full). Nothing here loads a chunk or changes a ticket.
 */
final class ChunkCommands {
	/** Scan radius for tickets; a loading ticket below level 33 - 32 = 1 does not exist in vanilla. */
	private static final int SCAN_RADIUS = 32;

	private ChunkCommands() {
	}

	static LiteralArgumentBuilder<CommandSourceStack> build() {
		return Commands.literal("chunk")
				.then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(ChunkCommands::chunk));
	}

	private static void send(CommandContext<CommandSourceStack> ctx, String text) {
		ctx.getSource().sendSuccess(() -> Component.literal(text), false);
	}

	private static int chunk(CommandContext<CommandSourceStack> ctx) {
		ServerLevel level = ctx.getSource().getLevel();
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		ChunkPos cp = new ChunkPos(pos);
		boolean loaded = level.getChunkSource().getChunkNow(cp.x, cp.z) != null;
		// "null" when no holder exists; otherwise "<level>\n...\n<FullChunkStatus>" with formatting codes.
		String[] debug = level.getChunkSource().getChunkDebugData(cp).replaceAll("§.", "").split("\n");
		String holderLevel = debug[0];
		String fullStatus = debug.length > 1 ? debug[debug.length - 1].replaceFirst("^\\d+", "") : "none";
		send(ctx, "Chunk [" + cp.x + ", " + cp.z + "] of " + pos.toShortString() + ": loaded=" + loaded
				+ " level=" + holderLevel + " status=" + fullStatus);

		List<String> forced = new ArrayList<>();
		for (long l : level.getChunkSource().getForceLoadedChunks()) {
			forced.add(new ChunkPos(l).toString());
		}
		forced.sort(null);
		send(ctx, " forced chunks: " + (forced.isEmpty() ? "none" : String.join(" ", forced)));

		TicketStorage tickets = level.getDataStorage().computeIfAbsent(TicketStorage.TYPE);
		int best = ChunkLevel.MAX_LEVEL + 1;
		int holders = 0;
		for (int dx = -SCAN_RADIUS; dx <= SCAN_RADIUS; dx++) {
			for (int dz = -SCAN_RADIUS; dz <= SCAN_RADIUS; dz++) {
				ChunkPos src = new ChunkPos(cp.x + dx, cp.z + dz);
				int distance = Math.max(Math.abs(dx), Math.abs(dz));
				for (Ticket t : tickets.getTickets(src.toLong())) {
					if (!t.getType().doesLoad()) {
						continue;
					}
					int here = t.getTicketLevel() + distance;
					best = Math.min(best, here);
					if (here <= 33) {
						holders++;
						send(ctx, " holding ticket: " + BuiltInRegistries.TICKET_TYPE.getKey(t.getType()) + " level "
								+ t.getTicketLevel() + " at " + src + " (distance " + distance + ") -> level " + here + " here");
					}
				}
			}
		}
		send(ctx, " tickets keeping it loaded: " + holders + "; propagated loading level: "
				+ (best > ChunkLevel.MAX_LEVEL ? "none" : best) + " (full chunk if <= 33)");

		ServerPlayer nearest = null;
		int nearestDistance = Integer.MAX_VALUE;
		for (ServerPlayer p : level.players()) {
			ChunkPos pc = p.chunkPosition();
			int d = Math.max(Math.abs(pc.x - cp.x), Math.abs(pc.z - cp.z));
			if (d < nearestDistance) {
				nearestDistance = d;
				nearest = p;
			}
		}
		send(ctx, " players: " + level.players().size() + (nearest == null ? ", none in this dimension"
				: ", nearest " + nearest.getName().getString() + " at " + nearest.blockPosition().toShortString()
						+ " (" + nearestDistance + " chunks)"));
		return loaded ? 1 : 0;
	}
}
