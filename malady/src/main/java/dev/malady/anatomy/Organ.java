package dev.malady.anatomy;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;

/** What lies inside of a body. Data packs name them by id: never rename one. */
public enum Organ implements StringRepresentable {
	BRAIN("brain", Kind.SOFT, 4, 0xE8A0A8),
	HEART("heart", Kind.SOFT, 3.2f, 0xD02020),
	RIGHT_LUNG("right_lung", Kind.SOFT, 1.6f, 0xF07F8C),
	LEFT_LUNG("left_lung", Kind.SOFT, 1.6f, 0xF07F8C),
	LIVER("liver", Kind.SOFT, 1.5f, 0x8A2B1E),
	STOMACH("stomach", Kind.SOFT, 1.1f, 0xD9A06A),
	GUTS("guts", Kind.SOFT, 1.1f, 0xC98A5A),
	RIGHT_KIDNEY("right_kidney", Kind.SOFT, 1.4f, 0x9C3A2E),
	LEFT_KIDNEY("left_kidney", Kind.SOFT, 1.4f, 0x9C3A2E),
	/** A large one, as in the neck and the thighs. */
	ARTERY("artery", Kind.SOFT, 1.8f, 0xFF3B30),
	/** With the nerves in it. */
	SPINE("spine", Kind.BONE, 2.2f, 0xEDE6C8),
	SKULL("skull", Kind.BONE, 1.3f, 0xF2ECD6),
	/** The whole cage: what goes through it may also pass between two ribs. */
	RIBS("ribs", Kind.BONE, 1, 0xE0D8B8),
	/** Of an arm or a leg. */
	BONE("bone", Kind.BONE, 1, 0xF2ECD6);

	private enum Kind {
		SOFT, BONE
	}

	public static final Codec<Organ> CODEC = StringRepresentable.fromEnum(Organ::values);

	private final String id;
	private final Kind kind;
	private final float gravity;
	private final int colour;

	Organ(String id, Kind kind, float gravity, int colour) {
		this.id = id;
		this.kind = kind;
		this.gravity = gravity;
		this.colour = colour;
	}

	@Override
	public String getSerializedName() {
		return id;
	}

	public boolean bone() {
		return kind == Kind.BONE;
	}

	/** By how much worse a hit in it is than one in plain muscle, for creatures that have nothing but Minecraft's health. */
	public float gravity() {
		return gravity;
	}

	/** Whether nobody survives a hit in it. */
	public boolean vital() {
		return this == BRAIN || this == HEART;
	}

	/** Where it is drawn, as 0xRRGGBB. */
	public int colour() {
		return colour;
	}
}
