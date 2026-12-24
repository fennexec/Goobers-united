package dev.malady.device;

import dev.malady.climate.Climate;
import dev.malady.climate.Room;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.feature.FeatureResult;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import java.util.List;

/**
 * Heats and cools many rooms at once, through ducts, vents and air conditioners. Every room is measured by itself and gets what it needs. Several units on the same ducts
 * add up: the first that is switched on decides for all.
 */
public final class CentralAir extends DeviceBlockEntity implements Thermostat {
	static final long RATE = 128;
	/** What it gives at full power, for all rooms together: as much as three room heaters. */
	static final float STRENGTH = 3 * ClimateDevice.STRENGTH;
	static final List<String> MODES = List.of("auto", "heat", "cool");
	private static final int[] TARGETS = {18, 21, 24};
	/** On "auto" it cools only what is warmer than this above the target, or it would heat and cool in turn. */
	private static final float BAND = 2;

	private int target = 1;
	private int mode;
	/** 0 to 1 of its power that the rooms need. */
	private float demand;
	private float energy;
	/** What it had in the last second. */
	private float power;
	/** As the display shows it: the mean of the rooms, how many vents are open in closed rooms, and whether it warms (1) or cools (-1). */
	private float air = 20;
	private int vents;
	private int work;

	CentralAir(BlockPos pos, BlockState state) {
		super(Devices.CENTRAL_AIR_ENTITY, pos, state);
	}

	@Override
	public DeviceType deviceType() {
		return MaladyPlugin.CENTRAL_AIR;
	}

	@Override
	public int target() {
		return TARGETS[target];
	}

	@Override
	public float air() {
		return air;
	}

	/** Open vents and air conditioners in closed rooms. */
	public int vents() {
		return vents;
	}

	public String mode() {
		return MODES.get(mode);
	}

	/** Above 0 if it warms, below if it cools. */
	public int working() {
		return work;
	}

	DuctNetwork network() {
		return DuctNetwork.around(level, worldPosition);
	}

	@Override
	public long maxConsumption() {
		return RATE;
	}

	@Override
	protected long wanted() {
		return demand < 0.01f ? 0 : Math.max(4, Math.round(demand * RATE));
	}

	@Override
	protected void work(ServerLevel level, float share) {
		energy += share * Math.min(RATE, wanted());
	}

	@Override
	protected void second(ServerLevel level) {
		power = Math.min(1, energy / (20 * RATE));
		energy = 0;
		DuctNetwork network = network();
		List<CentralAir> working = network.units().stream().filter(DeviceBlockEntity::allowed).toList();
		if (working.isEmpty() || working.getFirst() == this) {
			run(network, working);
		}
	}

	@Override
	protected void switched(ServerLevel level) {
		DuctNetwork network = network();
		run(network, network.units().stream().filter(DeviceBlockEntity::allowed).toList());
	}

	/** Looks after all rooms, for all units. */
	private void run(DuctNetwork network, List<CentralAir> working) {
		List<Room> rooms = network.vents().stream().map(vent -> vent.open() ? vent.room() : null).toList();
		List<Room> cooled = network.coolers().stream().map(cooler -> cooler.allowed() ? Room.at(level, cooler.getBlockPos()) : null).toList();
		float[] asked = new float[rooms.size()];
		float total = 0;
		float sum = 0;
		float balance = 0;
		int open = 0;
		for (int i = 0; i < asked.length; i++) {
			Room room = rooms.get(i);
			if (room == null) {
				continue; // closed, or it would blow outside
			}
			AirVentEntity vent = network.vents().get(i);
			float now = Climate.air(level, vent.getBlockPos(), room);
			float share = room.size() / rooms.stream().filter(other -> other == room).count();
			asked[i] = working.isEmpty() ? 0 : ask(vent.heat(), now, share, coldest(network, cooled, room));
			total += Math.abs(asked[i]);
			balance += asked[i];
			sum += now;
			open++;
		}
		for (int i = 0; i < cooled.size(); i++) {
			if (cooled.get(i) != null) { // it has its own thermostat
				float wants = working.isEmpty() || working.getFirst().mode == 1 ? 0 : network.coolers().get(i).asks();
				total += wants;
				balance -= wants;
				sum += Climate.air(level, network.coolers().get(i).getBlockPos(), cooled.get(i));
				open++;
			}
		}
		float had = 0;
		for (CentralAir unit : working) {
			had += unit.power * STRENGTH;
			unit.demand = Mth.clamp(total / (working.size() * STRENGTH), 0, 1);
		}
		float part = total == 0 ? 0 : Math.min(1, had / total);
		for (int i = 0; i < asked.length; i++) {
			network.vents().get(i).feed(asked[i] * part);
		}
		for (ClimateDevice cooler : network.coolers()) {
			boolean heats = !working.isEmpty() && working.getFirst().mode == 1;
			cooler.feed(heats ? 0 : cooler.asks() * part, heats ? ClimateDevice.Supply.HEATS : working.isEmpty() || cooler.asks() > 0 && part == 0 ? ClimateDevice.Supply.OFF : ClimateDevice.Supply.ON);
		}
		for (CentralAir unit : network.units()) {
			if (!working.contains(unit)) {
				unit.demand = 0;
			}
			unit.show(open == 0 ? unit.air : Math.round(2 * sum / open) / 2f, open, unit.demand == 0 ? 0 : (int) Math.signum(balance));
		}
	}

	/** What an air conditioner in the same room cools to: a vent does not warm it above that. */
	private float coldest(DuctNetwork network, List<Room> cooled, Room room) {
		float coldest = target();
		for (int i = 0; i < cooled.size(); i++) {
			if (cooled.get(i) == room) {
				coldest = Math.min(coldest, network.coolers().get(i).target());
			}
		}
		return coldest;
	}

	/** What a vent should give: what holds the temperature, and more for as long as it is not reached. */
	private float ask(float heat, float now, float size, float warmest) {
		float most = AirVentEntity.MOST;
		float cold = warmest - now;
		float hot = target() + (mode == 0 ? BAND : 0) - now;
		float warm = mode == 2 ? 0 : Mth.clamp((heat + cold * size) / most + 0.4f * cold, 0, 1);
		float cool = mode == 1 ? 0 : Mth.clamp((heat + hot * size) / most + 0.4f * hot, -1, 0);
		return (warm + cool) * most;
	}

	private void show(float air, int vents, int work) {
		if (air != this.air || vents != this.vents || work != this.work) {
			this.air = air;
			this.vents = vents;
			this.work = work;
			changed();
		}
	}

	@Override
	protected void use(ServerPlayer player) {
		set("target", LEVELS.get((target + 1) % LEVELS.size()));
		sound(SoundEvents.STONE_BUTTON_CLICK_ON, 0.3f, 1.4f + 0.15f * target);
	}

	@Override
	protected String doing() {
		return vents == 0 ? "no open vent or air conditioner in a closed room" : (work > 0 ? "heating " : work < 0 ? "cooling " : "idle, ") + vents + (vents == 1 ? " outlet" : " outlets") + ", "
				+ Math.round(air) + " °C, target " + target() + " °C" + (demand >= 1 ? ", full power" : "");
	}

	@Override
	protected int signal() {
		return Mth.clamp(Math.round(air / 3), 0, 15); // 3 °C a step, as a room heater
	}

	@Override
	protected void clientTick(Level level) {
		if (getBlockState().getValue(DeviceBlock.LIT)) {
			DeviceSounds.keep(this, Devices.FAN, 0.4f, 0.65f);
		}
	}

	// ------------------------------------------------------------------ features

	@Override
	public String state(String feature) {
		return switch (feature) {
			case "target" -> LEVELS.get(target);
			case "mode" -> mode();
			case "work" -> work > 0 ? "heating" : work < 0 ? "cooling" : "idle";
			default -> "";
		};
	}

	@Override
	public FeatureResult set(String feature, String value) {
		if (feature.equals("target") && LEVELS.contains(value)) {
			target = LEVELS.indexOf(value);
			changed();
			return FeatureResult.done("target " + target() + " °C");
		}
		if (feature.equals("mode") && MODES.contains(value)) {
			mode = MODES.indexOf(value);
			changed();
			return FeatureResult.done("mode " + value);
		}
		return FeatureResult.refused("not possible");
	}

	@Override
	protected void write(ValueOutput output) {
		output.putInt("target", target);
		output.putInt("mode", mode);
		output.putFloat("air", air);
		output.putInt("vents", vents);
		output.putInt("work", work);
	}

	@Override
	protected void read(ValueInput input) {
		target = Mth.clamp(input.getIntOr("target", 1), 0, LEVELS.size() - 1);
		mode = Mth.clamp(input.getIntOr("mode", 0), 0, MODES.size() - 1);
		air = input.getFloatOr("air", 20);
		vents = input.getIntOr("vents", 0);
		work = input.getIntOr("work", 0);
	}
}
