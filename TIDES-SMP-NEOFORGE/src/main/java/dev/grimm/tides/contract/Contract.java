package dev.grimm.tides.contract;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * One agreement. Read it freely; only {@link ContractBook} changes it.
 *
 * <p>{@code revision} increases with every change to the wording, so that agreement is always
 * given to a particular version.</p>
 */
public final class Contract {

	/** An entry in the public record. */
	public record Event(long time, String text, Optional<UUID> player) {
		static final Codec<Event> CODEC = RecordCodecBuilder.create(i -> i.group(
				Codec.LONG.fieldOf("time").forGetter(Event::time),
				Codec.STRING.fieldOf("text").forGetter(Event::text),
				UUIDUtil.STRING_CODEC.optionalFieldOf("player").forGetter(Event::player)
		).apply(i, Event::new));
	}

	/** What a change to an active contract would do. */
	public enum ChangeType { ADD_TERM, REMOVE_TERM, CONSEQUENCES, CONDITION, DURATION, FULFILLED, BROKEN, EXPIRED }

	/** A change to an active contract that waits for every participant to acknowledge it. */
	public record Change(ChangeType type, String value, Set<UUID> agreed) {
		static final Codec<Change> CODEC = RecordCodecBuilder.create(i -> i.group(
				enumCodec(ChangeType.class).fieldOf("type").forGetter(Change::type),
				Codec.STRING.fieldOf("value").forGetter(Change::value),
				uuids().fieldOf("agreed").forGetter(Change::agreed)
		).apply(i, Change::new));
	}

	final int id;
	final String title;
	final UUID creator;
	final Set<UUID> parties;
	final Set<UUID> accepted;
	final Set<UUID> witnesses;
	final List<String> terms;
	String consequences;
	String condition;
	long durationMillis;
	/** Wall-clock time at which an active timed contract expires, or 0. */
	long expiresAt;
	ContractStatus status;
	int revision;
	@Nullable Change change;
	final List<Event> history;

	Contract(int id, String title, UUID creator) {
		this(id, title, creator, List.of(creator), List.of(), List.of(), List.of(), "", "", 0, 0,
				ContractStatus.PROPOSED, 1, Optional.empty(), List.of());
	}

	private Contract(int id, String title, UUID creator, java.util.Collection<UUID> parties,
			java.util.Collection<UUID> accepted, java.util.Collection<UUID> witnesses, List<String> terms,
			String consequences, String condition, long durationMillis, long expiresAt, ContractStatus status,
			int revision, Optional<Change> change, List<Event> history) {
		this.id = id;
		this.title = title;
		this.creator = creator;
		this.parties = new LinkedHashSet<>(parties);
		this.accepted = new LinkedHashSet<>(accepted);
		this.witnesses = new LinkedHashSet<>(witnesses);
		this.terms = new ArrayList<>(terms);
		this.consequences = consequences;
		this.condition = condition;
		this.durationMillis = durationMillis;
		this.expiresAt = expiresAt;
		this.status = status;
		this.revision = revision;
		this.change = change.orElse(null);
		this.history = new ArrayList<>(history);
	}

	public int id() { return id; }
	public String title() { return title; }
	public UUID creator() { return creator; }
	public Set<UUID> parties() { return Set.copyOf(parties); }
	public Set<UUID> accepted() { return Set.copyOf(accepted); }
	public Set<UUID> witnesses() { return Set.copyOf(witnesses); }
	public List<String> terms() { return List.copyOf(terms); }
	public String consequences() { return consequences; }
	public String condition() { return condition; }
	public long durationMillis() { return durationMillis; }
	public long expiresAt() { return expiresAt; }
	public ContractStatus status() { return status; }
	public int revision() { return revision; }
	public Optional<Change> change() { return Optional.ofNullable(change); }
	public List<Event> history() { return List.copyOf(history); }

	/** True if this player still has to accept the proposal or answer a pending change. */
	public boolean awaits(UUID player) {
		if (!parties.contains(player)) {
			return false;
		}
		return status == ContractStatus.PROPOSED && !accepted.contains(player)
				|| change != null && !change.agreed().contains(player);
	}

	private static Codec<Set<UUID>> uuids() {
		return UUIDUtil.STRING_CODEC.listOf().xmap(list -> new LinkedHashSet<>(list), List::copyOf);
	}

	private static <E extends Enum<E>> Codec<E> enumCodec(Class<E> type) {
		return Codec.STRING.comapFlatMap(name -> {
			for (E value : type.getEnumConstants()) {
				if (value.name().equals(name)) {
					return com.mojang.serialization.DataResult.success(value);
				}
			}
			return com.mojang.serialization.DataResult.error(() -> "Unknown value " + name);
		}, Enum::name);
	}

	static final Codec<Contract> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.INT.fieldOf("id").forGetter(Contract::id),
			Codec.STRING.fieldOf("title").forGetter(Contract::title),
			UUIDUtil.STRING_CODEC.fieldOf("creator").forGetter(Contract::creator),
			uuids().fieldOf("parties").forGetter(c -> c.parties),
			uuids().fieldOf("accepted").forGetter(c -> c.accepted),
			uuids().fieldOf("witnesses").forGetter(c -> c.witnesses),
			Codec.STRING.listOf().fieldOf("terms").forGetter(c -> c.terms),
			Codec.STRING.fieldOf("consequences").forGetter(Contract::consequences),
			Codec.STRING.fieldOf("condition").forGetter(Contract::condition),
			Codec.LONG.fieldOf("duration").forGetter(Contract::durationMillis),
			Codec.LONG.fieldOf("expires_at").forGetter(Contract::expiresAt),
			enumCodec(ContractStatus.class).fieldOf("status").forGetter(Contract::status),
			Codec.INT.fieldOf("revision").forGetter(Contract::revision),
			Change.CODEC.optionalFieldOf("change").forGetter(Contract::change),
			Event.CODEC.listOf().fieldOf("history").forGetter(c -> c.history)
	).apply(i, Contract::new));
}
