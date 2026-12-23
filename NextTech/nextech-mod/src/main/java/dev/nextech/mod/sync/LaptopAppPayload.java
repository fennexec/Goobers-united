package dev.nextech.mod.sync;

import dev.nextech.mod.laptop.AppView;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server → client: what an open laptop app shows ({@link AppView}). Sent to the one player using
 * the app, after each of their actions and in answer to the screen's refresh.
 *
 * @param pos  the laptop
 * @param app  the app's id
 * @param view the view
 */
public record LaptopAppPayload(BlockPos pos, String app, AppView view) implements CustomPacketPayload {
	/** Payload type id. */
	public static final Type<LaptopAppPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("nextech", "laptop_app"));
	/** Stream codec. */
	public static final StreamCodec<FriendlyByteBuf, LaptopAppPayload> CODEC = CustomPacketPayload.codec(LaptopAppPayload::write, LaptopAppPayload::read);

	private void write(FriendlyByteBuf buf) {
		buf.writeBlockPos(pos);
		buf.writeUtf(app, 64);
		view.write(buf);
	}

	private static LaptopAppPayload read(FriendlyByteBuf buf) {
		return new LaptopAppPayload(buf.readBlockPos(), buf.readUtf(64), AppView.read(buf));
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
