package dev.malady.device;

import dev.malady.body.Vitals;
import dev.malady.injury.Trauma;
import dev.malady.wear.Wearing;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.feature.FeatureResult;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

/** Shows what the smart watch of a player near it measures: of one who has collapsed, else one in a bed, else the nearest. It beeps, and calls when it gets critical. */
public final class PatientMonitor extends DeviceBlockEntity {
	static final long RATE = 8;
	private static final double REACH = 16;

	/** Entity id, or -1. */
	private int patient = -1;
	private boolean sound = true;
	private Vitals.State state;

	public PatientMonitor(BlockPos pos, BlockState state) {
		super(Devices.PATIENT_MONITOR_ENTITY, pos, state);
	}

	@Override
	public DeviceType deviceType() {
		return MaladyPlugin.PATIENT_MONITOR;
	}

	/** Who is watched, or null; on both sides. */
	public Player patient() {
		return level != null && patient >= 0 && level.getEntity(patient) instanceof Player player ? player : null;
	}

	public boolean sounds() {
		return sound;
	}

	@Override
	public long maxConsumption() {
		return RATE;
	}

	@Override
	public boolean acceptsPartial() {
		return false;
	}

	@Override
	protected long wanted() {
		return RATE;
	}

	@Override
	protected void second(ServerLevel level) {
		Player found = allowed() && supplied() ? find(level) : null;
		int id = found == null ? -1 : found.getId();
		if (id != patient) {
			patient = id;
			state = null;
			syncToClients();
		}
		Vitals.State now = found == null ? null : Vitals.of(found).state();
		if (now == Vitals.State.CRITICAL && state != now) {
			announce("alarm");
			notifyOwner(found.getScoreboardName() + " is critical", Vitals.of(found).summary(), true);
		}
		state = now;
	}

	private Player find(ServerLevel level) {
		Vec3 middle = Vec3.atCenterOf(worldPosition);
		Player best = null;
		double least = Double.MAX_VALUE;
		for (Player player : level.players()) {
			double distance = player.position().distanceTo(middle);
			if (distance > REACH || player.isSpectator() || !player.isAlive() || !Wearing.measured(player)) {
				continue;
			}
			double rank = distance + (Trauma.collapsed(player) ? 0 : player.isSleeping() ? 100 : 200) - (player.getId() == patient ? 1 : 0);
			if (rank < least) {
				best = player;
				least = rank;
			}
		}
		return best;
	}

	@Override
	protected void use(ServerPlayer player) {
		sound = !sound;
		changed();
		sound(SoundEvents.STONE_BUTTON_CLICK_ON, 0.3f, 1.5f);
		tell(player, "malady.monitor.sound." + (sound ? "on" : "off"));
	}

	@Override
	protected String doing() {
		Player player = patient();
		return player == null ? "no smart watch near" : player.getScoreboardName() + ": " + Vitals.of(player).summary();
	}

	@Override
	protected int signal() {
		return state == null ? 0 : switch (state) {
			case STABLE -> 5;
			case WEAK -> 10;
			case CRITICAL -> 15;
		};
	}

	// ------------------------------------------------------------------ the heart, on clients

	/** Beats so far; its fraction is where in a beat the heart is. */
	private double beats;
	private double beatsBefore;

	public double beats(float partialTick) {
		return beatsBefore + (beats - beatsBefore) * partialTick;
	}

	@Override
	protected void clientTick(Level level) {
		beatsBefore = beats;
		Player player = getBlockState().getValue(DeviceBlock.LIT) ? patient() : null;
		if (player == null) {
			return;
		}
		Vitals vitals = Vitals.of(player);
		beats += vitals.pulse() / 1200.0;
		if (sound && Math.floor(beats) > Math.floor(beatsBefore)) {
			level.playLocalSound(worldPosition, Devices.MONITOR_BEEP, SoundSource.BLOCKS, 0.12f, 0.9f + vitals.oxygen() / 1000f, false);
		}
		if (sound && vitals.state() == Vitals.State.CRITICAL && level.getGameTime() % 60 == 0) {
			level.playLocalSound(worldPosition, Devices.MONITOR_ALARM, SoundSource.BLOCKS, 0.4f, 1, false);
		}
	}

	// ------------------------------------------------------------------ features

	@Override
	public String state(String feature) {
		return switch (feature) {
			case "sound" -> sound ? "on" : "off";
			case "patient" -> state == null ? "none" : state.id();
			default -> "";
		};
	}

	@Override
	public int level(String feature) {
		Player player = patient();
		if (player == null) {
			return -1;
		}
		return switch (feature) {
			case "blood" -> Math.round(Vitals.of(player).blood());
			case "vitality" -> Math.round(Vitals.of(player).vitality());
			default -> -1;
		};
	}

	@Override
	public FeatureResult set(String feature, String value) {
		if (!feature.equals("sound")) {
			return FeatureResult.refused("not possible");
		}
		sound = value.equals("on");
		changed();
		return FeatureResult.done("sound " + value);
	}

	@Override
	protected void write(ValueOutput output) {
		output.putBoolean("sound", sound);
		output.putInt("patient", patient);
	}

	@Override
	protected void read(ValueInput input) {
		sound = input.getBooleanOr("sound", true);
		patient = level == null || !level.isClientSide() ? -1 : input.getIntOr("patient", -1);
	}
}
