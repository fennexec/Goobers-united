package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.core.storage.FileStore;
import dev.nextech.core.storage.StoredFile;
import dev.nextech.core.storage.Transfer;
import dev.nextech.core.storage.TransferLog;
import dev.nextech.core.storage.TransferState;
import dev.nextech.core.storage.TransferWire;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.LaptopState;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import dev.nextech.mod.network.NetworkWorld;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * M10 files and transfers over real routed messages between laptops on one router: files are
 * created, edited, renamed and deleted with every rule checked; a file sent to a reachable laptop is
 * stored there and completed only on that laptop's answer; a name taken or a full disk refuses it
 * with the reason; forged and malformed answers change nothing; a lost answer is repaired with the
 * same transfer id and no second copy; a destination switched off, unloaded or removed fails the
 * transfer; a sender switched off fails it; a cancelled transfer stays cancelled; a replacement
 * laptop inherits nothing; everything is in the save, and a restart lets what was being sent wait.
 */
public final class LaptopFileGameTests {
	private static final BlockPos DESK = new BlockPos(1, 1, 1);
	private static final BlockPos ROUTER = new BlockPos(3, 1, 1);
	private static final BlockPos LAB = new BlockPos(5, 1, 1);
	private static final BlockPos SPARE = new BlockPos(3, 1, 3);
	private static final List<BlockPos> CELLS = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1), new BlockPos(3, 1, 2));

	private static NetworkEngine engine() {
		return NexTechRuntime.network().orElseThrow().engine();
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static LaptopBlockEntity laptop(GameTestHelper helper, BlockPos relative) {
		return helper.getBlockEntity(relative, LaptopBlockEntity.class);
	}

	private static Runnable bound(GameTestHelper helper, BlockPos relative, AtomicReference<DeviceId> out) {
		return () -> {
			Optional<DeviceId> id = helper.getBlockEntity(relative, DeviceHostBlockEntity.class).deviceId();
			check(helper, id.isPresent(), "host at " + relative + " not bound yet");
			out.set(id.get());
		};
	}

	private static boolean addressed(DeviceId id) {
		return engine().info(id).map(NetworkDeviceInfo::online).orElse(false) && engine().info(id).flatMap(NetworkDeviceInfo::address).isPresent();
	}

	private static void cell(GameTestHelper helper, BlockPos relative, boolean place) {
		BlockPos p = helper.absolutePos(relative);
		CableService service = NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow().service(helper.getLevel());
		if (place) {
			check(helper, service.place(new CablePos(p.getX(), p.getY(), p.getZ()), null).done(), "cable at " + relative);
		} else {
			service.remove(new CablePos(p.getX(), p.getY(), p.getZ()));
		}
	}

	private static Runnable reachable(GameTestHelper helper, BlockPos from, AtomicReference<DeviceId> who, boolean yes) {
		return () -> check(helper, laptop(helper, from).peers().stream().anyMatch(p -> p.id().equals(who.get().uuid())) == yes,
				who.get() + (yes ? " not reachable yet" : " still reachable"));
	}

	private static Optional<Transfer> transfer(GameTestHelper helper, BlockPos at, AtomicReference<UUID> id) {
		return laptop(helper, at).state().transferLog().outgoing(id.get());
	}

	private static Runnable state(GameTestHelper helper, AtomicReference<UUID> id, TransferState expected) {
		return () -> check(helper, transfer(helper, DESK, id).map(Transfer::state).orElse(null) == expected,
				"transfer " + transfer(helper, DESK, id).map(t -> t.state() + " " + t.reason()).orElse("missing") + ", expected " + expected);
	}

	private static long named(GameTestHelper helper, BlockPos at, String name) {
		return laptop(helper, at).state().files().stream().filter(f -> f.name().equalsIgnoreCase(name)).count();
	}

	private static void start(GameTestHelper helper, AtomicReference<DeviceId> desk, AtomicReference<DeviceId> lab, AtomicReference<DeviceId> spare) {
		helper.setBlock(DESK, NetworkContent.LAPTOP);
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		helper.setBlock(LAB, NetworkContent.LAPTOP);
		helper.setBlock(SPARE, NetworkContent.LAPTOP);
	}

	@GameTest(maxTicks = 4000, environment = "nextech-gametest:isolated_files")
	public void filesAreManagedSentAndReceived(GameTestHelper helper) {
		AtomicReference<DeviceId> desk = new AtomicReference<>();
		AtomicReference<DeviceId> lab = new AtomicReference<>();
		AtomicReference<DeviceId> spare = new AtomicReference<>();
		AtomicReference<UUID> notes = new AtomicReference<>();
		AtomicReference<UUID> first = new AtomicReference<>();
		AtomicReference<UUID> again = new AtomicReference<>();
		AtomicReference<UUID> big = new AtomicReference<>();
		AtomicReference<UUID> lost = new AtomicReference<>();
		start(helper, desk, lab, spare);
		helper.startSequence()
				.thenWaitUntil(bound(helper, DESK, desk))
				.thenWaitUntil(bound(helper, LAB, lab))
				.thenWaitUntil(bound(helper, SPARE, spare))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(desk.get()) && engine().isRegistered(lab.get())
						&& engine().isRegistered(spare.get()), "admitted"))
				.thenExecute(() -> CELLS.forEach(c -> cell(helper, c, true)))
				.thenWaitUntil(() -> check(helper, addressed(desk.get()) && addressed(lab.get()) && addressed(spare.get()), "all addressed"))
				.thenExecute(() -> {
					for (BlockPos p : List.of(DESK, LAB, SPARE)) {
						laptop(helper, p).setCharge(LaptopBlockEntity.CAPACITY);
						check(helper, laptop(helper, p).switchOn(), "starts on battery");
					}
				})
				.thenWaitUntil(reachable(helper, DESK, lab, true))
				.thenExecute(() -> {
					LaptopBlockEntity d = laptop(helper, DESK);
					// create, edit, rename, delete, with the rules
					notes.set(d.createFile("  notes  ", "line one").orElseThrow());
					check(helper, d.state().fileStore().get(notes.get()).orElseThrow().name().equals("notes"), "trimmed");
					check(helper, d.createFile("NOTES", "x").isEmpty(), "a name taken (ignoring case) is refused");
					check(helper, d.createFile("../etc", "x").isEmpty() && d.createFile("a/b", "x").isEmpty() && d.createFile("   ", "x").isEmpty(),
							"invalid names are refused");
					check(helper, d.createFile("huge", "x".repeat(StoredFile.MAX_BYTES + 1)).isEmpty(), "an oversized file is refused");
					check(helper, d.writeFile(notes.get(), "line one\nline two"), "edited");
					check(helper, !d.writeFile(notes.get(), "y".repeat(StoredFile.MAX_BYTES + 1)), "an oversized edit is refused");
					check(helper, d.state().fileStore().get(notes.get()).orElseThrow().text().equals("line one\nline two"), "and leaves the old text");
					check(helper, d.renameFile(notes.get(), "notes.txt"), "renamed");
					check(helper, d.state().fileStore().get(notes.get()).orElseThrow().name().equals("notes.txt"), "same id, new name");
					UUID scratch = d.createFile("scratch", "").orElseThrow();
					check(helper, d.deleteFile(scratch) && d.state().fileStore().get(scratch).isEmpty(), "deleted");
					check(helper, d.saveReport().isPresent(), "a report record is saved");
					check(helper, d.state().files().stream().anyMatch(f -> f.name().equals("report") && !f.fields().isEmpty()), "with fields");
					// sending to a non-laptop, to itself, or to a made-up device is refused
					check(helper, d.sendFile(notes.get(), UUID.randomUUID(), "x").isEmpty(), "a made-up destination is refused");
					check(helper, d.sendFile(notes.get(), desk.get().uuid(), "x").isEmpty(), "not to itself");
					check(helper, d.sendFile(UUID.randomUUID(), lab.get().uuid(), "x").isEmpty(), "a made-up file is refused");
					first.set(d.sendFile(notes.get(), lab.get().uuid(), "from desk").orElseThrow());
					check(helper, transfer(helper, DESK, first).orElseThrow().state() == TransferState.SENDING, "sending");
				})
				.thenWaitUntil(state(helper, first, TransferState.COMPLETED))
				.thenExecute(() -> {
					LaptopBlockEntity l = laptop(helper, LAB);
					StoredFile got = l.state().files().stream().filter(f -> f.name().equals("from desk")).findFirst().orElseThrow();
					check(helper, got.text().equals("line one\nline two"), "the content arrived");
					check(helper, !got.id().equals(notes.get()), "the copy has its own id");
					Transfer in = l.state().transferLog().incoming(desk.get().uuid(), first.get()).orElseThrow();
					check(helper, in.peer().equals(desk.get().uuid()) && in.file().equals(got.id()), "recorded with the authenticated sender");
					check(helper, laptop(helper, SPARE).state().files().isEmpty(), "nothing reached spare");
					// the same name again: refused there, nothing overwritten
					again.set(laptop(helper, DESK).sendFile(notes.get(), lab.get().uuid(), "FROM DESK").orElseThrow());
				})
				.thenWaitUntil(state(helper, again, TransferState.FAILED))
				.thenExecute(() -> {
					check(helper, transfer(helper, DESK, again).orElseThrow().reason().contains("already exists"), "the reason: "
							+ transfer(helper, DESK, again).orElseThrow().reason());
					check(helper, named(helper, LAB, "from desk") == 1, "not stored twice, not overwritten");
					// a repeated request with the first transfer's id: answered "stored", no second copy
					LaptopBlockEntity d = laptop(helper, DESK);
					StoredFile src = d.state().fileStore().get(notes.get()).orElseThrow();
					d.sendRaw(lab.get().uuid(), LaptopBlockEntity.FILE, TransferWire.file(first.get(), src, "from desk", "desk"));
					d.sendRaw(lab.get().uuid(), LaptopBlockEntity.FILE, TransferWire.file(first.get(), src, "renamed copy", "desk"));
					// the same transfer id from another sender is another transfer (spare): the name decides
					laptop(helper, SPARE).createFile("spare note", "from spare");
					StoredFile spareNote = laptop(helper, SPARE).state().files().getFirst();
					laptop(helper, SPARE).sendRaw(lab.get().uuid(), LaptopBlockEntity.FILE, TransferWire.file(first.get(), spareNote, "claims desk", "desk"));
					// malformed and hostile files
					laptop(helper, SPARE).sendRaw(lab.get().uuid(), LaptopBlockEntity.FILE, "f1\n" + UUID.randomUUID() + "\ntxt\n../../escape\nh\nx");
					laptop(helper, SPARE).sendRaw(lab.get().uuid(), LaptopBlockEntity.FILE, "f1\n" + UUID.randomUUID() + "\nexe\nrun\nh\nx");
					laptop(helper, SPARE).sendRaw(lab.get().uuid(), LaptopBlockEntity.FILE, "garbage");
				})
				.thenIdle(30)
				.thenExecute(() -> {
					LaptopBlockEntity l = laptop(helper, LAB);
					check(helper, named(helper, LAB, "from desk") == 1 && named(helper, LAB, "renamed copy") == 0, "a repeat is not stored again");
					check(helper, named(helper, LAB, "claims desk") == 1, "spare's file arrived as spare's");
					Transfer fromSpare = l.state().transferLog().incoming(spare.get().uuid(), first.get()).orElseThrow();
					check(helper, fromSpare.peer().equals(spare.get().uuid()), "recorded as from spare, whatever it claims");
					check(helper, named(helper, LAB, "escape") == 0 && named(helper, LAB, "run") == 0 && l.state().files().size() == 2,
							"malformed and hostile files stored nothing: " + l.state().files().size());
					check(helper, transfer(helper, DESK, first).orElseThrow().state() == TransferState.COMPLETED, "one completed record");
					check(helper, laptop(helper, DESK).state().transfers().stream().filter(t -> t.id().equals(first.get())).count() == 1, "one record");
					// a full destination: lab filled up
					for (int i = 0; l.state().fileStore().free() >= StoredFile.MAX_BYTES; i++) {
						l.createFile("filler " + i, "f".repeat(StoredFile.MAX_BYTES));
					}
					l.createFile("last filler", "f".repeat(l.state().fileStore().free()));
					check(helper, l.state().fileStore().free() == 0, "lab is full");
					big.set(laptop(helper, DESK).sendFile(notes.get(), lab.get().uuid(), "does not fit").orElseThrow());
				})
				.thenWaitUntil(state(helper, big, TransferState.FAILED))
				.thenExecute(() -> {
					check(helper, transfer(helper, DESK, big).orElseThrow().reason().contains("not enough storage"), "the reason: "
							+ transfer(helper, DESK, big).orElseThrow().reason());
					check(helper, named(helper, LAB, "does not fit") == 0, "nothing stored, nothing evicted");
					// room made: Retry, same id
					laptop(helper, LAB).state().files().stream().filter(f -> f.name().equals("last filler")).findFirst()
							.ifPresent(f -> laptop(helper, LAB).deleteFile(f.id()));
					check(helper, laptop(helper, DESK).retryTransfer(big.get()), "retried");
				})
				.thenWaitUntil(state(helper, big, TransferState.COMPLETED))
				.thenExecute(() -> {
					check(helper, named(helper, LAB, "does not fit") == 1, "stored after the retry");
					// a lost answer: desk forgets the completion; Retry with the same id is confirmed, no second copy
					LaptopBlockEntity d = laptop(helper, DESK);
					List<Transfer> records = new ArrayList<>(d.state().transfers());
					records.replaceAll(t -> t.id().equals(big.get()) ? new Transfer(t.id(), true, t.peer(), t.peerName(), t.file(), t.revision(), t.name(),
							t.format(), t.size(), TransferState.FAILED, TransferLog.NO_CONFIRMATION, 3, t.created(), t.created()) : t);
					d.setState(d.state().withTransfers(TransferLog.restore(records)));
					lost.set(big.get());
					check(helper, d.retryTransfer(lost.get()), "retried after the lost answer");
				})
				.thenWaitUntil(state(helper, lost, TransferState.COMPLETED))
				.thenExecute(() -> {
					check(helper, named(helper, LAB, "does not fit") == 1, "still one copy");
					// forged answers: spare says "stored" for a transfer it is not the destination of
					laptop(helper, LAB).switchOff("test"); // so lab does not answer
				})
				.thenWaitUntil(reachable(helper, DESK, lab, false))
				.thenExecute(() -> {
					check(helper, laptop(helper, DESK).sendFile(notes.get(), lab.get().uuid(), "x").isEmpty(), "not reachable now, no contact: not sent");
					check(helper, laptop(helper, LAB).switchOn(), "lab back");
				})
				.thenWaitUntil(reachable(helper, DESK, lab, true))
				.thenExecute(() -> {
					first.set(laptop(helper, DESK).sendFile(notes.get(), lab.get().uuid(), "pending").orElseThrow());
					laptop(helper, LAB).switchOff("test"); // the file arrives at a laptop that is off: no answer
					laptop(helper, SPARE).sendRaw(desk.get().uuid(), LaptopBlockEntity.FILE_ACK, TransferWire.stored(first.get()));
					laptop(helper, SPARE).sendRaw(desk.get().uuid(), LaptopBlockEntity.FILE_ACK, TransferWire.refused(first.get(), "forged"));
					laptop(helper, SPARE).sendRaw(desk.get().uuid(), LaptopBlockEntity.FILE_ACK, "f1\n" + first.get() + "\nmaybe");
					laptop(helper, SPARE).sendRaw(desk.get().uuid(), LaptopBlockEntity.FILE_ACK, "f1\nnot-a-uuid\nok");
				})
				.thenIdle(20)
				.thenExecute(() -> {
					check(helper, transfer(helper, DESK, first).orElseThrow().state() == TransferState.SENDING, "forged answers change nothing");
					check(helper, named(helper, LAB, "pending") == 0, "a laptop that is off stores nothing");
				})
				.thenWaitUntil(state(helper, first, TransferState.QUEUED))
				.thenExecute(() -> {
					check(helper, transfer(helper, DESK, first).orElseThrow().reason().equals("the other laptop is not reachable now"),
							"the destination switched off: " + transfer(helper, DESK, first).orElseThrow().reason());
					check(helper, laptop(helper, LAB).switchOn(), "lab back");
				})
				.thenWaitUntil(state(helper, first, TransferState.COMPLETED))
				.thenWaitUntil(reachable(helper, DESK, lab, true))
				.thenExecute(() -> {
					// cancelled while waiting: a late answer does not complete it
					again.set(laptop(helper, DESK).sendFile(notes.get(), lab.get().uuid(), "cancelled one").orElseThrow());
					check(helper, laptop(helper, DESK).cancelTransfer(again.get()), "cancelled");
				})
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, transfer(helper, DESK, again).orElseThrow().state() == TransferState.CANCELLED,
							"a cancelled transfer never completes, even if the file arrived");
					check(helper, !laptop(helper, DESK).retryTransfer(again.get()), "and is not retried");
					check(helper, named(helper, LAB, "pending") == 1, "stored once");
					laptop(helper, DESK).writeFile(notes.get(), "changed text");
					laptop(helper, DESK).state().transferLog();
					// the sender switched off while sending
					big.set(laptop(helper, DESK).sendFile(notes.get(), lab.get().uuid(), "sender off").orElseThrow());
					laptop(helper, LAB).switchOff("test");
					laptop(helper, DESK).switchOff("test");
					check(helper, transfer(helper, DESK, big).orElseThrow().state() == TransferState.QUEUED
							&& transfer(helper, DESK, big).orElseThrow().reason().contains("switched off"), "the sender switched off: it waits");
					// everything is in the save; a restart lets what was being sent wait, never what completed
					DeviceStateSavedData data = helper.getLevel().getServer().overworld().getDataStorage().computeIfAbsent(DeviceStateSavedData.TYPE);
					LaptopState saved = DeviceStateSavedData.parse(data.write()).get(desk.get(), LaptopState.SPEC);
					check(helper, saved.fileStore().get(notes.get()).orElseThrow().text().equals("changed text"), "the saved file");
					check(helper, saved.transferLog().outgoing(lost.get()).orElseThrow().state() == TransferState.COMPLETED, "completed stays completed");
					check(helper, saved.transferLog().outgoing(again.get()).orElseThrow().state() == TransferState.CANCELLED, "cancelled stays cancelled");
					LaptopState savedLab = DeviceStateSavedData.parse(data.write()).get(lab.get(), LaptopState.SPEC);
					check(helper, savedLab.files().stream().filter(f -> f.name().equals("from desk")).count() == 1, "the received file is saved");
					check(helper, savedLab.transferLog().incoming(desk.get().uuid(), first.get()).isPresent(), "with its record");
					CELLS.forEach(c -> cell(helper, c, false));
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 2500, environment = "nextech-gametest:isolated_files")
	public void unloadedRemovedAndReplacedDestinations(GameTestHelper helper) {
		AtomicReference<DeviceId> desk = new AtomicReference<>();
		AtomicReference<DeviceId> lab = new AtomicReference<>();
		AtomicReference<DeviceId> spare = new AtomicReference<>();
		AtomicReference<DeviceId> replacement = new AtomicReference<>();
		AtomicReference<UUID> file = new AtomicReference<>();
		AtomicReference<UUID> t = new AtomicReference<>();
		start(helper, desk, lab, spare);
		helper.startSequence()
				.thenWaitUntil(bound(helper, DESK, desk))
				.thenWaitUntil(bound(helper, LAB, lab))
				.thenWaitUntil(bound(helper, SPARE, spare))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(desk.get()) && engine().isRegistered(lab.get()), "admitted"))
				.thenExecute(() -> CELLS.forEach(c -> cell(helper, c, true)))
				.thenWaitUntil(() -> check(helper, addressed(desk.get()) && addressed(lab.get()), "addressed"))
				.thenExecute(() -> {
					for (BlockPos p : List.of(DESK, LAB)) {
						laptop(helper, p).setCharge(LaptopBlockEntity.CAPACITY);
						laptop(helper, p).switchOn();
					}
					file.set(laptop(helper, DESK).createFile("plan", "build a tower").orElseThrow());
				})
				.thenWaitUntil(reachable(helper, DESK, lab, true))
				.thenExecute(() -> {
					t.set(laptop(helper, DESK).sendFile(file.get(), lab.get().uuid(), "plan").orElseThrow());
					NexTechRuntime.devices().orElseThrow().hostUnloaded(helper.getLevel(), laptop(helper, LAB)); // unloaded before it arrives
				})
				.thenWaitUntil(state(helper, t, TransferState.QUEUED))
				.thenExecute(() -> {
					check(helper, transfer(helper, DESK, t).orElseThrow().reason().equals("the other laptop is not reachable now"), "an unloaded destination");
					NexTechRuntime.devices().orElseThrow().queueHost(laptop(helper, LAB)); // loaded again: it goes by itself
				})
				.thenWaitUntil(state(helper, t, TransferState.COMPLETED))
				.thenExecute(() -> {
					check(helper, named(helper, LAB, "plan") == 1, "stored once");
					t.set(laptop(helper, DESK).sendFile(file.get(), lab.get().uuid(), "plan 2").orElseThrow());
					helper.setBlock(LAB, Blocks.AIR); // removed before it arrives
				})
				.thenWaitUntil(state(helper, t, TransferState.FAILED))
				.thenExecute(() -> helper.setBlock(LAB, NetworkContent.LAPTOP))
				.thenWaitUntil(bound(helper, LAB, replacement))
				.thenExecute(() -> {
					check(helper, !replacement.get().equals(lab.get()), "a new device id");
					laptop(helper, LAB).setCharge(LaptopBlockEntity.CAPACITY);
					laptop(helper, LAB).switchOn();
				})
				.thenWaitUntil(reachable(helper, DESK, replacement, true))
				.thenExecute(() -> {
					check(helper, !laptop(helper, DESK).retryTransfer(t.get()), "the old destination is gone: not retried");
					check(helper, laptop(helper, LAB).state().files().isEmpty() && laptop(helper, LAB).state().transfers().isEmpty(),
							"the replacement inherits no files and no transfers");
					check(helper, FileStore.CAPACITY == laptop(helper, LAB).state().fileStore().free(), "its storage is empty");
					CELLS.forEach(c -> cell(helper, c, false));
				})
				.thenSucceed();
	}

	/** A file for a contact whose laptop is off waits, survives a restart, and arrives once; edited or cancelled, it does not. */
	@GameTest(maxTicks = 2000, environment = "nextech-gametest:isolated_files")
	public void filesWaitForAContactsLaptop(GameTestHelper helper) {
		AtomicReference<DeviceId> desk = new AtomicReference<>();
		AtomicReference<DeviceId> lab = new AtomicReference<>();
		AtomicReference<DeviceId> spare = new AtomicReference<>();
		AtomicReference<UUID> file = new AtomicReference<>();
		AtomicReference<UUID> t = new AtomicReference<>();
		AtomicReference<UUID> cancelled = new AtomicReference<>();
		AtomicReference<UUID> edited = new AtomicReference<>();
		start(helper, desk, lab, spare);
		helper.startSequence()
				.thenWaitUntil(bound(helper, DESK, desk))
				.thenWaitUntil(bound(helper, LAB, lab))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(desk.get()) && engine().isRegistered(lab.get()), "admitted"))
				.thenExecute(() -> CELLS.forEach(c -> cell(helper, c, true)))
				.thenWaitUntil(() -> check(helper, addressed(desk.get()) && addressed(lab.get()), "addressed"))
				.thenExecute(() -> {
					for (BlockPos p : List.of(DESK, LAB)) {
						laptop(helper, p).setCharge(LaptopBlockEntity.CAPACITY);
						laptop(helper, p).switchOn();
					}
				})
				.thenWaitUntil(reachable(helper, DESK, lab, true))
				.thenExecute(() -> {
					laptop(helper, DESK).addContact(lab.get().uuid());
					laptop(helper, LAB).switchOff("test");
				})
				.thenWaitUntil(reachable(helper, DESK, lab, false))
				.thenExecute(() -> {
					LaptopBlockEntity d = laptop(helper, DESK);
					file.set(d.createFile("list", "bread").orElseThrow());
					UUID other = d.createFile("other", "a").orElseThrow();
					t.set(d.sendFile(file.get(), lab.get().uuid(), "list").orElseThrow());
					cancelled.set(d.sendFile(file.get(), lab.get().uuid(), "cancelled").orElseThrow());
					edited.set(d.sendFile(other, lab.get().uuid(), "edited").orElseThrow());
					check(helper, transfer(helper, DESK, t).orElseThrow().state() == TransferState.QUEUED, "it waits");
					check(helper, d.cancelTransfer(cancelled.get()), "a waiting one can be cancelled");
					d.writeFile(other, "b");
					DeviceStateSavedData data = helper.getLevel().getServer().overworld().getDataStorage().computeIfAbsent(DeviceStateSavedData.TYPE);
					check(helper, DeviceStateSavedData.parse(data.write()).get(desk.get(), LaptopState.SPEC).transferLog().outgoing(t.get()).orElseThrow().state()
							== TransferState.QUEUED, "saved");
				})
				.thenWaitUntil(state(helper, edited, TransferState.FAILED))
				.thenIdle(60)
				.thenExecute(() -> {
					check(helper, transfer(helper, DESK, t).orElseThrow().state() == TransferState.QUEUED, "still waiting");
					laptop(helper, LAB).switchOn();
				})
				.thenWaitUntil(state(helper, t, TransferState.COMPLETED))
				.thenIdle(60)
				.thenExecute(() -> {
					check(helper, named(helper, LAB, "list") == 1 && laptop(helper, LAB).state().files().size() == 1, "one file arrived, once");
					CELLS.forEach(c -> cell(helper, c, false));
				})
				.thenSucceed();
	}
}
