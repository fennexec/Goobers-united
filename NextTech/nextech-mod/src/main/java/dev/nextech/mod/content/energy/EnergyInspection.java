package dev.nextech.mod.content.energy;

import dev.nextech.api.capability.CapabilityKey;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.energy.EnergyDescriber;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.sync.DeviceSnapshotPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Sends a player the server's authoritative view of an energy device: identity, capabilities and
 * its grid node (kind, network, limits, last-tick flows, battery charge, switch and breaker state).
 * Read-only.
 */
public final class EnergyInspection {
	private EnergyInspection() {
	}

	/**
	 * Inspects the device at a position.
	 *
	 * @param player the player to send the snapshot to
	 * @param level  the level
	 * @param pos    the position
	 */
	public static void inspect(ServerPlayer player, Level level, BlockPos pos) {
		Optional<DeviceManager> manager = NexTechRuntime.devices();
		Optional<EnergyWorld> energy = NexTechRuntime.energy();
		if (!(level instanceof ServerLevel serverLevel) || !(level.getBlockEntity(pos) instanceof DeviceHostBlockEntity host)
				|| manager.isEmpty() || energy.isEmpty()) {
			return;
		}
		Optional<DeviceId> id = host.deviceId();
		Optional<DeviceInfo> info = id.flatMap(manager.get()::find);
		if (info.isEmpty()) {
			player.displayClientMessage(Component.literal("[NexTech] Device not bound yet; try again next tick."), false);
			return;
		}
		List<String> capabilities = new ArrayList<>();
		for (CapabilityKey<?> key : host.capabilities().keys()) {
			capabilities.add(key.id().toString());
		}
		List<String> lines = energy.get().nodeAt(serverLevel, pos)
				.map(node -> EnergyDescriber.node(energy.get(), node))
				.orElseGet(() -> List.of("energy: not in the grid (not active yet)"));
		if (host instanceof BatteryBlockEntity battery) {
			lines = new ArrayList<>(lines);
			lines.add("mode: " + BatteryBlockEntity.label(battery.mode()) + " (sneak-use to change)");
		}
		if (host.getBlockState().getBlock() instanceof GeneratorBlock || host.getBlockState().getBlock() instanceof PowerSwitchBlock) {
			boolean on = host.getBlockState().getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED);
			lines = new ArrayList<>(lines);
			lines.add("redstone: " + host.getBlockState().getValue(RedstoneControl.PROPERTY).label() + ", input " + (on ? "on" : "off")
					+ " (sneak-use with an empty hand to change)");
		}
		if (host instanceof PresenceSensorBlockEntity sensor) {
			lines.add("presence: " + (!sensor.powered() ? "off (no power), not detecting" : sensor.present() ? "someone here (" + sensor.count()
					+ "), redstone on" : "nobody, redstone off") + "; radius " + sensor.radius() + " blocks");
		}
		if (host instanceof SolarPanelBlockEntity panel) {
			lines = new ArrayList<>(lines);
			lines.add("daylight: " + Math.max(0, panel.daylight()) + "/15, offering " + panel.output() + " of " + SolarPanelBlockEntity.PEAK
					+ " FE/t" + (panel.daylight() == 0 ? " (night, rain clouds or no open sky above it)" : ""));
		}
		if (host instanceof GeneratorBlockEntity generator) {
			lines = new ArrayList<>(lines);
			lines.add(generator.fuel() > 0 ? GeneratorBlock.describe(generator) : "fuel: none (use a furnace fuel on it, or feed it with a hopper)");
		}
		DeviceInfo device = info.get();
		String owner = device.owner().map(uuid -> {
			ServerPlayer online = serverLevel.getServer().getPlayerList().getPlayer(uuid);
			return online != null ? online.getName().getString() : uuid.toString();
		}).orElse("");
		ServerPlayNetworking.send(player, new DeviceSnapshotPayload(device.id().uuid(), device.typeId().toString(), device.status().name(),
				device.location().dimension().toString(), pos, owner, capabilities, lines));
	}
}
