package dev.nextech.mod.content.network;

import dev.nextech.api.capability.DeviceDiagnostics;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.WirelessNetworkConfig;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.network.InterfaceInfo;
import dev.nextech.api.network.InterfaceKind;
import dev.nextech.api.network.LanGroupInfo;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.core.capability.SimpleCapabilityContainer;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.BiConsumer;

/** The block entity of every network block: hosts the device and describes its network status. */
public class NetworkBlockEntity extends DeviceHostBlockEntity implements dev.nextech.mod.energy.EnergyMirrorHost {
	private static final String[] FACES = {"down", "up", "north", "south", "west", "east"};

	private final NetworkKind kind;
	/** Fully supplied last tick (only meaningful when the kind needs power). */
	private boolean powered;

	public NetworkBlockEntity(BlockPos pos, BlockState state) {
		this(NetworkContent.typeFor(state), pos, state);
	}

	protected NetworkBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
		super(type, pos, state);
		this.kind = ((NetworkBlock) state.getBlock()).kind();
	}

	/** @return what this block is */
	public NetworkKind kind() {
		return kind;
	}

	@Override
	public DeviceType deviceType() {
		return kind.type();
	}

	@Override
	protected void buildCapabilities(SimpleCapabilityContainer.Builder builder) {
		builder.add(NexTechCapabilities.NETWORK_DEVICE, kind.device());
		builder.add(NexTechCapabilities.DIAGNOSTICS, (DeviceDiagnostics) this::describe);
		long need = kind.consumption();
		if (need > 0) {
			builder.add(NexTechCapabilities.ENERGY_CONSUMER, new dev.nextech.api.energy.EnergyConsumer() {
				@Override
				public long maxConsumption() {
					return need;
				}

				@Override
				public long request() {
					return need;
				}

				@Override
				public int priority() {
					return POWER_PRIORITY;
				}

				@Override
				public boolean acceptsPartial() {
					return false; // works fully or not at all
				}

				@Override
				public void onReceived(long received, long requested) {
				}
			});
		}
	}

	/** Energy priority of network devices: served before lamps and laptops (priority 0). */
	public static final int POWER_PRIORITY = 10;

	/**
	 * Whether the device has the power it needs to work: always for kinds that need none.
	 *
	 * @return whether it may be online
	 */
	public final boolean hasPower() { // final: a subclass must not change what keeps a device on the network
		return kind.consumption() == 0 || powered;
	}

	/**
	 * SYNC phase: records whether the grid fully supplied the device this tick. A change takes the
	 * device offline or back online in the next NETWORK phase (its configuration, cables and
	 * address reservation are kept, as for an unloaded chunk), and shows on the block.
	 */
	@Override
	public BlockState mirror(BlockState current, dev.nextech.core.energy.NodeStatus status, dev.nextech.mod.energy.EnergyWorld world) {
		if (kind.consumption() == 0) {
			return current;
		}
		boolean now = status.requested() > 0 && status.received() >= status.requested();
		if (now != powered) {
			powered = now;
			boolean endpoint = kind.device().role() == dev.nextech.api.network.NetworkRole.ENDPOINT;
			deviceId().ifPresent(id -> NexTechRuntime.network().ifPresent(n -> n.powerChanged(id, now, endpoint)));
		}
		if (current.getProperties().stream().anyMatch(p -> p == NetworkBlock.POWERED)) {
			return current.setValue(NetworkBlock.POWERED, now);
		}
		return current.hasProperty(TerminalBlock.ONLINE) ? current.setValue(TerminalBlock.ONLINE, now) : current;
	}

	/** @return this device's network information, if it is a network device now */
	protected Optional<NetworkDeviceInfo> info() {
		Optional<DeviceId> id = deviceId();
		Optional<NetworkEngine> engine = NexTechRuntime.network().map(n -> n.engine());
		if (id.isEmpty() || engine.isEmpty()) {
			return Optional.empty();
		}
		return engine.get().info(id.get());
	}

	/**
	 * Describes the device's network status.
	 *
	 * @param sink receives label/value lines
	 */
	public void describe(BiConsumer<String, String> sink) {
		Optional<NetworkDeviceInfo> found = info();
		if (found.isEmpty()) {
			sink.accept("network", deviceId().isPresent() ? "joining..." : "starting...");
			return;
		}
		NetworkDeviceInfo info = found.get();
		long need = kind.consumption();
		sink.accept("status", info.online() ? "online" : hasPower() ? "offline" : "offline: no power");
		if (need > 0) {
			sink.accept("power", powered ? "on, using " + need + " FE/t"
					: "NONE: needs " + need + " FE/t from a fuelled generator, battery or energy cable touching it");
		}
		if (kind == NetworkKind.ROUTER) {
			for (LanGroupInfo group : info.lanGroups()) {
				String face = group.ref().group() < FACES.length ? FACES[group.ref().group()] : "group " + group.ref().group();
				sink.accept(face, group.subnet().map(s -> s + " (router " + s.firstHost() + ")").orElse("no subnet yet")
						+ ", " + (isLinked(info, group.ref().group()) ? "cabled" : "no cable"));
			}
			return;
		}
		sink.accept("address", info.address().map(Object::toString).orElse(info.state().name().toLowerCase(Locale.ROOT).replace('_', ' ')));
		List<String> ports = new ArrayList<>();
		for (InterfaceInfo iface : info.interfaces()) {
			if (iface.kind() == InterfaceKind.WIRED) {
				if (!iface.links().isEmpty()) {
					ports.add(kind == NetworkKind.SWITCH ? FACES[iface.ref().index() % FACES.length] : "cable");
				}
			} else if (iface.kind() == InterfaceKind.WIRELESS_AP) {
				sink.accept("wireless", iface.wireless().map(w -> "\"" + w.name() + "\"" + (w.key().isPresent() ? " (secured)" : " (open)")
						+ ", " + iface.links().size() + " clients").orElse("no network"));
			} else if (iface.kind() == InterfaceKind.WIRELESS_CLIENT) {
				if (!iface.activeLinks().isEmpty()) {
					ports.add("wireless");
				}
			}
		}
		sink.accept("connected", ports.isEmpty() ? "nothing" : String.join(", ", ports));
	}

	private static boolean isLinked(NetworkDeviceInfo info, int group) {
		return info.interfaces().stream().anyMatch(i -> i.lanGroup() == group && !i.links().isEmpty());
	}

	/**
	 * Whether a player may configure this device: an operator (level 2) or its recorded owner. An
	 * unowned device needs an operator (fail closed).
	 *
	 * @param player the player
	 * @return whether allowed
	 */
	public boolean mayConfigure(ServerPlayer player) {
		if (player.hasPermissions(2)) {
			return true;
		}
		Optional<DeviceId> id = deviceId();
		return id.isPresent() && NexTechRuntime.devices().flatMap(d -> d.find(id.get())).flatMap(DeviceInfo::owner)
				.filter(player.getUUID()::equals).isPresent();
	}

	/**
	 * Applies an in-world setting: on an access point a Name Tag sets an open network with that name
	 * and a Paper sets the key; on a terminal a Paper sets the key it presents.
	 *
	 * @param player the player
	 * @param nameTag whether the item is a Name Tag (else Paper)
	 * @param text    the item's custom name
	 * @return the message for the player
	 */
	public String configure(ServerPlayer player, boolean nameTag, String text) {
		if (!mayConfigure(player)) {
			return "Only the owner or an operator can configure this";
		}
		Optional<DeviceId> id = deviceId();
		Optional<NetworkEngine> engine = NexTechRuntime.network().map(n -> n.engine());
		if (id.isEmpty() || engine.isEmpty()) {
			return "Not on the network yet";
		}
		if (kind == NetworkKind.LAPTOP && this instanceof LaptopBlockEntity laptop) {
			if (text.length() > WirelessNetworkConfig.MAX_KEY_LENGTH) {
				return "A key has at most " + WirelessNetworkConfig.MAX_KEY_LENGTH + " characters";
			}
			laptop.setState(laptop.state().withWifiKey(Optional.of(text)));
			return "Laptop wireless key set";
		}
		if (kind == NetworkKind.TERMINAL && this instanceof TerminalBlockEntity terminal) {
			Optional<String> key = TerminalBlockEntity.validKey(text);
			if (key.isEmpty()) {
				return "A key has 1-" + WirelessNetworkConfig.MAX_KEY_LENGTH + " characters";
			}
			terminal.setKey(key);
			return "Terminal wireless key set";
		}
		InterfaceRef ap = new InterfaceRef(id.get(), NetworkKind.ACCESS_POINT.accessPointInterface());
		Optional<WirelessNetworkConfig> current = engine.get().interfaceInfo(ap).flatMap(InterfaceInfo::wireless);
		WirelessNetworkConfig config;
		try {
			if (nameTag) {
				config = WirelessNetworkConfig.open(text);
			} else {
				config = WirelessNetworkConfig.secured(current.map(WirelessNetworkConfig::name).orElse("NexTech"), text);
			}
		} catch (IllegalArgumentException e) {
			return e.getMessage();
		}
		NetworkConfigResult result = engine.get().setWirelessNetwork(ap, config);
		if (result != NetworkConfigResult.OK) {
			return "Not changed: " + result.name().toLowerCase(Locale.ROOT).replace('_', ' ');
		}
		return nameTag ? "Wireless network \"" + text + "\" (open)" : "Wireless network \"" + config.name() + "\" secured with the paper's key";
	}

	/**
	 * Shows the status to a player in chat.
	 *
	 * @param player the player
	 */
	public void showStatus(ServerPlayer player) {
		player.sendSystemMessage(Component.translatable("block.nextech." + kind.id()).withStyle(ChatFormatting.AQUA));
		describe((label, value) -> player.sendSystemMessage(Component.literal(" " + label + ": ").withStyle(ChatFormatting.GRAY)
				.append(Component.literal(value).withStyle(ChatFormatting.WHITE))));
	}
}
