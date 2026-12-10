package dev.nextech.mod.content.diagnostic;

import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.NetworkDevice;
import dev.nextech.api.network.NetworkRole;
import java.util.List;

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
 * {@link NexTechCapabilities#DIAGNOSTICS} capability to demonstrate capability discovery, and (M5.1)
 * {@link NexTechCapabilities#NETWORK_DEVICE}: a network endpoint with one wired interface. Its
 * diagnostics show its network status, read-only.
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
		builder.add(NexTechCapabilities.NETWORK_DEVICE, NETWORK);
	}

	/** One wired endpoint interface (M5.1, D2). Stateless: the network keeps the configuration. */
	private static final NetworkDevice NETWORK = new NetworkDevice() {
		@Override
		public NetworkRole role() {
			return NetworkRole.ENDPOINT;
		}

		@Override
		public List<InterfaceSpec> interfaces() {
			return INTERFACES;
		}
	};
	private static final List<InterfaceSpec> INTERFACES = List.of(InterfaceSpec.wired());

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
			NexTechRuntime.network().ifPresent(network -> sink.accept("network", network.engine().info(id)
					.map(info -> (info.online() ? "online" : "offline") + ", " + info.state().name().toLowerCase(java.util.Locale.ROOT)
							+ info.address().map(a -> " " + a).orElse(""))
					.orElse("not registered")));
			NexTechRuntime.network().ifPresent(network -> sink.accept("handlers", network.installer().status(id).describe()));
		}
	}
}
