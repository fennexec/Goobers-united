package dev.malady.injury;

import net.minecraft.util.StringRepresentable;

/** What covers a wound. Worlds are saved with the ids: never rename one. */
public enum Dressing implements StringRepresentable {
	NONE("none", 1, 0),
	RAG("rag", 0.4f, 20),
	BANDAGE("bandage", 0.2f, 0),
	/** Pressed deep into a wound. */
	GAUZE("gauze", 0.25f, 0),
	/** Lets air out of the chest, but not in. */
	SEAL("seal", 0.8f, 0),
	/** Around a limb. It must not stay for long, see {@link Care#strain}. */
	TOURNIQUET("tourniquet", 0.03f, 0);

	public static final StringRepresentable.EnumCodec<Dressing> CODEC = StringRepresentable.fromEnum(Dressing::values);

	private final String id;
	private final float flow;
	private final float dirt;

	Dressing(String id, float flow, float dirt) {
		this.id = id;
		this.flow = flow;
		this.dirt = dirt;
	}

	@Override
	public String getSerializedName() {
		return id;
	}

	/** The part of the bleeding it lets through. */
	float flow() {
		return flow;
	}

	/** How dirty a new one is, %. */
	float dirt() {
		return dirt;
	}
}
