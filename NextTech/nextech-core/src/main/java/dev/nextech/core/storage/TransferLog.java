package dev.nextech.core.storage;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A laptop's transfer records (M10): its outgoing transfers and the incoming ones it stored, at most
 * {@link #MAX_RECORDS} (the oldest finished ones go first; one being sent or waiting is never dropped), at most
 * {@link #MAX_ACTIVE} being sent at once and {@link #MAX_QUEUED} put in the queue for a laptop that is away. Every change goes through {@link TransferState#canBecome}.
 *
 * <p>Confirmations are matched on the transfer id <em>and</em> the authenticated device that sent
 * them: only the intended destination completes an outgoing transfer, and a cancelled or completed
 * one never changes again.
 */
public final class TransferLog {
	/** Most records kept. */
	public static final int MAX_RECORDS = 32;
	/** Most outgoing transfers being sent at once. */
	public static final int MAX_ACTIVE = 4;
	/** Most outgoing transfers a player may have waiting for a laptop that is not reachable. */
	public static final int MAX_QUEUED = 8;
	/** How long a transfer may wait before it fails, ticks: an hour, as for messages. */
	public static final long LIFETIME = 72_000;
	/** Reason when a transfer waited too long. */
	public static final String EXPIRED = "not delivered in time";
	/** Automatic sends of one try before it waits for want of a confirmation. */
	public static final int MAX_ATTEMPTS = 3;
	/** Reason given to transfers that were being sent when the laptop's state was last saved. */
	public static final String INTERRUPTED = "interrupted by a restart: will try again";
	/** Reason when no confirmation came. */
	public static final String NO_CONFIRMATION = "no confirmation from the other laptop";

	private final List<Transfer> records = new ArrayList<>();

	private TransferLog() {
	}

	/** @return an empty log */
	public static TransferLog empty() {
		return new TransferLog();
	}

	/**
	 * A log from saved records: repeated ones dropped, the newest {@link #MAX_RECORDS} kept, and a
	 * transfer that was being sent waits to be sent again ({@link #INTERRUPTED}).
	 *
	 * @param saved saved records, oldest first
	 * @return the log
	 */
	public static TransferLog load(List<Transfer> saved) {
		TransferLog log = new TransferLog();
		Set<String> seen = new HashSet<>();
		List<Transfer> kept = new ArrayList<>();
		int waiting = 0;
		for (int i = saved.size() - 1; i >= 0 && kept.size() < MAX_RECORDS; i--) {
			Transfer t = saved.get(i);
			if (seen.add(key(t.outgoing(), t.peer(), t.id()))) {
				boolean open = t.state() == TransferState.SENDING || t.state() == TransferState.QUEUED;
				if (open && ++waiting > MAX_ACTIVE + MAX_QUEUED) {
					kept.add(0, t.to(TransferState.FAILED, "queue limit on load", t.created()));
				} else {
					kept.add(0, t.state() == TransferState.SENDING ? t.to(TransferState.QUEUED, INTERRUPTED, t.created()) : t);
				}
			}
		}
		log.records.addAll(kept);
		return log;
	}

	/**
	 * The live log of records already loaded (no change: a transfer being sent stays so).
	 *
	 * @param records the records, as {@link #export} gave them
	 * @return the log
	 */
	public static TransferLog restore(List<Transfer> records) {
		TransferLog log = new TransferLog();
		log.records.addAll(records.subList(Math.max(0, records.size() - MAX_RECORDS), records.size()));
		return log;
	}

	private static String key(boolean outgoing, UUID peer, UUID id) {
		return (outgoing ? "o:" : "i:" + peer + ":") + id;
	}

	/** @return the records, oldest first */
	public List<Transfer> list() {
		return List.copyOf(records);
	}

	/** @return the outgoing transfers being sent */
	public List<Transfer> active() {
		return records.stream().filter(t -> t.outgoing() && t.state() == TransferState.SENDING).toList();
	}

	/** @return the outgoing transfers waiting for their destination, oldest first */
	public List<Transfer> waiting() {
		return records.stream().filter(t -> t.outgoing() && t.state() == TransferState.QUEUED).toList();
	}

	/** @return this laptop's outgoing transfer with this id */
	public Optional<Transfer> outgoing(UUID id) {
		return records.stream().filter(t -> t.outgoing() && t.id().equals(id)).findFirst();
	}

	/** @return the incoming transfer with this id from this (authenticated) device */
	public Optional<Transfer> incoming(UUID from, UUID id) {
		return records.stream().filter(t -> !t.outgoing() && t.peer().equals(from) && t.id().equals(id)).findFirst();
	}

	/**
	 * Starts an outgoing transfer of a file.
	 *
	 * @param id       a new transfer id
	 * @param to       the destination device (already checked to be a laptop that may get it)
	 * @param toName   its name, for display
	 * @param file     the file
	 * @param name     the name at the destination (untrusted: trimmed, checked)
	 * @param away     why it cannot be sent now (it waits), or "" to send it now
	 * @param time     game time
	 * @return the transfer, or why not
	 */
	public Started start(UUID id, UUID to, String toName, StoredFile file, String name, String away, long time) {
		String clean = StoredFile.trim(name);
		Optional<String> bad = StoredFile.nameProblem(clean);
		if (bad.isPresent()) {
			return new Started(Optional.empty(), bad.get());
		}
		if (outgoing(id).isPresent()) {
			return new Started(Optional.empty(), "that transfer id is already used");
		}
		boolean wait = !away.isEmpty();
		if (wait && waiting().size() >= MAX_QUEUED) {
			return new Started(Optional.empty(), MAX_QUEUED + " files are waiting already: cancel one first");
		}
		if (!wait && active().size() >= MAX_ACTIVE) {
			return new Started(Optional.empty(), "already sending " + MAX_ACTIVE + " files: wait for one to finish");
		}
		Transfer t = new Transfer(id, true, to, toName, file.id(), file.revision(), clean, file.format(), file.size(),
				wait ? TransferState.QUEUED : TransferState.SENDING, away, 0, time, 0);
		add(t);
		return new Started(Optional.of(t), "");
	}

	/**
	 * What {@link #start} did.
	 *
	 * @param transfer the transfer, if started
	 * @param refusal  why not
	 */
	public record Started(Optional<Transfer> transfer, String refusal) {
	}

	/**
	 * Records an incoming transfer whose file is stored (call after storing it).
	 *
	 * @param t the record ({@link TransferState#COMPLETED}, incoming)
	 */
	public void received(Transfer t) {
		if (t.outgoing() || incoming(t.peer(), t.id()).isPresent()) {
			throw new IllegalArgumentException("not a new incoming transfer");
		}
		add(t);
	}

	private void add(Transfer t) {
		records.add(t);
		while (records.size() > MAX_RECORDS) {
			for (int i = 0; i < records.size(); i++) {
				if (records.get(i).state() != TransferState.SENDING && records.get(i).state() != TransferState.QUEUED) {
					records.remove(i);
					break;
				}
			}
		}
	}

	private boolean change(UUID id, TransferState next, String why, long time) {
		for (int i = 0; i < records.size(); i++) {
			Transfer t = records.get(i);
			if (t.outgoing() && t.id().equals(id)) {
				if (!t.state().canBecome(next)) {
					return false;
				}
				records.set(i, t.to(next, why, time));
				return true;
			}
		}
		return false;
	}

	/**
	 * A confirmation that the destination stored the file: completes the transfer if {@code from} is
	 * its destination and it is being sent or failed (a late confirmation still proves the file is
	 * there). A cancelled or completed transfer, another device, or an unknown id: nothing changes.
	 *
	 * @param id   the transfer id
	 * @param from the authenticated device that confirmed
	 * @param time game time
	 * @return whether it completed now
	 */
	public boolean confirm(UUID id, UUID from, long time) {
		return outgoing(id).filter(t -> t.peer().equals(from)).isPresent() && change(id, TransferState.COMPLETED, "", time);
	}

	/**
	 * The destination refused the file (no room, name taken, invalid): fails a transfer being sent or waiting.
	 *
	 * @param id     the transfer id
	 * @param from   the authenticated device that refused (must be the destination)
	 * @param reason its reason (untrusted text: shown, never interpreted)
	 * @param time   game time
	 * @return whether it failed now
	 */
	public boolean refuse(UUID id, UUID from, String reason, long time) {
		return outgoing(id).filter(t -> t.peer().equals(from) && t.state() != TransferState.FAILED).isPresent()
				&& change(id, TransferState.FAILED, "refused: " + reason, time);
	}

	/** Lets a transfer being sent wait and be tried again later (unreachable, no confirmation, switched off...). */
	public boolean hold(UUID id, String reason, long time) {
		return outgoing(id).filter(t -> t.state() == TransferState.SENDING).isPresent() && change(id, TransferState.QUEUED, reason, time);
	}

	/**
	 * Sends a waiting transfer now.
	 *
	 * @return the transfer, if it was waiting and room allows another active one
	 */
	public Optional<Transfer> resume(UUID id, long time) {
		if (active().size() >= MAX_ACTIVE || outgoing(id).filter(t -> t.state() == TransferState.QUEUED).isEmpty()) {
			return Optional.empty();
		}
		change(id, TransferState.SENDING, "", time);
		return outgoing(id);
	}

	/**
	 * Fails the transfers that waited longer than {@link #LIFETIME}.
	 *
	 * @return them
	 */
	public List<Transfer> expire(long time) {
		List<Transfer> late = waiting().stream().filter(t -> time - t.created() >= LIFETIME).toList();
		late.forEach(t -> change(t.id(), TransferState.FAILED, EXPIRED, time));
		return late;
	}

	/** Fails a transfer being sent or waiting, for a reason found here (the file changed, the laptop is gone...). */
	public boolean fail(UUID id, String reason, long time) {
		return change(id, TransferState.FAILED, reason, time);
	}

	/** Cancels a transfer being sent or waiting; it never completes afterwards. */
	public boolean cancel(UUID id, long time) {
		return change(id, TransferState.CANCELLED, "cancelled", time);
	}

	/**
	 * Tries a failed transfer again (same id: a destination that already stored it confirms again
	 * without storing it twice).
	 *
	 * @param away why it cannot be sent now (it waits), or "" to send it now
	 * @return the transfer, if it was failed and room allows another one
	 */
	public Optional<Transfer> retry(UUID id, String away, long time) {
		boolean wait = !away.isEmpty();
		if ((wait ? waiting().size() >= MAX_QUEUED : active().size() >= MAX_ACTIVE) || outgoing(id).filter(t -> t.state() == TransferState.FAILED).isEmpty()) {
			return Optional.empty();
		}
		change(id, wait ? TransferState.QUEUED : TransferState.SENDING, away, time);
		return outgoing(id);
	}

	/**
	 * Notes that a transfer being sent was sent once more.
	 *
	 * @return the transfer, if it is being sent
	 */
	public Optional<Transfer> sent(UUID id) {
		for (int i = 0; i < records.size(); i++) {
			Transfer t = records.get(i);
			if (t.outgoing() && t.id().equals(id) && t.state() == TransferState.SENDING) {
				records.set(i, t.sentOnce());
				return Optional.of(records.get(i));
			}
		}
		return Optional.empty();
	}

	/** @return a copy of the records, for saving */
	public List<Transfer> export() {
		return new ArrayList<>(records);
	}
}
