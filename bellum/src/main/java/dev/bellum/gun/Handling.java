package dev.bellum.gun;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ByIdMap;

/** What hands do with a gun, how long it takes and when what happens, in ticks. The movements are in tools/animations.py. */
public enum Handling {
	RELOAD("reload", 33, 11, 23, -1, -1),
	RELOAD_EMPTY("reload_empty", 39, 11, 23, -1, 31),
	/** Takes the magazine out, for whoever has no other one. */
	UNLOAD("unload", 24, 11, -1, -1, -1),
	RACK("rack", 17, -1, -1, 7, 11),
	CHECK("check", 54, -1, -1, -1, -1),
	SAFETY("safety", 6, -1, -1, -1, -1),
	DRAW("draw", 13, -1, -1, -1, -1),
	/** Turns the opening to the eyes and pulls the slide until the stuck case falls out. */
	CLEAR_STUCK("clear_stuck", 29, -1, -1, 16, 21),
	/** After a look: magazine out, slide back, magazine in, slide forward. */
	CLEAR_FEED("clear_feed", 61, 18, 45, 26, 53);

	public static final StreamCodec<ByteBuf, Handling> STREAM_CODEC = ByteBufCodecs.idMapper(ByIdMap.continuous(Handling::ordinal, values(), ByIdMap.OutOfBoundsStrategy.ZERO), Handling::ordinal);

	private final String animation;
	private final int ticks;
	private final int magazineOut;
	private final int magazineIn;
	private final int slideBack;
	private final int slideForward;

	Handling(String animation, int ticks, int magazineOut, int magazineIn, int slideBack, int slideForward) {
		this.animation = animation;
		this.ticks = ticks;
		this.magazineOut = magazineOut;
		this.magazineIn = magazineIn;
		this.slideBack = slideBack;
		this.slideForward = slideForward;
	}

	public String animation() {
		return animation;
	}

	public int ticks() {
		return ticks;
	}

	/** -1 if it never happens, as with the others. */
	public int magazineOut() {
		return magazineOut;
	}

	public int magazineIn() {
		return magazineIn;
	}

	public int slideBack() {
		return slideBack;
	}

	public int slideForward() {
		return slideForward;
	}
}
