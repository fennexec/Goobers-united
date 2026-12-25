package dev.grimm.tides.network;

import dev.grimm.tides.TidesSMP;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;

/** Server to client: show this Totem springing up, as a Totem of Undying does. */
public record TotemRevealPayload(ItemStack totem) implements CustomPacketPayload {
	public static final Type<TotemRevealPayload> TYPE = new Type<>(TidesSMP.id("totem_reveal"));
	public static final StreamCodec<RegistryFriendlyByteBuf, TotemRevealPayload> CODEC =
			ItemStack.STREAM_CODEC.map(TotemRevealPayload::new, TotemRevealPayload::totem);

	@Override
	public Type<TotemRevealPayload> type() {
		return TYPE;
	}
}
