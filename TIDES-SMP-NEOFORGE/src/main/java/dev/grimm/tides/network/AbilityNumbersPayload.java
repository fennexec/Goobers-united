package dev.grimm.tides.network;

import dev.grimm.tides.TidesSMP;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server to client on joining: its ability timers as JSON, so that the menu quotes the right ones. */
public record AbilityNumbersPayload(String json) implements CustomPacketPayload {
	public static final Type<AbilityNumbersPayload> TYPE = new Type<>(TidesSMP.id("ability_numbers"));
	public static final StreamCodec<ByteBuf, AbilityNumbersPayload> CODEC =
			ByteBufCodecs.STRING_UTF8.map(AbilityNumbersPayload::new, AbilityNumbersPayload::json);

	@Override
	public Type<AbilityNumbersPayload> type() {
		return TYPE;
	}
}
