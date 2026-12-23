package dev.nextech.mod.energy;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.core.device.DeviceRecord;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.EnergyDeviceTypes;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.state.BatteryClaims;
import dev.nextech.mod.platform.Ids;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Battery energy in the device state store whose device is not live, and its recovery by an operator
 * (docs/BATTERY_BANKS.md §10). Reads the registry, the state store and chunks already in memory; never
 * loads a chunk. Server thread.
 */
public final class StrandedEnergy {
	private StrandedEnergy() {
	}

	/** Device-energy class (§10.1). */
	public enum StrandClass {
		/** Its host is in the world: not stranded. */
		LIVE,
		/** Evidence that no block holds it any more. */
		ORPHANED,
		/** Not decided without loading a chunk, or nothing is known about where it is. */
		DORMANT
	}

	/**
	 * A device's class and why.
	 *
	 * @param device   the device
	 * @param kind     its class
	 * @param state    its stored state
	 * @param evidence why it has that class
	 * @param location where it is known to have been, if anywhere
	 * @param decides  the position whose chunk would decide a DORMANT case, if one would
	 * @param record   its registry record, if any
	 */
	public record Strand(DeviceId device, StrandClass kind, EnergyStorageState state, String evidence, Optional<DeviceLocation> location,
			Optional<DeviceLocation> decides, Optional<DeviceRecord> record) {
	}

	/**
	 * The outcome of a reclaim.
	 *
	 * @param claim   the new ISSUED claim, or null if it was refused
	 * @param refusal why it was refused, or null
	 */
	public record Reclaim(BatteryClaims.Claim claim, String refusal) {
	}

	/**
	 * Classifies a device's stored energy.
	 *
	 * @param server  the server
	 * @param devices the device manager
	 * @param id      the device
	 * @return its class and the evidence
	 */
	public static Strand classify(MinecraftServer server, DeviceManager devices, DeviceId id) {
		return classify(server, devices, id, claimLocations(devices).getOrDefault(id, Set.of()));
	}

	/** Where claims say devices have been: a tombstone's destination, a claim's source (§10.1). */
	private static Map<DeviceId, Set<DeviceLocation>> claimLocations(DeviceManager devices) {
		Map<DeviceId, Set<DeviceLocation>> out = new HashMap<>();
		for (BatteryClaims.Claim c : devices.states().claims().all()) {
			if (c.redeemedBy() != null) {
				out.computeIfAbsent(c.redeemedBy(), k -> new LinkedHashSet<>()).add(c.redeemedLocation());
			}
			out.computeIfAbsent(c.source(), k -> new LinkedHashSet<>()).add(c.sourceLocation());
		}
		return out;
	}

	private static Strand classify(MinecraftServer server, DeviceManager devices, DeviceId id, Set<DeviceLocation> claimed) {
		EnergyStorageState state = devices.states().get(id, BatteryBlockEntity.STATE);
		Optional<DeviceRecord> record = devices.registry().get(id);
		Set<DeviceLocation> known = new LinkedHashSet<>();
		record.map(DeviceRecord::location).ifPresent(known::add);
		known.addAll(claimed);
		Optional<DeviceLocation> at = known.stream().findFirst();
		if (devices.liveHost(id).isPresent()) {
			return new Strand(id, StrandClass.LIVE, state, "its block is loaded", at, Optional.empty(), record);
		}
		if (record.filter(r -> r.status() == DeviceStatus.ORPHANED).isPresent()) {
			return new Strand(id, StrandClass.ORPHANED, state, "the registry marks it orphaned", at, Optional.empty(), record);
		}
		if (known.isEmpty()) {
			return new Strand(id, StrandClass.DORMANT, state, "no registry record and no known position", at, Optional.empty(), record);
		}
		for (DeviceLocation l : known) {
			ServerLevel level = server.getLevel(Ids.dimension(l));
			LevelChunk chunk = level == null ? null : level.getChunkSource().getChunkNow(l.x() >> 4, l.z() >> 4);
			if (chunk == null) {
				return new Strand(id, StrandClass.DORMANT, state, level == null ? "its dimension does not exist now" : "its chunk is not loaded", at,
						level == null ? Optional.empty() : Optional.of(l), record);
			}
			if (chunk.getBlockEntity(Ids.pos(l)) instanceof DeviceHostBlockEntity host && host.deviceId().filter(id::equals).isPresent()) {
				return new Strand(id, StrandClass.DORMANT, state, "a block there holds its id but is not active yet", at, Optional.empty(), record);
			}
		}
		return new Strand(id, StrandClass.ORPHANED, state, "its chunk is loaded and no block there holds its id", at, Optional.empty(), record);
	}

	/**
	 * Every battery state with energy whose device is not live, ORPHANED first.
	 *
	 * @param server  the server
	 * @param devices the device manager
	 * @return the strands
	 */
	public static List<Strand> list(MinecraftServer server, DeviceManager devices) {
		List<Strand> orphaned = new ArrayList<>();
		List<Strand> dormant = new ArrayList<>();
		Map<DeviceId, Set<DeviceLocation>> claimed = claimLocations(devices);
		for (DeviceId id : devices.states().idsOfType(EnergyDeviceTypes.BATTERY.id())) {
			if (devices.states().get(id, BatteryBlockEntity.STATE).stored() <= 0 || devices.liveHost(id).isPresent()) {
				continue;
			}
			Strand s = classify(server, devices, id, claimed.getOrDefault(id, Set.of()));
			(s.kind() == StrandClass.ORPHANED ? orphaned : dormant).add(s);
		}
		orphaned.addAll(dormant);
		return orphaned;
	}

	/**
	 * Why a reclaim would be refused now.
	 *
	 * @param world     the energy world
	 * @param devices   the device manager
	 * @param s         the classified device
	 * @param uncertain whether the operator accepts a DORMANT device
	 * @return the reason, or null if it may be reclaimed
	 */
	public static String refusal(EnergyWorld world, DeviceManager devices, Strand s, boolean uncertain) {
		Optional<UUID> before = devices.states().claims().reclaimedInto(s.device());
		if (before.isPresent()) {
			return "it was already reclaimed into claim " + before.get();
		}
		if (s.kind() == StrandClass.LIVE) {
			return "it is LIVE: its block is loaded and holds the energy";
		}
		if (world.holdsStorage(s.device())) {
			// unloaded in this very tick: the energy world still owns the charge and is about to write it back
			return "it stopped being loaded only now; try again in a moment";
		}
		if (s.state().stored() <= 0) {
			return "it holds no energy";
		}
		if (s.kind() == StrandClass.DORMANT && !uncertain) {
			return "it is DORMANT (" + s.evidence() + "), so it may still be in the world; load its chunk and list again, or add --uncertain";
		}
		return null;
	}

	/**
	 * Moves a stranded device's energy into a new ISSUED claim, in one step of the state store (§10.3): the
	 * claim gets the charge, the remainder and the mode; the device keeps its mode with no energy and is
	 * marked. If the device loads later it is empty: the energy exists once.
	 *
	 * @param server    the server
	 * @param world     the energy world
	 * @param devices   the device manager
	 * @param id        the device, classified again here
	 * @param uncertain whether a DORMANT device is accepted
	 * @return the claim, or the refusal
	 */
	public static Reclaim reclaim(MinecraftServer server, EnergyWorld world, DeviceManager devices, DeviceId id, boolean uncertain) {
		Strand s = classify(server, devices, id);
		String refusal = refusal(world, devices, s, uncertain);
		if (refusal != null) {
			return new Reclaim(null, refusal);
		}
		StorageMode mode = s.state().mode();
		// no known position: the origin of the overworld stands in (the claim says where from only as information)
		DeviceLocation from = s.location().orElseGet(() -> Ids.location(net.minecraft.world.level.Level.OVERWORLD, net.minecraft.core.BlockPos.ZERO));
		BatteryClaims.Claim claim = new BatteryClaims.Claim(UUID.randomUUID(), BatteryClaims.State.ISSUED, s.state().stored(), s.state().remainder(), mode,
				EnergyDeviceTypes.BATTERY.id(), id, from, s.record().flatMap(DeviceRecord::owner).orElse(null),
				server.overworld().getGameTime(), null, null, null);
		devices.states().claims().issueReclaim(claim);
		devices.states().put(id, BatteryBlockEntity.STATE, new EnergyStorageState(0, 0, mode));
		return new Reclaim(claim, null);
	}
}
