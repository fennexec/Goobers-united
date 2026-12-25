package dev.malady.injury;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What is stuck in a wound.
 *
 * @param count  how many are seen; each is taken out for itself
 * @param missed how many were overlooked: nobody knows of them until the wound festers or does not heal, see {@link Injury#leftInside}
 */
public record Lodged(ForeignBody body, int count, int missed) {
	public static final int MOST = 12;
	public static final Lodged NOTHING = new Lodged(ForeignBody.ARROW, 0, 0);

	private static final Codec<ForeignBody> BODY = Codec.STRING.comapFlatMap(id -> {
		ForeignBody body = ForeignBody.byId(id);
		return body == null ? DataResult.error(() -> "Unknown foreign body " + id) : DataResult.success(body);
	}, body -> body.id().toString());
	/** Before there was more than arrows it was only yes or no. */
	static final Codec<Lodged> CODEC = Codec.withAlternative(RecordCodecBuilder.create(instance -> instance.group(
			BODY.fieldOf("body").forGetter(Lodged::body),
			Codec.INT.optionalFieldOf("count", 0).forGetter(Lodged::count),
			Codec.INT.optionalFieldOf("missed", 0).forGetter(Lodged::missed)
	).apply(instance, Lodged::new)), Codec.BOOL, Lodged::arrow);
	static final StreamCodec<ByteBuf, Lodged> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.STRING_UTF8.map(id -> {
				ForeignBody body = ForeignBody.byId(id);
				if (body == null) {
					throw new IllegalArgumentException("Unknown foreign body " + id + ": the server and the client need the same mods");
				}
				return body;
			}, body -> body.id().toString()), Lodged::body,
			ByteBufCodecs.VAR_INT, Lodged::count,
			ByteBufCodecs.VAR_INT, Lodged::missed,
			Lodged::new);

	public Lodged {
		count = Math.clamp(count, 0, MOST);
		missed = Math.clamp(missed, 0, MOST);
		body = count + missed == 0 ? ForeignBody.ARROW : body;
	}

	public static Lodged of(ForeignBody body, int count) {
		return new Lodged(body, count, 0);
	}

	static Lodged arrow(boolean one) {
		return one ? of(ForeignBody.ARROW, 1) : NOTHING;
	}

	/** Those of another wound come to it. If they differ, all count as what was there first. */
	Lodged and(Lodged more) {
		return count + missed == 0 ? more : new Lodged(body, count + more.count, missed + more.missed);
	}

	/** One less. Whoever is careless overlooks one of several small ones. */
	public Lodged take(boolean careful) {
		if (count == 0) {
			return new Lodged(body, 0, missed - 1);
		}
		int overlooked = !careful && body.shape().small() && count > 1 && missed == 0 ? 1 : 0;
		return new Lodged(body, count - 1 - overlooked, missed + overlooked);
	}

	float pain() {
		return Math.min(25, body.pain() * (count + missed * 0.5f));
	}
}
