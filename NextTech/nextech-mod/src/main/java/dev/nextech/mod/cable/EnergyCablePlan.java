package dev.nextech.mod.cable;

import dev.nextech.core.network.cable.CableCell;
import dev.nextech.core.network.cable.CableFace;
import dev.nextech.core.network.cable.CableLayer;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A set of changes to one dimension's hidden energy cables (docs/POWER_SYSTEM.md §13.9), planned on top
 * of each other and then written together: all or none. Two cells connect when both link to the shared
 * face, a cell and a device when the cell links to it. Server thread only.
 */
public final class EnergyCablePlan {
	private final CableService service;
	/** New cells by position; {@code null} for a removed one. */
	private final Map<CablePos, CableService.EnergyCell> changes = new LinkedHashMap<>();

	EnergyCablePlan(CableService service) {
		this.service = service;
	}

	/**
	 * The energy cell at a position once this plan is written.
	 *
	 * @param pos the position
	 * @return the cell, or {@code null}
	 */
	public CableService.EnergyCell at(CablePos pos) {
		return changes.containsKey(pos) ? changes.get(pos) : service.energyCell(pos);
	}

	/**
	 * Sets a cell with exactly these links; its neighbours are not changed.
	 *
	 * @param pos   the position
	 * @param layer the tier
	 * @param mask  the link mask
	 */
	public void set(CablePos pos, CableLayer layer, int mask) {
		changes.put(pos, new CableService.EnergyCell(layer, mask));
	}

	/**
	 * Adds a link to an existing or planned cell; nothing happens where there is none.
	 *
	 * @param pos  the cell
	 * @param face the face
	 */
	public void link(CablePos pos, CableFace face) {
		CableService.EnergyCell cell = at(pos);
		if (cell != null && !CableCell.has(cell.mask(), face)) {
			set(pos, cell.layer(), cell.mask() | face.bit());
		}
	}

	/**
	 * Sets a cell linked to every energy cable and energy device it touches.
	 *
	 * @param pos   the position
	 * @param layer the tier
	 * @param links links it gets in any case
	 * @return its mask
	 */
	public int join(CablePos pos, CableLayer layer, int links) {
		int mask = links;
		for (CableFace face : CableFace.values()) {
			CablePos next = pos.offset(face);
			if (at(next) != null) {
				link(next, face.opposite());
				mask |= face.bit();
			} else if (NexTechRuntime.energy().filter(e -> e.takesCable(service.world().level(), new BlockPos(next.x(), next.y(), next.z()),
					Direction.values()[face.opposite().ordinal()])).isPresent()) {
				mask |= face.bit();
			}
		}
		set(pos, layer, mask);
		return mask;
	}

	/**
	 * Removes a cell and its neighbours' links to it.
	 *
	 * @param pos the cell
	 */
	public void remove(CablePos pos) {
		take(pos);
		for (CableFace face : CableFace.values()) {
			CablePos next = pos.offset(face);
			CableService.EnergyCell cell = at(next);
			if (cell != null && CableCell.has(cell.mask(), face.opposite())) {
				set(next, cell.layer(), cell.mask() & ~face.opposite().bit());
			}
		}
	}

	/**
	 * Removes a cell but leaves its neighbours' links: whatever stands there next is connected to them.
	 *
	 * @param pos the cell
	 */
	public void take(CablePos pos) {
		changes.put(pos, null);
	}

	/**
	 * Writes the plan.
	 *
	 * @return {@code null}, or why nothing was written
	 */
	public String commit() {
		return changes.isEmpty() ? null : service.writeEnergy(changes);
	}
}
