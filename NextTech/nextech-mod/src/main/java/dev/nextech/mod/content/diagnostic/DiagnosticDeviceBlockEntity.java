package dev.nextech.mod.content.diagnostic;

import dev.nextech.api.capability.DeviceDiagnostics;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceType;
import dev.nextech.core.capability.SimpleCapabilityContainer;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.NexTechBuiltinPlugin;
import dev.nextech.mod.content.NexTechContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.BiConsumer;

/**
 * <b>Development only.</b> Block entity of the diagnostic device. Exposes the
 * {@link NexTechCapabilities#DIAGNOSTICS} capability to demonstrate capability discovery.
 */
public final class DiagnosticDeviceBlockEntity extends DeviceHostBlockEntity {
	public DiagnosticDeviceBlockEntity(BlockPos pos, BlockState state) {
		super(NexTechContent.DIAGNOSTIC_DEVICE_BLOCK_ENTITY, pos, state);
	}

	@Override
	public DeviceType deviceType() {
		return NexTechBuiltinPlugin.DIAGNOSTIC_DEVICE;
	}

	@Override
	protected void buildCapabilities(SimpleCapabilityContainer.Builder builder) {
		builder.add(NexTechCapabilities.DIAGNOSTICS, new Diagnostics());
	}

	private final class Diagnostics implements DeviceDiagnostics {
		@Override
		public void describe(BiConsumer<String, String> sink) {
			DeviceId id = deviceId().orElse(null);
			sink.accept("host", getBlockPos().toShortString());
			if (id == null) {
				sink.accept("state", "unbound");
				return;
			}
			NexTechRuntime.devices().ifPresent(manager -> {
				DiagnosticState state = manager.states().get(id, DiagnosticState.SPEC);
				sink.accept("inspections", Integer.toString(state.inspections()));
				sink.accept("last inspected", state.lastInspectedAt() < 0 ? "never" : "tick " + state.lastInspectedAt());
			});
		}
	}
}
