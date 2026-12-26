package dev.bellum.net;

import dev.bellum.Bellum;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record AimC2S(boolean aims) implements CustomPacketPayload {
	public static final Type<AimC2S> TYPE = new Type<>(Bellum.id("aim"));
	public static final StreamCodec<RegistryFriendlyByteBuf, AimC2S> CODEC = StreamCodec.composite(ByteBufCodecs.BOOL, AimC2S::aims, AimC2S::new);

	@Override
	public Type<AimC2S> type() {
		return TYPE;
	}
}
