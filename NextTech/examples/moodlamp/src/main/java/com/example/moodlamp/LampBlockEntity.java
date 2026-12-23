package com.example.moodlamp;

import dev.nextech.api.NexTechApi;
import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceDirectory;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.energy.EnergyConsumer;
import dev.nextech.api.feature.DeviceFeatures;
import dev.nextech.api.feature.FeatureResult;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Optional;
import java.util.UUID;

/** The lamp as a NexTech device: it takes energy and has the features its type declares. Runs on the server. */
public final class LampBlockEntity extends DeviceHostBlockEntity implements EnergyConsumer, DeviceFeatures {
	/** What it takes while on, FE/t. */
	public static final long RATE = 16;
	private static final NamespacedId LAPTOP = NamespacedId.of("nextech", "laptop");

	/** Whether it got everything it asked for in the last tick. Not saved: the next tick tells. */
	private boolean supplied;

	public LampBlockEntity(BlockPos pos, BlockState state) {
		super(MoodLamp.LAMP_ENTITY, pos, state);
	}

	@Override
	public DeviceType deviceType() {
		return MoodLampPlugin.LAMP;
	}

	@Override
	protected void buildCapabilities(CapabilityContainer.Builder builder) {
		builder.add(NexTechCapabilities.ENERGY_CONSUMER, this);
		builder.add(NexTechCapabilities.FEATURES, this);
	}

	// ------------------------------------------------------------------ energy, once a tick

	@Override
	public long maxConsumption() {
		return RATE;
	}

	@Override
	public long request() {
		return on() ? RATE : 0;
	}

	@Override
	public void onReceived(long received, long requested) {
		supplied = requested > 0 && received >= requested;
	}

	/** Shows whether it is lit. */
	void tick() {
		boolean lit = on() && supplied;
		if (lit != getBlockState().getValue(LampBlock.LIT)) {
			show(getBlockState().setValue(LampBlock.LIT, lit));
			if (!lit && on()) {
				warnOwner();
			}
		}
	}

	private boolean on() {
		return getBlockState().getValue(LampBlock.ON);
	}

	/** Sets the block state for everyone who sees it, without waking the blocks around it. */
	private void show(BlockState state) {
		if (level != null) {
			level.setBlock(worldPosition, state, Block.UPDATE_CLIENTS);
		}
	}

	// ------------------------------------------------------------------ features: laptop, automations, servers

	@Override
	public String state(String feature) {
		BlockState state = getBlockState();
		return switch (feature) {
			case "power" -> state.getValue(LampBlock.ON) ? "on" : "off";
			case "colour" -> state.getValue(LampBlock.COLOUR).getSerializedName();
			case "light" -> state.getValue(LampBlock.LIT) ? "lit" : "dark";
			default -> "";
		};
	}

	@Override
	public FeatureResult set(String feature, String value) {
		switch (feature) {
			case "power" -> show(getBlockState().setValue(LampBlock.ON, value.equals("on")));
			case "colour" -> {
				for (LampBlock.Colour colour : LampBlock.Colour.values()) {
					if (colour.getSerializedName().equals(value)) {
						show(getBlockState().setValue(LampBlock.COLOUR, colour));
					}
				}
			}
			default -> {
				return FeatureResult.refused("a lamp cannot do that");
			}
		}
		return FeatureResult.done("lamp " + value);
	}

	/** A player used it: it switches, and automations that wait for "touched" run. */
	void touch() {
		set("power", on() ? "off" : "on");
		deviceId().ifPresent(id -> NexTechApi.get().announce(id, "touched"));
	}

	/** Tells the owner's laptops that the light went out. Only on that change, as it looks through all devices. */
	private void warnOwner() {
		DeviceDirectory devices = NexTechApi.get().devices().orElse(null);
		Optional<UUID> owner = devices == null ? Optional.empty() : deviceId().flatMap(devices::find).flatMap(DeviceInfo::owner);
		if (owner.isPresent()) {
			String where = worldPosition.getX() + " " + worldPosition.getY() + " " + worldPosition.getZ();
			devices.all().stream().filter(d -> d.typeId().equals(LAPTOP) && d.owner().equals(owner))
					.forEach(d -> NexTechApi.get().notifyLaptop(d.id(), LampsApp.ID, "A lamp went dark", "No power at " + where, false));
		}
	}
}
