package dev.nextech.mod.content.network;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.core.data.MigrationChain;
import dev.nextech.mod.device.state.DeviceStateSpec;
import net.minecraft.nbt.Tag;

/**
 * An access point's wireless range, kept in its M1 device state (M5-Q12). The wireless network
 * itself (name, key) is network configuration, kept by the network.
 *
 * @param range spherical range in blocks, same dimension only
 */
public record AccessPointState(int range) {
	public static final int MIN_RANGE = 8;
	public static final int MAX_RANGE = 256;
	public static final int DEFAULT_RANGE = 64;

	public static final Codec<AccessPointState> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.intRange(MIN_RANGE, MAX_RANGE).fieldOf("range").forGetter(AccessPointState::range)
	).apply(i, AccessPointState::new));

	public static final DeviceStateSpec<AccessPointState> SPEC = new DeviceStateSpec<>(NetworkKind.ACCESS_POINT.type().id(), CODEC,
			() -> new AccessPointState(DEFAULT_RANGE), MigrationChain.<Tag>builder("access_point_state", 1).build());
}
