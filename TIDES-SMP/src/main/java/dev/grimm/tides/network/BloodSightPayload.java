package dev.grimm.tides.network;

import dev.grimm.tides.TidesSMP;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;

/** Server to the bearer alone: which entities to outline for the next moment. */
public record BloodSightPayload(List<Integer> entities) implements CustomPacketPayload {
	public static final Type<BloodSightPayload> TYPE = new Type<>(TidesSMP.id("blood_sight"));
	public static final StreamCodec<ByteBuf, BloodSightPayload> CODEC = ByteBufCodecs.VAR_INT
			.apply(ByteBufCodecs.list()).map(BloodSightPayload::new, payload -> new ArrayList<>(payload.entities()));

	@Override
	public Type<BloodSightPayload> type() {
		return TYPE;
	}
}
