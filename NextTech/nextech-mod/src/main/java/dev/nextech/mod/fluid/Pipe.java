package dev.nextech.mod.fluid;

import dev.nextech.core.fluid.PipeGrid;
import dev.nextech.core.fluid.PipeGrid.Cell;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.Nullable;

/** One pipe: a block of its own, or hidden inside another block. It lives in its chunk's {@link PipeChunk}. */
public final class Pipe {
	/** Where in its chunk: x (4 bits), z (4), y + 2048 (12). */
	final int local;
	/** Whether another block is in its place. */
	boolean hidden;
	/** Whether it is a metal pipe, not a glass one. */
	boolean metal;
	/** Its content. */
	Cell<FluidVariant> cell;
	/** A saved fluid this game does not know (its mod is not installed), kept until something else flows in; and its amount. */
	@Nullable CompoundTag unknown;
	int unknownAmount;

	private @Nullable BlockPos pos;

	// server
	/** The sides that take fluid out of the pipe, one bit each. */
	int ends;
	/** The next tick it tries them, after none took anything. */
	long nextPush;
	/** What is around it. */
	@Nullable Beside beside;
	/** What clients were told. */
	FluidVariant toldFluid = FluidVariant.blank();
	int toldLevel;
	/** Its content changed since clients were last told; it is in the list of those once, or more often if it left and came back. */
	boolean untold;

	/** Client only: the level drawn, 0 to 1, which follows the real one. */
	public float shown = -1;

	Pipe(int local, boolean hidden) {
		this.local = local;
		this.hidden = hidden;
		this.cell = new Cell<>(local);
	}

	static int local(BlockPos pos) {
		return pos.getX() & 15 | (pos.getZ() & 15) << 4 | (pos.getY() + 2048 & 0xFFF) << 8;
	}

	static BlockPos at(ChunkPos chunk, int local) {
		return new BlockPos(chunk.getMinBlockX() + (local & 15), (local >> 8 & 0xFFF) - 2048, chunk.getMinBlockZ() + (local >> 4 & 15));
	}

	/** Tells it where its chunk is (saved and sent pipes only know their place in it). */
	void place(ChunkPos chunk) {
		if (pos == null) {
			pos = at(chunk, local);
			Cell<FluidVariant> placed = new Cell<>(pos.asLong());
			placed.put(cell.fluid(), cell.amount());
			cell = placed;
		}
	}

	/** @return its position */
	public BlockPos pos() {
		if (pos == null) {
			throw new IllegalStateException("not placed");
		}
		return pos;
	}

	/** @return whether another block is in its place */
	public boolean hidden() {
		return hidden;
	}

	/** @return whether it is a metal pipe, not a glass one */
	public boolean metal() {
		return metal;
	}

	/** @return its fluid, blank while empty */
	public FluidVariant fluid() {
		return cell.fluid() == null ? FluidVariant.blank() : cell.fluid();
	}

	/** @return droplets in it */
	public int amount() {
		return cell.amount();
	}

	/** @return how full clients see it, 0 to {@link PipeChunk#LEVELS}; 0 only when empty */
	int level() {
		return cell.amount() == 0 ? 0 : Math.max(1, (int) ((long) cell.amount() * PipeChunk.LEVELS / PipeGrid.CAPACITY));
	}
}
