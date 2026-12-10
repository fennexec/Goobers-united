package dev.nextech.mod.content.network;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.core.data.MigrationChain;
import dev.nextech.mod.device.state.DeviceStateSpec;
import net.minecraft.nbt.Tag;

/**
 * A router block's M1 device state.
 *
 * @param facesConfigured whether every face was given an automatic subnet once (a new router does
 *                        this when it first joins; later choices made by command are kept)
 */
public record RouterState(boolean facesConfigured) {
	public static final Codec<RouterState> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.BOOL.fieldOf("faces_configured").forGetter(RouterState::facesConfigured)
	).apply(i, RouterState::new));

	public static final DeviceStateSpec<RouterState> SPEC = new DeviceStateSpec<>(NetworkKind.ROUTER.type().id(), CODEC,
			() -> new RouterState(false), MigrationChain.<Tag>builder("router_state", 1).build());
}
