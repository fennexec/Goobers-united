package dev.malady.injury;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;

/** How far a surgeon is with an organ. Once it is sewn, it is {@link Care#closed}. Worlds are saved with the ids: never rename one. */
public enum Surgery implements StringRepresentable {
	/** The skin over it is whole, or closed again. */
	NONE("none"),
	OPEN("open"),
	/** Open, and the bleeding is held by clamps. */
	CLAMPED("clamped");

	public static final Codec<Surgery> CODEC = StringRepresentable.fromEnum(Surgery::values);

	private final String id;

	Surgery(String id) {
		this.id = id;
	}

	@Override
	public String getSerializedName() {
		return id;
	}
}
