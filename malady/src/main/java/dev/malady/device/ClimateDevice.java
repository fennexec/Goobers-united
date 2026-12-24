package dev.malady.device;

import dev.malady.climate.AirSource;
import dev.malady.climate.Climate;
import dev.malady.climate.ClimateEffects;
import dev.malady.climate.Room;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.feature.FeatureResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import java.util.Locale;


/**
 * A room heater or an air conditioner. An air conditioner only blows: the cold comes from a {@link CentralAir central unit}, through a duct behind it. Each has a thermostat and takes only the energy it needs. The room warms or cools over a few minutes;
 * the larger it is, the longer that takes and the less it gets.
 */
public final class ClimateDevice extends DeviceBlockEntity implements AirSource, Thermostat {
	static final long RATE = 64;
	/** Of an air conditioner: just the fan. */
	static final long FAN_RATE = 8;
	private static final int FED_TICKS = 45;
	/** What it gives at full power in the long run, °C times blocks of air. */
	static final float STRENGTH = 3000;
	private static final float SECONDS_TO_WARM = 120;
	/** In the open all is soon gone. */
	private static final float SECONDS_TO_LOSE = 12;
	private static final int[] HEATING = {17, 20, 23};
	private static final int[] COOLING = {18, 21, 24};

	/** What an air conditioner has at the other end of its ducts. */
	public enum Supply {
		/** No central unit, or no duct to it. */
		NONE,
		/** One that is off or has no energy. */
		OFF,
		/** One that may only heat. */
		HEATS,
		ON;

		String id() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	private int target = 1;
	private float heat;
	/** 0 to 1 of its power that the thermostat asks for. */
	private float demand;
	private float energy;
	/** As the display shows it. */
	private float air = 20;
	private boolean closed;
	private Supply supply = Supply.NONE;
	/** Cold from the central unit, and when it came. */
	private float cold;
	private long fedAt = -FED_TICKS;

	public ClimateDevice(BlockEntityType<?> type, BlockPos pos, BlockState state) {
		super(type, pos, state);
	}

	public boolean cools() {
		return getBlockState().is(Devices.AIR_CONDITIONER);
	}

	@Override
	public DeviceType deviceType() {
		return cools() ? MaladyPlugin.AIR_CONDITIONER : MaladyPlugin.ROOM_HEATER;
	}

	@Override
	public int target() {
		return (cools() ? COOLING : HEATING)[target];
	}

	@Override
	public float air() {
		return air;
	}

	public boolean closed() {
		return closed;
	}

	@Override
	public float heat() {
		return heat;
	}

	/** Always on for a heater. */
	public Supply supply() {
		return cools() ? supply : Supply.ON;
	}

	/** The cold it wants from a central unit, °C times blocks of air. */
	float asks() {
		return cools() && allowed() ? demand * STRENGTH : 0;
	}

	/** From a central unit, once a second. */
	void feed(float cold, Supply supply) {
		this.cold = cold;
		if (level != null) {
			fedAt = level.getGameTime();
		}
		supply(supply);
	}

	private void supply(Supply now) {
		if (supply != now) {
			supply = now;
			changed();
		}
	}

	// ------------------------------------------------------------------ work

	@Override
	public long maxConsumption() {
		return cools() ? FAN_RATE : RATE;
	}

	@Override
	protected long wanted() {
		if (cools()) {
			return demand < 0.03f || supply != Supply.ON ? 0 : FAN_RATE;
		}
		return demand < 0.03f ? 0 : Math.max(4, Math.round(demand * RATE));
	}

	@Override
	protected void work(ServerLevel level, float share) {
		energy += share * Math.min(maxConsumption(), wanted());
	}

	@Override
	protected void second(ServerLevel level) {
		Room room = Room.at(level, worldPosition);
		float power = Math.min(1, energy / (20 * maxConsumption()));
		energy = 0;
		if (cools() && level.getGameTime() - fedAt >= FED_TICKS) { // nobody looks after it
			cold = 0;
			supply(DuctNetwork.around(level, worldPosition).units().isEmpty() ? Supply.NONE : Supply.OFF);
		}
		heat = step(heat, (cools() ? -cold : STRENGTH) * power, room != null, 1);
		float now = Climate.air(level, worldPosition, room);
		demand = demand(now, room);
		// In steps, so that it is not sent again for nothing
		float shown = Math.round(now * 2) / 2f;
		if (shown != air || closed != (room != null)) {
			air = shown;
			closed = room != null;
			changed();
		} else if (heat != 0) {
			setChanged();
		}
	}

	/** What a room has from a device after some seconds, if it had heat before and will have the goal in the long run. */
	static float step(float heat, float goal, boolean closed, float seconds) {
		float end = closed ? goal : 0;
		float next = end + (heat - end) * (float) Math.exp(-seconds / (closed ? SECONDS_TO_WARM : SECONDS_TO_LOSE));
		return Math.abs(next) < 1 ? 0 : next;
	}

	/** What holds the temperature, and more for as long as it is not reached. */
	private float demand(float now, Room room) {
		int sign = cools() ? -1 : 1;
		float missing = sign * (target() - now);
		if (room == null) {
			return !cools() && missing > 0 ? 1 : 0; // a heater still warms whoever stands beside it
		}
		return Mth.clamp((sign * heat + missing * room.size()) / STRENGTH + 0.4f * missing, 0, 1);
	}

	@Override
	protected void use(ServerPlayer player) {
		choose((target + 1) % LEVELS.size());
		sound(SoundEvents.STONE_BUTTON_CLICK_ON, 0.3f, 1.4f + 0.15f * target);
		if (supply() != Supply.ON) {
			tell(player, "malady.conditioner." + supply.id());
		}
	}

	private void choose(int next) {
		target = next;
		if (level instanceof ServerLevel server) {
			demand = demand(air, Room.at(server, worldPosition));
		}
		changed();
	}

	@Override
	protected String doing() {
		if (supply() != Supply.ON) {
			return switch (supply) {
				case NONE -> "no duct to a central air unit";
				case HEATS -> "the central air unit only heats";
				default -> "the central air unit gives nothing";
			};
		}
		String now = Math.round(air) + " °C, target " + target() + " °C";
		return !closed ? now + ", room not closed" : demand >= 1 ? now + ", full power" : now;
	}

	@Override
	protected int signal() {
		return Mth.clamp(Math.round(air / 3), 0, 15); // 3 °C a step
	}

	@Override
	protected void clientTick(Level level) {
		if (!getBlockState().getValue(DeviceBlock.LIT)) {
			return;
		}
		if (!cools()) {
			DeviceSounds.keep(this, Devices.HUM, 0.1f, 0.8f);
		} else {
			DeviceSounds.keep(this, Devices.FAN, 0.14f, 1);
			RandomSource random = level.getRandom();
			if (random.nextInt(4) == 0) {
				Direction front = getBlockState().getValue(DeviceBlock.FACING);
				double across = 0.7 * (random.nextDouble() - 0.5);
				double x = worldPosition.getX() + 0.5 - 0.1 * front.getStepX() + across * front.getStepZ();
				double z = worldPosition.getZ() + 0.5 - 0.1 * front.getStepZ() + across * front.getStepX();
				level.addParticle(ClimateEffects.BREATH, x, worldPosition.getY() + 0.4, z, 0.05 * front.getStepX(), -0.05, 0.05 * front.getStepZ());
			}
		}
	}

	// ------------------------------------------------------------------ features

	@Override
	public String state(String feature) {
		return switch (feature) {
			case "target" -> LEVELS.get(target);
			case "room" -> closed ? "closed" : "open";
			case "supply" -> supply() == Supply.NONE ? "none" : supply() == Supply.ON ? "on" : "off";
			case "air" -> air < 10 ? "cold" : air < 17 ? "cool" : air < 24 ? "mild" : air < 29 ? "warm" : "hot";
			default -> "";
		};
	}

	@Override
	public FeatureResult set(String feature, String value) {
		if (!feature.equals("target") || !LEVELS.contains(value)) {
			return FeatureResult.refused("not possible");
		}
		choose(LEVELS.indexOf(value));
		return FeatureResult.done("target " + target() + " °C");
	}

	@Override
	protected void write(ValueOutput output) {
		output.putInt("target", target);
		output.putFloat("heat", heat);
		output.putFloat("air", air);
		output.putBoolean("closed", closed);
		output.putInt("supply", supply.ordinal());
	}

	@Override
	protected void read(ValueInput input) {
		target = Mth.clamp(input.getIntOr("target", 1), 0, LEVELS.size() - 1);
		heat = Mth.clamp(input.getFloatOr("heat", 0), -STRENGTH, STRENGTH);
		air = input.getFloatOr("air", 20);
		closed = input.getBooleanOr("closed", false);
		supply = Supply.values()[Mth.clamp(input.getIntOr("supply", 0), 0, Supply.values().length - 1)];
	}
}
