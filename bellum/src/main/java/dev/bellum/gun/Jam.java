package dev.bellum.gun;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ByIdMap;
import net.minecraft.util.StringRepresentable;

/** Why a gun does not go on shooting. Each looks different and is cleared by a movement of its own. */
public enum Jam implements StringRepresentable {
	NONE("none", null),
	/** The spent case did not get out and stands up in the opening. */
	STUCK("stuck", Handling.CLEAR_STUCK),
	/** The next round has run against the barrel, and the slide pushes on it. It counts as the one in the chamber. */
	FEED("feed", Handling.CLEAR_FEED),
	/** The hammer fell too weakly: a click and no shot. The round is still good. */
	DUD("dud", Handling.RACK);

	public static final Codec<Jam> CODEC = StringRepresentable.fromEnum(Jam::values);
	public static final StreamCodec<ByteBuf, Jam> STREAM_CODEC = ByteBufCodecs.idMapper(ByIdMap.continuous(Jam::ordinal, values(), ByIdMap.OutOfBoundsStrategy.ZERO), Jam::ordinal);

	private final String name;
	private final Handling clearing;

	Jam(String name, Handling clearing) {
		this.name = name;
		this.clearing = clearing;
	}

	/** What hands have to do about it; null for none. */
	public Handling clearing() {
		return clearing;
	}

	@Override
	public String getSerializedName() {
		return name;
	}
}
