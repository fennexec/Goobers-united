package dev.malady.device;

import dev.malady.climate.AirSource;
import dev.malady.climate.Climate;
import dev.malady.climate.ClimateEffects;
import dev.malady.climate.Room;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Gives a room what a central unit sends through the ducts. */
public final class AirVentEntity extends BlockEntity implements AirSource {
	/** The most that one can give, °C times blocks of air: as much as a room heater. */
	static final float MOST = ClimateDevice.STRENGTH;
	private static final int FED_TICKS = 45;

	private float heat;
	private float goal;
	private long fedAt = -FED_TICKS;

	AirVentEntity(BlockPos pos, BlockState state) {
		super(Devices.AIR_VENT_ENTITY, pos, state);
	}

	@Override
	public float heat() {
		return heat;
	}

	public boolean open() {
		return getBlockState().getValue(AirVent.OPEN);
	}

	/** The room it is in, or null if that is not closed. */
	public Room room() {
		return level == null ? null : Room.at(level, worldPosition);
	}

	/** °C around it; on the server. */
	public float air() {
		return Climate.air(level, worldPosition, room());
	}

	/** From a central unit, once a second. */
	void feed(float goal) {
		this.goal = goal;
		if (level != null) {
			fedAt = level.getGameTime();
			show(level, blown(level)); // at once when the unit is switched off
		}
	}

	void tick(ServerLevel level) {
		if ((level.getGameTime() + worldPosition.hashCode()) % 20 == 0) {
			second(level);
		}
	}

	void second(ServerLevel level) {
		float now = blown(level);
		float before = heat;
		heat = ClimateDevice.step(heat, now, room() != null, 1);
		if (heat != before) {
			setChanged();
		}
		show(level, now);
	}

	private float blown(Level level) {
		return open() && level.getGameTime() - fedAt < FED_TICKS ? Mth.clamp(goal, -MOST, MOST) : 0;
	}

	private void show(Level level, float now) {
		AirVent.Flow flow = now > 0.03f * MOST ? AirVent.Flow.WARM : now < -0.03f * MOST ? AirVent.Flow.COOL : AirVent.Flow.NONE;
		if (flow != getBlockState().getValue(AirVent.FLOW)) {
			level.setBlock(worldPosition, getBlockState().setValue(AirVent.FLOW, flow), Block.UPDATE_CLIENTS);
		}
	}

	void clientTick(Level level) {
		AirVent.Flow flow = getBlockState().getValue(AirVent.FLOW);
		if (flow == AirVent.Flow.NONE) {
			return;
		}
		DeviceSounds.keep(this, Devices.FAN, 0.12f, 1.2f);
		RandomSource random = level.getRandom();
		if (random.nextInt(flow == AirVent.Flow.COOL ? 6 : 14) == 0) {
			Direction front = getBlockState().getValue(AirVent.FACING);
			double[] at = new double[3];
			for (Direction.Axis axis : Direction.Axis.values()) {
				at[axis.ordinal()] = front.getAxis() == axis ? 0.5 - 0.28 * front.getAxisDirection().getStep() : 0.25 + 0.5 * random.nextDouble();
			}
			level.addParticle(flow == AirVent.Flow.COOL ? ClimateEffects.BREATH : ParticleTypes.WHITE_SMOKE, worldPosition.getX() + at[0], worldPosition.getY() + at[1], worldPosition.getZ() + at[2],
					0.05 * front.getStepX(), 0.05 * front.getStepY(), 0.05 * front.getStepZ());
		}
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putFloat("heat", heat);
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		heat = Mth.clamp(input.getFloatOr("heat", 0), -MOST, MOST);
	}
}
