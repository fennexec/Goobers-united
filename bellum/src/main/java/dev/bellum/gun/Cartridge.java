package dev.bellum.gun;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ByIdMap;
import net.minecraft.util.StringRepresentable;

/** What is fired. Worlds are saved with the ids: never rename one, and add new ones at the end. */
public enum Cartridge implements StringRepresentable {
	FMJ_9MM("9mm", 8, 360, 0.0016f, 1500, 1, false),
	/** Opens up in the body: it stays in and does more there, but is stopped sooner by everything else. */
	HOLLOW_9MM("9mm_hollow", 7.5f, 370, 0.0018f, 3000, 1.35f, true);

	public static final Codec<Cartridge> CODEC = StringRepresentable.fromEnum(Cartridge::values);
	public static final StreamCodec<ByteBuf, Cartridge> STREAM_CODEC = ByteBufCodecs.idMapper(ByIdMap.continuous(Cartridge::ordinal, values(), ByIdMap.OutOfBoundsStrategy.ZERO), Cartridge::ordinal);

	private final String id;
	/** Kilograms. */
	private final float mass;
	/** Blocks a tick at the muzzle; a block is a metre. */
	private final float speed;
	/** The part of its speed that air takes on each block. */
	private final float drag;
	/** Joules a body takes on each block. */
	private final float inBody;
	/** How much harder walls are for it than for a full metal jacket. */
	private final float inWalls;
	private final boolean opens;

	Cartridge(String id, float grams, float metresPerSecond, float drag, float inBody, float inWalls, boolean opens) {
		this.id = id;
		this.mass = grams / 1000;
		this.speed = metresPerSecond / 20;
		this.drag = drag;
		this.inBody = inBody;
		this.inWalls = inWalls;
		this.opens = opens;
	}

	@Override
	public String getSerializedName() {
		return id;
	}

	public float speed() {
		return speed;
	}

	public float drag() {
		return drag;
	}

	public float inBody() {
		return inBody;
	}

	public float inWalls() {
		return inWalls;
	}

	/** Whether it opens up in a body, and so breaks more easily. */
	public boolean opens() {
		return opens;
	}

	/** Joules at a speed in blocks a tick. */
	public double energy(double speed) {
		double perSecond = speed * 20;
		return 0.5 * mass * perSecond * perSecond;
	}

	/** Blocks a tick with so many joules. */
	public double speed(double energy) {
		return Math.sqrt(2 * Math.max(0, energy) / mass) / 20;
	}
}
