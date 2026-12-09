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
		DeviceInfo device = info.get();
		String owner = device.owner().map(uuid -> {
			ServerPlayer online = serverLevel.getServer().getPlayerList().getPlayer(uuid);
			return online != null ? online.getName().getString() : uuid.toString();
		}).orElse("");
		ServerPlayNetworking.send(player, new DeviceSnapshotPayload(device.id().uuid(), device.typeId().toString(), device.status().name(),
				device.location().dimension().toString(), pos, owner, capabilities, lines));
	}
}
