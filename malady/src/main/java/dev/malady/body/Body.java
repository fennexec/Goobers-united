package dev.malady.body;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** The state of a player's body. Immutable: change it with {@link Bodies#update}, which also saves and syncs it. */
public final class Body {
	private static final BodyStat[] STATS = BodyStat.values();

	/** A new, healthy body. */
	public static final Body HEALTHY = new Body(initialValues());

	/** Saved by stat id. A stat missing from an older save gets its initial value, and an unknown one is skipped. */
	public static final Codec<Body> CODEC = Codec.unboundedMap(Codec.STRING, Codec.FLOAT).xmap(Body::fromMap, Body::toMap);

	public static final StreamCodec<ByteBuf, Body> STREAM_CODEC = StreamCodec.of(
			(buffer, body) -> {
				for (float value : body.values) {
					buffer.writeFloat(value);
				}
			},
			buffer -> {
				float[] values = new float[STATS.length];
				for (int i = 0; i < values.length; i++) {
					values[i] = STATS[i].clamp(buffer.readFloat());
				}
				return new Body(values);
			});

	private final float[] values;

	private Body(float[] values) {
		this.values = values;
	}

	public float get(BodyStat stat) {
		return values[stat.ordinal()];
	}

	/** Whether someone else would notice no difference. */
	boolean looksLike(Body other) {
		for (BodyStat stat : STATS) {
			float step = switch (stat) {
				case TEMPERATURE, FEVER -> 0.1f;
				case STAMINA -> 5;
				default -> 1;
			};
			if (Math.abs(get(stat) - other.get(stat)) >= step) {
				return false;
			}
		}
		return true;
	}

	/** This body with one value changed, kept within the stat's limits. */
	public Body with(BodyStat stat, float value) {
		float[] changed = values.clone();
		changed[stat.ordinal()] = stat.clamp(value);
		return new Body(changed);
	}

	/** This body with an amount added to a value. */
	public Body add(BodyStat stat, float amount) {
		return with(stat, get(stat) + amount);
	}

	private static float[] initialValues() {
		float[] values = new float[STATS.length];
		for (BodyStat stat : STATS) {
			values[stat.ordinal()] = stat.initial();
		}
		return values;
	}

	private static Body fromMap(Map<String, Float> saved) {
		float[] values = initialValues();
		for (BodyStat stat : STATS) {
			Float value = saved.get(stat.id());
			if (value != null) {
				values[stat.ordinal()] = stat.clamp(value);
			}
		}
		return new Body(values);
	}

	private Map<String, Float> toMap() {
		Map<String, Float> map = new HashMap<>();
		for (BodyStat stat : STATS) {
			map.put(stat.id(), get(stat));
		}
		return map;
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof Body body && Arrays.equals(values, body.values);
	}

	@Override
	public int hashCode() {
		return Arrays.hashCode(values);
	}

	@Override
	public String toString() {
		return "Body" + toMap();
	}
}
