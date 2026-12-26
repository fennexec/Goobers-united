package dev.bellum.net;

import dev.bellum.Bellum;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

/** The trigger is pulled. @param way where the barrel points */
public record FireC2S(Vec3 way) implements CustomPacketPayload {
	public static final Type<FireC2S> TYPE = new Type<>(Bellum.id("fire"));
	public static final StreamCodec<RegistryFriendlyByteBuf, FireC2S> CODEC = StreamCodec.composite(Vec3.STREAM_CODEC, FireC2S::way, FireC2S::new);

	@Override
	public Type<FireC2S> type() {
		return TYPE;
	}
}
