package dev.nextech.mod.content.energy;

import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.energy.EnergyProducer;
import dev.nextech.core.energy.NodeStatus;
import dev.nextech.mod.energy.EnergyMirrorHost;
import dev.nextech.mod.energy.EnergyWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.ApiStatus;

/**
 * Host of the solar panel: up to {@link #PEAK} FE/t in full sun, scaled by daylight.
 *
 * <p>Daylight is what a vanilla daylight detector on the panel would read (0–15): the sky light
 * above the panel, minus the weather's darkening (rain, thunder), shaped by the sun's angle. So a
 * roof, night, dusk, rain and dimensions without a sky all lower it, with no physics of our own.
 * The output is {@code PEAK × daylight / 15}, worked out on the server once a second. Nothing is
 * stored: a reloaded panel works it out again, and nothing outside the panel's own column (in its
 * own, loaded chunk) is read.
 */
public final class SolarPanelBlockEntity extends EnergyDeviceBlockEntity implements EnergyMirrorHost {
	/** Output in full sun, FE/t (a quarter of a fuelled generator). */
	public static final long PEAK = 32;
	/** Daylight is re-read this often, ticks. */
	public static final int INTERVAL = 20;

	private int daylight = -1;
	private final Sun sun = new Sun();

	/** The number the grid asks for lies here and not in the panel: thousands of panels are asked every tick. */
	private static final class Sun implements EnergyProducer {
		private long output;

		@Override
		public long maxProduction() {
			return PEAK;
		}

		@Override
		public long offer() {
			return output;
		}

		@Override
		public void onProduced(long accepted) {
		}
	}

	public SolarPanelBlockEntity(BlockPos pos, BlockState state) {
		super(EnergyContent.SOLAR_PANEL_BLOCK_ENTITY, pos, state);
	}

	@Override
	public DeviceType deviceType() {
		return EnergyDeviceTypes.SOLAR_PANEL;
	}

	@Override
	protected void buildCapabilities(CapabilityContainer.Builder builder) {
		builder.add(NexTechCapabilities.ENERGY_PRODUCER, sun);
	}

	/**
	 * Reads the daylight again: once a second, and at once the first time ({@link EnergyWorld#tickTopology}). A block entity ticker
	 * would cost thousands of panels a call each in every tick.
	 *
	 * @param level its level
	 */
	@ApiStatus.Internal
	public void look(ServerLevel level) {
		// just loaded: a panel from an older world does not know its neighbours yet; on a roof the next ones up and down
		// are no direct neighbours, so nothing tells it about them
		if (daylight < 0 || getBlockState().getValue(SolarSlope.PROPERTY) != SolarSlope.FLAT) {
			BlockState joined = SolarPanelBlock.joined(getBlockState(), level, getBlockPos());
			if (joined != getBlockState()) {
				level.setBlock(getBlockPos(), joined, net.minecraft.world.level.block.Block.UPDATE_CLIENTS
						| net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE);
			}
		}
		daylight = daylight(level, getBlockPos());
		sun.output = PEAK * daylight / 15;
	}

	/**
	 * The daylight a vanilla daylight detector would read at a panel: 0–15.
	 *
	 * @param level the level
	 * @param pos   the panel
	 * @return the daylight
	 */
	public static int daylight(ServerLevel level, BlockPos pos) {
		if (!level.dimensionType().hasSkyLight()) {
			return 0;
		}
		int light = level.getBrightness(LightLayer.SKY, pos.above()) - level.getSkyDarken();
		if (light <= 0) {
			return 0;
		}
		float angle = level.getSunAngle(1.0F);
		float towards = angle < (float) Math.PI ? 0.0F : (float) (Math.PI * 2);
		angle += (towards - angle) * 0.2F;
		return Mth.clamp(Math.round(light * Mth.cos(angle)), 0, 15);
	}

	/** @return whether its block shows what it does now */
	@ApiStatus.Internal
	public boolean shown() {
		return getBlockState().getValue(SolarPanelBlock.ACTIVE) == sun.output > 0;
	}

	@Override
	public boolean mirrorsEveryTick() {
		return false;
	}

	/** @return the daylight last read, 0–15 (-1 before the first reading) */
	public int daylight() {
		return daylight;
	}

	/** @return what it offers the grid now, FE/t */
	public long output() {
		return sun.output;
	}

	@Override
	public BlockState mirror(BlockState current, NodeStatus status, EnergyWorld world) {
		return current.setValue(SolarPanelBlock.ACTIVE, sun.output > 0);
	}
}
