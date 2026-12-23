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
import dev.nextech.core.network.cable.CableLayer;
import dev.nextech.core.network.cable.CableLimits;
import dev.nextech.core.network.cable.CableObservation;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.core.network.cable.CableReconciler;
import dev.nextech.core.network.cable.CableReport;
import dev.nextech.core.network.cable.CableTracer;
import dev.nextech.core.network.cable.CableView;
import dev.nextech.core.network.cable.CableWalk;
import dev.nextech.core.network.cable.CableWorld;
import dev.nextech.core.network.cable.EngineCableLinks;
import dev.nextech.core.network.cable.HostRead;
import dev.nextech.core.network.cable.MeteredLinks;
import dev.nextech.core.network.cable.NioCableLogFiles;
import dev.nextech.core.network.cable.WorkMeter;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.device.DeviceManager;
import net.minecraft.core.BlockPos;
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
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
		if (index.problem() == CableChunkIndex.Problem.RESTORED) {
			NexTechLog.MAIN.warn("Cable chunk index of {} was missing or damaged and has been restored from its second copy ({} chunks)",
					level.dimension().location(), index.anchoredCount());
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
		String note = edit.notes().isEmpty() ? "" : ". " + unlinked(edit.notes().get(0));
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

	/** Why a new network cell was not linked to something beside it. */
	private static String unlinked(CableEdit.Note note) {
		return switch (note.rule()) {
			case TOO_MANY_CANDIDATES -> NO_BRANCH;
			case SAME_DEVICE -> "Not linked: both ends would be at the same device";
			case TOO_LONG -> "Not linked: a network cable reaches " + CableLimits.MAX_RUN + " blocks";
			case WALK_NOT_PROVEN -> "Not linked" + (note.reason() == null ? "" : ": " + note.reason().name().toLowerCase(java.util.Locale.ROOT).replace('_', ' '));
		};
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

	/**
	 * The chunk's cells per layer, for chunks that hold another layer than network or are over the
	 * storage cap (network-only chunks under the cap show nothing new).
	 *
	 * @param pos a position in the chunk
	 * @return the line, if there is anything to say
	 */
	public Optional<String> layers(CablePos pos) {
		LevelChunk chunk = world.chunk(pos.chunkX(), pos.chunkZ());
		CableAttachment attachment = chunk == null ? null : chunk.getAttached(CableAttachment.TYPE);
		if (attachment == null) {
			return Optional.empty();
		}
		CableChunkData data = attachment.data(world.level().getHeight());
		if (data.opaqueValue() != null) {
			return Optional.empty(); // the chunk line already says unknown
		}
		if (data.writeVersion() == CableChunkData.V1 && data.version() == CableChunkData.V1 && !data.overCap()) {
			return Optional.empty();
		}
		List<String> parts = new ArrayList<>();
		for (CableLayer layer : CableLayer.values()) {
			int n = data.cellCount(layer);
			if (n > 0) {
				parts.add(CableTypes.label(layer) + " " + n + (data.overCap(layer) ? " (over the cap of " + CableChunkData.CAP + ": no more can be added)" : ""));
			}
		}
		if (data.hasDamage()) {
			parts.add(data.damagedEntries().length + " damaged entries kept");
		}
		return Optional.of("format v" + data.version() + (parts.isEmpty() ? ", no cells" : ", " + String.join(", ", parts)));
	}

	/** The outcome of {@link #placeEnergy} where a cable lay already: linked, no cable used. */
	public static final String CONNECTED = "Cables connected";

	/** Said where a network cable would need a third link. */
	public static final String NO_BRANCH = "Network cables cannot branch: put a Network Switch where they should split";

	private static String refusal(CableEdit.Refusal refusal) {
		return switch (refusal) {
			case UNKNOWN_POSITION -> "That position is not loaded or its cable data is damaged";
			case OCCUPIED -> "There is already a cable here";
			case NO_CELL -> "There is no cable here";
			case DEVICE_HOST -> "Cables cannot go inside a network device";
			case ALREADY_LINKED -> "Already linked";
			case NOT_PROVEN -> "The link could not be proven safe (loop, too long, taken port or unknown area)";
			case TOO_MANY_LINKS -> NO_BRANCH;
			case NO_PORT -> "That face has no wired port";
		};
	}

	/** A cell to write: its new mask, or {@link CableEdit.Change#REMOVE}. */
	private record Write(CablePos pos, CableLayer layer, int mask) {
		boolean removes() {
			return mask == CableEdit.Change.REMOVE;
		}
	}

	/**
	 * Writes an accepted network edit, then hands the devices beside it to the reconciler.
	 *
	 * @return {@code null}, or why nothing was written
	 */
	private String apply(CableEdit edit) {
		String failure = write(edit.changes().stream().map(c -> new Write(c.pos(), CableLayer.NETWORK, c.mask())).toList());
		if (failure != null) {
			return failure;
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

	/**
	 * Writes cells to the chunk attachments, all or none. Chunks that gain their first cell are listed
	 * in the index first; if that fails nothing is written.
	 *
	 * @return {@code null}, or why nothing was written
	 */
	private String write(List<Write> writes) {
		Map<Long, List<Write>> byChunk = new LinkedHashMap<>();
		for (Write w : writes) {
			byChunk.computeIfAbsent(w.pos().chunkKey(), k -> new ArrayList<>()).add(w);
		}
		ServerLevel level = world.level();
		String refusal = refusal(byChunk);
		if (refusal != null) {
			return refusal; // checked before anything is written: an edit is applied whole or not at all
		}
		for (Write w : writes) {
			String unclaimed = w.removes() ? null : CableTypes.claim(w.layer());
			if (unclaimed != null) {
				return unclaimed;
			}
		}
		for (Map.Entry<Long, List<Write>> entry : byChunk.entrySet()) {
			int cx = CablePos.chunkX(entry.getKey());
			int cz = CablePos.chunkZ(entry.getKey());
			if (!index.contains(cx, cz) && entry.getValue().stream().anyMatch(w -> !w.removes())) {
				try {
					index.add(cx, cz);
				} catch (IOException e) {
					NexTechLog.MAIN.error("Cable chunk index write failed; cables can no longer be added in {}", level.dimension().location(), e);
					return "The cable index could not be written; cables cannot be added (see the server log)";
				}
			}
		}
		for (Map.Entry<Long, List<Write>> entry : byChunk.entrySet()) {
			int cx = CablePos.chunkX(entry.getKey());
			int cz = CablePos.chunkZ(entry.getKey());
			LevelChunk chunk = world.chunk(cx, cz);
			CableChunkData data = dataOf(chunk);
			if (data == null) {
				data = CableChunkData.explicitEmpty(index.logId());
			}
			for (Write w : entry.getValue()) {
				int key = world.localKey(w.pos());
				if (!w.removes()) {
					data = data.withCell(key, w.layer(), w.mask());
				} else if (data.lookup(key, w.layer()) != CableChunkData.NO_CELL) {
					data = data.withoutCell(key, w.layer());
				}
			}
			long seq = index.seqOf(cx, cz);
			if (seq != CableChunkData.NO_SEQ && (data.logSeq() != seq || !index.logId().equals(data.logId()))) {
				data = data.withLog(seq, index.logId());
			}
			chunk.setAttached(CableAttachment.TYPE, CableAttachment.of(data));
			chunk.markUnsaved();
		}
		NexTechRuntime.energy().ifPresent(energy -> {
			for (Write w : writes) {
				if (w.layer().energy()) {
					energy.cableChanged(level, new BlockPos(w.pos().x(), w.pos().y(), w.pos().z()));
				}
			}
		});
		return null;
	}

	private CableChunkData dataOf(LevelChunk chunk) {
		CableAttachment attachment = chunk == null ? null : chunk.getAttached(CableAttachment.TYPE);
		return attachment == null ? null : attachment.data(world.level().getHeight());
	}

	/**
	 * Why these cells cannot be written: an unknown or damaged place, a dimension whose index takes no
	 * new cells, or the storage cap ({@link CableChunkData#CAP} cells per layer and chunk). Only new
	 * cells count for the cap: link changes and removals are always allowed, and a chunk already over it
	 * keeps all of its cells.
	 *
	 * @return {@code null}, or why the edit is refused
	 */
	private String refusal(Map<Long, List<Write>> byChunk) {
		for (Map.Entry<Long, List<Write>> entry : byChunk.entrySet()) {
			int cx = CablePos.chunkX(entry.getKey());
			int cz = CablePos.chunkZ(entry.getKey());
			if (world.classify(cx, cz).status() == CableChunkClassifier.Status.UNKNOWN) {
				return refusal(CableEdit.Refusal.UNKNOWN_POSITION);
			}
			CableChunkData data = dataOf(world.chunk(cx, cz));
			Map<CableLayer, Integer> added = new EnumMap<>(CableLayer.class);
			for (Write w : entry.getValue()) {
				int old = data == null ? CableChunkData.NO_CELL : data.lookup(world.localKey(w.pos()), w.layer());
				if (old == CableChunkData.DAMAGED) {
					return refusal(CableEdit.Refusal.UNKNOWN_POSITION);
				}
				if (!w.removes() && old == CableChunkData.NO_CELL) {
					added.merge(w.layer(), 1, Integer::sum);
				}
			}
			if (!added.isEmpty() && !index.additionsAllowed()) {
				return "Cables cannot be added in this dimension: the cable index is " + index.state();
			}
			for (Map.Entry<CableLayer, Integer> layer : added.entrySet()) {
				if (data != null && !data.fits(layer.getKey(), layer.getValue())) {
					return "This chunk already holds " + data.cellCount(layer.getKey()) + " " + CableTypes.label(layer.getKey())
							+ " cables, the most a chunk can take (" + CableChunkData.CAP + ")";
				}
			}
		}
		return null;
	}

	// ------------------------------------------------------------------ energy cells

	/**
	 * A hidden energy cable cell.
	 *
	 * @param layer its tier
	 * @param mask  the faces it links through (any number)
	 */
	public record EnergyCell(CableLayer layer, int mask) {
	}

	/**
	 * The energy cell at a position (at most one: the copper one if damaged data holds both).
	 *
	 * @param pos the position
	 * @return the cell, or {@code null} if there is none or the position is unknown
	 */
	public EnergyCell energyCell(CablePos pos) {
		int cell = world.energyAt(pos);
		return cell < 0 ? null : new EnergyCell(CableLayer.byId(cell >> 6), cell & CableCell.ALL);
	}

	/**
	 * The energy cells of a chunk, in storage order.
	 *
	 * @param chunkX chunk x
	 * @param chunkZ chunk z
	 * @return their positions; empty if the chunk is not loaded or its data cannot be used
	 */
	public List<BlockPos> energyCells(int chunkX, int chunkZ) {
		CableChunkData data = world.classify(chunkX, chunkZ).data();
		if (data == null) {
			return List.of();
		}
		List<BlockPos> out = new ArrayList<>();
		for (CableLayer layer : CableLayer.values()) {
			for (int key : layer.energy() ? data.cellKeys(layer) : new int[0]) {
				out.add(new BlockPos((chunkX << 4) + (key & 15), (key >>> 8) + world.level().getMinY(), (chunkZ << 4) + (key >> 4 & 15)));
			}
		}
		return out;
	}

	/** @return a new plan for energy cells of this dimension */
	public EnergyCablePlan energyPlan() {
		return new EnergyCablePlan(this);
	}

	/** Writes a plan's cells ({@code null}: removed), all or none; returns {@code null} or why not. */
	String writeEnergy(Map<CablePos, EnergyCell> cells) {
		List<Write> writes = new ArrayList<>();
		cells.forEach((pos, cell) -> {
			EnergyCell old = energyCell(pos);
			if (old != null && (cell == null || cell.layer() != old.layer())) {
				writes.add(new Write(pos, old.layer(), CableEdit.Change.REMOVE));
			}
			if (cell != null) {
				writes.add(new Write(pos, cell.layer(), cell.mask()));
			}
		});
		return write(writes);
	}

	/**
	 * Lays one energy cell and links it to every energy cable and energy device it touches.
	 *
	 * @param pos   the position
	 * @param layer the tier
	 * @return the outcome
	 */
	public Result placeEnergy(CablePos pos, CableLayer layer) {
		if (world.cellAt(pos, layer) == CableWorld.UNKNOWN || !world.inHeight(pos)) {
			return new Result(false, refusal(CableEdit.Refusal.UNKNOWN_POSITION));
		}
		if (energyCell(pos) != null) {
			// a cable that lies here already: connect it with what it touches (a route links only its ends)
			CableLayer own = energyCell(pos).layer();
			EnergyCablePlan plan = energyPlan();
			int before = energyCell(pos).mask();
			if (plan.join(pos, own, before) == before) {
				return new Result(false, "There is already an energy cable here, connected to all it touches");
			}
			String failure = plan.commit();
			return failure != null ? new Result(false, failure) : new Result(true, CONNECTED);
		}
		if (world.hostAt(pos).kind() != HostRead.Kind.NONE) {
			return new Result(false, "Cables cannot go inside a device");
		}
		EnergyCablePlan plan = energyPlan();
		int links = CableCell.links(plan.join(pos, layer, 0));
		String failure = plan.commit();
		return failure != null ? new Result(false, failure)
				: new Result(true, "Cable placed" + (links == 0 ? ", not linked" : ", " + links + (links == 1 ? " link" : " links")));
	}

	/**
	 * Removes an energy cell.
	 *
	 * @param pos the position
	 * @return the outcome
	 */
	public Result removeEnergy(CablePos pos) {
		if (energyCell(pos) == null) {
			return new Result(false, refusal(CableEdit.Refusal.NO_CELL));
		}
		EnergyCablePlan plan = energyPlan();
		plan.remove(pos);
		String failure = plan.commit();
		return failure != null ? new Result(false, failure) : new Result(true, "Cable removed");
	}

	/**
	 * Lays a whole network run (see {@link CableEditor#route}).
	 *
	 * @param run  the new cells in order
	 * @param from the cell or device before them, or {@code null}
	 * @param to   the cell or device after them, or {@code null}
	 * @return the outcome
	 */
	public Result route(List<CablePos> run, CablePos from, CablePos to) {
		editMeter.beginOperation();
		CableEdit edit = new CableEditor(new CableView(world, editMeter)).route(run, from, to);
		editMeter.endOperation();
		if (!edit.accepted()) {
			boolean longer = edit.notes().stream().anyMatch(n -> n.rule() == CableEdit.Rule.TOO_LONG);
			return new Result(false, longer ? "Too long: a network cable reaches " + CableLimits.MAX_RUN + " blocks"
					: edit.refusal() == CableEdit.Refusal.NOT_PROVEN && edit.notes().stream().anyMatch(n -> n.reason() == CableWalk.AbortReason.PORT_TAKEN)
					? "That connection already has a cable" : refusal(edit.refusal()));
		}
		String failure = apply(edit);
		if (failure != null) {
			return new Result(false, failure);
		}
		for (CableEdit.Change change : edit.changes()) {
			reconciler.cellsChanged(change.pos(), change.mask());
		}
		return new Result(true, "Cable laid");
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
		NexTechRuntime.energy().ifPresent(energy -> energy.cablesLoaded(world.level(), chunk.getPos()));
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
		layers(pos).ifPresent(line -> sink.accept("chunk layers", line));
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
		EnergyCell energy = energyCell(pos);
		if (energy != null) {
			List<String> faces = java.util.Arrays.stream(CableFace.values()).filter(f -> CableCell.has(energy.mask(), f))
					.map(f -> f.name().toLowerCase()).toList();
			sink.accept(CableTypes.label(energy.layer()) + " cable", faces.isEmpty() ? "not linked" : "linked " + String.join(", ", faces));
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
		CableTypes.describe().ifPresent(line -> sink.accept("cables of other mods", line));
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
