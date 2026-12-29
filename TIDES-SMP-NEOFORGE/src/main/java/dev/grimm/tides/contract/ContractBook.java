package dev.grimm.tides.contract;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.grimm.tides.TidesSMP;
import net.minecraft.world.level.saveddata.SavedData;
import dev.grimm.tides.platform.SavedDataType;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Every contract of one world, saved to {@code <world>/data/tides/contracts.dat}, and all the
 * rules for changing them. Contracts are only a public record: nothing here enforces their terms.
 *
 * <p>Times are wall-clock milliseconds, passed in by the caller.</p>
 */
public class ContractBook extends SavedData {

	static final int VERSION = 1;
	public static final int MAX_TITLE = 64;
	public static final int MAX_TEXT = 200;
	public static final int MAX_TERMS = 20;

	public static final Codec<ContractBook> CODEC = RecordCodecBuilder.<ContractBook>create(i -> i.group(
			Codec.INT.fieldOf("version").validate(v -> v == VERSION ? DataResult.success(v)
					: DataResult.error(() -> "Unsupported contract data version " + v)).forGetter(b -> VERSION),
			Codec.INT.fieldOf("next_id").forGetter(b -> b.nextId),
			Contract.CODEC.listOf().fieldOf("contracts").forGetter(ContractBook::all)
	).apply(i, (version, nextId, contracts) -> {
		ContractBook book = new ContractBook();
		book.nextId = nextId;
		contracts.forEach(c -> book.contracts.put(c.id, c));
		return book;
	}));

	public static final SavedDataType<ContractBook> TYPE = new SavedDataType<>(
			TidesSMP.id("contracts"), ContractBook::new, CODEC, null);

	@Override
	public net.minecraft.nbt.CompoundTag save(net.minecraft.nbt.CompoundTag tag,
			net.minecraft.core.HolderLookup.Provider registries) {
		return TYPE.save(this, tag, registries);
	}

	private final Map<Integer, Contract> contracts = new TreeMap<>();
	private int nextId = 1;

	public List<Contract> all() {
		return new ArrayList<>(contracts.values());
	}

	public Optional<Contract> find(int id) {
		return Optional.ofNullable(contracts.get(id));
	}

	public Contract get(int id) {
		return find(id).orElseThrow(() -> new ContractException("There is no contract #" + id + "."));
	}

	// --- Writing a proposal. Only the creator may, and every edit withdraws all acceptances. ---

	public Contract create(UUID creator, String title, long now) {
		Contract contract = new Contract(nextId, text(title, MAX_TITLE, "title"), creator);
		nextId++;
		contracts.put(contract.id, contract);
		record(contract, now, "proposed the contract", creator);
		setDirty();
		return contract;
	}

	public void invite(int id, UUID actor, UUID player, long now) {
		Contract contract = draft(id, actor);
		if (!contract.parties.add(player)) {
			throw new ContractException("That player is already a participant.");
		}
		contract.witnesses.remove(player);
		edited(contract, now, "added a participant", player);
	}

	public void uninvite(int id, UUID actor, UUID player, long now) {
		Contract contract = draft(id, actor);
		if (player.equals(contract.creator) || !contract.parties.remove(player)) {
			throw new ContractException("That player cannot be removed from the participants.");
		}
		edited(contract, now, "removed a participant", player);
	}

	public void addWitness(int id, UUID actor, UUID player, long now) {
		Contract contract = draft(id, actor);
		if (contract.parties.contains(player)) {
			throw new ContractException("A participant cannot also be a witness.");
		}
		if (!contract.witnesses.add(player)) {
			throw new ContractException("That player is already a witness.");
		}
		edited(contract, now, "added a witness", player);
	}

	/** Make one edit to the wording of a proposal. Changes to active contracts use {@link #proposeChange}. */
	public void edit(int id, UUID actor, Contract.ChangeType type, String value, long now) {
		Contract contract = draft(id, actor);
		String checked = validate(contract, type, value);
		apply(contract, type, checked, now);
		edited(contract, now, describe(type, checked), actor);
	}

	public void withdraw(int id, UUID actor) {
		draft(id, actor);
		contracts.remove(id);
		setDirty();
	}

	// --- Answering a proposal ---

	public void accept(int id, UUID player, int revision, long now) {
		Contract contract = proposal(id, player, revision);
		if (contract.parties.size() < 2 || contract.terms.isEmpty() || contract.consequences.isEmpty()
				|| contract.durationMillis == 0 && contract.condition.isEmpty()) {
			throw new ContractException("The contract is incomplete. It needs another participant, a term, "
					+ "consequences, and a duration or end condition.");
		}
		if (!contract.accepted.add(player)) {
			throw new ContractException("You have already accepted.");
		}
		record(contract, now, "accepted", player);
		if (contract.accepted.containsAll(contract.parties)) {
			contract.status = ContractStatus.ACTIVE;
			contract.expiresAt = contract.durationMillis == 0 ? 0 : now + contract.durationMillis;
			record(contract, now, "All participants accepted. The deities witness the agreement.", null);
		}
		setDirty();
	}

	public void decline(int id, UUID player, long now) {
		Contract contract = get(id);
		requireParty(contract, player);
		requireStatus(contract, ContractStatus.PROPOSED);
		contract.accepted.remove(player);
		record(contract, now, "declined", player);
		setDirty();
	}

	// --- Changing an active contract. Nothing happens until every participant acknowledges it. ---

	public void proposeChange(int id, UUID player, Contract.ChangeType type, String value, long now) {
		Contract contract = get(id);
		requireParty(contract, player);
		requireStatus(contract, ContractStatus.ACTIVE);
		if (contract.change != null) {
			throw new ContractException("Another change is waiting. Agree to it or reject it first.");
		}
		String checked = validate(contract, type, value);
		contract.change = new Contract.Change(type, checked, new LinkedHashSet<>(List.of(player)));
		contract.revision++;
		record(contract, now, "asked to: " + describe(type, checked), player);
		setDirty();
	}

	public void agree(int id, UUID player, int revision, long now) {
		Contract contract = pending(id, player);
		requireRevision(contract, revision);
		if (!contract.change.agreed().add(player)) {
			throw new ContractException("You have already agreed.");
		}
		record(contract, now, "agreed to the change", player);
		if (contract.change.agreed().containsAll(contract.parties)) {
			Contract.Change change = contract.change;
			contract.change = null;
			apply(contract, change.type(), change.value(), now);
			contract.revision++;
			record(contract, now, "Acknowledged by all: " + describe(change.type(), change.value()), null);
		}
		setDirty();
	}

	public void reject(int id, UUID player, long now) {
		Contract contract = pending(id, player);
		contract.change = null;
		contract.revision++;
		record(contract, now, "rejected the change", player);
		setDirty();
	}

	/** Expire timed contracts whose time has run out, and return them. */
	public List<Contract> expire(long now) {
		List<Contract> expired = new ArrayList<>();
		for (Contract contract : contracts.values()) {
			if (contract.status == ContractStatus.ACTIVE && contract.expiresAt != 0 && contract.expiresAt <= now) {
				contract.status = ContractStatus.EXPIRED;
				contract.change = null;
				record(contract, now, "The duration ran out.", null);
				expired.add(contract);
				setDirty();
			}
		}
		return expired;
	}

	// --- Rules ---

	private Contract draft(int id, UUID actor) {
		Contract contract = get(id);
		if (!contract.creator.equals(actor)) {
			throw new ContractException("Only the creator can edit a proposal.");
		}
		requireStatus(contract, ContractStatus.PROPOSED);
		return contract;
	}

	private Contract proposal(int id, UUID player, int revision) {
		Contract contract = get(id);
		requireParty(contract, player);
		requireStatus(contract, ContractStatus.PROPOSED);
		requireRevision(contract, revision);
		return contract;
	}

	private Contract pending(int id, UUID player) {
		Contract contract = get(id);
		requireParty(contract, player);
		if (contract.change == null) {
			throw new ContractException("No change is waiting on this contract.");
		}
		return contract;
	}

	private static void requireParty(Contract contract, UUID player) {
		if (!contract.parties.contains(player)) {
			throw new ContractException("You are not a participant in this contract.");
		}
	}

	private static void requireStatus(Contract contract, ContractStatus status) {
		if (contract.status != status) {
			throw new ContractException("That is only possible while a contract is "
					+ status.name().toLowerCase(java.util.Locale.ROOT) + ".");
		}
	}

	private static void requireRevision(Contract contract, int revision) {
		if (contract.revision != revision) {
			throw new ContractException("The contract has changed. Read it again (revision "
					+ contract.revision + ").");
		}
	}

	/** Check a value for a change and return its stored form. */
	private static String validate(Contract contract, Contract.ChangeType type, String value) {
		return switch (type) {
			case ADD_TERM -> {
				if (contract.terms.size() >= MAX_TERMS) {
					throw new ContractException("A contract can have at most " + MAX_TERMS + " terms.");
				}
				yield text(value, MAX_TEXT, "term");
			}
			case REMOVE_TERM -> {
				int number = (int) number(value);
				if (number < 1 || number > contract.terms.size()) {
					throw new ContractException("There is no term " + value + ".");
				}
				if (contract.status == ContractStatus.ACTIVE && contract.terms.size() == 1) {
					throw new ContractException("An active contract needs at least one term.");
				}
				yield value;
			}
			case CONSEQUENCES -> text(value, MAX_TEXT, "consequences");
			case CONDITION -> text(value, MAX_TEXT, "condition");
			case DURATION -> {
				if (number(value) <= 0) {
					throw new ContractException("The duration must be positive.");
				}
				yield value;
			}
			case FULFILLED, BROKEN, EXPIRED -> "";
		};
	}

	private static void apply(Contract contract, Contract.ChangeType type, String value, long now) {
		switch (type) {
			case ADD_TERM -> contract.terms.add(value);
			case REMOVE_TERM -> contract.terms.remove((int) number(value) - 1);
			case CONSEQUENCES -> contract.consequences = value;
			case CONDITION -> {
				contract.condition = value;
				contract.durationMillis = 0;
				contract.expiresAt = 0;
			}
			case DURATION -> {
				contract.durationMillis = number(value);
				contract.condition = "";
				contract.expiresAt = contract.status == ContractStatus.ACTIVE ? now + contract.durationMillis : 0;
			}
			case FULFILLED -> contract.status = ContractStatus.FULFILLED;
			case BROKEN -> contract.status = ContractStatus.BROKEN;
			case EXPIRED -> contract.status = ContractStatus.EXPIRED;
		}
	}

	public static String describe(Contract.ChangeType type, String value) {
		return switch (type) {
			case ADD_TERM -> "add the term \"" + value + "\"";
			case REMOVE_TERM -> "remove term " + value;
			case CONSEQUENCES -> "set the consequences to \"" + value + "\"";
			case CONDITION -> "set the end condition to \"" + value + "\"";
			case DURATION -> "set the duration to " + Durations.format(Long.parseLong(value));
			case FULFILLED -> "record the contract as fulfilled";
			case BROKEN -> "record the contract as broken";
			case EXPIRED -> "record the contract as expired";
		};
	}

	private static long number(String value) {
		try {
			return Long.parseLong(value);
		} catch (NumberFormatException e) {
			throw new ContractException("Not a number: " + value);
		}
	}

	private static String text(String value, int max, String what) {
		String trimmed = value.strip();
		if (trimmed.isEmpty() || trimmed.length() > max) {
			throw new ContractException("The " + what + " must be 1 to " + max + " characters.");
		}
		return trimmed;
	}

	private void edited(Contract contract, long now, String what, UUID player) {
		contract.accepted.clear();
		contract.revision++;
		record(contract, now, what, player);
		setDirty();
	}

	private static void record(Contract contract, long now, String text, UUID player) {
		contract.history.add(new Contract.Event(now, text, Optional.ofNullable(player)));
	}
}
