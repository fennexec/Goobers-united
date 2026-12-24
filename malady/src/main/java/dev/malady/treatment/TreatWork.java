package dev.malady.treatment;

import dev.malady.Malady;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * What a hand does at a wound right now, so that everyone near sees it. A client tells it while treating by hand; the server passes it on.
 *
 * @param along    from the wound towards the lower end of the body part, in pixels of a skin
 * @param across   at a right angle to that: along x out of the wound
 * @param held     whether the hand touches the wound
 * @param progress of the treatment, 0 to 1
 */
public record TreatWork(float along, float across, boolean held, float progress) implements CustomPacketPayload {
	private static final float FAR = 5;
	public static final Type<TreatWork> TYPE = new Type<>(Malady.id("treat_work"));
	public static final StreamCodec<ByteBuf, TreatWork> CODEC = StreamCodec.composite(ByteBufCodecs.FLOAT, TreatWork::along, ByteBufCodecs.FLOAT, TreatWork::across,
			ByteBufCodecs.BOOL, TreatWork::held, ByteBufCodecs.FLOAT, TreatWork::progress, TreatWork::new);

	public TreatWork {
		along = within(along, -FAR, FAR);
		across = within(across, -FAR, FAR);
		progress = within(progress, 0, 1);
	}

	private static float within(float value, float min, float max) {
		return Float.isFinite(value) ? Math.clamp(value, min, max) : 0;
	}

	@Override
	public Type<TreatWork> type() {
		return TYPE;
	}
}
