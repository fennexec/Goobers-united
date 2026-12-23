package dev.nextech.mod.cable;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceKind;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.NetworkDevice;
import dev.nextech.core.network.cable.CableChunkClassifier;
import dev.nextech.core.network.cable.CableChunkData;
import dev.nextech.core.network.cable.CableChunkIndex;
import dev.nextech.core.network.cable.CableFace;
import dev.nextech.core.network.cable.CableLayer;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.core.network.cable.CableWorld;
import dev.nextech.core.network.cable.HostRead;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.DeviceMounting;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The cable view of one dimension. Never loads a chunk: a chunk that is not loaded is unknown, and
 * so is a chunk whose cable data is damaged or does not match the dimension's chunk index.
 *
 * <p>Face mapping (internal, no API change): a network device with {@code k} wired interfaces maps
 * face {@code i} (down, up, north, south, west, east) to its {@code (i mod k)}-th wired interface;
 * one wired interface is therefore reachable from every face.
 */
public final class LevelCableWorld implements CableWorld {
	private final ServerLevel level;
	private final DeviceManager devices;
	private final CableChunkIndex index;

	LevelCableWorld(ServerLevel level, DeviceManager devices, CableChunkIndex index) {
		this.level = level;
		this.devices = devices;
		this.index = index;
	}

	/** @return the device manager */
	public DeviceManager devices() {
		return devices;
	}

	/**
	 * Returns the level.
	 *
	 * @return the level
	 */
	public ServerLevel level() {
		return level;
	}

	LevelChunk chunk(int chunkX, int chunkZ) {
		return level.getChunkSource().getChunkNow(chunkX, chunkZ);
	}

	/** The classification of a loaded chunk, or {@code null} if it is not loaded. */
	CableChunkClassifier.Result classify(int chunkX, int chunkZ) {
		LevelChunk chunk = chunk(chunkX, chunkZ);
		if (chunk == null) {
			return CableChunkClassifier.classify(false, null, chunkX, chunkZ, index);
		}
		CableAttachment attachment = chunk.getAttached(CableAttachment.TYPE);
		return CableChunkClassifier.classify(true, attachment == null ? null : attachment.data(level.getHeight()), chunkX, chunkZ,
				index);
	}

	int localKey(CablePos pos) {
		return CableChunkData.localKey(pos.x() & 15, pos.z() & 15, pos.y() - level.getMinY());
	}

	boolean inHeight(CablePos pos) {
		return pos.y() >= level.getMinY() && pos.y() < level.getMinY() + level.getHeight();
	}

	@Override
	public int cellAt(CablePos pos) {
		if (!inHeight(pos)) {
			return NO_CELL;
		}
		CableChunkClassifier.Result result = classify(pos.chunkX(), pos.chunkZ());
		return switch (result.status()) {
			case UNKNOWN -> UNKNOWN;
			case KNOWN_EMPTY -> NO_CELL;
			case KNOWN -> {
				int mask = result.data().lookup(localKey(pos));
				yield mask == CableChunkData.DAMAGED ? UNKNOWN : mask;
			}
		};
	}

	/**
	 * The cell of one layer at a position (read only; the cable tool uses it to tell layers apart).
	 *
	 * @param pos   the position
	 * @param layer the layer
	 * @return the link mask, {@link #NO_CELL} or {@link #UNKNOWN}
	 */
	public int cellAt(CablePos pos, CableLayer layer) {
		if (!inHeight(pos)) {
			return NO_CELL;
		}
		CableChunkClassifier.Result result = classify(pos.chunkX(), pos.chunkZ());
		return switch (result.status()) {
			case UNKNOWN -> UNKNOWN;
			case KNOWN_EMPTY -> NO_CELL;
			case KNOWN -> {
				int mask = result.data().lookup(localKey(pos), layer);
				yield mask == CableChunkData.DAMAGED ? UNKNOWN : mask;
			}
		};
	}

	/**
	 * The energy cell at a position, of any kind (the first layer's if damaged data holds two).
	 *
	 * @param pos the position
	 * @return the layer id times 64 plus the link mask, {@link #NO_CELL} or {@link #UNKNOWN}
	 */
	public int energyAt(CablePos pos) {
		if (!inHeight(pos)) {
			return NO_CELL;
		}
		CableChunkClassifier.Result result = classify(pos.chunkX(), pos.chunkZ());
		if (result.status() != CableChunkClassifier.Status.KNOWN) {
			return result.status() == CableChunkClassifier.Status.UNKNOWN ? UNKNOWN : NO_CELL;
		}
		int key = localKey(pos);
		for (int id = CableLayer.ENERGY_COPPER.id(); id < CableLayer.ID_SPACE; id++) {
			int mask = result.data().lookup(key, CableLayer.byId(id));
			if (mask != CableChunkData.NO_CELL) {
				return mask == CableChunkData.DAMAGED ? UNKNOWN : id << 6 | mask;
			}
		}
		return NO_CELL;
	}

	@Override
	public HostRead hostAt(CablePos pos) {
		if (!inHeight(pos)) {
			return HostRead.NONE;
		}
		LevelChunk chunk = chunk(pos.chunkX(), pos.chunkZ());
		if (chunk == null) {
			return HostRead.UNKNOWN;
		}
		BlockEntity entity = chunk.getBlockEntity(new BlockPos(pos.x(), pos.y(), pos.z()));
		if (!(entity instanceof DeviceHostBlockEntity host)) {
			return HostRead.NONE;
		}
		Optional<DeviceId> id = host.deviceId();
		if (id.isEmpty() || devices.liveHost(id.get()).filter(live -> live == host).isEmpty()) {
			return HostRead.UNBOUND;
		}
		return HostRead.bound(id.get());
	}

	@Override
	public CablePos hostOf(DeviceId device) {
		return devices.liveHost(device).filter(host -> host.getLevel() == level && !devices.isHeld(device)).map(host -> {
			BlockPos p = host.getBlockPos();
			return new CablePos(p.getX(), p.getY(), p.getZ());
		}).orElse(null);
	}

	@Override
	public int wiredInterfaceAt(DeviceId device, CableFace face) {
		Optional<NetworkDevice> capability = devices.capability(device, NexTechCapabilities.NETWORK_DEVICE);
		if (capability.isEmpty()) {
			return UNKNOWN;
		}
		List<InterfaceSpec> specs;
		try {
			specs = capability.get().interfaces();
		} catch (RuntimeException e) {
			return UNKNOWN;
		}
		// The face rule is defined in the device's own frame (H3): a mounted device turns its ports with
		// it. Devices without mounting, and mounted ones in the default orientation (floor, north, as
		// every device saved before H3 loads), map faces one to one, as before.
		CableFace local = devices.liveHost(device).filter(host -> host.getLevel() == level)
				.map(host -> DeviceMounting.orientation(host.getBlockState()).toLocal(face)).orElse(face);
		return wiredIndex(specs, local);
	}

	/**
	 * The face rule.
	 *
	 * @param specs the interfaces
	 * @param face  the face
	 * @return the interface index or {@link #NO_PORT}
	 */
	public static int wiredIndex(List<InterfaceSpec> specs, CableFace face) {
		List<Integer> wired = new ArrayList<>();
		for (int i = 0; i < specs.size(); i++) {
			if (specs.get(i).kind() == InterfaceKind.WIRED) {
				wired.add(i);
			}
		}
		return wired.isEmpty() ? NO_PORT : wired.get(face.ordinal() % wired.size());
	}
}
