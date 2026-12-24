package dev.malady.device;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** All that hangs together by ducts, as far as it is loaded; in the same order from wherever one looks. */
record DuctNetwork(List<CentralAir> units, List<AirVentEntity> vents, List<ClimateDevice> coolers) {
	/** Longer ducts carry nothing. */
	static final int MOST_DUCTS = 1024;

	static DuctNetwork around(Level level, BlockPos start) {
		List<CentralAir> units = new ArrayList<>();
		List<AirVentEntity> vents = new ArrayList<>();
		List<ClimateDevice> coolers = new ArrayList<>();
		Set<BlockPos> seen = new HashSet<>(Set.of(start));
		ArrayDeque<BlockPos> next = new ArrayDeque<>(seen);
		int ducts = 0;
		while (!next.isEmpty()) {
			BlockPos pos = next.poll();
			if (level.getBlockEntity(pos) instanceof CentralAir unit) {
				units.add(unit);
			} else if (level.getBlockEntity(pos) instanceof AirVentEntity vent) {
				vents.add(vent);
				continue;
			} else if (level.getBlockEntity(pos) instanceof ClimateDevice cooler) {
				coolers.add(cooler);
			} else if (++ducts > MOST_DUCTS) {
				break;
			}
			for (Direction side : Direction.values()) {
				BlockPos beside = pos.relative(side);
				if (!seen.contains(beside) && level.isLoaded(beside) && AirDuct.opens(level, pos, side) && AirDuct.opens(level, beside, side.getOpposite())) {
					seen.add(beside);
					next.add(beside);
				}
			}
		}
		units.sort(Comparator.comparing(unit -> unit.getBlockPos()));
		vents.sort(Comparator.comparing(vent -> vent.getBlockPos()));
		coolers.sort(Comparator.comparing(cooler -> cooler.getBlockPos()));
		return new DuctNetwork(units, vents, coolers);
	}
}
