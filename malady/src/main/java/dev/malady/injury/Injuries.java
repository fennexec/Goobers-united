package dev.malady.injury;

import com.mojang.serialization.Codec;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Dynamic;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/** All wounds of a player. Immutable. */
public record Injuries(List<Injury> list) {
	private static final int MOST = 24;
	public static final Injuries NONE = new Injuries(List.of());
	/** Wounds of a mod that is gone are left out, and the others stay. */
	public static final Codec<Injuries> CODEC = Codec.either(Injury.CODEC, Codec.PASSTHROUGH).listOf()
			.xmap(all -> new Injuries(all.stream().flatMap(each -> each.left().stream()).toList()), injuries -> injuries.list.stream().map(Either::<Injury, Dynamic<?>>left).toList());
	public static final StreamCodec<ByteBuf, Injuries> STREAM_CODEC = Injury.STREAM_CODEC.apply(ByteBufCodecs.list()).map(Injuries::new, Injuries::list);

	public Injuries {
		list = List.copyOf(list);
	}

	/** With one more. Burns, frostbite, bruises and scratches of a part grow into one, others too when there are very many. */
	public Injuries with(Injury fresh) {
		boolean merges = fresh.type().merges() || list.size() >= MOST;
		List<Injury> next = new ArrayList<>(list);
		if (merges) {
			for (int i = 0; i < next.size(); i++) {
				Injury old = next.get(i);
				if (old.type() == fresh.type() && old.part() == fresh.part()) {
					next.set(i, old.worse(fresh));
					return new Injuries(next);
				}
			}
		}
		if (next.size() < MOST) {
			next.add(fresh);
		}
		return new Injuries(next);
	}

	Injuries map(UnaryOperator<Injury> change) {
		return new Injuries(list.stream().map(change).filter(injury -> injury.severity() > 0).toList());
	}

	/** Blood lost by all together, % a minute. */
	public float bleeding() {
		return (float) list.stream().mapToDouble(Injury::flow).sum();
	}

	/** The part of it that is seen. */
	public float bleedingOutside() {
		return (float) list.stream().filter(injury -> !injury.type().hidden()).mapToDouble(Injury::flow).sum();
	}

	/** The part that stays in the body, where no bandage reaches. */
	public float bleedingInside() {
		return (float) list.stream().filter(injury -> injury.type().hidden()).mapToDouble(Injury::flow).sum();
	}

	/** How much of the breath hurt lungs take, 0 to 1. */
	public float breathless() {
		return (float) list.stream().mapToDouble(Injury::breathless).max().orElse(0);
	}

	/** The most air that presses on a lung, 0 to 100. */
	public float pressed() {
		return (float) list.stream().filter(injury -> injury.type() == InjuryType.HURT_LUNG).mapToDouble(injury -> injury.care().strain()).max().orElse(0);
	}

	/** Without pain relief, 0 to 100. */
	public float pain() {
		return (float) Math.min(100, list.stream().mapToDouble(Injury::pain).sum());
	}

	/** How much of a part's use is lost, 0 to 1. */
	public float impairment(BodyPart part) {
		return (float) Math.min(1, list.stream().filter(injury -> injury.part() == part)
				.mapToDouble(Injury::impairment).sum());
	}

	/** The worst infection, 0 to 100. */
	public float infection() {
		return (float) list.stream().mapToDouble(injury -> injury.care().infection()).max().orElse(0);
	}

	/** With the wound at a position replaced. */
	public Injuries with(int index, Injury injury) {
		List<Injury> next = new ArrayList<>(list);
		next.set(index, injury);
		return new Injuries(next);
	}

	/** The severity of the worst broken bone, or 0. */
	public float broken(BodyPart... parts) {
		return (float) list.stream().filter(injury -> injury.type().bone() && (parts.length == 0 || List.of(parts).contains(injury.part())))
				.mapToDouble(Injury::severity).max().orElse(0);
	}
}
