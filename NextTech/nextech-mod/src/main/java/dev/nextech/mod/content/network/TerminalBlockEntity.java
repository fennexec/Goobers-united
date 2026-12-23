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
		return at(message.destination());
	}

	private static Optional<TerminalBlockEntity> at(DeviceId id) {
		return NexTechRuntime.devices().flatMap(d -> d.liveHost(id))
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

	/**
	 * Sets the redstone channel (the laptop's Device Manager; sneak-use cycles it).
	 *
	 * @param channel 0 to {@link TerminalState#CHANNELS} - 1
	 * @return whether it was valid and stored
	 */
	public boolean setChannel(int channel) {
		if (channel < 0 || channel >= TerminalState.CHANNELS) {
			return false;
		}
		return setSettings(new TerminalState(channel, settings().wifiKey()));
	}

	/**
	 * Checks a wireless key as a player typed it: control and colour characters removed, then 1 to
	 * {@link dev.nextech.api.network.WirelessNetworkConfig#MAX_KEY_LENGTH} characters.
	 *
	 * @param typed the text
	 * @return the key, or empty if it is not a valid key
	 */
	public static Optional<String> validKey(String typed) {
		StringBuilder out = new StringBuilder();
		typed.codePoints().filter(c -> !Character.isISOControl(c) && c != '\u00a7').forEach(out::appendCodePoint);
		String key = out.toString().strip();
		return key.isEmpty() || key.length() > dev.nextech.api.network.WirelessNetworkConfig.MAX_KEY_LENGTH ? Optional.empty() : Optional.of(key);
	}

	/**
	 * Sets or clears the key it presents to secured wireless networks (the same setting as a
	 * renamed Paper or {@code /nextech net terminal ... key}).
	 *
	 * @param key the key (already valid, see {@link #validKey}), or empty to clear it
	 * @return whether it was stored
	 */
	public boolean setKey(Optional<String> key) {
		return setSettings(new TerminalState(settings().channel(), key));
	}

	@Override
	public void describe(BiConsumer<String, String> sink) {
		super.describe(sink);
		sink.accept("redstone channel", Integer.toString(settings().channel()));
	}

	// ------------------------------------------------------------------ the console on its screen

	/** NBT and update-tag key of the console. */
	public static final String KEY_CONSOLE = "nextech:console";
	/** Lines the screen shows. */
	public static final int CONSOLE_LINES = 8;
	/** Longest line. */
	public static final int CONSOLE_WIDTH = 40;
	private static final com.mojang.serialization.Codec<List<String>> CONSOLE = com.mojang.serialization.Codec.STRING.listOf();
	/** Oldest first; each line starts with its colour: {@code w} plain, {@code g} good, {@code r} bad, {@code a} signal. */
	private List<String> console = List.of();

	/** @return the console's lines (both sides), oldest first; the first character is the colour */
	public List<String> console() {
		return console;
	}

	/** A place as the narrow screen shows it: a laptop's name, a terminal's coordinates. */
	private static String brief(String where) {
		return where.replaceFirst("^(laptop |terminal at )", "");
	}

	private void print(char colour, String line) {
		List<String> next = new ArrayList<>(console);
		next.add(colour + (line.length() > CONSOLE_WIDTH ? line.substring(0, CONSOLE_WIDTH) : line));
		console = List.copyOf(next.subList(Math.max(0, next.size() - CONSOLE_LINES), next.size()));
		setChanged();
		syncToClients(); // the game sends it at most once a tick
	}

	@Override
	protected void loadAdditional(net.minecraft.world.level.storage.ValueInput input) {
		super.loadAdditional(input);
		List<String> lines = input.read(KEY_CONSOLE, CONSOLE).orElse(List.of()).stream().filter(l -> !l.isEmpty()).toList();
		console = List.copyOf(lines.subList(Math.max(0, lines.size() - CONSOLE_LINES), lines.size()));
	}

	@Override
	protected void saveAdditional(net.minecraft.world.level.storage.ValueOutput output) {
		super.saveAdditional(output);
		if (!console.isEmpty()) {
			output.store(KEY_CONSOLE, CONSOLE, console);
		}
	}

	@Override
	public net.minecraft.nbt.CompoundTag getUpdateTag(net.minecraft.core.HolderLookup.Provider registries) {
		net.minecraft.nbt.CompoundTag tag = super.getUpdateTag(registries);
		if (!console.isEmpty()) {
			tag.store(KEY_CONSOLE, CONSOLE, console);
		}
		return tag;
	}

	// ------------------------------------------------------------------ player actions

	void cycleChannel(ServerPlayer player) {
		TerminalState next = settings().nextChannel();
		if (setSettings(next)) {
			player.displayClientMessage(Component.literal("Terminal redstone channel: " + next.channel()), true);
			print('w', "> channel " + next.channel());
		}
	}

	/**
	 * Pings every other terminal; replies and failures are reported to the player.
	 *
	 * @param player the player
	 */
	public void pingAll(ServerPlayer player) {
		Optional<NetworkEndpoint> ep = endpoint();
		print('w', "> ping");
		if (ep.isEmpty()) {
			print('r', "not on a network");
			player.sendSystemMessage(Component.literal(" Not on a network yet: connect it with a cable or bring it near an access point.")
					.withStyle(ChatFormatting.YELLOW));
			return;
		}
		List<DeviceId> targets = otherTerminals(-1);
		if (targets.isEmpty()) {
			print('w', "nobody to ping");
			player.sendSystemMessage(Component.literal(" No other terminals or laptops to ping.").withStyle(ChatFormatting.GRAY));
			return;
		}
		MinecraftServer server = player.level().getServer();
		UUID who = player.getUUID();
		DeviceId self = deviceId().orElseThrow(); // it has an endpoint, so it is bound
		MessagePayload payload = MessagePayload.ofUtf8(who + "|" + server.overworld().getGameTime());
		player.sendSystemMessage(Component.literal(" Pinging " + targets.size() + " device(s)...").withStyle(ChatFormatting.GRAY));
		for (DeviceId target : targets) {
			String where = where(target);
			SendReceipt receipt = ep.get().send(target, PING, payload, (id, result) -> {
				if (result != DeliveryResult.DELIVERED) {
					at(self).ifPresent(t -> t.print('r', "no reply: " + brief(where)));
					tell(server, who, Component.literal(" " + where + ": " + explain(result)).withStyle(ChatFormatting.RED));
				}
			});
			if (!receipt.result().accepted()) {
				print('r', "not sent: " + brief(where));
				player.sendSystemMessage(Component.literal(" " + where + ": not sent (" + receipt.result().name().toLowerCase(Locale.ROOT)
						.replace('_', ' ') + ")").withStyle(ChatFormatting.RED));
			}
		}
	}

	/** Sends a redstone signal to every other terminal on this terminal's channel. */
	void sendSignal() {
		sendSignal(settings().channel(), TerminalBlock.PULSE_TICKS);
	}

	/** What a signal attempt did. */
	public enum SignalResult {
		/** Sent to the terminals on the channel (possibly none). */
		SENT,
		/** The terminal has no power. */
		NO_POWER,
		/** The terminal is not on a network. */
		NOT_ON_NETWORK
	}

	/**
	 * Sends a redstone signal on a channel to every other reachable terminal on it, as a redstone
	 * pulse into this terminal does (the same message and the same receivers), with a pulse length.
	 * Used by redstone input (own channel, default length) and by redstone automations.
	 *
	 * @param channel 0 to {@link TerminalState#CHANNELS} - 1
	 * @param ticks   pulse length at the receivers, 1 to {@link TerminalBlock#MAX_PULSE_TICKS}
	 * @param sent    receives the number of terminals sent to (may be null)
	 * @return what happened
	 */
	public SignalResult sendSignal(int channel, int ticks, java.util.function.IntConsumer sent) {
		return sendSignal(channel, ticks, sent, false);
	}

	/**
	 * {@link #sendSignal(int, int, java.util.function.IntConsumer)}, marking a signal sent by a redstone
	 * automation (payload {@code <channel>:<ticks>:a}): it pulses the receivers like any signal but
	 * starts no event automation there, so automations cannot trigger each other.
	 *
	 * @param channel   the channel
	 * @param ticks     the pulse length
	 * @param sent      receives the number of terminals sent to (may be null)
	 * @param automated whether an automation sends it
	 * @return what happened
	 */
	public SignalResult sendSignal(int channel, int ticks, java.util.function.IntConsumer sent, boolean automated) {
		Optional<NetworkEndpoint> ep = endpoint();
		if (!hasPower()) { // an unpowered terminal sends nothing
			return SignalResult.NO_POWER;
		}
		if (ep.isEmpty()) {
			return SignalResult.NOT_ON_NETWORK;
		}
		int length = Math.max(1, Math.min(TerminalBlock.MAX_PULSE_TICKS, ticks));
		// the plain channel number for the default length, as before (older receivers read only that)
		MessagePayload payload = MessagePayload.ofUtf8(automated ? channel + ":" + length + ":a"
				: length == TerminalBlock.PULSE_TICKS ? Integer.toString(channel) : channel + ":" + length);
		int count = 0;
		for (DeviceId target : otherTerminals(channel)) {
			if (ep.get().send(target, SIGNAL, payload).result().accepted()) {
				count++;
			}
		}
		print('a', "signal sent on channel " + channel);
		if (sent != null) {
			sent.accept(count);
		}
		return SignalResult.SENT;
	}

	private SignalResult sendSignal(int channel, int ticks) {
		return sendSignal(channel, ticks, null);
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
			print('g', message.sourceAddress() + "  " + ticks + " ticks");
			tell(level.getServer(), who, Component.literal(" Reply from " + message.sourceAddress() + " (" + where(message.source()) + ") in "
					+ ticks + " ticks").withStyle(ChatFormatting.GREEN));
		} catch (IllegalArgumentException e) {
			// not one of ours
		}
	}

	/**
	 * Payload {@code <channel>} (default length), {@code <channel>:<ticks>}, or {@code <channel>:<ticks>:a}
	 * (sent by an automation); anything else is ignored. A signal on this terminal's channel pulses it;
	 * if it was not sent by an automation it is also a <em>reception</em> for event automations (one
	 * message, one event).
	 */
	private void onSignal(Message message) {
		String[] parts = message.payload().asUtf8().split(":", -1);
		try {
			int channel = Integer.parseInt(parts[0]);
			int ticks = parts.length >= 2 ? Integer.parseInt(parts[1]) : TerminalBlock.PULSE_TICKS;
			boolean automated = parts.length == 3 && parts[2].equals("a");
			if ((parts.length <= 2 || automated) && channel == settings().channel() && ticks >= 1 && ticks <= TerminalBlock.MAX_PULSE_TICKS) {
				pulse(ticks);
				print('a', "signal on channel " + channel);
				if (!automated) {
					deviceId().ifPresent(id -> dev.nextech.mod.automation.Automations.get().ifPresent(s -> s.signalReceived(id, channel, message.id())));
				}
			}
		} catch (NumberFormatException e) {
			// not a signal of ours
		}
	}

	private void pulse() {
		pulse(TerminalBlock.PULSE_TICKS);
	}

	private void pulse(int ticks) {
		if (getLevel() instanceof ServerLevel level && getBlockState().getBlock() instanceof TerminalBlock block) {
			block.pulse(level, getBlockPos(), ticks);
		}
	}

	@Override
	protected void onBound(DeviceId id, boolean idChanged) {
		super.onBound(id, idChanged);
		if (getLevel() instanceof ServerLevel level && getBlockState().getBlock() instanceof TerminalBlock block) {
			block.recoverPulse(level, getBlockPos());
		}
	}

	// ------------------------------------------------------------------ helpers

	/**
	 * The other online terminals (and, for pings, laptops), nearest first, at most {@link #MAX_TARGETS}.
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
		for (DeviceId id : channel < 0 ? blocks.get().onlineEndpoints() : blocks.get().onlineTerminals()) {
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
		Optional<LaptopBlockEntity> laptop = NexTechRuntime.devices().flatMap(d -> d.liveHost(id))
				.filter(LaptopBlockEntity.class::isInstance).map(LaptopBlockEntity.class::cast);
		if (laptop.isPresent()) {
			return "laptop " + laptop.get().hostname();
		}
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
