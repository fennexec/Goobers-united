package dev.nextech.mod.content.network;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.core.data.MigrationChain;
import dev.nextech.mod.device.state.DeviceStateSpec;
import net.minecraft.nbt.Tag;

import java.util.Optional;

/**
 * A terminal's settings, kept in its M1 device state.
 *
 * @param channel   redstone channel, 0–15: a redstone pulse into a terminal pulses every reachable
 *                  terminal on the same channel
 * @param wifiKey   the key it presents to secured wireless networks
 */
public record TerminalState(int channel, Optional<String> wifiKey) {
	/** Number of redstone channels. */
	public static final int CHANNELS = 16;

	public static final Codec<TerminalState> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.intRange(0, CHANNELS - 1).fieldOf("channel").forGetter(TerminalState::channel),
			Codec.string(1, 64).optionalFieldOf("wifi_key").forGetter(TerminalState::wifiKey)
	).apply(i, TerminalState::new));

	public static final DeviceStateSpec<TerminalState> SPEC = new DeviceStateSpec<>(NetworkKind.TERMINAL.type().id(), CODEC,
			() -> new TerminalState(0, Optional.empty()), MigrationChain.<Tag>builder("terminal_state", 1).build());

	/** @return the state with the next channel */
	public TerminalState nextChannel() {
		return new TerminalState((channel + 1) % CHANNELS, wifiKey);
	}
}
