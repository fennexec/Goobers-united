package dev.nextech.mod.content.network;

import dev.nextech.core.network.cable.CableCell;
import dev.nextech.core.network.cable.CableFace;
import dev.nextech.core.network.cable.CableLayer;
import dev.nextech.core.network.cable.CableLimits;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.core.network.cable.CableRouter;
import dev.nextech.core.network.cable.CableWorld;
import dev.nextech.core.network.cable.HostRead;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.cable.EnergyCablePlan;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.energy.EnergyWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Laying a cable from one place to another with the cable tool (docs/NETWORK_SYSTEM.md §17.15): the
 * player picks a start, then an end, and {@link CableRouter} finds the way, through blocks where that is
 * short enough. The run connects only its two ends; devices and cables it passes stay as they are.
 * Nothing is laid unless the whole run can be laid and paid for. Never loads a chunk. Server thread only.
 */
public final class CableRoutes {
	/** The most new cells of one energy route (a network route is limited by {@link CableLimits#MAX_RUN}). */
	public static final int MAX_CELLS = CableLimits.MAX_RUN;
	/** A start is forgotten after this long. */
	private static final int START_TICKS = 20 * 120;
	private static final Map<UUID, Start> STARTS = new HashMap<>();
	private static final DustParticleOptions MARK = new DustParticleOptions(0xFACC15, 0.8f);

	private CableRoutes() {
	}

	/** One end of a route: a device (with the clicked face) or an existing cable cell. */
	private record End(CablePos pos, CableFace face, boolean device, String name) {
	}

	private record Start(ResourceKey<Level> dimension, End end, boolean energy, long time) {
	}

	/**
	 * What a click with the tool did.
	 *
	 * @param done    whether it succeeded
	 * @param message what to tell the player
	 */
	public record Outcome(boolean done, String message) {
	}

	/**
	 * Whether the player has picked a start that still stands (same dimension and kind of cable, not too old).
	 *
	 * @param player the player
	 * @param layer  the tool's layer
	 * @return whether the next click picks an end
	 */
	static boolean pending(ServerPlayer player, CableLayer layer) {
		Start start = STARTS.get(player.getUUID());
		if (start == null) {
			return false;
		}
		if (!start.dimension().equals(player.level().dimension()) || start.energy() != layer.energy()
				|| player.level().getGameTime() - start.time() > START_TICKS) {
			STARTS.remove(player.getUUID());
			return false;
		}
		return true;
	}

	/**
	 * Forgets the player's start.
	 *
	 * @param player the player
	 * @return whether there was one
	 */
	static boolean cancel(ServerPlayer player) {
		return STARTS.remove(player.getUUID()) != null;
	}

	/** Forgets every start (a server stopped). */
	public static void clear() {
		STARTS.clear();
	}

	/**
	 * Whether a click on this block picks a device as an end: it takes a cable of this kind.
	 *
	 * @param level   the level
	 * @param service its cables
	 * @param clicked the block
	 * @param side    the clicked side
	 * @param layer   the layer
	 * @return whether it does
	 */
	static boolean isPort(ServerLevel level, CableService service, BlockPos clicked, Direction side, CableLayer layer) {
		if (layer.energy()) {
			return !ports(level, service, clicked, side, layer).isEmpty();
		}
		HostRead host = service.world().hostAt(pos(clicked));
		return host.kind() == HostRead.Kind.BOUND && service.world().wiredInterfaceAt(host.device(), face(side)) >= 0;
	}

	/**
	 * A click on a block with the tool that picks a start, or an end for the start picked before.
	 *
	 * @param player  the player
	 * @param level   the level
	 * @param service its cables
	 * @param clicked the block
	 * @param side    the clicked side
	 * @param layer   the layer
	 * @return the outcome
	 */
	static Outcome click(ServerPlayer player, ServerLevel level, CableService service, BlockPos clicked, Direction side, CableLayer layer) {
		boolean port = isPort(level, service, clicked, side, layer);
		if (!pending(player, layer)) {
			if (!port && !layer.energy() && CableCell.links(service.world().cellAt(pos(clicked))) >= 2) {
				return new Outcome(false, CableService.NO_BRANCH);
			}
			End end = new End(pos(clicked), face(side), port, port ? level.getBlockState(clicked).getBlock().getName().getString() : "this cable");
			STARTS.put(player.getUUID(), new Start(level.dimension(), end, layer.energy(), level.getGameTime()));
			return new Outcome(true, "From " + end.name() + ". Now the other end (sneak-use in air: stop)");
		}
		End start = STARTS.get(player.getUUID()).end();
		CablePos at = pos(clicked);
		if (start.pos().equals(at)) {
			cancel(player);
			return new Outcome(true, "Stopped");
		}
		boolean cell = cellAt(service, at, layer);
		if (!port && !cell && level.getBlockEntity(clicked) instanceof DeviceHostBlockEntity) {
			return new Outcome(false, level.getBlockState(clicked).getBlock().getName().getString() + " takes no " + kind(layer) + " cable there");
		}
		if (start.device() ? !isPort(level, service, block(start.pos()), direction(start.face()), layer) : !cellAt(service, start.pos(), layer)) {
			cancel(player);
			return new Outcome(false, "The start is gone: pick a new one");
		}
		Outcome laid = lay(player, level, service, start, port || cell ? new End(at, face(side), port, "") : null, clicked, layer);
		if (laid.done()) {
			if (port || cell) {
				cancel(player);
			} else {
				STARTS.put(player.getUUID(), new Start(level.dimension(), new End(at, face(side), false, "the cable's end"), layer.energy(), level.getGameTime()));
			}
		}
		return laid;
	}

	private static Outcome lay(ServerPlayer player, ServerLevel level, CableService service, End start, End end, BlockPos clicked, CableLayer layer) {
		List<CablePos> starts = ports(level, service, block(start.pos()), direction(start.face()), start.device(), layer);
		List<CablePos> goals = end == null ? List.of(pos(clicked)) : ports(level, service, clicked, direction(end.face()), end.device(), layer);
		CablePos last = end == null ? null : end.pos();
		if (end != null && !(start.device() && end.device()) && touching(start.pos(), end.pos())) {
			if (!layer.energy()) {
				End cable = start.device() ? end : start;
				CableService.Result linked = service.addLink(cable.pos(), CableFace.between(cable.pos(), (cable == start ? end : start).pos()));
				return new Outcome(linked.done(), linked.done() ? "Connected" : linked.message());
			}
			return join(service, start, end); // two cables, or a cable and a device, side by side: no new cell needed
		}
		CableRouter.Route route = CableRouter.find(starts, goals, p -> cost(player, level, service, p, layer), MAX_CELLS);
		if (route.outcome() != CableRouter.Outcome.FOUND) {
			return new Outcome(false, route.outcome() == CableRouter.Outcome.NO_WAY ? "There is no way for a cable to there"
					: "Too far or too winding for one go: use the tool on a block in between first");
		}
		List<CablePos> cells = route.cells();
		if (!CableSupply.has(player, layer, cells.size())) {
			return new Outcome(false, "This needs " + cells.size() + " " + name(layer) + " cables, you have " + CableSupply.held(player, layer));
		}
		String failure = layer.energy() ? layEnergy(service, cells, start.pos(), last, layer) : null;
		if (!layer.energy()) {
			CableService.Result result = service.route(cells, start.pos(), last);
			failure = result.done() ? null : result.message();
		}
		if (failure != null) {
			return new Outcome(false, failure);
		}
		CableSupply.take(player, layer, cells.size());
		return new Outcome(true, "Laid " + cells.size() + " " + name(layer) + (cells.size() == 1 ? " cable" : " cables")
				+ (end == null ? ". Go on from here, or sneak-use in air to stop" : ", connected"));
	}

	private static String layEnergy(CableService service, List<CablePos> cells, CablePos from, CablePos to, CableLayer layer) {
		EnergyCablePlan plan = service.energyPlan();
		for (int i = 0; i < cells.size(); i++) {
			CablePos previous = i == 0 ? from : cells.get(i - 1);
			CablePos next = i == cells.size() - 1 ? to : cells.get(i + 1);
			plan.set(cells.get(i), layer, CableFace.between(cells.get(i), previous).bit()
					| (next == null ? 0 : CableFace.between(cells.get(i), next).bit()));
		}
		plan.link(from, CableFace.between(from, cells.get(0))); // nothing to do where a device is
		if (to != null) {
			plan.link(to, CableFace.between(to, cells.get(cells.size() - 1)));
		}
		return plan.commit();
	}

	private static Outcome join(CableService service, End start, End end) {
		EnergyCablePlan plan = service.energyPlan();
		plan.link(start.pos(), CableFace.between(start.pos(), end.pos()));
		plan.link(end.pos(), CableFace.between(end.pos(), start.pos()));
		String failure = plan.commit();
		return failure == null ? new Outcome(true, "Connected") : new Outcome(false, failure);
	}

	private static boolean touching(CablePos a, CablePos b) {
		return Math.abs(a.x() - b.x()) + Math.abs(a.y() - b.y()) + Math.abs(a.z() - b.z()) == 1;
	}

	/** Where a cable from an end may begin: beside a device's connecting faces, or beside a cell's free ones. */
	private static List<CablePos> ports(ServerLevel level, CableService service, BlockPos at, Direction side, boolean device, CableLayer layer) {
		if (device) {
			return ports(level, service, at, side, layer);
		}
		List<CablePos> out = new ArrayList<>();
		for (CableFace face : CableFace.values()) {
			out.add(pos(at).offset(face));
		}
		return out;
	}

	private static List<CablePos> ports(ServerLevel level, CableService service, BlockPos at, Direction side, CableLayer layer) {
		List<CablePos> out = new ArrayList<>();
		HostRead host = layer.energy() ? HostRead.NONE : service.world().hostAt(pos(at));
		int port = host.kind() == HostRead.Kind.BOUND ? service.world().wiredInterfaceAt(host.device(), face(side)) : CableWorld.NO_PORT;
		EnergyWorld energy = NexTechRuntime.energy().orElse(null);
		for (Direction d : Direction.values()) {
			boolean connects = layer.energy() ? energy != null && energy.takesCable(level, at, d)
					// a network device: the connection the clicked side belongs to, through any of its sides
					: port >= 0 && service.world().wiredInterfaceAt(host.device(), face(d)) == port;
			if (connects) {
				out.add(pos(at.relative(d)));
			}
		}
		return out;
	}

	private static int cost(ServerPlayer player, ServerLevel level, CableService service, CablePos p, CableLayer layer) {
		BlockPos at = block(p);
		if (level.isOutsideBuildHeight(at) || level.getChunkSource().getChunkNow(p.chunkX(), p.chunkZ()) == null) {
			return CableRouter.BLOCKED;
		}
		BlockState state = level.getBlockState(at);
		if (state.hasBlockEntity() && level.getBlockEntity(at) instanceof DeviceHostBlockEntity || !free(service, p, layer)
				|| !level.mayInteract(player, at)) {
			return CableRouter.BLOCKED;
		}
		return state.isSolidRender() ? CableRouter.HIDDEN : state.isAir() ? CableRouter.OPEN : CableRouter.PARTIAL;
	}

	/** Whether no cable of this kind lies at a position (and the position is known). */
	private static boolean free(CableService service, CablePos p, CableLayer layer) {
		return layer.energy() ? service.world().cellAt(p, CableLayer.ENERGY_COPPER) == CableWorld.NO_CELL
				&& service.world().cellAt(p, CableLayer.ENERGY_REINFORCED) == CableWorld.NO_CELL
				: service.world().cellAt(p) == CableWorld.NO_CELL;
	}

	static boolean cellAt(CableService service, CablePos p, CableLayer layer) {
		return layer.energy() ? service.energyCell(p) != null : service.world().cellAt(p) >= 0;
	}

	private static String kind(CableLayer layer) {
		return layer.energy() ? "energy" : "network";
	}

	/** "copper", "reinforced" or "network". */
	static String name(CableLayer layer) {
		return layer.label().replace("energy ", "");
	}

	/**
	 * Marks the picked start of every player holding the tool.
	 *
	 * @param server the server
	 */
	public static void showStarts(MinecraftServer server) {
		if (STARTS.isEmpty()) {
			return;
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player.getMainHandItem().is(dev.nextech.mod.content.NexTechContent.CABLE_TOOL)
					&& pending(player, CableToolItem.selection(player).layer())) {
				CablePos p = STARTS.get(player.getUUID()).end().pos();
				player.level().sendParticles(player, MARK, true, true, p.x() + 0.5, p.y() + 0.5, p.z() + 0.5, 8, 0.4, 0.4, 0.4, 0);
			}
		}
	}

	private static CablePos pos(BlockPos p) {
		return new CablePos(p.getX(), p.getY(), p.getZ());
	}

	private static BlockPos block(CablePos p) {
		return new BlockPos(p.x(), p.y(), p.z());
	}

	private static CableFace face(Direction d) {
		return CableFace.of(d.ordinal());
	}

	private static Direction direction(CableFace face) {
		return Direction.values()[face.ordinal()];
	}
}
