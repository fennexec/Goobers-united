package dev.nextech.oil;

import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.feature.DeviceFeatures;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/** The surveyor: stamps on the ground until it has used up some energy, and then knows the oil around it for as long as it stands there. */
public final class OilSurveyorBlockEntity extends MachineKitBlockEntity implements Survey {
	/** What it takes at most, FE/t: a battery or a few solar panels are enough. */
	public static final long RATE = 64;
	/** What a survey takes, FE: ten seconds with full power. */
	public static final long ENERGY = 12_800;

	private long done;
	private List<Float> map = List.of();
	/** What it found, once it is done. */
	private @Nullable List<Find> found;

	/**
	 * Made by its block.
	 *
	 * @param pos   where
	 * @param state its state
	 */
	public OilSurveyorBlockEntity(BlockPos pos, BlockState state) {
		super(pos, state);
	}

	@Override
	protected long maxInput() {
		return RATE;
	}

	@Override
	protected long input() {
		return Math.min(RATE, ENERGY - done);
	}

	@Override
	protected void powered(long fe) {
		done = Math.min(ENERGY, done + fe);
		setChanged();
		if (done == ENERGY && level != null) {
			level.playSound(null, worldPosition, SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.BLOCKS, 0.8f, nearest().isPresent() ? 1.4f : 0.7f);
		}
	}

	@Override
	protected float progress() {
		return (float) done / ENERGY;
	}

	@Override
	protected int signal() {
		if (percent() < 100 || found == null && nearest().isEmpty() || found.isEmpty()) {
			return 0; // asked every tick: only what is worked out already
		}
		return 1 + (int) (14 * found.getFirst().richness());
	}

	@Override
	protected String activity() {
		if (percent() < 100) {
			return powered() ? "Surveying" : "No power";
		}
		return nearest().map(f -> Survey.way(worldPosition, f.best())).orElse("No oil around here");
	}

	// ------------------------------------------------------------------ what it found

	@Override
	public int percent() {
		return (int) (100 * done / ENERGY);
	}

	@Override
	public boolean powered() {
		return done == ENERGY || energy() > 0;
	}

	@Override
	public BlockPos place() {
		return worldPosition;
	}

	/** @return the middle of a square of the map, by its number */
	private BlockPos middle(int cell) {
		return worldPosition.offset((cell % CELLS - CELLS / 2) * CELL, 0, (cell / CELLS - CELLS / 2) * CELL);
	}

	@Override
	public List<Float> map() {
		if (map.isEmpty() && percent() == 100 && level instanceof ServerLevel server) {
			List<OilField> fields = OilFields.of(server).within(worldPosition, RANGE);
			List<Float> out = new ArrayList<>(CELLS * CELLS);
			for (int i = 0; i < CELLS * CELLS; i++) {
				BlockPos at = middle(i);
				out.add((float) fields.stream().mapToDouble(f -> f.richness(at.getX(), at.getZ())).max().orElse(0));
			}
			map = List.copyOf(out); // fields never move
		}
		return map;
	}

	@Override
	public List<Find> finds() {
		if (percent() < 100 || !(level instanceof ServerLevel server)) {
			return List.of();
		}
		OilFields oil = OilFields.of(server);
		if (found == null) { // fields never move, but they get weaker
			found = oil.within(worldPosition, RANGE).stream().map(this::best).filter(f -> f.richness() > 0)
					.sorted(Comparator.comparingDouble(f -> f.best().distSqr(worldPosition))).toList();
		}
		return found.stream().map(f -> new Find(f.best(), f.richness(), f.field(), oil.left(f.field()))).toList();
	}

	/** The best place of a field on the map: its middle, if that is on it. */
	private Find best(OilField field) {
		BlockPos best = new BlockPos(field.x(), worldPosition.getY(), field.z());
		if (Math.abs(field.x() - worldPosition.getX()) > RANGE || Math.abs(field.z() - worldPosition.getZ()) > RANGE) {
			best = IntStream.range(0, CELLS * CELLS).mapToObj(this::middle).max(Comparator.comparingDouble(p -> field.richness(p.getX(), p.getZ()))).orElseThrow();
		}
		return new Find(best, field.richness(best.getX(), best.getZ()), field, 1);
	}

	@Override
	protected void buildCapabilities(CapabilityContainer.Builder builder) {
		super.buildCapabilities(builder);
		builder.add(OilPlugin.SURVEY, this);
		builder.add(NexTechCapabilities.FEATURES, new DeviceFeatures() {
			@Override
			public int level(String feature) {
				return percent();
			}

			@Override
			public String state(String feature) {
				return percent() < 100 ? "unknown" : nearest().isPresent() ? "found" : "none";
			}
		});
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putLong("surveyed", done);
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		done = Math.clamp(input.getLongOr("surveyed", 0), 0, ENERGY);
	}
}
