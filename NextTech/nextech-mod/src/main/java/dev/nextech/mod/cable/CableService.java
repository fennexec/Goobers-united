package dev.nextech.mod.cable;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceKind;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CableCell;
import dev.nextech.core.network.cable.CableChunkClassifier;
import dev.nextech.core.network.cable.CableChunkData;
import dev.nextech.core.network.cable.CableChunkIndex;
import dev.nextech.core.network.cable.CableEdit;
import dev.nextech.core.network.cable.CableEditor;
import dev.nextech.core.network.cable.CableFace;
import dev.nextech.core.network.cable.CableObservation;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.core.network.cable.CableReconciler;
import dev.nextech.core.network.cable.CableReport;
import dev.nextech.core.network.cable.CableTracer;
import dev.nextech.core.network.cable.CableView;
import dev.nextech.core.network.cable.CableWorld;
import dev.nextech.core.network.cable.EngineCableLinks;
import dev.nextech.core.network.cable.HostRead;
import dev.nextech.core.network.cable.MeteredLinks;
import dev.nextech.core.network.cable.NioCableLogFiles;
import dev.nextech.core.network.cable.WorkMeter;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.device.DeviceManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * The cables of one dimension: its chunk index, world view, edits and reconciler. Server thread
 * only.
 */
public final class CableService {
	/** The outcome of an edit, for the player. */
	public record Result(boolean done, String message) {
	}

	private final LevelCableWorld world;
	private final CableChunkIndex index;
	private final Path indexDir;
	private final WorkMeter meter = new WorkMeter();
	private final WorkMeter editMeter = new WorkMeter();
	private final CableReconciler reconciler;
	private final NetworkEngine engine;

	CableService(ServerLevel level, DeviceManager devices, NetworkEngine engine) {
		this.engine = engine;
		this.indexDir = indexDir(level);
		this.index = openIndex(level);
		this.world = new LevelCableWorld(level, devices, index);
		this.reconciler = new CableReconciler(world, new EngineCableLinks(engine), meter, port -> false, this::report);
		if (index.state() != CableChunkIndex.State.READY) {
			NexTechLog.MAIN.error("Cable chunk index of {} is {} ({}): cables cannot be added there until it is reset "
					+ "(/nextech cable reset-index explains how)", level.dimension().location(), index.state(), index.problem());
		}
		for (DeviceId id : engine.deviceIds()) {
			deviceOnline(id);
		}
	}

	/**
	 * A network device came online: cables manage it only if a cable cell (or an unknown position)
	 * touches one of its faces. Links between devices with no cable near them, made through the M4
	 * API, are left alone.
	 *
	 * @param id the device
	 */
	public void deviceOnline(DeviceId id) {
		CablePos pos = world.hostOf(id);
		if (pos == null) {
			return;
		}
		for (CableFace face : CableFace.values()) {
			if (world.cellAt(pos.offset(face)) != CableWorld.NO_CELL) {
				reconciler.deviceLive(id);
				return;
			}
		}
	}

	/**
	 * Copies the current index file (if any) next to it as
	 * {@code nextech_cable_chunks.idx.bak-<time>}, then replaces the index with an empty one.
	 *
	 * @return the backup file, or {@code null} if there was no index file to back up
	 * @throws IOException if the backup or the reset fails (nothing is reset when the backup fails)
	 */
	public Path backupAndResetIndex() throws IOException {
		Path file = indexDir.resolve(CableChunkIndex.FILE);
		Path backup = null;
		if (Files.exists(file)) {
			backup = indexDir.resolve(CableChunkIndex.FILE + ".bak-" + DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(LocalDateTime.now()));
			Files.copy(file, backup, StandardCopyOption.COPY_ATTRIBUTES);
		}
		index.reset();
		NexTechLog.MAIN.warn("Cable chunk index of {} reset by command; previous file kept as {}", world.level().dimension().location(), backup);
		return backup;
	}

	private static Path indexDir(ServerLevel level) {
		return DimensionType.getStorageFolder(level.dimension(), level.getServer().getWorldPath(LevelResource.ROOT)).resolve("data");
	}

	private static CableChunkIndex openIndex(ServerLevel level) {
		Path dir = indexDir(level);
		try {
			return CableChunkIndex.open(new NioCableLogFiles(dir), level.dimension().location().toString());
		} catch (IOException e) {
			throw new IllegalStateException("cannot create " + dir, e);
		}
	}

	private void report(CableReport report) {
		switch (report.kind()) {
			case CONNECTED, DISCONNECTED, OBSERVATION -> NexTechLog.MAIN.debug("Cable {}: {} {} {}", report.kind(), report.port(),
					report.other(), report.observation());
			default -> NexTechLog.MAIN.warn("Cable {}: {} {} {} {}", report.kind(), report.port(), report.other(),
					report.observation(), report.detail());
		}
	}

	/** @return the world view */
	public LevelCableWorld world() {
		return world;
	}

	/** @return the chunk index */
	public CableChunkIndex index() {
		return index;
	}

	/** @return the reconciler */
	public CableReconciler reconciler() {
		return reconciler;
	}

	// ------------------------------------------------------------------ edits

	/**
	 * Places a cell.
	 *
	 * @param pos        the position
	 * @param lastPlaced the player's previous placement, preferred when several links are possible
	 * @return the outcome
	 */
	public Result place(CablePos pos, CablePos lastPlaced) {
		if (!index.additionsAllowed()) {
			return new Result(false, "Cables cannot be added in this dimension: the cable index is " + index.state());
		}
		editMeter.beginOperation();
		CableEdit edit = new CableEditor(new CableView(world, editMeter)).place(pos, lastPlaced);
		editMeter.endOperation();
		if (!edit.accepted()) {
			return new Result(false, refusal(edit.refusal()));
		}
		String failure = apply(edit);
		if (failure != null) {
			return new Result(false, failure);
		}
		int mask = maskOf(edit, pos);
		reconciler.cellsChanged(pos, mask);
		String links = describeLinks(pos, mask);
		String note = edit.notes().isEmpty() ? "" : " (not linked: " + edit.notes().get(0).reason().name().toLowerCase().replace('_', ' ') + ")";
		return new Result(true, "Cable placed" + links + note);
	}

	/**
	 * Removes a cell.
	 *
	 * @param pos the position
	 * @return the outcome
	 */
	public Result remove(CablePos pos) {
		int old = world.cellAt(pos);
		CableEdit edit = new CableEditor(new CableView(world, editMeter)).removeCell(pos);
		if (!edit.accepted()) {
			return new Result(false, refusal(edit.refusal()));
		}
		String failure = apply(edit);
		if (failure != null) {
			return new Result(false, failure);
		}
		reconciler.cellsChanged(pos, Math.max(0, old));
		return new Result(true, "Cable removed");
	}

	/**
	 * Adds a link from a cell toward a face.
	 *
	 * @param pos  the cell
	 * @param face the face
	 * @return the outcome
	 */
	public Result addLink(CablePos pos, CableFace face) {
		if (!index.additionsAllowed()) {
			return new Result(false, "The cable index is " + index.state());
		}
		CableEdit edit = new CableEditor(new CableView(world, editMeter)).addLink(pos, face);
		if (!edit.accepted()) {
			return new Result(false, refusal(edit.refusal()));
		}
		String failure = apply(edit);
		if (failure != null) {
			return new Result(false, failure);
		}
		reconciler.cellsChanged(pos, maskOf(edit, pos));
		return new Result(true, "Linked " + face.name().toLowerCase());
	}

	private static int maskOf(CableEdit edit, CablePos pos) {
		for (CableEdit.Change change : edit.changes()) {
			if (change.pos().equals(pos)) {
				return Math.max(0, change.mask());
			}
		}
		return 0;
	}

	private String describeLinks(CablePos pos, int mask) {
		if (mask == 0) {
			return ", not linked";
		}
		List<String> faces = new ArrayList<>();
		for (CableFace face : CableFace.values()) {
			if (CableCell.has(mask, face)) {
				HostRead host = world.hostAt(pos.offset(face));
				faces.add(face.name().toLowerCase() + (host.kind() == HostRead.Kind.BOUND ? " (device)" : ""));
			}
		}
		return ", linked " + String.join(" and ", faces);
	}

	private static String refusal(CableEdit.Refusal refusal) {
		return switch (refusal) {
			case UNKNOWN_POSITION -> "That position is not loaded or its cable data is damaged";
			case OCCUPIED -> "There is already a cable here";
			case NO_CELL -> "There is no cable here";
			case DEVICE_HOST -> "Cables cannot go inside a network device";
			case ALREADY_LINKED -> "Already linked";
			case NOT_PROVEN -> "The link could not be proven safe (loop, too long, taken port or unknown area)";
			case TOO_MANY_LINKS -> "A cable can link in at most two directions";
			case NO_PORT -> "That face has no wired port";
		};
	}

	/**
	 * Writes an accepted edit to the chunk attachments. Chunks that gain their first cell are listed
	 * in the index first; if that fails nothing is written.
	 *
	 * @return {@code null}, or why nothing was written
	 */
	private String apply(CableEdit edit) {
		Map<Long, List<CableEdit.Change>> byChunk = new LinkedHashMap<>();
		for (CableEdit.Change change : edit.changes()) {
			byChunk.computeIfAbsent(change.pos().chunkKey(), k -> new ArrayList<>()).add(change);
		}
		ServerLevel level = world.level();
		for (Map.Entry<Long, List<CableEdit.Change>> entry : byChunk.entrySet()) {
			int cx = CablePos.chunkX(entry.getKey());
			int cz = CablePos.chunkZ(entry.getKey());
			boolean adds = entry.getValue().stream().anyMatch(c -> c.mask() != CableEdit.Change.REMOVE);
			if (adds && !index.contains(cx, cz)) {
				try {
					index.add(cx, cz);
				} catch (IOException e) {
					NexTechLog.MAIN.error("Cable chunk index write failed; cables can no longer be added in {}", level.dimension().location(), e);
					return "The cable index could not be written; cables cannot be added (see the server log)";
				}
			}
		}
		for (Map.Entry<Long, List<CableEdit.Change>> entry : byChunk.entrySet()) {
			int cx = CablePos.chunkX(entry.getKey());
			int cz = CablePos.chunkZ(entry.getKey());
			LevelChunk chunk = world.chunk(cx, cz);
			if (chunk == null) {
				throw new IllegalStateException("edited chunk " + cx + "," + cz + " is not loaded"); // the editor proved it known
			}
			CableAttachment attachment = chunk.getAttached(CableAttachment.TYPE);
			CableChunkData data = attachment == null ? CableChunkData.explicitEmpty(index.logId()) : attachment.data(level.getHeight());
			for (CableEdit.Change change : entry.getValue()) {
				int key = world.localKey(change.pos());
				if (change.mask() == CableEdit.Change.REMOVE) {
					if (data.lookup(key) != CableChunkData.NO_CELL) {
						data = data.withoutCell(key);
					}
				} else {
					data = data.withCell(key, change.mask());
				}
			}
			long seq = index.seqOf(cx, cz);
			if (seq != CableChunkData.NO_SEQ && (data.logSeq() != seq || !index.logId().equals(data.logId()))) {
				data = data.withLog(seq, index.logId());
			}
			chunk.setAttached(CableAttachment.TYPE, CableAttachment.of(data));
			chunk.markUnsaved();
		}
		for (CableEdit.Change change : edit.changes()) {
			for (CableFace face : CableFace.values()) {
				HostRead host = world.hostAt(change.pos().offset(face));
				if (host.kind() == HostRead.Kind.BOUND) {
					reconciler.deviceLive(host.device()); // cables manage it from now on
				}
			}
		}
		return null;
	}

	// ------------------------------------------------------------------ chunks and ticks

	/**
	 * A chunk became accessible: re-list its data if it names an old index, then retry what waited
	 * for it.
	 *
	 * @param chunk the chunk
	 */
	public void chunkLoaded(LevelChunk chunk) {
		int cx = chunk.getPos().x;
		int cz = chunk.getPos().z;
		CableChunkClassifier.Result result = world.classify(cx, cz);
		if (result.reason() == CableChunkClassifier.Reason.LOG_MISMATCH && index.additionsAllowed()) {
			CableAttachment attachment = chunk.getAttached(CableAttachment.TYPE);
			try {
				long seq = index.relist(cx, cz);
				chunk.setAttached(CableAttachment.TYPE, CableAttachment.of(attachment.data(world.level().getHeight()).withLog(seq,
						index.logId())));
				chunk.markUnsaved();
				NexTechLog.MAIN.warn("Cable data of chunk {},{} in {} named another chunk index; re-listed it", cx, cz,
						world.level().dimension().location());
			} catch (IOException e) {
				NexTechLog.MAIN.error("Could not re-list cable chunk {},{}", cx, cz, e);
			}
		}
		reconciler.chunkAccessible(cx, cz);
	}

	/**
	 * Runs the reconciler.
	 *
	 * @param budget       the work budget
	 * @param mutationCap  the M4 mutation cap
	 * @return the report
	 */
	public CableReconciler.TickReport tick(int budget, int mutationCap) {
		return reconciler.tick(budget, mutationCap);
	}

	// ------------------------------------------------------------------ inspection

	/**
	 * Describes a position for players and operators.
	 *
	 * @param pos  the position
	 * @param sink receives label/value lines
	 */
	public void describe(CablePos pos, BiConsumer<String, String> sink) {
		int mask = world.cellAt(pos);
		CableChunkClassifier.Result chunk = world.classify(pos.chunkX(), pos.chunkZ());
		sink.accept("chunk", chunk.status() + (chunk.reason() == null ? "" : " (" + chunk.reason() + ")"));
		if (mask == CableWorld.UNKNOWN) {
			sink.accept("cable", "unknown");
		} else if (mask == CableWorld.NO_CELL) {
			sink.accept("cable", "none");
		} else {
			List<String> faces = new ArrayList<>();
			for (CableFace face : CableFace.values()) {
				if (CableCell.has(mask, face)) {
					faces.add(face.name().toLowerCase());
				}
			}
			sink.accept("cable", faces.isEmpty() ? "not linked" : "linked " + String.join(", ", faces));
		}
		HostRead host = world.hostAt(pos);
		if (host.kind() == HostRead.Kind.BOUND) {
			MeteredLinks links = new MeteredLinks(new EngineCableLinks(engine), editMeter);
			CableTracer tracer = new CableTracer(new CableView(world, editMeter), links);
			int ports = engine.interfaceInfo(new InterfaceRef(host.device(), 0)).isPresent() ? countInterfaces(host.device()) : 0;
			for (int i = 0; i < ports; i++) {
				InterfaceRef port = new InterfaceRef(host.device(), i);
				if (engine.interfaceInfo(port).map(info -> info.kind() != InterfaceKind.WIRED).orElse(true)) {
					continue; // wireless interfaces have no cable
				}
				CableObservation observation = tracer.trace(port);
				sink.accept("port " + i, describe(observation));
			}
		}
		sink.accept("index", index.state() + ", " + index.anchoredCount() + " chunks");
	}

	private String name(DeviceId device) {
		return world.devices().find(device).map(info -> info.typeId().path().replace('_', ' ') + " at " + info.location().x() + " "
				+ info.location().y() + " " + info.location().z()).orElse("device " + device.uuid().toString().substring(0, 8));
	}

	private int countInterfaces(DeviceId device) {
		int n = 0;
		while (engine.interfaceInfo(new InterfaceRef(device, n)).isPresent()) {
			n++;
		}
		return n;
	}

	private String describe(CableObservation observation) {
		return switch (observation) {
			case CableObservation.Connected c -> "connected to " + name(c.far().device()) + " port " + c.far().index() + " ("
					+ c.length() + (c.length() == 1 ? " cable)" : " cables)");
			case CableObservation.Empty e -> "no cable";
			case CableObservation.Invalid i -> "invalid: " + i.reason().name().toLowerCase().replace('_', ' ')
					+ (i.at() == null ? "" : " at " + i.at().x() + " " + i.at().y() + " " + i.at().z());
			case CableObservation.Unknown u -> "unknown: " + u.reason().name().toLowerCase().replace('_', ' ');
		};
	}
}
