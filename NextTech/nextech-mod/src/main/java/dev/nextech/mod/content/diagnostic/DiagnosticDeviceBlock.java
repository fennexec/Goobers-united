package dev.nextech.mod.content.diagnostic;

import com.mojang.serialization.MapCodec;
import dev.nextech.api.capability.CapabilityKey;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.device.DeviceHostBlock;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.sync.DeviceSnapshotPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * <b>Development only.</b> A test block that hosts a device and lets a player inspect its
 * identity, registry status, capabilities and persistent state. It is not gameplay content
 * and exists only in a development environment ({@link dev.nextech.mod.content.NexTechContent#DIAGNOSTICS}).
 */
public final class DiagnosticDeviceBlock extends DeviceHostBlock {
	/** Codec required by vanilla block serialization. */
	public static final MapCodec<DiagnosticDeviceBlock> CODEC = simpleCodec(DiagnosticDeviceBlock::new);

	public DiagnosticDeviceBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected MapCodec<? extends DiagnosticDeviceBlock> codec() {
		return CODEC;
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new DiagnosticDeviceBlockEntity(pos, state);
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (!(player instanceof ServerPlayer serverPlayer) || !(level.getBlockEntity(pos) instanceof DiagnosticDeviceBlockEntity host)) {
			return InteractionResult.PASS;
		}
		Optional<DeviceManager> manager = NexTechRuntime.devices();
		Optional<DeviceId> id = host.deviceId();
		if (manager.isEmpty() || id.isEmpty()) {
			serverPlayer.displayClientMessage(Component.literal("[NexTech] Device not bound yet; try again next tick."), false);
			return InteractionResult.SUCCESS_SERVER;
		}
		DeviceManager devices = manager.get();
		devices.states().put(id.get(), DiagnosticState.SPEC,
				devices.states().get(id.get(), DiagnosticState.SPEC).inspected(level.getGameTime()));
		Optional<DeviceInfo> info = devices.find(id.get());
		if (info.isEmpty()) {
			return InteractionResult.SUCCESS_SERVER;
		}

		List<String> capabilities = new ArrayList<>();
		for (CapabilityKey<?> key : host.capabilities().keys()) {
			capabilities.add(key.id().toString());
		}
		List<String> diagnostics = new ArrayList<>();
		devices.capability(id.get(), NexTechCapabilities.DIAGNOSTICS)
				.ifPresent(d -> d.describe((label, value) -> diagnostics.add(label + ": " + value)));
		DeviceInfo device = info.get();
		String owner = device.owner().map(uuid -> {
			ServerPlayer online = serverPlayer.level().getServer().getPlayerList().getPlayer(uuid);
			return online != null ? online.getName().getString() : uuid.toString();
		}).orElse("");
		ServerPlayNetworking.send(serverPlayer, new DeviceSnapshotPayload(id.get().uuid(), device.typeId().toString(), device.status().name(),
				device.location().dimension().toString(), pos, owner, capabilities, diagnostics));
		return InteractionResult.SUCCESS_SERVER;
	}
}
