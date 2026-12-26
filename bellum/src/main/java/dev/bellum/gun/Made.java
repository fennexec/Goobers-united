package dev.bellum.gun;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * How well a gun is made, each from 0 to 100.
 *
 * @param barrel how straight it shoots
 * @param fit    how smoothly slide, frame and spring work together
 */
public record Made(int barrel, int fit) {
	/** From the creative tab. */
	public static final Made SOUND = new Made(75, 75);
	private static final Codec<Integer> PART = Codec.intRange(0, 100);
	public static final Codec<Made> CODEC = RecordCodecBuilder.create(instance -> instance.group(PART.fieldOf("barrel").forGetter(Made::barrel), PART.fieldOf("fit").forGetter(Made::fit)).apply(instance, Made::new));
	public static final StreamCodec<ByteBuf, Made> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Made::barrel, ByteBufCodecs.VAR_INT, Made::fit, Made::new);

	/** Degrees that a bullet goes astray, usually: 0.02 with the best barrel, half a degree with the worst. */
	public float spread() {
		return 0.02f + 0.48f * (float) Math.pow(1 - barrel / 100f, 1.4);
	}

	/** How many times as often it jams as a sound one: from 0.6 to 4. */
	public float jams() {
		return (float) Math.pow(2.5, (75 - fit) / 50f);
	}

	/** rough, sound, fine or precise. */
	public static String grade(int part) {
		return part < 45 ? "rough" : part < 78 ? "sound" : part < 93 ? "fine" : "precise";
	}
}
