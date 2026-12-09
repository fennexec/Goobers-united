package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.AccessAction;
import dev.nextech.api.network.AccessList;
import dev.nextech.api.network.AccessRule;
import dev.nextech.api.network.AccessSelector;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.Ipv4Address;
import dev.nextech.api.network.Ipv4Subnet;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.MessageLimits;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.MessageTickReport;
import dev.nextech.api.network.NetworkConfigResult;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.RouteInfo;
import dev.nextech.api.network.RouteStatus;
import dev.nextech.api.network.SendResult;
import dev.nextech.api.network.WirelessNetworkConfig;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/**
 * Reproducible network-engine benchmark ({@code ./gradlew :nextech-core:networkBenchmark}).
 *
 * <p>Method: every topology is built from a fixed seed. Each workload runs {@value #WARMUP_ROUNDS}
 * warm-up rounds, then {@value #ROUNDS} measured rounds of samples on the same engine. A sample is
 * one operation, or for sub-microsecond operations a batch whose time is divided by its size. Work
 * that only prepares or undoes an operation (for example re-connecting a cable after a timed
 * disconnect) runs outside the timer. Reported: the median and p95 per operation over all measured
 * samples, the spread of the per-round medians (stability), throughput (operations per second of
 * timed work) and bytes allocated per operation on the benchmark thread (ThreadMXBean, includes
 * the untimed work of the workload). Builds are repeated and reported the same way.
 *
 * <p>Arguments: {@code quick} runs only the 100 and 1 000 scales.
 */
public final class NetworkBenchmark {
	static final int WARMUP_ROUNDS = 2;
	static final int ROUNDS = 5;
	static final NamespacedId CHANNEL = NamespacedId.of("bench", "data");
	static final MessagePayload PAYLOAD = MessagePayload.of(new byte[64]);

	private NetworkBenchmark() {
	}

	static final com.sun.management.ThreadMXBean MX = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

	static DeviceId id(int n) {
		return new DeviceId(new UUID(0xBE7CL, n));
	}

	static InterfaceRef port(DeviceId d, int i) {
		return new InterfaceRef(d, i);
	}

	static void ok(NetworkConfigResult r, String what) {
		if (r != NetworkConfigResult.OK) {
			throw new IllegalStateException(what + ": " + r);
		}
	}

	// ------------------------------------------------------------------ topologies

	/**
	 * One router (group 0 = a /16, so 10 000 hosts fit) feeding a tree of 64-port bridges; endpoints
	 * fill the bridges' free ports. {@code devices} counts the router, the bridges and the endpoints.
	 */
	static final class Lan {
		final NetworkEngine engine;
		final DeviceId router = id(1);
		final List<DeviceId> bridges = new ArrayList<>();
		final List<DeviceId> hosts = new ArrayList<>();
		final List<int[]> freePorts = new ArrayList<>(); // [bridge index, port]
		int nextId = 1_000_000;

		Lan(int devices, NetworkEngine engine) {
			this(devices, engine, true);
		}

		/**
		 * @param batched {@code true}: devices are registered and cabled offline and come online in one
		 *                lifecycle batch (a world load); {@code false}: each comes online as it is cabled
		 */
		Lan(int devices, NetworkEngine engine, boolean batched) {
			this.engine = engine;
			ok(engine.register(router, NetworkRole.ROUTER, List.of(InterfaceSpec.wired(0))), "router");
			ok(engine.setOnline(router, true), "online");
			ok(engine.setLanGroupSubnet(new LanGroupRef(router, 0), Ipv4Subnet.parse("10.0.0.0/16")), "subnet");
			// bridge tree: 1 uplink + 63 downlinks each
			int bridgesNeeded = Math.max(1, (devices - 1 + 61) / 62);
			for (int b = 0; b < bridgesNeeded; b++) {
				DeviceId bridge = id(10 + b);
				ok(engine.register(bridge, NetworkRole.BRIDGE, wired(64)), "bridge");
				ok(engine.setOnline(bridge, true), "online");
				if (b == 0) {
					ok(engine.connect(port(bridge, 0), port(router, 0)), "uplink");
				} else {
					// parent b' = (b - 1) / 2: binary-ish tree using ports 1 and 2 of the parent
					int parent = (b - 1) / 2;
					ok(engine.connect(port(bridge, 0), port(bridges.get(parent), 1 + (b - 1) % 2)), "tree");
				}
				bridges.add(bridge);
			}
			for (int b = 0; b < bridges.size(); b++) {
				for (int p = 3; p < 64; p++) {
					freePorts.add(new int[] {b, p});
				}
			}
			int endpoints = devices - 1 - bridges.size();
			if (!batched) {
				for (int h = 0; h < endpoints; h++) {
					hosts.add(plugNewHost());
				}
				return;
			}
			ok(engine.setOnline(router, false), "offline");
			for (DeviceId b : bridges) {
				ok(engine.setOnline(b, false), "offline");
			}
			for (int h = 0; h < endpoints; h++) {
				DeviceId host = id(nextId++);
				ok(engine.register(host, NetworkRole.ENDPOINT), "host");
				int[] free = freePorts.removeLast();
				ok(engine.connect(port(host, 0), port(bridges.get(free[0]), free[1])), "plug");
				hosts.add(host);
			}
			List<DeviceId> all = engine.deviceIds();
			engine.batch(() -> all.forEach(d -> engine.setOnline(d, true)));
		}

		DeviceId plugNewHost() {
			DeviceId h = id(nextId++);
			ok(engine.register(h, NetworkRole.ENDPOINT), "host");
			ok(engine.setOnline(h, true), "online");
			int[] free = freePorts.removeLast();
			ok(engine.connect(port(h, 0), port(bridges.get(free[0]), free[1])), "plug");
			return h;
		}

		void unplug(DeviceId h, InterfaceRef freed) {
			ok(engine.unregister(h), "unregister");
			freePorts.add(new int[] {bridges.indexOf(freed.device()), freed.index()});
		}
	}

	static List<InterfaceSpec> wired(int count) {
		List<InterfaceSpec> specs = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			specs.add(InterfaceSpec.wired());
		}
		return specs;
	}

	/**
	 * A campus: routers in a square grid joined by router-to-router cables (uplink groups 1–4, so
	 * every path has many equal-length alternatives and the tie-break decides), each router with
	 * {@value #HOSTS_PER_ROUTER} hosts on its LAN. 10 devices per router.
	 */
	static final class Campus {
		static final int HOSTS_PER_ROUTER = 9;
		final NetworkEngine engine;
		final int side;
		final DeviceId[] routers;
		final List<DeviceId> hosts = new ArrayList<>();
		final List<InterfaceRef[]> uplinks = new ArrayList<>();

		Campus(int devices, NetworkEngine engine) {
			this.engine = engine;
			int count = Math.max(1, devices / (HOSTS_PER_ROUTER + 1));
			side = (int) Math.ceil(Math.sqrt(count));
			routers = new DeviceId[count];
			for (int r = 0; r < count; r++) {
				List<InterfaceSpec> specs = new ArrayList<>();
				for (int k = 0; k < HOSTS_PER_ROUTER; k++) {
					specs.add(InterfaceSpec.wired(0));
				}
				for (int k = 1; k <= 4; k++) {
					specs.add(InterfaceSpec.wired(k));
				}
				routers[r] = id(1 + r);
				ok(engine.register(routers[r], NetworkRole.ROUTER, specs), "router");
				ok(engine.setOnline(routers[r], true), "online");
				for (int k = 1; k <= 4; k++) {
					ok(engine.setLanGroupTransit(new LanGroupRef(routers[r], k)), "transit");
				}
				int row = r / side;
				int col = r % side;
				if (row > 0) {
					link(routers[r - side], 2, routers[r], 1); // down → up
				}
				if (col > 0) {
					link(routers[r - 1], 4, routers[r], 3); // right → left
				}
				for (int k = 0; k < HOSTS_PER_ROUTER; k++) {
					DeviceId h = id(100_000 + r * HOSTS_PER_ROUTER + k);
					ok(engine.register(h, NetworkRole.ENDPOINT), "host");
					ok(engine.setOnline(h, true), "online");
					ok(engine.connect(port(h, 0), port(routers[r], k)), "lan");
					hosts.add(h);
				}
			}
		}

		void link(DeviceId a, int ga, DeviceId b, int gb) {
			InterfaceRef x = port(a, HOSTS_PER_ROUTER + ga - 1);
			InterfaceRef y = port(b, HOSTS_PER_ROUTER + gb - 1);
			ok(engine.connect(x, y), "uplink");
			uplinks.add(new InterfaceRef[] {x, y});
		}

		DeviceId hostOf(int router, int k) {
			return hosts.get(router * HOSTS_PER_ROUTER + k);
		}
	}

	/** Access points on one router, each with up to 200 wireless clients. */
	static final class Wireless {
		final NetworkEngine engine = new NetworkEngine();
		final DeviceId router = id(1);
		final List<InterfaceRef> aps = new ArrayList<>();
		final List<DeviceId> clients = new ArrayList<>();

		Wireless(int devices) {
			int apCount = Math.max(1, (devices + 199) / 200);
			List<InterfaceSpec> specs = new ArrayList<>();
			for (int a = 0; a < apCount; a++) {
				specs.add(InterfaceSpec.accessPoint(0));
			}
			ok(engine.register(router, NetworkRole.ROUTER, specs), "router");
			ok(engine.setOnline(router, true), "online");
			ok(engine.setLanGroupSubnet(new LanGroupRef(router, 0), Ipv4Subnet.parse("10.0.0.0/16")), "subnet");
			for (int a = 0; a < apCount; a++) {
				InterfaceRef ap = port(router, a);
				ok(engine.setWirelessNetwork(ap, WirelessNetworkConfig.secured("net" + a, "key" + a)), "ssid");
				aps.add(ap);
			}
			for (int c = 0; c < devices - 1; c++) {
				DeviceId client = id(1000 + c);
				ok(engine.register(client, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wirelessClient())), "client");
				ok(engine.setOnline(client, true), "online");
				int a = c % apCount;
				ok(engine.associate(port(client, 0), aps.get(a), "key" + a), "associate");
				clients.add(client);
			}
		}
	}

	// ------------------------------------------------------------------ harness

	record Result(String group, String workload, int scale, String unit, int batch, long ops, double p50, double p95, double roundMin,
				  double roundMax, double perSecond, long bytesPerOp, String note) {
	}

	static final List<Result> RESULTS = new ArrayList<>();
	static String group = "";

	/**
	 * Measures {@code timed}. {@code before} and {@code after} run outside the timer around each
	 * operation; {@code batch} operations form one sample.
	 */
	static Result measure(String workload, int scale, int samples, int batch, IntConsumer before, IntConsumer timed, IntConsumer after,
						  String note) {
		int counter = 0;
		for (int r = 0; r < WARMUP_ROUNDS; r++) {
			for (int s = 0; s < samples; s++) {
				for (int b = 0; b < batch; b++, counter++) {
					before.accept(counter);
					timed.accept(counter);
					after.accept(counter);
				}
			}
		}
		long[] all = new long[ROUNDS * samples];
		double[] roundMedians = new double[ROUNDS];
		long total = 0;
		long bytes0 = MX.getThreadAllocatedBytes(Thread.currentThread().threadId());
		for (int r = 0; r < ROUNDS; r++) {
			long[] round = new long[samples];
			for (int s = 0; s < samples; s++) {
				long elapsed = 0;
				for (int b = 0; b < batch; b++, counter++) {
					before.accept(counter);
					long t0 = System.nanoTime();
					timed.accept(counter);
					elapsed += System.nanoTime() - t0;
					after.accept(counter);
				}
				round[s] = elapsed;
				all[r * samples + s] = elapsed;
				total += elapsed;
			}
			Arrays.sort(round);
			roundMedians[r] = round[samples / 2] / 1000.0 / batch;
		}
		long ops = (long) ROUNDS * samples * batch;
		long bytes = (MX.getThreadAllocatedBytes(Thread.currentThread().threadId()) - bytes0) / ops;
		Arrays.sort(all);
		Arrays.sort(roundMedians);
		Result result = new Result(group, workload, scale, "µs", batch, ops, all[all.length / 2] / 1000.0 / batch,
				all[(int) (all.length * 0.95)] / 1000.0 / batch, roundMedians[0], roundMedians[ROUNDS - 1], ops / (total / 1e9), bytes, note);
		RESULTS.add(result);
		print(result);
		return result;
	}

	static Result measure(String workload, int scale, int samples, IntConsumer timed) {
		return measure(workload, scale, samples, 1, i -> { }, timed, i -> { }, "");
	}

	/** Repeats a build {@code repeats} times (each on a fresh engine) and reports it like a workload. */
	static <T> T measureBuild(String workload, int scale, int repeats, Supplier<T> build) {
		build.get(); // warm-up
		long[] times = new long[repeats];
		T last = null;
		long bytes0 = MX.getThreadAllocatedBytes(Thread.currentThread().threadId());
		for (int r = 0; r < repeats; r++) {
			long t0 = System.nanoTime();
			last = build.get();
			times[r] = System.nanoTime() - t0;
		}
		long bytes = (MX.getThreadAllocatedBytes(Thread.currentThread().threadId()) - bytes0) / repeats;
		long total = Arrays.stream(times).sum();
		Arrays.sort(times);
		Result result = new Result(group, workload, scale, "ms", 1, repeats, times[repeats / 2] / 1e6, times[repeats - 1] / 1e6, times[0] / 1e6,
				times[repeats - 1] / 1e6, scale * repeats / (total / 1e9), bytes, "per build (" + repeats + " builds; p95 column = slowest; /s = devices per second)");
		RESULTS.add(result);
		print(result);
		return last;
	}

	static void print(Result r) {
		System.out.printf(Locale.ROOT, "%-11s %-46s %6d %4s %10.2f %10.2f %10.2f–%-10.2f %12.0f %10d  %s%n", r.group(), r.workload(), r.scale(), r.unit(),
				r.p50(), r.p95(), r.roundMin(), r.roundMax(), r.perSecond(), r.bytesPerOp(), r.note());
	}

	static long retainedBytes(Supplier<Object> build) {
		gc();
		long before = usedHeap();
		Object kept = build.get();
		gc();
		long after = usedHeap();
		if (kept.hashCode() == 42) {
			System.out.print("");
		}
		return after - before;
	}

	static void gc() {
		for (int i = 0; i < 3; i++) {
			System.gc();
			try {
				Thread.sleep(50);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}

	static long usedHeap() {
		Runtime rt = Runtime.getRuntime();
		return rt.totalMemory() - rt.freeMemory();
	}

	// ------------------------------------------------------------------ workloads

	public static void main(String[] args) {
		boolean quick = args.length > 0 && args[0].equals("quick");
		boolean steadyOnly = args.length > 0 && args[0].equals("steady");
		int[] scales = quick ? new int[] {100, 1_000} : new int[] {100, 1_000, 10_000};
		System.out.printf(Locale.ROOT, "NexTech network benchmark — Java %s (%s), %s %s, %d cores, max heap %d MiB%n", System.getProperty("java.version"),
				System.getProperty("java.vm.name"), System.getProperty("os.name"), System.getProperty("os.arch"),
				Runtime.getRuntime().availableProcessors(), Runtime.getRuntime().maxMemory() >> 20);
		System.out.printf(Locale.ROOT, "%d warm-up + %d measured rounds per workload%n", WARMUP_ROUNDS, ROUNDS);
		System.out.printf(Locale.ROOT, "%-11s %-46s %6s %4s %10s %10s %21s %12s %10s  %s%n", "group", "workload", "scale", "unit", "p50", "p95",
				"round medians", "ops/s", "bytes/op", "note");
		if (steadyOnly) {
			for (int n : new int[] {100, 1_000, 10_000}) {
				steady(n);
			}
			return;
		}
		for (int n : scales) {
			steady(n);
			builds(n);
			topology(n);
			addressing(n);
			routing(n);
			messaging(n);
			persistence(n);
		}
		memory(scales);
		System.out.println("done");
	}

	static void builds(int n) {
		group = "build";
		int repeats = n >= 10_000 ? 5 : 20;
		measureBuild("LAN, world load (offline, then one batch)", n, repeats, () -> new Lan(n, new NetworkEngine()));
		measureBuild("LAN, one device online at a time", n, n >= 10_000 ? 3 : repeats, () -> new Lan(n, new NetworkEngine(), false));
		measureBuild("campus (router grid, 9 hosts per router)", n, repeats, () -> new Campus(n, new NetworkEngine()));
		measureBuild("wireless, one client at a time (access points, 200 clients each)", n, n >= 10_000 ? 3 : repeats, () -> new Wireless(n));
	}

	static void topology(int n) {
		group = "topology";
		int samples = n >= 10_000 ? 200 : 500;
		Lan lan = new Lan(n, new NetworkEngine());
		DeviceId[] joined = new DeviceId[1];
		InterfaceRef[] at = new InterfaceRef[1];
		measure("endpoint register + online + cable (joins LAN)", n, samples, 1, i -> { }, i -> joined[0] = lan.plugNewHost(), i -> {
			at[0] = lan.engine.interfaceInfo(port(joined[0], 0)).orElseThrow().links().getFirst();
			lan.unplug(joined[0], at[0]);
		}, "includes automatic address assignment");
		measure("endpoint unregister (leaves LAN)", n, samples, 1, i -> {
			joined[0] = lan.plugNewHost();
			at[0] = lan.engine.interfaceInfo(port(joined[0], 0)).orElseThrow().links().getFirst();
		}, i -> lan.engine.unregister(joined[0]), i -> lan.freePorts.add(new int[] {lan.bridges.indexOf(at[0].device()), at[0].index()}), "");
		Random rnd = new Random(n);
		DeviceId[] host = new DeviceId[1];
		measure("endpoint cable disconnect", n, samples, 1, i -> host[0] = lan.hosts.get(rnd.nextInt(lan.hosts.size())), i -> {
			at[0] = lan.engine.interfaceInfo(port(host[0], 0)).orElseThrow().links().getFirst();
			lan.engine.disconnect(port(host[0], 0));
		}, i -> ok(lan.engine.connect(port(host[0], 0), at[0]), "reconnect"), "lookup of the peer included");
		int hostCount = lan.hosts.size();
		measure("endpoint cable disable/enable (alternating)", n, samples, i -> {
			NetworkConfigResult r = lan.engine.setConnectionEnabled(port(lan.hosts.get(i % hostCount), 0), (i / hostCount) % 2 == 1);
			ok(r, "toggle");
		});
		if (lan.bridges.size() > 1) {
			// The bridge-to-bridge cable nearest the root that carries half the tree: splitting it re-addresses that half.
			DeviceId sub = lan.bridges.get(1);
			int moved = lan.engine.networkOf(new LanGroupRef(lan.router, 0)).orElseThrow().devices().size();
			measure("bridge uplink cut (half the LAN splits off)", n, Math.max(20, samples / 10), 1, i -> { },
					i -> lan.engine.setConnectionEnabled(port(sub, 0), false), i -> lan.engine.setConnectionEnabled(port(sub, 0), true),
					"membership rebuild; LAN has " + moved + " members; the split part loses its addresses");
			measure("bridge uplink restore (half the LAN rejoins)", n, Math.max(20, samples / 10), 1,
					i -> lan.engine.setConnectionEnabled(port(sub, 0), false), i -> lan.engine.setConnectionEnabled(port(sub, 0), true), i -> { },
					"merge + re-addressing of the rejoined half");
		}
		Wireless w = new Wireless(Math.min(n, 2_000));
		int[] client = new int[1];
		measure("wireless associate", Math.min(n, 2_000), samples, 1, i -> {
			client[0] = i % w.clients.size();
			w.engine.disassociate(port(w.clients.get(client[0]), 0));
		}, i -> {
			int a = client[0] % w.aps.size();
			w.engine.associate(port(w.clients.get(client[0]), 0), w.aps.get(a), "key" + a);
		}, i -> { }, "includes address assignment");
		measure("wireless disassociate", Math.min(n, 2_000), samples, 1, i -> client[0] = i % w.clients.size(),
				i -> w.engine.disassociate(port(w.clients.get(client[0]), 0)), i -> {
					int a = client[0] % w.aps.size();
					w.engine.associate(port(w.clients.get(client[0]), 0), w.aps.get(a), "key" + a);
				}, "");

		if (lan.hosts.size() >= 100) {
			List<DeviceId> hundred = new ArrayList<>(lan.hosts.subList(0, 100));
			measure("lifecycle: 100 LAN hosts online, one batch", n, Math.max(20, samples / 5), 1,
					i -> lan.engine.batch(() -> hundred.forEach(h -> lan.engine.setOnline(h, false))),
					i -> lan.engine.batch(() -> hundred.forEach(h -> lan.engine.setOnline(h, true))), i -> { }, "one NETWORK-phase apply (M4.6 batching)");
			measure("lifecycle: 100 LAN hosts online, one at a time", n, Math.max(10, samples / 20), 1,
					i -> lan.engine.batch(() -> hundred.forEach(h -> lan.engine.setOnline(h, false))),
					i -> hundred.forEach(h -> lan.engine.setOnline(h, true)), i -> { }, "the pre-M4.6 lifecycle behaviour");
		}
		Campus campus = new Campus(n, new NetworkEngine());
		int routers = campus.routers.length;
		DeviceId middle = campus.routers[routers / 2];
		measure("router offline (" + routers + " routers)", n, samples, 1, i -> { }, i -> campus.engine.setOnline(middle, false),
				i -> campus.engine.setOnline(middle, true), "routing-domain rebuild + its 9 hosts lose their gateway");
		measure("router online (" + routers + " routers)", n, samples, 1, i -> campus.engine.setOnline(middle, false),
				i -> campus.engine.setOnline(middle, true), i -> { }, "routing-domain rebuild + 9 hosts re-addressed");
		if (!campus.uplinks.isEmpty()) {
			InterfaceRef[] cable = campus.uplinks.get(campus.uplinks.size() / 2);
			measure("router-to-router cable toggle", n, samples,
					i -> campus.engine.setConnectionEnabled(cable[0], i % 2 == 1));
		}
		campus.engine.verify();
		lan.engine.verify();
		w.engine.verify();
	}

	static void addressing(int n) {
		group = "addressing";
		int samples = n >= 10_000 ? 200 : 500;
		Lan lan = new Lan(n, new NetworkEngine());
		Random rnd = new Random(7);
		DeviceId[] host = new DeviceId[1];
		int base = Ipv4Address.parse("10.0.200.0").bits();
		measure("set static (free address)", n, samples, 1, i -> host[0] = lan.hosts.get(rnd.nextInt(lan.hosts.size())),
				i -> lan.engine.setStatic(host[0], new Ipv4Address(base + (i % 250))), i -> lan.engine.setAutomatic(host[0]), "");
		measure("set automatic (pool assignment)", n, samples, 1, i -> {
			host[0] = lan.hosts.get(rnd.nextInt(lan.hosts.size()));
			lan.engine.setStatic(host[0], new Ipv4Address(base + (i % 250)));
		}, i -> lan.engine.setAutomatic(host[0]), i -> { }, "");
		Ipv4Address taken = lan.engine.info(lan.hosts.getFirst()).orElseThrow().address().orElseThrow();
		measure("set static refused (address in use)", n, samples, 1, i -> host[0] = lan.hosts.get(1 + rnd.nextInt(lan.hosts.size() - 1)),
				i -> {
					if (lan.engine.setStatic(host[0], taken) != NetworkConfigResult.ADDRESS_IN_USE) {
						throw new IllegalStateException("expected ADDRESS_IN_USE");
					}
				}, i -> { }, "checked at configuration time");
		measure("device returns into a conflict (CONFLICT)", n, samples, 1, i -> {
			host[0] = lan.hosts.get(1 + rnd.nextInt(lan.hosts.size() - 1));
			lan.engine.setOnline(host[0], false);
			ok(lan.engine.setStatic(host[0], taken), "offline static");
		}, i -> lan.engine.setOnline(host[0], true), i -> {
			if (lan.engine.info(host[0]).orElseThrow().state() != dev.nextech.api.network.AddressState.CONFLICT) {
				throw new IllegalStateException("expected CONFLICT");
			}
			lan.engine.setAutomatic(host[0]);
		}, "an offline device was given a taken static address");
		List<Ipv4Address> addresses = new ArrayList<>();
		for (DeviceId h : lan.hosts) {
			lan.engine.info(h).orElseThrow().address().ifPresent(addresses::add);
		}
		measure("find by address (hit)", n, samples, 100, i -> { }, i -> lan.engine.findByAddress(addresses.get(i % addresses.size())), i -> { }, "");
		measure("find by address (miss)", n, samples, 100, i -> { }, i -> lan.engine.findByAddress(new Ipv4Address(0x0B000000 + i)), i -> { }, "");
		Campus campus = new Campus(n, new NetworkEngine());
		measure("subnet owner (" + campus.engine.subnetCount() + " subnets)", n, samples, 100, i -> { },
				i -> campus.engine.subnetOwner(new Ipv4Address(Ipv4Address.parse("192.168.1.5").bits() + ((i % 250) << 8))), i -> { }, "");
		measure("device info (address read)", n, samples, 100, i -> { }, i -> lan.engine.info(lan.hosts.get(i % lan.hosts.size())), i -> { }, "");
		lan.engine.verify();
	}

	static void routing(int n) {
		group = "routing";
		int samples = n >= 10_000 ? 300 : 1000;
		Campus campus = new Campus(n, new NetworkEngine());
		int routers = campus.routers.length;
		Random rnd = new Random(11);
		int pairs = 1000;
		DeviceId[][] pair = new DeviceId[pairs][];
		for (int p = 0; p < pairs; p++) {
			pair[p] = new DeviceId[] {campus.hosts.get(rnd.nextInt(campus.hosts.size())), campus.hosts.get(rnd.nextInt(campus.hosts.size()))};
		}
		long searches0 = campus.engine.routeSearches();
		for (DeviceId[] p : pair) {
			campus.engine.route(p[0], p[1]);
		}
		long searches1 = campus.engine.routeSearches();
		Result cached = measure("route query, cached (1 000 random pairs)", n, samples, 100, i -> { },
				i -> campus.engine.route(pair[i % pairs][0], pair[i % pairs][1]), i -> { }, "");
		check(campus.engine.routeSearches() == searches1, "cached queries must not search (" + (campus.engine.routeSearches() - searches1) + ")");
		if (searches1 - searches0 == 0) {
			throw new IllegalStateException("no searches at all");
		}
		// uncached: an engine with a one-entry cache and alternating pairs misses every time
		NetworkEngine small = new NetworkEngine(NetworkLimits0.MAX_DEVICES, 1);
		Campus uncached = new Campus(n, small);
		DeviceId near0 = uncached.hostOf(0, 0);
		DeviceId near1 = uncached.hostOf(Math.min(1, routers - 1), 0);
		// the farthest router within the hop limit: row and column at most 15 (a 31-router path)
		int farRow = Math.min(uncached.side - 1, 15);
		int farCol = Math.min(uncached.side - 1, 15);
		while (farRow * uncached.side + farCol >= routers) {
			farRow--;
		}
		DeviceId far = uncached.hostOf(farRow * uncached.side + farCol, 0);
		DeviceId[][] upair = new DeviceId[pairs][];
		for (int p = 0; p < pairs; p++) {
			upair[p] = new DeviceId[] {uncached.hosts.get(rnd.nextInt(uncached.hosts.size())), uncached.hosts.get(rnd.nextInt(uncached.hosts.size()))};
		}
		long s0 = small.routeSearches();
		measure("route query, uncached, random pairs", n, samples, 1, i -> { }, i -> small.route(upair[i % pairs][0], upair[i % pairs][1]), i -> { },
				"route cache of 1 entry");
		long uncachedSearches = small.routeSearches() - s0;
		int hops = small.route(near0, far).routerCount();
		check(hops > 0, "far pair reachable within the hop limit");
		measure("route query, uncached, 2 routers (neighbours)", n, samples, 1, i -> { },
				i -> small.route(i % 2 == 0 ? near0 : near1, i % 2 == 0 ? near1 : near0), i -> { }, "");
		measure("route query, uncached, " + hops + " routers (longest within limit)", n, samples, 1, i -> { },
				i -> small.route(i % 2 == 0 ? near0 : far, i % 2 == 0 ? far : near0), i -> { }, "fewest-routers ties broken by smallest router ids");
		// no route: an island router with a host
		DeviceId island = id(9_000_000);
		DeviceId islandHost = id(9_000_001);
		ok(small.register(island, NetworkRole.ROUTER), "island");
		ok(small.setOnline(island, true), "online");
		ok(small.register(islandHost, NetworkRole.ENDPOINT), "island host");
		ok(small.setOnline(islandHost, true), "online");
		ok(small.connect(port(islandHost, 0), port(island, 0)), "island cable");
		check(small.route(near0, islandHost).status() == RouteStatus.NO_ROUTE, "island must be unreachable");
		measure("route query, no route (separate domain)", n, samples, 1, i -> { },
				i -> small.route(i % 2 == 0 ? near0 : far, islandHost), i -> { }, "answered from routing domains, no search");
		if (!campus.uplinks.isEmpty()) {
			InterfaceRef[] cable = campus.uplinks.get(campus.uplinks.size() / 2);
			measure("cache invalidation: uplink toggle + re-query", n, Math.max(50, samples / 4), 1, i -> { }, i -> {
				campus.engine.setConnectionEnabled(cable[0], i % 2 == 1);
				campus.engine.route(campus.hosts.getFirst(), campus.hosts.getLast());
			}, i -> { }, "domain version changes; the cached route is searched again");
		}
		System.out.printf(Locale.ROOT, "  routing notes: %d routers, %d uncached queries searched %d times, corner-to-corner %d routers, cached p50 %.3f µs%n",
				routers, (long) ROUNDS * samples + (long) WARMUP_ROUNDS * samples, uncachedSearches, hops, cached.p50());
		campus.engine.verify();
		small.verify();
	}

	static final class NetworkLimits0 {
		static final int MAX_DEVICES = dev.nextech.api.network.NetworkLimits.MAX_DEVICES;
	}

	static void check(boolean condition, String message) {
		if (!condition) {
			throw new IllegalStateException(message);
		}
	}

	static void messaging(int n) {
		group = "messaging";
		int samples = n >= 10_000 ? 100 : 300;
		// Direct delivery inside one LAN, and across routers in the campus.
		MessageLimits limits = new MessageLimits(4096, 64, 65_536, 10_000, 200);
		Lan lan = new Lan(n, new NetworkEngine(NetworkLimits0.MAX_DEVICES, 16_384, limits));
		long[] received = new long[1];
		for (DeviceId h : lan.hosts) {
			ok(lan.engine.listen(h, CHANNEL, m -> received[0]++), "listen");
		}
		Random rnd = new Random(3);
		int hostCount = lan.hosts.size();
		measure("send (accepted, same LAN)", n, samples, 100, i -> { }, i -> {
			SendResult r = lan.engine.send(lan.hosts.get(i % hostCount), lan.hosts.get((i * 7 + 1) % hostCount), CHANNEL, PAYLOAD).result();
			if (r != SendResult.ACCEPTED) {
				throw new IllegalStateException("send " + r);
			}
		}, i -> {
			if (i % 100 == 99) {
				drain(lan.engine);
			}
		}, "the queue is drained outside the timer every 100 sends");
		drain(lan.engine);
		int batch = Math.min(1_000, Math.max(100, hostCount));
		Result direct = measure("tick: deliver " + batch + " messages, same LAN, handler", n, samples, 1, i -> fill(lan.engine, lan.hosts, batch, rnd),
				i -> lan.engine.tick(), i -> { }, "per tick; ops/s = ticks");
		perMessage(direct, batch);

		Campus campus = new Campus(n, new NetworkEngine(NetworkLimits0.MAX_DEVICES, 16_384, limits));
		for (DeviceId h : campus.hosts) {
			ok(campus.engine.listen(h, CHANNEL, m -> received[0]++), "listen");
		}
		Result routed = measure("tick: deliver " + batch + " messages across routers", n, samples, 1, i -> fill(campus.engine, campus.hosts, batch, rnd),
				i -> campus.engine.tick(), i -> { }, "random pairs over " + campus.routers.length + " routers; routes cached after warm-up");
		perMessage(routed, batch);
		// access control: every destination has a 64-rule list that ends in an allow
		List<AccessRule> rules = new ArrayList<>();
		for (int k = 0; k < 63; k++) {
			rules.add(new AccessRule(AccessAction.DENY, AccessSelector.device(id(50_000_000 + k)), AccessSelector.ANY, Optional.empty()));
		}
		rules.add(new AccessRule(AccessAction.ALLOW, AccessSelector.ANY, AccessSelector.ANY, Optional.of(CHANNEL)));
		AccessList acl = new AccessList(AccessAction.DENY, rules);
		for (DeviceId h : campus.hosts) {
			ok(campus.engine.setAccessList(h, acl), "acl");
		}
		for (DeviceId r : campus.routers) {
			ok(campus.engine.setAccessList(r, acl), "router acl");
		}
		Result acled = measure("tick: " + batch + " messages, 64-rule lists on hosts and routers", n, samples, 1,
				i -> fill(campus.engine, campus.hosts, batch, rnd), i -> campus.engine.tick(), i -> { }, "rules checked at send and at delivery");
		perMessage(acled, batch);
		Random pairs = new Random(99);
		measure("send across routers, random pairs (mostly cache misses)", n, Math.max(50, samples / 2), 1, i -> { }, i -> {
			DeviceId a = campus.hosts.get(pairs.nextInt(campus.hosts.size()));
			DeviceId b = campus.hosts.get(pairs.nextInt(campus.hosts.size()));
			campus.engine.send(a, b, CHANNEL, PAYLOAD);
		}, i -> {
			if (i % 100 == 99) {
				drain(campus.engine);
			}
		}, "includes the route search on a miss and the 64-rule checks");
		drain(campus.engine);
		measure("send with 64-rule lists (accepted)", n, samples, 100, i -> { }, i -> campus.engine.send(campus.hosts.get(i % campus.hosts.size()),
				campus.hosts.get((i * 13 + 5) % campus.hosts.size()), CHANNEL, PAYLOAD), i -> {
					if (i % 100 == 99) {
						drain(campus.engine);
					}
				}, "");
		drain(campus.engine);

		measure("idle NETWORK phase (tick + drain events, nothing to do)", n, samples, 100, i -> { }, i -> {
			campus.engine.tick();
			campus.engine.drainEvents();
		}, i -> { }, "cost of an idle server tick");
		// large batch: the full per-tick budget (10 000) with 10 000+ queued
		if (n >= 1_000) {
			Result big = measure("tick: 10 000 deliveries (full budget)", n, Math.max(20, samples / 5), 1,
					i -> fill(lan.engine, lan.hosts, 10_000, rnd), i -> lan.engine.tick(), i -> { }, "deliveriesPerTick = 10 000");
			perMessage(big, 10_000);
		}
		// expiry: messages that waited longer than expiryTicks are finished as EXPIRED
		MessageLimits shortLife = new MessageLimits(4096, 64, 65_536, batch, 1);
		Lan old = new Lan(Math.min(n, 2_000), new NetworkEngine(NetworkLimits0.MAX_DEVICES, 16_384, shortLife));
		Result expiry = measure("tick: " + batch + " expired messages", Math.min(n, 2_000), samples, 1, i -> {
			// sent in one tick: the next tick delivers the first half (age 1), the timed tick finds the rest at age 2
			fill(old.engine, old.hosts, 2 * batch, rnd);
			old.engine.tick();
		}, i -> {
			MessageTickReport report = old.engine.tick();
			if (report.outcomes().isEmpty()) {
				throw new IllegalStateException("nothing finished");
			}
			if (report.outcomes().stream().anyMatch(o -> o.result() != dev.nextech.api.network.DeliveryResult.EXPIRED)) {
				throw new IllegalStateException("expected only expirations");
			}
		}, i -> { }, "expiryTicks = 1, deliveriesPerTick = " + batch);
		perMessage(expiry, batch);
		// queue limit: sends refused once the global queue is full
		MessageLimits tiny = new MessageLimits(4096, 64, 1_000, 10_000, 200);
		Lan full = new Lan(Math.min(n, 2_000), new NetworkEngine(NetworkLimits0.MAX_DEVICES, 16_384, tiny));
		fill(full.engine, full.hosts, 1_000, rnd);
		measure("send refused (queue full)", Math.min(n, 2_000), samples, 100, i -> { }, i -> {
			SendResult r = full.engine.send(full.hosts.get(i % full.hosts.size()), full.hosts.get((i + 1) % full.hosts.size()), CHANNEL, PAYLOAD).result();
			if (r == SendResult.ACCEPTED) {
				throw new IllegalStateException("accepted past the queue limit");
			}
		}, i -> { }, "");
		check(received[0] > 0, "handlers ran");
		lan.engine.verify();
		campus.engine.verify();
	}

	/**
	 * The design's steady workload (NETWORK_SYSTEM.md §12) on the campus: 10 % of the hosts send one
	 * message every 20 ticks to a random host (half by id, half by IP address); every 20 ticks a
	 * router uplink is toggled, and every 100 ticks 1 % of the devices go offline or come back (one
	 * lifecycle batch). One sample = one whole server tick of network work: the sends, the lifecycle
	 * batch, the cable change, delivery and the event drain.
	 */
	static void steady(int n) {
		group = "steady";
		Campus campus = new Campus(n, new NetworkEngine());
		long[] received = new long[1];
		for (DeviceId h : campus.hosts) {
			ok(campus.engine.listen(h, CHANNEL, m -> received[0]++), "listen");
		}
		List<Ipv4Address> addresses = new ArrayList<>();
		for (DeviceId h : campus.hosts) {
			addresses.add(campus.engine.info(h).orElseThrow().address().orElseThrow());
		}
		Random rnd = new Random(n * 7L);
		List<DeviceId> devices = campus.engine.deviceIds();
		List<DeviceId> away = new ArrayList<>();
		long[] sent = new long[2];
		long searches0 = campus.engine.routeSearches();
		IntConsumer tick = t -> {
			for (int h = t % 20; h < campus.hosts.size(); h += 200) {
				int to = rnd.nextInt(campus.hosts.size());
				SendResult r = (h & 1) == 0
						? campus.engine.send(campus.hosts.get(h), campus.hosts.get(to), CHANNEL, PAYLOAD).result()
						: campus.engine.send(campus.hosts.get(h), addresses.get(to), CHANNEL, PAYLOAD).result();
				sent[r == SendResult.ACCEPTED ? 0 : 1]++;
			}
			if (t % 20 == 0 && !campus.uplinks.isEmpty()) {
				campus.engine.setConnectionEnabled(campus.uplinks.get(rnd.nextInt(campus.uplinks.size()))[0], rnd.nextInt(4) > 0);
			}
			if (t % 100 == 50) {
				if (away.isEmpty()) {
					for (int k = 0; k < Math.max(1, devices.size() / 100); k++) {
						away.add(devices.get(rnd.nextInt(devices.size())));
					}
					campus.engine.batch(() -> away.forEach(d -> campus.engine.setOnline(d, false)));
				} else {
					campus.engine.batch(() -> away.forEach(d -> campus.engine.setOnline(d, true)));
					away.clear();
				}
			}
			campus.engine.tick();
			campus.engine.drainEvents();
		};
		int samples = 400;
		long calls0 = (long) (WARMUP_ROUNDS + ROUNDS) * samples;
		Result r = measure("design workload: steady traffic + churn, per tick", n, samples, 1, i -> { }, tick, i -> { },
				(campus.hosts.size() / 200) + " sends/tick, random destinations over " + campus.routers.length + " routers");
		long searches = campus.engine.routeSearches() - searches0;
		System.out.printf(Locale.ROOT, "  → %d sends accepted, %d refused, %d delivered; %.1f route searches per tick (cache misses), %d cached routes%n",
				sent[0], sent[1], received[0], searches / (double) calls0, campus.engine.cachedRoutes());
		check(r.p50() >= 0, "measured");
	}

	static void perMessage(Result tick, int batch) {
		System.out.printf(Locale.ROOT, "  → per message: p50 %.3f µs, %.0f messages/s, %d bytes/message%n", tick.p50() / batch, tick.perSecond() * batch,
				tick.bytesPerOp() / batch);
	}

	static void fill(NetworkEngine engine, List<DeviceId> hosts, int count, Random rnd) {
		int queued = engine.queuedMessages();
		int attempts = 0;
		while (engine.queuedMessages() < queued + count) {
			DeviceId a = hosts.get(rnd.nextInt(hosts.size()));
			DeviceId b = hosts.get(rnd.nextInt(hosts.size()));
			engine.send(a, b, CHANNEL, PAYLOAD);
			if (++attempts > count * 20) {
				throw new IllegalStateException("cannot queue " + count + " messages: " + engine.queuedMessages());
			}
		}
	}

	static void drain(NetworkEngine engine) {
		while (engine.queuedMessages() > 0) {
			engine.tick();
		}
	}

	static void persistence(int n) {
		group = "persistence";
		int samples = n >= 10_000 ? 20 : 100;
		Campus campus = new Campus(n, new NetworkEngine());
		NetworkSnapshot[] snap = new NetworkSnapshot[1];
		measure("snapshot (campus)", n, samples, 1, i -> { }, i -> snap[0] = campus.engine.snapshot(), i -> { },
				campus.engine.snapshot().devices().size() + " devices, " + campus.engine.snapshot().wired().size() + " cables");
		NetworkSnapshot s = campus.engine.snapshot();
		measure("restore (campus, clean)", n, samples, 1, i -> { }, i -> {
			RestoreReport report = new NetworkEngine().restore(s);
			if (!report.issues().isEmpty()) {
				throw new IllegalStateException(report.issues().toString());
			}
		}, i -> { }, "includes settling every network and address");
		Lan lan = new Lan(n, new NetworkEngine());
		NetworkSnapshot ls = lan.engine.snapshot();
		measure("restore (LAN)", n, samples, 1, i -> { }, i -> new NetworkEngine().restore(ls), i -> { }, "");
		// recovery: 10 % of devices duplicated, 10 % of cables pointing at missing devices
		List<NetworkSnapshot.DeviceEntry> devices = new ArrayList<>(s.devices());
		for (int k = 0; k < s.devices().size() / 10; k++) {
			devices.add(s.devices().get(k * 10));
		}
		List<NetworkSnapshot.WiredEntry> wired = new ArrayList<>(s.wired());
		for (int k = 0; k < s.wired().size() / 10; k++) {
			NetworkSnapshot.WiredEntry w = s.wired().get(k * 10);
			wired.add(new NetworkSnapshot.WiredEntry(port(id(70_000_000 + k), 0), w.b(), true));
		}
		NetworkSnapshot broken = new NetworkSnapshot(s.nextSequence(), devices, wired, s.associations());
		int issues = new NetworkEngine().restore(broken).issues().size();
		measure("restore with 10 % invalid entries", n, samples, 1, i -> { }, i -> new NetworkEngine().restore(broken), i -> { },
				issues + " issues reported per restore");
	}

	static void memory(int[] scales) {
		group = "memory";
		for (int n : scales) {
			long lan = retainedBytes(() -> new Lan(n, new NetworkEngine()));
			long campus = retainedBytes(() -> new Campus(n, new NetworkEngine()));
			System.out.printf(Locale.ROOT, "%-11s retained heap after build (approximate, System.gc): LAN %d devices %.1f MiB (%d B/device); campus %.1f MiB (%d B/device)%n",
					group, n, lan / 1048576.0, lan / n, campus / 1048576.0, campus / n);
		}
	}
}
