package dev.nextech.mod.fluid;

import dev.nextech.core.fluid.PipeGrid;
import dev.nextech.core.fluid.PipeGrid.Cell;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.content.fluid.PipeBlock;
import dev.nextech.mod.sync.PipeContentsPayload;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariantAttributes;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The pipes of one level (docs/FLUID_SYSTEM.md §3). Block changes only mark positions; once per tick each marked position is
 * compared with the block that is there now, and the pipe follows it: covered, uncovered, broken, joined to what is around it.
 * Never loads a chunk: beside an unloaded one a pipe simply ends.
 */
public final class LevelFluids {
	private static final Direction[] SIDES = Direction.values();
	/** Positions compared per tick. */
	private static final int BUDGET = 4096;
	/** Ticks between two updates to clients. */
	private static final int TELL_TICKS = 3;
	/** Ticks a pipe waits when nothing beside it takes fluid. */
	private static final int RETRY_TICKS = 10;
	/** A tank fills a pipe beside it up to this, droplets. */
	private static final int TANK_GIVES = PipeGrid.CAPACITY / 2;
	/** A tank takes what a pipe beside it holds above this, droplets. */
	private static final int TANK_TAKES = PipeGrid.CAPACITY * 3 / 4;

	private final ServerLevel level;
	private final Map<net.minecraft.world.level.material.Fluid, Double> frictions = new HashMap<>();
	private final PipeGrid<FluidVariant> grid = new PipeGrid<>(this::friction);
	private final Long2ObjectOpenHashMap<Pipe> pipes = new Long2ObjectOpenHashMap<>();
	private final Long2ObjectOpenHashMap<PipeStorage> storages = new Long2ObjectOpenHashMap<>();
	private final LongLinkedOpenHashSet marked = new LongLinkedOpenHashSet();
	private final LongLinkedOpenHashSet resend = new LongLinkedOpenHashSet();
	private final Set<Pipe> feeding = new LinkedHashSet<>();
	private final List<Pipe> untold = new ArrayList<>();
	private final Set<FluidHost> hosts = new LinkedHashSet<>();
	private final TankBanks tanks = new TankBanks(this);

	LevelFluids(ServerLevel level) {
		this.level = level;
	}

	private double friction(FluidVariant fluid) {
		return frictions.computeIfAbsent(fluid.getFluid(), f -> PipeGrid.MIN_FRICTION * FluidVariantAttributes.getViscosity(fluid, level) / 1000);
	}

	/** @return the tanks of this level */
	public TankBanks tanks() {
		return tanks;
	}

	/**
	 * A pipe, visible or hidden.
	 *
	 * @param pos where
	 * @return the pipe, or {@code null}
	 */
	public @Nullable Pipe pipe(BlockPos pos) {
		return pipes.get(pos.asLong());
	}

	@Nullable Storage<FluidVariant> pipeStorage(BlockPos pos) {
		return storages.get(pos.asLong());
	}

	/**
	 * What takes or gives fluid at a side of a block, without loading its chunk.
	 *
	 * @param pos  the block
	 * @param side its side
	 * @return the storage, or {@code null}
	 */
	public @Nullable Storage<FluidVariant> storage(BlockPos pos, Direction side) {
		return loaded(pos) == null ? null : FluidStorage.SIDED.find(level, pos, side);
	}

	/**
	 * The chunk of a position, if it is there.
	 *
	 * @param pos where
	 * @return the chunk, or {@code null}; never loads it
	 */
	public @Nullable LevelChunk loaded(BlockPos pos) {
		return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
	}

	ServerLevel level() {
		return level;
	}

	void host(FluidHost host) {
		hosts.add(host);
	}

	// ------------------------------------------------------------------ what changed

	/** A block changed (from inside vanilla's setBlock: nothing but notes here). */
	void changed(BlockPos pos, BlockState now) {
		if (now.getBlock() instanceof PipeBlock || !pipes.isEmpty()) {
			if (now.getBlock() instanceof PipeBlock || pipes.containsKey(pos.asLong())) {
				marked.add(pos.asLong());
			}
			markAround(pos);
		}
	}

	private void markAround(BlockPos pos) {
		for (Direction side : SIDES) {
			long beside = BlockPos.offset(pos.asLong(), side);
			if (pipes.containsKey(beside)) {
				marked.add(beside);
			}
		}
	}

	void chunkLoaded(LevelChunk chunk) {
		PipeChunk here = chunk.getAttached(PipeChunk.TYPE);
		if (here != null) {
			if (!here.writable()) {
				NexTechLog.MAIN.error("Chunk {} in {} has pipes saved by a newer NexTech; they are kept but do not work", chunk.getPos(), level.dimension().location());
			}
			for (Pipe pipe : here.pipes(chunk.getPos())) {
				if (!pipes.containsKey(pipe.pos().asLong())) {
					enter(pipe);
				}
			}
		}
		markBeside(chunk.getPos());
	}

	void chunkUnloaded(LevelChunk chunk) {
		PipeChunk here = chunk.getAttached(PipeChunk.TYPE);
		if (here != null) {
			for (Pipe pipe : here.pipes(chunk.getPos())) {
				if (pipes.get(pipe.pos().asLong()) == pipe) {
					leave(pipe);
				}
			}
		}
		resend.remove(chunk.getPos().toLong());
		markBeside(chunk.getPos());
	}

	/** The pipes along the edges of the four chunks around one: what they lead to there came or went. */
	private void markBeside(ChunkPos at) {
		for (Direction side : Direction.Plane.HORIZONTAL) {
			LevelChunk next = level.getChunkSource().getChunkNow(at.x + side.getStepX(), at.z + side.getStepZ());
			PipeChunk there = next == null ? null : next.getAttached(PipeChunk.TYPE);
			if (there != null) {
				for (Pipe pipe : there.pipes(next.getPos())) {
					BlockPos beside = pipe.pos().relative(side.getOpposite());
					if (beside.getX() >> 4 == at.x && beside.getZ() >> 4 == at.z) {
						marked.add(pipe.pos().asLong());
					}
				}
			}
		}
	}

	private void enter(Pipe pipe) {
		long key = pipe.pos().asLong();
		pipes.put(key, pipe);
		storages.put(key, new PipeStorage(grid, pipe));
		grid.add(pipe.cell);
		pipe.toldFluid = pipe.fluid();
		pipe.toldLevel = pipe.level();
		marked.add(key);
	}

	private void leave(Pipe pipe) {
		long key = pipe.pos().asLong();
		pipes.remove(key);
		storages.remove(key);
		grid.remove(key);
		feeding.remove(pipe);
		pipe.untold = false;
	}

	// ------------------------------------------------------------------ a tick

	/** Brings pipes and tanks in line with the blocks. */
	void tickTopology() {
		int left = BUDGET;
		LongLinkedOpenHashSet later = new LongLinkedOpenHashSet();
		while (!marked.isEmpty() && left-- > 0) {
			BlockPos pos = BlockPos.of(marked.removeFirstLong());
			LevelChunk chunk = loaded(pos);
			if (chunk != null && compare(chunk, pos)) {
				later.add(pos.asLong());
			}
		}
		marked.addAll(later);
		for (long key : resend) {
			LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
			PipeChunk here = chunk == null ? null : chunk.getAttached(PipeChunk.TYPE);
			if (here != null) {
				chunk.setAttached(PipeChunk.TYPE, here.isEmpty() ? null : here.again());
			}
		}
		resend.clear();
		tanks.tick();
	}

	/** Whether a pipe is seen where this block is: nothing solid covers it. */
	private static boolean open(BlockState state) {
		return state.isAir() || state.getBlock() instanceof LiquidBlock || state.canBeReplaced();
	}

	/**
	 * Makes the pipe at a position what the block there says.
	 *
	 * @return whether to look again next tick
	 */
	private boolean compare(LevelChunk chunk, BlockPos pos) {
		BlockState state = chunk.getBlockState(pos);
		Pipe pipe = pipes.get(pos.asLong());
		boolean block = state.getBlock() instanceof PipeBlock;
		boolean metal = state.getBlock() instanceof PipeBlock kind && kind.metal();
		if (pipe == null) {
			if (!block) {
				return false;
			}
			pipe = create(chunk, pos);
			if (pipe == null) {
				return false;
			}
			pipe.metal = metal;
		} else if (block) {
			if (pipe.hidden || pipe.metal != metal) {
				pipe.hidden = false;
				pipe.metal = metal;
				resend.add(chunk.getPos().toLong());
			}
		} else if (pipe.hidden) {
			if (open(state)) { // what covered it is gone
				boolean water = state.getFluidState().isSourceOfType(Fluids.WATER);
				level.setBlock(pos, PipeBlock.of(pipe.metal).defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, water), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
				return true;
			}
		} else if (open(state) || !PipeBlock.covers(state)) {
			remove(chunk, pipe);
			return false;
		} else {
			pipe.hidden = true;
			resend.add(chunk.getPos().toLong());
		}
		join(pipe, state);
		return false;
	}

	private @Nullable Pipe create(LevelChunk chunk, BlockPos pos) {
		PipeChunk here = chunk.getAttached(PipeChunk.TYPE);
		if (here == null) {
			here = new PipeChunk();
			chunk.setAttached(PipeChunk.TYPE, here);
		}
		if (!here.writable()) {
			return null;
		}
		Pipe pipe = new Pipe(Pipe.local(pos), false);
		pipe.place(chunk.getPos());
		here.put(pipe);
		enter(pipe);
		marked.remove(pos.asLong());
		markAround(pos);
		resend.add(chunk.getPos().toLong());
		return pipe;
	}

	private void remove(LevelChunk chunk, Pipe pipe) {
		leave(pipe);
		PipeChunk here = chunk.getAttached(PipeChunk.TYPE);
		if (here != null) {
			here.remove(pipe);
		}
		markAround(pipe.pos());
		resend.add(chunk.getPos().toLong());
	}

	/**
	 * Takes a hidden pipe out of the block it is in. Its fluid is lost, as when a visible pipe is broken.
	 *
	 * @param pos where
	 * @return whether there was one
	 */
	public boolean takeHidden(BlockPos pos) {
		Pipe pipe = pipe(pos);
		LevelChunk chunk = loaded(pos);
		if (pipe == null || !pipe.hidden || chunk == null) {
			return false;
		}
		remove(chunk, pipe);
		return true;
	}

	/** Joins a pipe to the pipes and machines around it, and shows it. */
	private void join(Pipe pipe, BlockState state) {
		int ends = 0;
		BlockState shown = state;
		for (Direction side : SIDES) {
			BlockPos beside = pipe.pos().relative(side);
			Pipe other = pipes.get(beside.asLong());
			grid.join(pipe.cell, side.ordinal(), other == null ? null : other.cell);
			Storage<FluidVariant> device = other != null ? null : storage(beside, side.getOpposite());
			if (device != null && device.supportsInsertion()) {
				ends |= 1 << side.ordinal();
			}
			if (!pipe.hidden) {
				shown = shown.setValue(PipeBlock.SIDES.get(side), other != null || device != null);
			}
		}
		pipe.ends = ends;
		pipe.nextPush = 0;
		if (ends == 0) {
			feeding.remove(pipe);
		} else {
			feeding.add(pipe);
		}
		if (shown != state) {
			level.setBlock(pipe.pos(), shown, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
		}
	}

	/** Moves fluid. */
	void tick() {
		long now = level.getGameTime();
		for (FluidHost host : List.copyOf(hosts)) {
			if (((BlockEntity) host).isRemoved()) {
				hosts.remove(host);
			} else {
				host.tickFluid();
			}
		}
		for (Pipe pipe : feeding) {
			if (now >= pipe.nextPush) {
				feed(pipe, now);
			}
		}
		tanks.feed(now);
		grid.tick();
		Set<LevelChunk> unsaved = new LinkedHashSet<>();
		long last = 0;
		boolean any = false;
		for (Cell<FluidVariant> cell : grid.takeChanged()) {
			Pipe pipe = pipes.get(cell.pos());
			if (pipe != null) {
				if (pipe.amount() > 0) {
					pipe.unknown = null;
					pipe.unknownAmount = 0;
				}
				if (!pipe.untold) {
					pipe.untold = true;
					untold.add(pipe);
				}
				long at = ChunkPos.asLong(pipe.pos());
				if (at != last || !any) { // neighbours mostly follow each other
					any = true;
					last = at;
					LevelChunk chunk = loaded(pipe.pos());
					if (chunk != null) {
						unsaved.add(chunk);
					}
				}
			}
		}
		unsaved.forEach(LevelChunk::markUnsaved);
		if (now % TELL_TICKS == 0) {
			tell();
			tanks.tell();
		}
	}

	/**
	 * Gives a pipe's fluid to the machines beside it, as evenly as they take it. A tank is a buffer: it fills the pipe up to
	 * half, and takes only what is in it above three quarters. So a line that a pump fills fills the tank, a line that a
	 * machine empties empties it, and in between nothing goes to and fro.
	 */
	private void feed(Pipe pipe, long now) {
		int ends = Integer.bitCount(pipe.ends);
		long left = Math.min(pipe.amount(), PipeGrid.MAX_FLOW);
		boolean any = false;
		if (pipe.beside == null) {
			pipe.beside = new Beside(this, pipe.pos());
		}
		PipeStorage own = storages.get(pipe.pos().asLong());
		for (Direction side : SIDES) {
			if ((pipe.ends & 1 << side.ordinal()) == 0) {
				continue;
			}
			Storage<FluidVariant> device = pipe.beside.storage(side);
			long share = Math.ceilDiv(left, ends--);
			long moved = 0;
			if (device instanceof TankBanks.Bank bank) {
				if (pipe.amount() < TANK_GIVES) {
					any |= FluidWorld.move(bank, own, bank.variant, Math.min(TANK_GIVES - pipe.amount(), PipeGrid.MAX_FLOW)) > 0;
				} else {
					moved = FluidWorld.move(own, bank, pipe.fluid(), Math.min(share, pipe.amount() - TANK_TAKES));
				}
			} else if (device != null && pipe.amount() > 0) {
				moved = FluidWorld.move(own, device, pipe.fluid(), share);
			}
			left -= moved;
			any |= moved > 0;
		}
		if (!any) {
			pipe.nextPush = now + RETRY_TICKS;
		}
	}

	private void tell() {
		Map<ChunkPos, List<Pipe>> news = new LinkedHashMap<>();
		for (Pipe pipe : untold) {
			if (!pipe.untold) {
				continue;
			}
			pipe.untold = false;
			if (pipe.level() != pipe.toldLevel || !pipe.fluid().equals(pipe.toldFluid)) {
				pipe.toldLevel = pipe.level();
				pipe.toldFluid = pipe.fluid();
				news.computeIfAbsent(new ChunkPos(pipe.pos()), c -> new ArrayList<>()).add(pipe);
			}
		}
		untold.clear();
		news.forEach((at, changed) -> {
			Collection<ServerPlayer> players = PlayerLookup.tracking(level, at);
			if (!players.isEmpty()) {
				PipeContentsPayload payload = PipeContentsPayload.of(at, changed);
				players.forEach(p -> ServerPlayNetworking.send(p, payload));
			}
		});
	}

	/** @return how many pipes there are, and how many have moving fluid (tests, diagnostics) */
	public int[] counts() {
		return new int[] {grid.size(), grid.busy()};
	}
}
