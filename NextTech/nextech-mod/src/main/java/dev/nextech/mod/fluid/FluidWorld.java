package dev.nextech.mod.fluid;

import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Pipes and tanks of the running server, by level (docs/FLUID_SYSTEM.md). Everything runs on the server thread. Reached
 * through {@link dev.nextech.mod.NexTechRuntime#fluids()}.
 */
public final class FluidWorld {
	private final Map<ServerLevel, LevelFluids> levels = new IdentityHashMap<>();

	/**
	 * The fluids of a level.
	 *
	 * @param level the level
	 * @return its pipes and tanks
	 */
	public LevelFluids of(ServerLevel level) {
		return levels.computeIfAbsent(level, LevelFluids::new);
	}

	/**
	 * A block changed. Called for every change on the server, so it must stay cheap.
	 *
	 * @param level the level
	 * @param pos   where
	 * @param now   the new block
	 */
	public void blockChanged(ServerLevel level, BlockPos pos, BlockState now) {
		LevelFluids here = levels.get(level);
		if (here != null) {
			here.changed(pos, now);
		} else if (now.getBlock() instanceof dev.nextech.mod.content.fluid.PipeBlock) {
			of(level).changed(pos, now);
		}
	}

	/**
	 * A chunk can be used now.
	 *
	 * @param level the level
	 * @param chunk the chunk
	 */
	public void chunkLoaded(ServerLevel level, LevelChunk chunk) {
		of(level).chunkLoaded(chunk);
	}

	/**
	 * A chunk cannot be used any more.
	 *
	 * @param level the level
	 * @param chunk the chunk
	 */
	public void chunkUnloaded(ServerLevel level, LevelChunk chunk) {
		of(level).chunkUnloaded(chunk);
	}

	/**
	 * Registers a block entity that moves fluid by itself.
	 *
	 * @param host the block entity, in a server level
	 */
	public void host(FluidHost host) {
		if (host instanceof BlockEntity be && be.getLevel() instanceof ServerLevel level) {
			of(level).host(host);
		}
	}

	/** Pipes and tanks follow the blocks (TOPOLOGY phase). */
	public void tickTopology() {
		levels.values().forEach(LevelFluids::tickTopology);
	}

	/** Fluid moves (POWER phase, after the energy). */
	public void tick() {
		levels.values().forEach(LevelFluids::tick);
	}

	/**
	 * Moves fluid between two storages, all in one step.
	 *
	 * @param from  where from
	 * @param to    where to
	 * @param fluid the fluid
	 * @param most  droplets
	 * @return droplets moved
	 */
	public static long move(Storage<FluidVariant> from, Storage<FluidVariant> to, FluidVariant fluid, long most) {
		if (fluid.isBlank() || most <= 0) {
			return 0;
		}
		long there;
		try (Transaction test = Transaction.openOuter()) {
			there = from.extract(fluid, most, test);
		}
		if (there <= 0) {
			return 0;
		}
		try (Transaction transaction = Transaction.openOuter()) {
			long taken = to.insert(fluid, there, transaction);
			if (taken > 0 && from.extract(fluid, taken, transaction) == taken) {
				transaction.commit();
				return taken;
			}
		}
		return 0;
	}

	/** Makes pipes, also hidden ones, a fluid storage for every mod. */
	public static void registerStorage() {
		FluidStorage.SIDED.registerFallback((level, pos, state, entity, side) -> level instanceof ServerLevel server
				? dev.nextech.mod.NexTechRuntime.fluids().map(f -> f.levels.get(server)).map(f -> f.pipeStorage(pos)).orElse(null) : null);
	}
}
