package dev.malady.agility;

import dev.malady.Malady;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** From a client: it goes down on the floor, or gets up. */
public record CrawlPayload(boolean down) implements CustomPacketPayload {
	public static final Type<CrawlPayload> TYPE = new Type<>(Malady.id("crawl"));
	public static final StreamCodec<RegistryFriendlyByteBuf, CrawlPayload> CODEC = ByteBufCodecs.BOOL.<RegistryFriendlyByteBuf>cast().map(CrawlPayload::new, CrawlPayload::down);

	@Override
	public Type<CrawlPayload> type() {
		return TYPE;
	}
}
