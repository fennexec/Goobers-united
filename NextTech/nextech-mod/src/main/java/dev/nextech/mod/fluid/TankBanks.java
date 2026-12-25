package dev.nextech.mod.fluid;

import dev.nextech.core.fluid.PipeGrid;
import dev.nextech.mod.content.fluid.TankBlockEntity;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.fluid.base.SingleFluidStorage;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Tanks that touch are one tank (docs/FLUID_SYSTEM.md §5): up to {@link #MOST}, all with the same fluid or empty. A larger
 * group, or one where an empty tank would join two fluids, works singly. Every tank keeps its own part of the fluid, lowest
 * layer first, so breaking or unloading one never touches what is in the others.
 */
public final class TankBanks {
	/** Most tanks in one bank. */
	public static final int MOST = 64;
	/** What one tank holds, droplets: 16 buckets. */
	public static final long CAPACITY = 16_000 * FluidData.MB;

	/** Ticks between two looks at what touches a tank. */
	private static final int FEED_TICKS = 10;

	/** The storage of a bank. */
	public final class Bank extends SingleFluidStorage {
		private final List<TankBlockEntity> tanks;

		private Bank(List<TankBlockEntity> tanks) {
			this.tanks = tanks;
			for (TankBlockEntity tank : tanks) {
				if (tank.amount() > 0) {
					variant = tank.fluid();
					amount += tank.amount();
				}
			}
		}

		/** @return its tanks, lowest first */
		public List<TankBlockEntity> tanks() {
			return tanks;
		}

		@Override
		protected long getCapacity(FluidVariant fluid) {
			return CAPACITY * tanks.size();
		}

		/** Whether its tanks still form this bank. Someone may have kept it from before; its amount would be wrong. */
		private boolean current() {
			return tanks.getFirst().bank() == this;
		}

		@Override
		protected boolean canInsert(FluidVariant fluid) {
			return current();
		}

		@Override
		protected boolean canExtract(FluidVariant fluid) {
			return current();
		}

		@Override
		protected void onFinalCommit() {
			boolean was = tanks.getFirst().amount() == 0; // the lowest tank is the last to be empty
			spread();
			if (was != (amount == 0)) {
				forget(this); // an empty tank joins others than a full one
			}
		}

		/** Gives every tank its part: the lowest layer fills first, evenly. */
		private void spread() {
			long left = amount;
			for (int from = 0; from < tanks.size(); ) {
				int to = from;
				while (to < tanks.size() && tanks.get(to).getBlockPos().getY() == tanks.get(from).getBlockPos().getY()) {
					to++;
				}
				long layer = Math.min(left, CAPACITY * (to - from));
				left -= layer;
				for (int i = from; i < to; i++) {
					long part = Math.ceilDiv(layer, to - i);
					layer -= part;
					tanks.get(i).hold(part == 0 ? FluidVariant.blank() : variant, part);
				}
				from = to;
			}
		}
	}

	private final LevelFluids fluids;
	private final Long2ObjectOpenHashMap<TankBlockEntity> tanks = new Long2ObjectOpenHashMap<>();
	private final Set<TankBlockEntity> fresh = new LinkedHashSet<>();
	private final Set<TankBlockEntity> untold = new LinkedHashSet<>();

	TankBanks(LevelFluids fluids) {
		this.fluids = fluids;
	}

	/**
	 * A tank was placed or loaded.
	 *
	 * @param tank the tank
	 */
	public void add(TankBlockEntity tank) {
		tanks.put(tank.getBlockPos().asLong(), tank);
		forgetAround(tank);
		fresh.add(tank);
		untold.add(tank);
	}

	/**
	 * A tank was removed or unloaded.
	 *
	 * @param tank the tank
	 */
	public void remove(TankBlockEntity tank) {
		if (tanks.get(tank.getBlockPos().asLong()) == tank) {
			tanks.remove(tank.getBlockPos().asLong());
			forgetAround(tank);
			fresh.remove(tank);
			untold.remove(tank);
		}
	}

	/**
	 * A tank holds something else now, for clients and comparators.
	 *
	 * @param tank the tank
	 */
	public void changed(TankBlockEntity tank) {
		untold.add(tank);
	}

	private void forgetAround(TankBlockEntity tank) {
		if (tank.bank() != null) {
			forget(tank.bank());
		}
		for (Direction side : Direction.values()) {
			TankBlockEntity beside = tanks.get(BlockPos.offset(tank.getBlockPos().asLong(), side));
			if (beside != null && beside.bank() != null) {
				forget(beside.bank());
			}
		}
	}

	/** Lets a bank and those beside it be put together anew when next asked for. */
	private void forget(Bank bank) {
		for (TankBlockEntity tank : bank.tanks) {
			for (Direction side : Direction.values()) {
				TankBlockEntity beside = tanks.get(BlockPos.offset(tank.getBlockPos().asLong(), side));
				if (beside != null && beside.bank() != null && beside.bank() != bank) {
					for (TankBlockEntity other : beside.bank().tanks) {
						fresh.add(other);
						if (other != beside) {
							other.bank(null);
						}
					}
					beside.bank(null);
				}
			}
			tank.bank(null);
			if (tanks.get(tank.getBlockPos().asLong()) == tank) {
				fresh.add(tank);
			}
		}
	}

	/**
	 * The bank a tank is part of; itself alone if it touches no other.
	 *
	 * @param tank a loaded tank
	 * @return its bank
	 */
	public Bank of(TankBlockEntity tank) {
		if (tank.bank() != null) {
			return tank.bank();
		}
		Set<TankBlockEntity> group = new LinkedHashSet<>();
		ArrayDeque<TankBlockEntity> next = new ArrayDeque<>();
		group.add(tank);
		next.add(tank);
		FluidVariant fluid = tank.fluid();
		boolean single = false;
		while (!next.isEmpty() && !single) {
			TankBlockEntity at = next.poll();
			for (Direction side : Direction.values()) {
				TankBlockEntity beside = tanks.get(BlockPos.offset(at.getBlockPos().asLong(), side));
				if (beside == null || beside.isRemoved() || at.amount() > 0 && beside.amount() > 0 && !at.fluid().equals(beside.fluid()) || !group.add(beside)) {
					continue;
				}
				next.add(beside);
				if (beside.amount() > 0) {
					single |= !fluid.isBlank() && !fluid.equals(beside.fluid());
					fluid = beside.fluid();
				}
				single |= group.size() > MOST;
			}
		}
		List<TankBlockEntity> members = new ArrayList<>(single ? List.of(tank) : group);
		members.sort(Comparator.comparingInt((TankBlockEntity t) -> t.getBlockPos().getY()).thenComparing(TankBlockEntity::getBlockPos));
		for (TankBlockEntity member : members) {
			if (member.bank() != null && member.bank() != tank.bank()) {
				for (TankBlockEntity other : member.bank().tanks) {
					other.bank(null);
				}
			}
		}
		Bank bank = new Bank(members);
		members.forEach(t -> t.bank(bank));
		bank.spread();
		return bank;
	}

	/**
	 * The tank at a position.
	 *
	 * @param pos where
	 * @return the tank, or {@code null}
	 */
	public @Nullable TankBlockEntity at(BlockPos pos) {
		return tanks.get(pos.asLong());
	}

	void tick() {
		if (!fresh.isEmpty()) {
			List<TankBlockEntity> now = List.copyOf(fresh);
			fresh.clear();
			for (TankBlockEntity tank : now) {
				if (!tank.isRemoved()) {
					of(tank); // levels out at once, not only when someone uses it
				}
			}
		}
	}

	/** Tanks give to what touches them and only takes, such as a machine's input. Not to other tanks: those would give it back. */
	void feed(long now) {
		for (TankBlockEntity tank : List.copyOf(tanks.values())) {
			if (tank.amount() == 0 || Math.floorMod(now + tank.getBlockPos().asLong(), FEED_TICKS) != 0) {
				continue;
			}
			for (Direction side : Direction.values()) {
				BlockPos beside = tank.getBlockPos().relative(side);
				if (tanks.containsKey(beside.asLong()) || fluids.pipe(beside) != null) {
					continue; // pipes see to themselves
				}
				Storage<FluidVariant> device = fluids.storage(beside, side.getOpposite());
				if (device != null && device.supportsInsertion() && !device.supportsExtraction()) {
					Bank bank = of(tank);
					FluidWorld.move(bank, device, bank.variant, FEED_TICKS * PipeGrid.MAX_FLOW);
				}
			}
		}
	}

	void tell() {
		if (!untold.isEmpty()) {
			List<TankBlockEntity> now = List.copyOf(untold);
			untold.clear();
			now.stream().filter(t -> !t.isRemoved()).forEach(TankBlockEntity::tell);
		}
	}
}
