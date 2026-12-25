package dev.nextech.mod.content.energy;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.energy.EnergyProducer;

import java.util.List;

/**
 * A twin or quad generator at work: its cells share one grid node, whose producer this is, and one fuel
 * store, spread evenly over them. Every cell stays a device that keeps its share of the fuel, so nothing
 * is lost or doubled when the generator is split. In memory only: made and dropped by
 * {@link dev.nextech.mod.energy.EnergyWorld}, from the cells' block states.
 *
 * <p>The oldest cell leads: it is the one the laptop lists, and its name and settings are the generator's.
 */
public final class GeneratorGroup implements EnergyProducer {
	private final List<GeneratorBlockEntity> cells;
	private final GeneratorBlockEntity lead;
	private final DeviceId leadId;

	/**
	 * @param cells  the bound cells, in the order of {@link GeneratorPart#whole()}
	 * @param lead   the leading cell
	 * @param leadId its device
	 */
	public GeneratorGroup(List<GeneratorBlockEntity> cells, GeneratorBlockEntity lead, DeviceId leadId) {
		this.cells = List.copyOf(cells);
		this.lead = lead;
		this.leadId = leadId;
	}

	/** @return the cells */
	public List<GeneratorBlockEntity> cells() {
		return cells;
	}

	/** @return the leading cell */
	public GeneratorBlockEntity lead() {
		return lead;
	}

	/** @return the leading cell's device */
	public DeviceId leadId() {
		return leadId;
	}

	/** @return how many cells it has: 2 or 4 */
	public int size() {
		return cells.size();
	}

	/** @return the fuel of all cells, FE */
	long fuel() {
		long total = 0;
		for (GeneratorBlockEntity cell : cells) {
			total += cell.ownFuel();
		}
		return total;
	}

	/** Spreads this much fuel evenly over the cells. */
	void setFuel(long total) {
		long each = total / cells.size();
		long rest = total % cells.size();
		for (int i = 0; i < cells.size(); i++) {
			cells.get(i).setOwnFuel(each + (i < rest ? 1 : 0));
		}
	}

	/** Stores every cell's state. */
	void save() {
		cells.forEach(GeneratorBlockEntity::save);
	}

	@Override
	public long maxProduction() {
		return GeneratorBlockEntity.output(cells.size());
	}

	@Override
	public long offer() {
		return lead.isEnabled() && lead.started() ? Math.min(maxProduction(), fuel()) : 0;
	}

	@Override
	public void onProduced(long accepted) {
		if (accepted > 0) {
			setFuel(Math.max(0, fuel() - accepted));
		}
		lead.produced(fuel());
	}
}
