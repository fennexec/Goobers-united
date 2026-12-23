package dev.nextech.mod.device;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.device.DeviceRecord;
import dev.nextech.core.device.DeviceRegistry;
import dev.nextech.core.device.OwnershipState;
import dev.nextech.mod.device.persist.DeviceRecordNbt;
import dev.nextech.mod.device.persist.DeviceRegistrySavedData;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import dev.nextech.mod.device.state.OwnershipStore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Ownership persistence benchmark (docs/BATTERY_BANKS.md §12 I 6, N7): the per-save read-back of the
 * registry file R and the device state file F, the load-time consistency pass, and the save
 * (encoding on the server thread, compressed write on the IO pool), at 10,000 / 100,000 / 1,000,000
 * device records. Not part of {@code build}:
 *
 * <pre>./gradlew --offline :nextech-mod:ownershipBenchmark [-Pquick]</pre>
 *
 * Records are representative of a long-lived world: 70 % owned by 64 players, 20 % unowned, 10 %
 * unknown; device types battery / cable / router / laptop; every owned and unowned device has a
 * provenance snapshot (20 % of player-created ones with a claim time), 30 % have a small device
 * state, 1 % have an open conflict with evidence, 0.1 % a removal tombstone. Timings are wall clock
 * in milliseconds (median and maximum of the repetitions after warm-up); allocation is the bytes
 * the measuring thread allocated; peak heap is the sum of heap pool peaks across one size.
 */
public final class OwnershipBenchmark {
	private static final NamespacedId[] TYPES = {
			NamespacedId.of("nextech", "battery"), NamespacedId.of("nextech", "copper_cable"),
			NamespacedId.of("nextech", "router"), NamespacedId.of("nextech", "laptop")};
	private static final NamespacedId OVERWORLD = NamespacedId.of("minecraft", "overworld");

	private OwnershipBenchmark() {
	}

	record Files2(CompoundTag r, CompoundTag f) {
	}

	static Files2 generate(int n, long seed) {
		Random random = new Random(seed);
		UUID[] players = new UUID[64];
		for (int i = 0; i < players.length; i++) {
			players[i] = new UUID(7, i);
		}
		ListTag devices = new ListTag();
		DeviceStateSavedData f = DeviceStateSavedData.parse(new CompoundTag());
		OwnershipStore store = f.ownership();
		for (int i = 0; i < n; i++) {
			DeviceId id = new DeviceId(new UUID(random.nextLong(), random.nextLong()));
			DeviceLocation at = new DeviceLocation(OVERWORLD, random.nextInt(200_000) - 100_000, random.nextInt(320) - 64,
					random.nextInt(200_000) - 100_000);
			int roll = random.nextInt(100);
			OwnershipState state = roll < 70 ? OwnershipState.KNOWN_OWNER : roll < 90 ? OwnershipState.KNOWN_UNOWNED : OwnershipState.OWNERSHIP_UNKNOWN;
			UUID owner = state == OwnershipState.KNOWN_OWNER ? players[random.nextInt(players.length)] : null;
			DeviceRecord record = new DeviceRecord(id, TYPES[random.nextInt(TYPES.length)], at, owner, state, DeviceStatus.DORMANT, null,
					random.nextInt(1_000_000), random.nextInt(1_000_000));
			devices.add(DeviceRecordNbt.encode(record, null));
			Long placedAt = state == OwnershipState.KNOWN_OWNER && random.nextInt(5) == 0 ? (long) random.nextInt(1_000_000) : null;
			store.putSnapshot(OwnershipStore.Snapshot.of(id, state, owner, at, placedAt,
					state == OwnershipState.OWNERSHIP_UNKNOWN ? OwnershipStore.Origin.UNKNOWN_SET : OwnershipStore.Origin.CREATED, random.nextInt(1_000_000)));
			if (random.nextInt(100) < 30) {
				f.put(id, BenchmarkState.SPEC, random.nextInt(100_000));
			}
			if (state == OwnershipState.OWNERSHIP_UNKNOWN && random.nextInt(10) == 0) {
				CompoundTag evidence = OwnershipStore.Snapshot.of(id, OwnershipState.KNOWN_OWNER, players[0], at, null,
						OwnershipStore.Origin.CREATED, 1).encode();
				store.addConflict(id, at, OwnershipStore.Reason.EVIDENCE_DISAGREES, "benchmark", evidence, null, null, 1);
			}
			if (random.nextInt(1000) == 0) {
				store.removed(new DeviceId(new UUID(random.nextLong(), random.nextLong())), 1);
			}
		}
		CompoundTag r = new CompoundTag();
		r.putInt("schema_version", DeviceRegistrySavedData.SCHEMA_VERSION);
		r.put("devices", devices);
		r.put("quarantine", new ListTag());
		return new Files2(r, f.write());
	}

	/** A small device state, as batteries and breakers store (an int counter). */
	static final class BenchmarkState {
		static final dev.nextech.mod.device.state.DeviceStateSpec<Integer> SPEC = new dev.nextech.mod.device.state.DeviceStateSpec<>(
				NamespacedId.of("nextech", "battery"), com.mojang.serialization.Codec.INT, () -> 0,
				dev.nextech.core.data.MigrationChain.<net.minecraft.nbt.Tag>builder("bench", 1).build());
	}

	record Sample(double ms, long allocated) {
	}

	static <T> Sample measure(Supplier<T> work, Object[] sink) {
		com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
		long tid = Thread.currentThread().threadId();
		long a0 = threads.getThreadAllocatedBytes(tid);
		long t0 = System.nanoTime();
		sink[0] = work.get();
		long t1 = System.nanoTime();
		long a1 = threads.getThreadAllocatedBytes(tid);
		return new Sample((t1 - t0) / 1e6, a1 - a0);
	}

	static void resetPeaks() {
		for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
			if (pool.getType() == MemoryType.HEAP) {
				pool.resetPeakUsage();
			}
		}
	}

	static long peakHeap() {
		long sum = 0;
		for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
			if (pool.getType() == MemoryType.HEAP && pool.getPeakUsage() != null) {
				sum += pool.getPeakUsage().getUsed();
			}
		}
		return sum;
	}

	static CompoundTag wrap(CompoundTag data) {
		CompoundTag file = new CompoundTag();
		file.putInt("DataVersion", 4554);
		file.put("data", data);
		return file;
	}

	/** One full cycle on files of one size. */
	static Map<String, Sample> cycle(Files2 files, Path dir) throws Exception {
		Object[] sink = new Object[1];
		Map<String, Sample> out = new java.util.LinkedHashMap<>();
		// load: parse both files as vanilla's codec hands them over, attach, then the consistency pass
		DeviceRegistrySavedData[] r = new DeviceRegistrySavedData[1];
		DeviceStateSavedData[] f = new DeviceStateSavedData[1];
		out.put("load: parse R+F (existing cost)", measure(() -> {
			r[0] = DeviceRegistrySavedData.parse(files.r(), (reason, t) -> { });
			f[0] = DeviceStateSavedData.parse(files.f());
			return r[0];
		}, sink));
		OwnershipService service = new OwnershipService(() -> 2_000_000L, f[0].ownership(), r[0]);
		DeviceRegistry registry = new DeviceRegistry(UUID::randomUUID, () -> 2_000_000L, e -> { }, service);
		service.attach(registry);
		out.put("load: registry attach (existing cost)", measure(() -> r[0].attach(registry), sink));
		out.put("load: ownership consistency pass", measure(service::consistencyPass, sink));
		// save: encoding happens on the server thread, the compressed write on vanilla's IO pool
		CompoundTag[] encoded = new CompoundTag[2];
		out.put("save: encode R+F (server thread)", measure(() -> {
			encoded[0] = r[0].write();
			encoded[1] = f[0].write();
			return encoded;
		}, sink));
		Path rPath = dir.resolve("nextech_devices.dat");
		Path fPath = dir.resolve("nextech_device_state.dat");
		out.put("save: compress+write R+F (IO pool)", measure(() -> {
			try {
				NbtIo.writeCompressed(wrap(encoded[0]), rPath);
				NbtIo.writeCompressed(wrap(encoded[1]), fPath);
			} catch (java.io.IOException e) {
				throw new IllegalStateException(e);
			}
			return null;
		}, sink));
		// BEFORE_SAVE read-back, incremental and asynchronous (§16.4): request on the server thread
		// (pending work only), one read+verify+known-good refresh per file and the compute on the IO
		// pool, application on the server thread. Pending work: claims of 0.1 % of devices (devices
		// placed since the last save), the open conflicts (unconfirmed after a load), no pending unknowns.
		Map<DeviceId, dev.nextech.core.device.PlacementClaim> claims = new java.util.HashMap<>();
		int wanted = Math.max(10, registry.size() / 1000);
		for (DeviceRecord rec : registry.snapshot()) {
			if (claims.size() >= wanted) {
				break;
			}
			if (rec.ownership() == OwnershipState.KNOWN_OWNER) {
				long t = f[0].ownership().snapshot(rec.id()).map(OwnershipStore.Snapshot::placedAt).filter(java.util.Objects::nonNull).orElse(0L);
				claims.put(rec.id(), new dev.nextech.core.device.PlacementClaim(rec.ownerId(), rec.location(), t, rec.id()));
			}
		}
		dev.nextech.mod.device.state.OwnershipReadBack.Request[] request = new dev.nextech.mod.device.state.OwnershipReadBack.Request[1];
		out.put("BEFORE_SAVE: prepare request (server thread)", measure(() -> request[0] = service.prepareReadBack(claims), sink));
		dev.nextech.mod.device.state.OwnershipReadBack.Result[] result = new dev.nextech.mod.device.state.OwnershipReadBack.Result[1];
		out.put("BEFORE_SAVE: read+verify+refresh R+F (IO pool)", measure(() -> {
			Optional<CompoundTag> fData = dev.nextech.mod.persist.DataFiles.readVerifyAndRefresh(fPath, "nextech_device_state");
			Optional<CompoundTag> rData = dev.nextech.mod.persist.DataFiles.readVerifyAndRefresh(rPath, "nextech_devices");
			result[0] = dev.nextech.mod.device.state.OwnershipReadBack.compute(request[0], fData, rData);
			return result[0];
		}, sink));
		out.put("BEFORE_SAVE: apply result (server thread)", measure(() -> service.applyReadBack(result[0], id -> null), sink));
		out.put("file sizes (bytes, R+F)", new Sample(Files.size(rPath) + Files.size(fPath), 0));
		return out;
	}

	static double median(double[] v) {
		double[] c = v.clone();
		Arrays.sort(c);
		return c[c.length / 2];
	}

	/**
	 * Runs the benchmark.
	 *
	 * @param args {@code quick} for 10k and 100k only
	 * @throws Exception on I/O failure
	 */
	public static void main(String[] args) throws Exception {
		boolean quick = args.length > 0 && args[0].equals("quick");
		int[] sizes = quick ? new int[] {10_000, 100_000}
				: args.length > 0 ? Arrays.stream(args[0].split(",")).mapToInt(Integer::parseInt).toArray()
				: new int[] {10_000, 100_000, 1_000_000};
		Path dir = Files.createTempDirectory("nextech-ownership-bench");
		System.out.printf("Ownership persistence benchmark%nJVM %s %s, %d cpus, max heap %d MiB, OS %s %s%n",
				System.getProperty("java.vm.name"), System.getProperty("java.runtime.version"), Runtime.getRuntime().availableProcessors(),
				Runtime.getRuntime().maxMemory() >> 20, System.getProperty("os.name"), System.getProperty("os.version"));
		// warm-up: 3 cycles at 10k
		Files2 warm = generate(10_000, 1);
		for (int i = 0; i < 3; i++) {
			cycle(warm, dir);
		}
		for (int n : sizes) {
			Files2 files = generate(n, n);
			int reps = n >= 1_000_000 ? 2 : 5;
			List<Map<String, Sample>> runs = new ArrayList<>();
			System.gc();
			resetPeaks();
			for (int i = 0; i < reps; i++) {
				runs.add(cycle(files, dir));
			}
			long peak = peakHeap();
			System.out.printf("%n== %,d records (%d repetitions, peak heap during runs %,d MiB) ==%n", n, reps, peak >> 20);
			for (String key : runs.get(0).keySet()) {
				double[] ms = runs.stream().mapToDouble(m -> m.get(key).ms()).toArray();
				long alloc = runs.stream().mapToLong(m -> m.get(key).allocated()).max().orElse(0);
				if (key.startsWith("file sizes")) {
					System.out.printf("  %-45s %,15.0f%n", key, ms[0]);
				} else {
					System.out.printf("  %-45s median %9.1f ms  max %9.1f ms  alloc %,8d MiB%n", key, median(ms),
							Arrays.stream(ms).max().orElse(0), alloc >> 20);
				}
			}
		}
		try (var files = Files.list(dir)) {
			for (Path p : files.toList()) {
				Files.delete(p);
			}
		}
		Files.delete(dir);
	}
}
