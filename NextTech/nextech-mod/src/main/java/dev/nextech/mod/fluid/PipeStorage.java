package dev.nextech.mod.fluid;

import dev.nextech.core.fluid.PipeGrid;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.StoragePreconditions;
import net.fabricmc.fabric.api.transfer.v1.storage.base.ResourceAmount;
import net.fabricmc.fabric.api.transfer.v1.storage.base.SingleSlotStorage;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import net.fabricmc.fabric.api.transfer.v1.transaction.base.SnapshotParticipant;

/** A pipe as every mod sees it (Fabric's transfer API): put in what fits, take out what is there. */
final class PipeStorage extends SnapshotParticipant<ResourceAmount<FluidVariant>> implements SingleSlotStorage<FluidVariant> {
	private final PipeGrid<FluidVariant> grid;
	private final Pipe pipe;

	PipeStorage(PipeGrid<FluidVariant> grid, Pipe pipe) {
		this.grid = grid;
		this.pipe = pipe;
	}

	@Override
	public long insert(FluidVariant fluid, long max, TransactionContext transaction) {
		StoragePreconditions.notBlankNotNegative(fluid, max);
		// a rest of another fluid is washed out, as between pipes
		int kept = fluid.equals(pipe.fluid()) ? pipe.amount() : 0;
		if (kept == 0 && pipe.amount() > PipeGrid.TRACE) {
			return 0;
		}
		int in = (int) Math.min(max, PipeGrid.CAPACITY - kept);
		if (in <= 0) {
			return 0;
		}
		updateSnapshots(transaction);
		grid.set(pipe.cell, fluid, kept + in);
		return in;
	}

	@Override
	public long extract(FluidVariant fluid, long max, TransactionContext transaction) {
		StoragePreconditions.notBlankNotNegative(fluid, max);
		int out = fluid.equals(pipe.fluid()) ? (int) Math.min(max, pipe.amount()) : 0;
		if (out > 0) {
			updateSnapshots(transaction);
			grid.set(pipe.cell, fluid, pipe.amount() - out);
		}
		return out;
	}

	@Override
	public boolean isResourceBlank() {
		return pipe.amount() == 0;
	}

	@Override
	public FluidVariant getResource() {
		return pipe.fluid();
	}

	@Override
	public long getAmount() {
		return pipe.amount();
	}

	@Override
	public long getCapacity() {
		return PipeGrid.CAPACITY;
	}

	@Override
	protected ResourceAmount<FluidVariant> createSnapshot() {
		return new ResourceAmount<>(pipe.fluid(), pipe.amount());
	}

	@Override
	protected void readSnapshot(ResourceAmount<FluidVariant> before) {
		grid.set(pipe.cell, before.resource().isBlank() ? null : before.resource(), (int) before.amount());
	}
}
