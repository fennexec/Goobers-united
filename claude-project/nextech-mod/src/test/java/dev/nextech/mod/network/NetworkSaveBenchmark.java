package dev.nextech.mod.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.core.network.NetworkEngine;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * M4.6: cost of the world-save file at 100 / 1 000 / 10 000 devices
 * ({@code ./gradlew :nextech-mod:networkSaveBenchmark}; tagged, so {@code build} skips it).
 * Topology: the core benchmark's campus (router grid, 9 hosts per router, 10 devices per router).
 * Each step runs 3 warm-up and 10 measured repetitions; the median and the slowest are reported.
 */
@Tag("benchmark")
class NetworkSaveBenchmark {
	static final int WARMUP = 3;
	static final int REPEATS = 10;
	static final BiConsumer<String, CompoundTag> NO_BACKUP = (reason, tag) -> { };

	static DeviceId id(int n) {
		return new DeviceId(new UUID(0x5A7EL, n));
	}

	static void ok(NetworkConfigResult r) {
		if (r != NetworkConfigResult.OK) {
			throw new IllegalStateException(r.toString());
		}
	}

	static NetworkEngine campus(int devices) {
		NetworkEngine engine = new NetworkEngine();
		int routers = devices / 10;
		int side = (int) Math.ceil(Math.sqrt(routers));
		List<DeviceId> ids = new ArrayList<>();
		for (int r = 0; r < routers; r++) {
			List<InterfaceSpec> specs = new ArrayList<>();
			for (int k = 0; k < 9; k++) {
				specs.add(InterfaceSpec.wired(0));
			}
			for (int k = 1; k <= 4; k++) {
				specs.add(InterfaceSpec.wired(k));
			}
			DeviceId router = id(1 + r);
			ok(engine.register(router, NetworkRole.ROUTER, specs));
			for (int k = 1; k <= 4; k++) {
				ok(engine.setLanGroupTransit(new LanGroupRef(router, k)));
			}
			ids.add(router);
			if (r >= side) {
				ok(engine.connect(new InterfaceRef(ids.get(r - side), 10), new InterfaceRef(router, 9)));
			}
			if (r % side > 0) {
				ok(engine.connect(new InterfaceRef(ids.get(r - 1), 12), new InterfaceRef(router, 11)));
			}
			for (int k = 0; k < 9; k++) {
				DeviceId host = id(1_000_000 + r * 9 + k);
				ok(engine.register(host, NetworkRole.ENDPOINT));
				ok(engine.connect(new InterfaceRef(host, 0), new InterfaceRef(router, k)));
				ok(engine.setOnline(host, true));
			}
			ok(engine.setOnline(router, true));
		}
		return engine;
	}

	record Timing(double medianMs, double maxMs) {
	}

	static Timing time(Runnable step) {
		for (int i = 0; i < WARMUP; i++) {
			step.run();
		}
		long[] t = new long[REPEATS];
		for (int i = 0; i < REPEATS; i++) {
			long t0 = System.nanoTime();
			step.run();
			t[i] = System.nanoTime() - t0;
		}
		Arrays.sort(t);
		return new Timing(t[REPEATS / 2] / 1e6, t[REPEATS - 1] / 1e6);
	}

	static byte[] compress(CompoundTag tag) {
		try {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			NbtIo.writeCompressed(tag, out);
			return out.toByteArray();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	static CompoundTag decompress(byte[] bytes) {
		try {
			return NbtIo.readCompressed(new ByteArrayInputStream(bytes), NbtAccounter.unlimitedHeap());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	@Test
	void saveFileCost() {
		System.out.printf(Locale.ROOT, "NexTech network save benchmark — Java %s, %d cores; %d warm-up + %d measured repetitions per step%n",
				System.getProperty("java.version"), Runtime.getRuntime().availableProcessors(), WARMUP, REPEATS);
		System.out.printf(Locale.ROOT, "%7s %8s %10s %10s %10s %10s %10s %10s %10s%n", "devices", "cables", "encode ms", "gzip ms", "file KiB",
				"gunzip ms", "decode ms", "attach ms", "total load");
		for (int n : new int[] {100, 1_000, 10_000}) {
			NetworkEngine engine = campus(n);
			NetworkStateSavedData data = NetworkStateSavedData.empty();
			NetworkEngine live = new NetworkEngine();
			data.attach(live);
			live.restore(engine.snapshot()); // same content in the engine the data writes
			CompoundTag tag = data.write();
			byte[] file = compress(tag);
			Timing encode = time(data::write);
			Timing gzip = time(() -> compress(tag));
			Timing gunzip = time(() -> decompress(file));
			Timing decode = time(() -> NetworkStateSavedData.parse(tag, NO_BACKUP));
			Timing attach = time(() -> NetworkStateSavedData.parse(tag, NO_BACKUP).attach(new NetworkEngine()));
			NetworkEngine check = new NetworkEngine();
			NetworkStateSavedData.parse(decompress(file), NO_BACKUP).attach(check);
			if (!check.snapshot().equals(engine.snapshot())) {
				throw new IllegalStateException("round trip differs at " + n);
			}
			System.out.printf(Locale.ROOT, "%7d %8d %10.2f %10.2f %10.1f %10.2f %10.2f %10.2f %10.2f   (slowest: encode %.2f, attach %.2f)%n", n,
					engine.snapshot().wired().size(), encode.medianMs(), gzip.medianMs(), file.length / 1024.0, gunzip.medianMs(), decode.medianMs(),
					attach.medianMs() - decode.medianMs(), gunzip.medianMs() + attach.medianMs(), encode.maxMs(), attach.maxMs());
		}
	}
}
