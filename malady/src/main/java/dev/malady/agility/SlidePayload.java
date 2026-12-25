package dev.malady.agility;

import dev.malady.Malady;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** From a client: it slides over the ground, or not any more. */
public record SlidePayload(boolean slides, float yaw, boolean fast) implements CustomPacketPayload {
	public static final Type<SlidePayload> TYPE = new Type<>(Malady.id("slide"));
	public static final StreamCodec<RegistryFriendlyByteBuf, SlidePayload> CODEC = StreamCodec.composite(ByteBufCodecs.BOOL, SlidePayload::slides, ByteBufCodecs.FLOAT, SlidePayload::yaw, ByteBufCodecs.BOOL,
			SlidePayload::fast, SlidePayload::new);

	@Override
	public Type<SlidePayload> type() {
		return TYPE;
	}
}
