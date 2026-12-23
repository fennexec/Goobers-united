package dev.nextech.mod.content.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.Message;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.NetworkEndpoint;
import dev.nextech.core.storage.FileStore;
import dev.nextech.core.storage.StoredFile;
import dev.nextech.core.storage.Transfer;
import dev.nextech.core.storage.TransferLog;
import dev.nextech.core.storage.TransferState;
import dev.nextech.core.storage.TransferWire;
import dev.nextech.mod.laptop.notify.Notification;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * A laptop's files and file transfers on the server (M10). Every operation is checked here, against
 * the laptop's own state; the laptop keeps the result with {@link LaptopBlockEntity#setState}.
 *
 * <p>A file goes as one network message on {@link LaptopBlockEntity#FILE} to a laptop that is reachable
 * now, and is completed only by that laptop's answer on {@link LaptopBlockEntity#FILE_ACK}, which it
 * sends after storing the file. Without an answer the same transfer is sent again ({@link #RESEND_TICKS},
 * {@link TransferLog#MAX_ATTEMPTS} times). What cannot be sent or gets no answer waits on this laptop
 * ({@link TransferState#QUEUED}) and goes once the destination is reachable, with the same id, for up to
 * {@link TransferLog#LIFETIME} ticks; a saved contact's laptop may be away from the start. A receiver that
 * already stored a transfer answers "stored" again without storing a second copy. Only send times are kept
 * in memory; a restart or switching off lets the transfers being sent wait.
 */
final class LaptopFiles {
	/** Ticks between automatic sends of a transfer that got no answer. */
	static final int RESEND_TICKS = 100;
	/** Reason when the destination is not reachable. */
	static final String UNREACHABLE = "the other laptop is not reachable now";
	/** Ticks between looks for the destinations of waiting transfers. */
	private static final int LOOK_TICKS = 40;
	/** Wait after a laptop gave no answer, ticks: doubled each time. */
	private static final long FIRST_WAIT = 200;
	private static final long LONGEST_WAIT = 2_400;
	/** Reason when the source file changed or was deleted before the transfer completed. */
	static final String CHANGED = "the file changed or was deleted since it was sent: send it again";
	/** Notification target that opens the transfer list. */
	static final String TRANSFERS = "transfers";

	private final LaptopBlockEntity laptop;
	/** When each transfer being sent was last sent (memory only). */
	private final Map<UUID, Long> lastSent = new HashMap<>();
	/** Laptops that gave no answer: when to try them again, and the wait after that (memory only). */
	private final Map<UUID, long[]> backoff = new HashMap<>();
	private long looked;

	LaptopFiles(LaptopBlockEntity laptop) {
		this.laptop = laptop;
	}

	private long now() {
		return laptop.getLevel() != null ? laptop.getLevel().getGameTime() : 0;
	}

	private boolean keep(FileStore files) {
		return laptop.setState(laptop.state().withFiles(files));
	}

	private boolean keep(TransferLog log) {
		return laptop.setState(laptop.state().withTransfers(log));
	}

	// ------------------------------------------------------------------ local files

	/**
	 * Creates a text file.
	 *
	 * @param name its name (untrusted)
	 * @param text its text (untrusted)
	 * @return the file, if created
	 */
	Optional<StoredFile> create(String name, String text) {
		FileStore files = laptop.state().fileStore();
		FileStore.Result r = files.createText(newFileId(files), name, text, now());
		return finish(files, r, "Created ");
	}

	/**
	 * Creates a record file from this laptop's report.
	 *
	 * @param fields the report (built by the laptop)
	 * @return the file, if created
	 */
	Optional<StoredFile> createRecord(String base, List<StoredFile.Field> fields) {
		FileStore files = laptop.state().fileStore();
		FileStore.Result r = files.createRecord(newFileId(files), files.freeName(base), fields, now());
		return finish(files, r, "Saved ");
	}

	/**
	 * Creates a record file under exactly this name (M11.2 service reports): a name that is taken, or
	 * any other rule, refuses it; nothing is renamed, overwritten or evicted.
	 *
	 * @param name   the file name (untrusted)
	 * @param fields the record
	 * @return the result (the file, or why not)
	 */
	FileStore.Result createRecordNamed(String name, List<StoredFile.Field> fields) {
		FileStore files = laptop.state().fileStore();
		FileStore.Result r = files.createRecord(newFileId(files), name, fields, now());
		finish(files, r, "Saved ");
		return r;
	}

	private Optional<StoredFile> finish(FileStore files, FileStore.Result r, String verb) {
		if (!r.done()) {
			laptop.logLine("File not saved: " + r.refusal());
			return Optional.empty();
		}
		keep(files);
		laptop.logLine(verb + r.file().get().name());
		return r.file();
	}

	private static UUID newFileId(FileStore files) {
		UUID id = UUID.randomUUID();
		while (files.get(id).isPresent()) {
			id = UUID.randomUUID();
		}
		return id;
	}

	/** Renames a file of this laptop. */
	boolean rename(UUID file, String name) {
		FileStore files = laptop.state().fileStore();
		FileStore.Result r = files.rename(file, name, now());
		if (!r.done()) {
			laptop.logLine("Not renamed: " + r.refusal());
			return false;
		}
		keep(files);
		laptop.logLine("Renamed to " + r.file().get().name());
		return true;
	}

	/** Replaces a text file's text (all or nothing). */
	boolean write(UUID file, String text) {
		FileStore files = laptop.state().fileStore();
		FileStore.Result r = files.write(file, text, now());
		if (!r.done()) {
			laptop.logLine("Not saved: " + r.refusal());
			return false;
		}
		keep(files);
		laptop.logLine("Saved " + r.file().get().name());
		return true;
	}

	/** Deletes a file of this laptop. Transfers that send it fail when they next need it. */
	boolean delete(UUID file) {
		FileStore files = laptop.state().fileStore();
		Optional<StoredFile> f = files.get(file);
		if (f.isEmpty() || !files.delete(file)) {
			return false;
		}
		keep(files);
		laptop.logLine("Deleted " + f.get().name());
		return true;
	}

	// ------------------------------------------------------------------ sending

	/**
	 * Sends a file to a laptop that is reachable now, or lets it wait for a contact's laptop that is not.
	 *
	 * @param file the file (untrusted id: must be one of this laptop's)
	 * @param to   the destination (untrusted: must be a reachable laptop or a contact whose laptop still exists, checked here)
	 * @param name its name at the destination (untrusted)
	 * @return the transfer, if started
	 */
	Optional<Transfer> send(UUID file, UUID to, String name) {
		Optional<StoredFile> f = laptop.state().fileStore().get(file);
		if (f.isEmpty()) {
			laptop.logLine("Not sent: no such file");
			return Optional.empty();
		}
		Optional<String> toName = reachableLaptop(to);
		boolean now = toName.isPresent();
		if (!now) {
			toName = laptop.state().contactBook().get(to).filter(c -> !LaptopBlockEntity.gone(to)).map(c -> c.name());
			if (toName.isEmpty()) {
				laptop.logLine("Not sent: not reachable now, and not a contact to wait for");
				return Optional.empty();
			}
		}
		TransferLog log = laptop.state().transferLog();
		TransferLog.Started started = log.start(UUID.randomUUID(), to, toName.get(), f.get(), name, now ? "" : UNREACHABLE, now());
		if (started.transfer().isEmpty()) {
			laptop.logLine("Not sent: " + started.refusal());
			return Optional.empty();
		}
		keep(log);
		Transfer t = started.transfer().get();
		laptop.logLine(now ? "Sending " + f.get().name() + " to " + toName.get() : f.get().name() + " waits until " + toName.get() + " is reachable");
		if (now) {
			transmit(t);
		}
		return laptop.state().transferLog().outgoing(t.id());
	}

	/** @return the name of {@code device} if it is a laptop that is on and reachable now (never this one) */
	private Optional<String> reachableLaptop(UUID device) {
		if (laptop.deviceId().map(d -> d.uuid().equals(device)).orElse(true)) {
			return Optional.empty();
		}
		return laptop.peers().stream().filter(p -> p.laptop() && p.id().equals(device)).findFirst().map(p -> p.name());
	}

	/** Sends a transfer being sent once more; it waits if it cannot be sent now. */
	private void transmit(Transfer t) {
		TransferLog log = laptop.state().transferLog();
		Optional<StoredFile> f = laptop.state().fileStore().get(t.file()).filter(x -> x.revision() == t.revision());
		if (f.isEmpty()) {
			fail(log, t, CHANGED);
			return;
		}
		Optional<NetworkEndpoint> ep = laptop.networkEndpoint();
		if (ep.isEmpty() || !ep.get().send(new DeviceId(t.peer()), LaptopBlockEntity.FILE,
				MessagePayload.ofUtf8(TransferWire.file(t.id(), f.get(), t.name(), laptop.hostname()))).result().accepted()) {
			hold(log, t, UNREACHABLE);
			return;
		}
		log.sent(t.id());
		keep(log);
		lastSent.put(t.id(), now());
	}

	private void hold(TransferLog log, Transfer t, String reason) {
		if (log.hold(t.id(), reason, now())) {
			keep(log);
			lastSent.remove(t.id());
			laptop.logLine(t.name() + " waits: " + reason);
		}
	}

	private void fail(TransferLog log, Transfer t, String reason) {
		if (log.fail(t.id(), reason, now())) {
			keep(log);
			lastSent.remove(t.id());
			laptop.logLine("Transfer of " + t.name() + " failed: " + reason);
			laptop.note(Notification.FILES, "Not sent: " + t.name(), reason, Notification.Severity.NORMAL, now(), TRANSFERS);
		}
	}

	/** Cancels a transfer being sent or waiting: it never completes afterwards (the other laptop may already have the file). */
	boolean cancel(UUID transfer) {
		TransferLog log = laptop.state().transferLog();
		if (!log.cancel(transfer, now())) {
			return false;
		}
		keep(log);
		lastSent.remove(transfer);
		laptop.logLine("Transfer cancelled");
		return true;
	}

	/** Retries a failed transfer: same id, if the file is unchanged and its destination still exists; it waits if that is away. */
	boolean retry(UUID transfer) {
		TransferLog log = laptop.state().transferLog();
		Optional<Transfer> t = log.outgoing(transfer).filter(x -> x.state() == TransferState.FAILED);
		if (t.isEmpty()) {
			return false;
		}
		if (laptop.state().fileStore().get(t.get().file()).filter(f -> f.revision() == t.get().revision()).isEmpty()) {
			laptop.logLine("Not retried: " + CHANGED);
			return false;
		}
		if (LaptopBlockEntity.gone(t.get().peer())) {
			laptop.logLine("Not retried: " + LaptopBlockEntity.GONE);
			return false;
		}
		boolean now = reachableLaptop(t.get().peer()).isPresent();
		Optional<Transfer> again = log.retry(transfer, now ? "" : UNREACHABLE, now());
		if (again.isEmpty()) {
			laptop.logLine("Not retried: too many files are being sent or waiting");
			return false;
		}
		keep(log);
		if (now) {
			transmit(again.get());
		}
		return true;
	}

	/**
	 * Every second or so: a transfer without an answer is sent again after {@link #RESEND_TICKS},
	 * up to {@link TransferLog#MAX_ATTEMPTS} times, then waits, as does one whose destination is no longer
	 * reachable. Waiting ones are sent, or fail, in {@link #queue}. Bounded by the log's limits.
	 */
	void tick() {
		queue();
		List<Transfer> active = laptop.state().transferLog().active();
		if (active.isEmpty()) {
			lastSent.clear();
			return;
		}
		long now = now();
		Set<UUID> reachable = null;
		for (Transfer t : active) {
			long last = lastSent.computeIfAbsent(t.id(), id -> now);
			if (now - last < RESEND_TICKS) {
				continue;
			}
			TransferLog log = laptop.state().transferLog();
			if (t.attempts() >= TransferLog.MAX_ATTEMPTS) {
				long[] b = backoff.computeIfAbsent(t.peer(), p -> new long[] {0, FIRST_WAIT});
				b[0] = now + b[1];
				b[1] = Math.min(LONGEST_WAIT, 2 * b[1]);
				hold(log, t, TransferLog.NO_CONFIRMATION);
				continue;
			}
			if (reachable == null) {
				reachable = laptop.peers().stream().filter(p -> p.laptop()).map(p -> p.id()).collect(Collectors.toSet());
			}
			if (!reachable.contains(t.peer())) {
				hold(log, t, UNREACHABLE);
			} else {
				transmit(t);
			}
		}
	}

	/**
	 * The waiting transfers: too old, their file changed or their laptop gone: they fail; otherwise, while this
	 * laptop is on, they are sent once their laptop is reachable. The reachable list is built only if one could go.
	 */
	private void queue() {
		long now = now();
		if (now - looked < LOOK_TICKS && now >= looked) {
			return;
		}
		looked = now;
		TransferLog log = laptop.state().transferLog();
		if (log.waiting().isEmpty()) {
			return;
		}
		for (Transfer t : log.expire(now)) {
			keep(log);
			laptop.logLine("Transfer of " + t.name() + " failed: " + TransferLog.EXPIRED);
			laptop.note(Notification.FILES, "Not sent: " + t.name(), TransferLog.EXPIRED, Notification.Severity.NORMAL, now, TRANSFERS);
		}
		Set<UUID> reachable = null;
		for (Transfer t : log.waiting()) {
			log = laptop.state().transferLog();
			if (LaptopBlockEntity.gone(t.peer())) {
				fail(log, t, LaptopBlockEntity.GONE);
				continue;
			}
			if (laptop.state().fileStore().get(t.file()).filter(f -> f.revision() == t.revision()).isEmpty()) {
				fail(log, t, CHANGED);
				continue;
			}
			long[] b = backoff.get(t.peer());
			if (!laptop.isOn() || b != null && b[0] > now) {
				continue;
			}
			if (reachable == null) {
				reachable = laptop.peers().stream().filter(p -> p.laptop()).map(p -> p.id()).collect(Collectors.toSet());
			}
			if (reachable.contains(t.peer())) {
				Optional<Transfer> go = log.resume(t.id(), now);
				if (go.isPresent()) {
					keep(log);
					transmit(go.get());
				}
			}
		}
	}

	/** The laptop switched off: what it was sending waits until it is on again. */
	void switchedOff() {
		TransferLog log = laptop.state().transferLog();
		boolean changed = false;
		for (Transfer t : log.active()) {
			changed |= log.hold(t.id(), "this laptop was switched off", now());
		}
		if (changed) {
			keep(log);
		}
		lastSent.clear();
	}

	/**
	 * An answer from the network: completes or fails one of this laptop's outgoing transfers, only
	 * if it comes from that transfer's destination (the engine's authenticated source).
	 */
	void onAnswer(Message message) {
		Optional<TransferWire.Answer> answer = TransferWire.answer(message.payload().asUtf8());
		if (answer.isEmpty()) {
			return;
		}
		UUID from = message.source().uuid();
		TransferLog log = laptop.state().transferLog();
		Optional<Transfer> t = log.outgoing(answer.get().transfer());
		if (t.isEmpty() || !t.get().peer().equals(from)) {
			return; // not ours, or not from its destination: nothing changes
		}
		backoff.remove(from);
		if (answer.get().stored()) {
			if (log.confirm(t.get().id(), from, now())) {
				keep(log);
				lastSent.remove(t.get().id());
				laptop.logLine("Sent " + t.get().name() + " to " + t.get().peerName());
				laptop.note(Notification.FILES, "Sent: " + t.get().name(), "stored on " + t.get().peerName(), Notification.Severity.NORMAL, now(),
						TRANSFERS);
			}
		} else if (log.refuse(t.get().id(), from, answer.get().reason(), now())) {
			keep(log);
			lastSent.remove(t.get().id());
			laptop.logLine("Transfer of " + t.get().name() + " refused: " + answer.get().reason());
			laptop.note(Notification.FILES, "Not sent: " + t.get().name(), "refused: " + answer.get().reason(), Notification.Severity.NORMAL, now(),
					TRANSFERS);
		}
	}

	// ------------------------------------------------------------------ receiving

	/**
	 * A file from the network. Only a laptop that is on receives; the sender is the engine's
	 * authenticated source. The file is stored (in the laptop's saved state) before "stored" is
	 * answered; a transfer already stored is answered "stored" again, never stored twice.
	 */
	void onFile(Message message) {
		UUID from = message.source().uuid();
		if (laptop.deviceId().map(d -> d.uuid().equals(from)).orElse(true)) {
			return;
		}
		TransferWire.Parsed parsed = TransferWire.parse(message.payload().asUtf8());
		if (parsed.transfer().isEmpty()) {
			return; // unreadable: no answer possible
		}
		UUID id = parsed.transfer().get();
		TransferLog log = laptop.state().transferLog();
		if (log.incoming(from, id).isPresent()) {
			answer(message, TransferWire.stored(id)); // a repeat: stored already
			return;
		}
		if (parsed.file().isEmpty()) {
			answer(message, TransferWire.refused(id, parsed.problem()));
			return;
		}
		TransferWire.Incoming in = parsed.file().get();
		FileStore files = laptop.state().fileStore();
		Optional<String> no = files.refusal(in.name(), in.size());
		if (no.isPresent()) {
			answer(message, TransferWire.refused(id, no.get()));
			return;
		}
		UUID fileId = newFileId(files);
		FileStore.Result r = in.format() == dev.nextech.core.storage.FileFormat.TEXT ? files.createText(fileId, in.name(), in.text(), now())
				: files.createRecord(fileId, in.name(), in.fields(), now());
		if (!r.done()) {
			answer(message, TransferWire.refused(id, r.refusal()));
			return;
		}
		String fromName = in.hostname().isEmpty() ? "a laptop" : in.hostname();
		log.received(new Transfer(id, false, from, fromName, fileId, 1, in.name(), in.format(), in.size(), TransferState.COMPLETED, "", 0, now(), now()));
		if (!laptop.setState(laptop.state().withFiles(files).withTransfers(log))) {
			return; // not stored: no answer (the sender tries again or fails)
		}
		laptop.logLine("Received " + in.name() + " from " + fromName);
		laptop.note(Notification.FILES, "File from " + fromName, in.name() + " (" + in.size() + " bytes)", Notification.Severity.NORMAL, now(),
				"file:" + fileId);
		laptop.chime();
		answer(message, TransferWire.stored(id));
	}

	private void answer(Message message, String payload) {
		laptop.networkEndpoint().ifPresent(ep -> ep.send(message.source(), LaptopBlockEntity.FILE_ACK, MessagePayload.ofUtf8(payload)));
	}
}
