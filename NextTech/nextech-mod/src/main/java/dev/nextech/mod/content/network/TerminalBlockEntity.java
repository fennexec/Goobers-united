package dev.nextech.mod.content.network;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.DeliveryResult;
import dev.nextech.api.network.Message;
import dev.nextech.api.network.MessageHandler;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.MessageReceiver;
import dev.nextech.api.network.NetworkEndpoint;
import dev.nextech.api.network.SendReceipt;
import dev.nextech.core.capability.SimpleCapabilityContainer;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.network.NetworkBlocks;
import dev.nextech.mod.network.NetworkWorld;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * A terminal: a network endpoint that answers pings and turns redstone pulses into messages to the
 * other terminals on its channel. Handlers look the terminal up by device id when a message arrives,
 * so they hold no block entity.
 */
public final class TerminalBlockEntity extends NetworkBlockEntity {
	/** Ping request; payload {@code <player uuid>|<sent game time>}. */
	public static final NamespacedId PING = NamespacedId.of("nextech", "ping");
	/** Ping reply; the request's payload echoed. */
	public static final NamespacedId PONG = NamespacedId.of("nextech", "pong");
	/** Redstone signal; payload is the channel number. */
	public static final NamespacedId SIGNAL = NamespacedId.of("nextech", "signal");
	/** At most this many terminals (the nearest online ones) are pinged or signalled at once. */
	public static final int MAX_TARGETS = 64;

	private static final Map<NamespacedId, MessageHandler> HANDLERS = Map.of(
			PING, message -> at(message).ifPresent(t -> t.onPing(message)),
			PONG, message -> at(message).ifPresent(t -> t.onPong(message)),
			SIGNAL, message -> at(message).ifPresent(t -> t.onSignal(message)));
	private static final MessageReceiver RECEIVER = () -> HANDLERS;

	private @Nullable NetworkEndpoint endpoint;

	public TerminalBlockEntity(BlockPos pos, BlockState state) {
		super(NetworkContent.TERMINAL_BLOCK_ENTITY, pos, state);
	}

	@Override
	protected void buildCapabilities(SimpleCapabilityContainer.Builder builder) {
		super.buildCapabilities(builder);
		builder.add(NexTechCapabilities.MESSAGE_RECEIVER, RECEIVER);
		builder.add(NexTechCapabilities.NETWORK_SENDER, attached -> this.endpoint = attached);
	}

	private static Optional<TerminalBlockEntity> at(Message message) {
		return NexTechRuntime.devices().flatMap(d -> d.liveHost(message.destination()))
				.filter(TerminalBlockEntity.class::isInstance).map(TerminalBlockEntity.class::cast);
	}

	private Optional<NetworkEndpoint> endpoint() {
		return Optional.ofNullable(endpoint).filter(NetworkEndpoint::isValid);
	}

	/** @return the terminal's settings */
	public TerminalState settings() {
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		Optional<DeviceId> id = deviceId();
		if (devices.isEmpty() || id.isEmpty()) {
			return TerminalState.SPEC.defaults().get();
		}
		return devices.get().states().get(id.get(), TerminalState.SPEC);
	}

	/**
	 * Replaces the terminal's settings.
	 *
	 * @param state the settings
	 * @return whether they were stored
	 */
	public boolean setSettings(TerminalState state) {
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		Optional<DeviceId> id = deviceId();
		if (devices.isEmpty() || id.isEmpty()) {
			return false;
		}
		devices.get().states().put(id.get(), TerminalState.SPEC, state);
		return true;
	}

	@Override
	public void describe(BiConsumer<String, String> sink) {
		super.describe(sink);
		sink.accept("redstone channel", Integer.toString(settings().channel()));
	}

	// ------------------------------------------------------------------ player actions

	void cycleChannel(ServerPlayer player) {
		TerminalState next = settings().nextChannel();
		if (setSettings(next)) {
			player.displayClientMessage(Component.literal("Terminal redstone channel: " + next.channel()), true);
		}
	}

	/**
	 * Pings every other terminal; replies and failures are reported to the player.
	 *
	 * @param player the player
	 */
	public void pingAll(ServerPlayer player) {
		Optional<NetworkEndpoint> ep = endpoint();
		if (ep.isEmpty()) {
			player.sendSystemMessage(Component.literal(" Not on a network yet: connect it with a cable or bring it near an access point.")
					.withStyle(ChatFormatting.YELLOW));
			return;
		}
		List<DeviceId> targets = otherTerminals(-1);
		if (targets.isEmpty()) {
			player.sendSystemMessage(Component.literal(" No other terminals to ping.").withStyle(ChatFormatting.GRAY));
			return;
		}
		MinecraftServer server = player.level().getServer();
		UUID who = player.getUUID();
		MessagePayload payload = MessagePayload.ofUtf8(who + "|" + server.overworld().getGameTime());
		player.sendSystemMessage(Component.literal(" Pinging " + targets.size() + " terminal(s)...").withStyle(ChatFormatting.GRAY));
		for (DeviceId target : targets) {
			String where = where(target);
			SendReceipt receipt = ep.get().send(target, PING, payload, (id, result) -> {
				if (result != DeliveryResult.DELIVERED) {
					tell(server, who, Component.literal(" " + where + ": " + explain(result)).withStyle(ChatFormatting.RED));
				}
			});
			if (!receipt.result().accepted()) {
				player.sendSystemMessage(Component.literal(" " + where + ": not sent (" + receipt.result().name().toLowerCase(Locale.ROOT)
						.replace('_', ' ') + ")").withStyle(ChatFormatting.RED));
			}
		}
	}

	/** Sends a redstone signal to every other terminal on this terminal's channel. */
	void sendSignal() {
		Optional<NetworkEndpoint> ep = endpoint();
		if (ep.isEmpty()) {
			return;
		}
		int channel = settings().channel();
		MessagePayload payload = MessagePayload.ofUtf8(Integer.toString(channel));
		for (DeviceId target : otherTerminals(channel)) {
			ep.get().send(target, SIGNAL, payload);
		}
	}

	// ------------------------------------------------------------------ messages

	private void onPing(Message message) {
		pulse();
		endpoint().ifPresent(ep -> ep.send(message.source(), PONG, message.payload()));
	}

	private void onPong(Message message) {
		String[] parts = message.payload().asUtf8().split("\\|");
		if (parts.length != 2 || !(getLevel() instanceof ServerLevel level)) {
			return;
		}
		try {
			UUID who = UUID.fromString(parts[0]);
			long ticks = level.getServer().overworld().getGameTime() - Long.parseLong(parts[1]);
			tell(level.getServer(), who, Component.literal(" Reply from " + message.sourceAddress() + " (" + where(message.source()) + ") in "
					+ ticks + " ticks").withStyle(ChatFormatting.GREEN));
		} catch (IllegalArgumentException e) {
			// not one of ours
		}
	}

	private void onSignal(Message message) {
		if (message.payload().asUtf8().equals(Integer.toString(settings().channel()))) {
			pulse();
		}
	}

	private void pulse() {
		if (getLevel() instanceof ServerLevel level && getBlockState().getBlock() instanceof TerminalBlock block) {
			block.pulse(level, getBlockPos());
		}
	}

	// ------------------------------------------------------------------ helpers

	/**
	 * The other online terminals, nearest first, at most {@link #MAX_TARGETS}.
	 *
	 * @param channel only terminals on this redstone channel, or -1 for all
	 */
	private List<DeviceId> otherTerminals(int channel) {
		List<DeviceId> out = new ArrayList<>();
		Optional<DeviceId> self = deviceId();
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		Optional<NetworkBlocks> blocks = NexTechRuntime.network().flatMap(NetworkWorld::blocks);
		if (devices.isEmpty() || blocks.isEmpty()) {
			return out;
		}
		for (DeviceId id : blocks.get().onlineTerminals()) {
			if (self.filter(id::equals).isEmpty()
					&& (channel < 0 || devices.get().states().get(id, TerminalState.SPEC).channel() == channel)) {
				out.add(id);
			}
		}
		BlockPos here = getBlockPos();
		out.sort(java.util.Comparator.comparingDouble(id -> devices.get().liveHost(id)
				.filter(h -> h.getLevel() == getLevel()).map(h -> h.getBlockPos().distSqr(here)).orElse(Double.MAX_VALUE)));
		return out.size() > MAX_TARGETS ? new ArrayList<>(out.subList(0, MAX_TARGETS)) : out;
	}

	private static String where(DeviceId id) {
		return NexTechRuntime.devices().flatMap(d -> d.find(id)).map(DeviceInfo::location)
				.map(TerminalBlockEntity::format).orElse("terminal " + id.uuid().toString().substring(0, 8));
	}

	private static String format(DeviceLocation l) {
		return "terminal at " + l.x() + " " + l.y() + " " + l.z();
	}

	private static String explain(DeliveryResult result) {
		return switch (result) {
			case DESTINATION_UNAVAILABLE -> "offline or unloaded";
			case DESTINATION_NO_ADDRESS, SOURCE_NO_ADDRESS -> "no address (needs a router, or a cable to one)";
			case NO_ROUTE, UNMANAGED_NETWORK -> "unreachable (not on a connected network)";
			default -> result.name().toLowerCase(Locale.ROOT).replace('_', ' ');
		};
	}

	private static void tell(MinecraftServer server, UUID who, Component text) {
		ServerPlayer player = server.getPlayerList().getPlayer(who);
		if (player != null) {
			player.sendSystemMessage(text);
		}
	}
}
