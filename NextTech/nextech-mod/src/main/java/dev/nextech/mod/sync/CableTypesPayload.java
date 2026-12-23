package dev.nextech.mod.sync;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Server → client, on joining: which addon cable each cable layer is in this world, so that the client draws and names it.
 *
 * @param kinds the kind of each layer id, "" for none
 */
public record CableTypesPayload(List<String> kinds) implements CustomPacketPayload {
	/** Payload type id. */
	public static final Type<CableTypesPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("nextech", "cable_types"));
	/** Stream codec. */
	public static final StreamCodec<FriendlyByteBuf, CableTypesPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.stringUtf8(64).apply(ByteBufCodecs.list(8)), CableTypesPayload::kinds, CableTypesPayload::new);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
