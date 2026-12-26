package dev.malady.hunting;

import dev.malady.Malady;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** From a client that treats a pet by hand: how well it went, 0 to 1, or less than 0 if it gave up. */
public record PetResultPayload(float well) implements CustomPacketPayload {
	public static final Type<PetResultPayload> TYPE = new Type<>(Malady.id("pet_result"));
	public static final StreamCodec<ByteBuf, PetResultPayload> CODEC = ByteBufCodecs.FLOAT.map(PetResultPayload::new, PetResultPayload::well);

	@Override
	public Type<PetResultPayload> type() {
		return TYPE;
	}
}
