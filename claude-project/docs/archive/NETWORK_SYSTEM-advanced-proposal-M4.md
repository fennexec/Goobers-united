# NexTech — Simulated Network System

> **Archived 2026-12-09. NOT the current design.** This advanced M4 proposal was replaced by the simplified M4 specification (docs/NETWORK_SYSTEM.md). Kept unmodified below this note for reference only; nothing here is planned for M4.

Status: **DESIGN PROPOSAL for M4, awaiting approval. Nothing here is implemented.**
Last updated: 2026-12-09

> **Scope.** This is NexTech's *simulated* in-world computer network: packets between in-game
> devices, held in server memory. It has nothing to do with Minecraft's own client/server
> networking (`dev.nextech.mod.sync`), and it never connects to the real internet.
> M4 builds the pure-Java engine. M5 connects it to blocks, block entities and the world.

Decisions that need approval are marked **[D-n]** and collected in §16. Default values marked
*(provisional)* are proposals that the M4 benchmark (§14) must confirm before they are frozen.

---

## 0. Inputs and constraints

Derived from the M4 design order, the existing code and the approved documents:

| Constraint | Source | Consequence here |
|---|---|---|
| Engine in pure Java, no Minecraft/Fabric | ARCHITECTURE.md §1.1, M4 order §1 | `dev.nextech.core.netsim` depends only on `nextech-api` |
| No fourth Gradle module | M4 order §2 | packages in the three existing modules |
| Energy and networking are separate; no shared graph package | M4 order §2 | the energy engine is not touched. ARCHITECTURE.md §3's note about extracting a shared graph package is withdrawn |
| Engines know capabilities, never device classes | ARCHITECTURE.md §1.3 | network devices are described by a capability (§2.2) |
| Identity is the M1 `DeviceId` | DEVICE_API.md §4 | network identity is keyed by `DeviceId`. A copy gets a new id, so it gets no copied network state |
| Server-authoritative, fixed phase order | ARCHITECTURE.md §11 | the engine runs in the existing `TickPhase.NETWORK` (after POWER, before AUTOMATION) |
| No chunk is ever loaded | ARCHITECTURE.md §1.5 | the engine only knows what M5 reports as available (§10.4) |
| Determinism, canonical order | ARCHITECTURE.md §1.8 | all iteration orders and tie-breaks are defined (§12.3) |
| Persistence conventions | DATA_SYSTEM.md §1, §4, §7 | schema version, validation, quarantine, known-good copy, raw preservation (§11) |
| Existing plan | ARCHITECTURE.md §6, ROADMAP M4 | MAC prefix `02:4E:58`, DHCP leases in game ticks, DNS-like names, token buckets, budgets |
| `/nextech net ping|trace|routes`, ACLs, `NetworkWorld` | ROADMAP M5 | M5 work. M4 provides the engine calls these need |
| Sockets for computer apps through `NetSocketFactory` and a NIC capability | COMPUTER_SYSTEM.md §2–3 | the socket API of §2.4 is that `NetSocketFactory` |

### 0.1 Changes to the earlier network sketch
This document replaces the 74-line "design only" sketch that was here before (pre-M1). It keeps the
sketch's two-network separation, MAC prefix, CIDR addressing, DHCP lease defaults, name
registration from DHCP, token bucket and delay line per link direction, bounded FIFO queues,
TTL and traceroute, a loss seed derived from the world seed, capture ring buffers, and the
permission node `nextech:network.configure`. It changes the following points, each for the
reason given:

| Earlier sketch | Now | Reason |
|---|---|---|
| L2 forwarding tables computed by BFS from topology | MAC **learning** switches with flooding (§4.3) | the M4 order requires MAC learning, unknown-destination flooding and ageing |
| MAC suffix from a global persisted counter | hash-preferred suffix + probing, persisted (§3.2, **[D-7]**) | survives a lost store with almost all MACs unchanged; a counter renumbers everything |
| "N packet hops **or M ms** per tick" budget | step-counted budgets only (§12.2) | a time-based budget makes results depend on machine speed, which breaks determinism |
| `NetworkState` SavedData **per dimension**, links metadata persisted | global store keyed by `DeviceId`; links not persisted (§11, **[D-6]**) | network identity follows the device's global identity; topology is rebuilt from the world, as for energy |
| Access rules evaluated by the Security Engine | packet filtering in the network engine (M4); principal-based authorization in the security engine (M5) (§9, **[D-10]**) | the M4 order asks for firewall-like filtering in the engine design; principals are M5 |
| Duplicate address check "gratuitous-ARP-equivalent" | per-domain `AddressIndex` (§3.4) | same effect without broadcast traffic |

---

## 1. Package and class architecture (deliverable 1)

```
nextech-api   dev.nextech.api.network                    (public, stable contracts; §2)
  MacAddress, Ipv4Address, Ipv4Prefix, PortRef, NetworkUnits
  NetworkDeviceSpec, PortSpec, MediaType, LinkProfile         (description of a network-capable device)
  NetworkConfigView, InterfaceStatus, AddressState            (read-only views)
  NetworkDirectory                                            (read access, like DeviceDirectory)
  NetworkEvent (sealed)                                       (low-volume state events)
  service/   NetworkService, ServiceType, ServiceContext, DatagramSocket, StreamConnection, StreamListener
  policy/    PacketPolicy, PacketView, PolicyVerdict

nextech-core  dev.nextech.core.netsim                    (internal implementation; §3–§12)
  NetworkEngine                     facade: topology/config commands, tick(), queries, snapshot/restore
  NetworkSettings, NetworkTickReport, DropReason, NetworkFault
  addr/      MacAllocator, Ipv4Math, AddressIndex (per-L2-domain conflict index)
  topo/      SimDevice, SimPort, SimLink, SharedMedium, L2Domain, SpanningTree, TopologyChanges
  l2/        Frame, BridgeFunction, MacTable
  l3/        Packet, IpStack, RoutingTable (RIB), Fib, ControlMessages
  sched/     PortQueue, TransmitCredit, TimerWheel, WorkBudget, RoundScheduler
  transport/ DatagramLayer, StreamLayer, StreamConnectionImpl, RttEstimator
  service/   ServiceHost, DhcpServer, DhcpClient, DhcpRelay, NameServer, Resolver, LocalDiscovery
  policy/    FirewallRules, CompiledRuleSet, PolicyChain
  persist/   NetworkSnapshot (records), SnapshotValidator, NetworkMigrations
  (src/benchmark) NetworkBenchmark

nextech-mod   dev.nextech.mod.network                    (M5, NOT M4)
  NetworkWorld (adapter, like EnergyWorld), NetworkStateSavedData (codecs), NetworkCommands
```

- **Naming** follows ARCHITECTURE.md §3: `*Engine` is the pure-Java facade, `*World` is the per-server
  adapter, and `Sim*` marks the simulated network, kept apart from `sync` (real networking).
- **M4 changes nothing in `nextech-mod`.** The only exception is if the API addition in §2.5
  (registrar methods) needs an implementation there: a few lines in `NexTechServicesImpl`,
  with no behaviour change.
- The energy packages are not touched. Some ideas are similar to the energy engine's (relabelling the
  smaller part on merge, searching on split, work budgets counted in steps). They are reimplemented
  for the network graph's own semantics: ports, directions, blocking ports, shared media.

---

## 2. Public API proposal (deliverable 2, and §7 of the order)

### 2.1 Principles
- **Value types and interfaces only.** No engine class is exposed. Addons depend on `nextech-api`,
  as for energy (DEVICE_API.md §1).
- **Devices declare, the engine simulates.** A device says what ports it has and what functions it
  performs. It never forwards packets itself, so a third-party device can neither break determinism
  nor get around the budgets.
- **Low-volume events only.** No per-packet events: packets are counted in metrics (§12.5).

### 2.2 Network-capable devices (capability)
New capability key `nextech:network_device` → `NetworkDeviceSpec`:

```java
public interface NetworkDeviceSpec {
    List<PortSpec> ports();                  // 1..256 ports, index = position (stable, persisted)
    Set<Function> functions();               // HOST, BRIDGE, ROUTER  (combinable, §3.3)
    int forwardingRate();                    // packets per tick this device can process (clamped, §12.1)
    List<ServiceType> defaultServices();     // e.g. a router may host DHCP by default
    enum Function { HOST, BRIDGE, ROUTER }
}
public record PortSpec(String name, MediaType media, LinkProfile defaults, boolean bridged) {}
```
- `MediaType` is a `NamespacedId`-keyed compatibility class, like the energy `channel()`:
  `nextech:ethernet`, `nextech:fiber`, `nextech:wireless`. Two ports connect only if their media
  types are compatible (§6.1).
- A switch is `{BRIDGE}`, a PC or laptop `{HOST}`, a router `{ROUTER}` (implies an IP stack), an access
  point `{BRIDGE}` with one wireless port, and a later "L3 switch" or home router
  `{BRIDGE, ROUTER}`. Smart-home devices are `{HOST}`.

### 2.3 Read access
`NexTechServices.network()` → `Optional<NetworkDirectory>` (empty when no server runs, like `devices()`):
interfaces of a device, the addresses and state of an interface, link state, counters, and names known to a
name server. Server thread only.

### 2.4 Services and sockets (§8)
`ServiceType` (registered, `Keyed`) creates `NetworkService` instances. A service gets a
`ServiceContext` with the clock (ticks), its device's addresses, `DatagramSocket`s and
`StreamListener`s/`StreamConnection`s bound through the context's `NetSocketFactory` (the name
COMPUTER_SYSTEM.md already uses; M6 computer apps get the same factory), and a per-tick work
allowance.
Sockets can only send with their own device's source address and MAC. **There is no raw-frame
API** (anti-spoofing, §9.4).

### 2.5 Registration
Through the existing plugin entrypoint (`NexTechPlugin`). New methods on `NexTechRegistrar`:
`networkService(ServiceType)` and `packetPolicy(NamespacedId, PacketPolicy)`. A capability key is
registered as before. Adding methods to an interface addons only *call* is a MINOR addition.

### 2.6 Events (sealed `NetworkEvent`, posted on the server thread after the network phase)
`InterfaceStateChanged`, `LinkStateChanged`, `AddressAssigned`, `AddressReleased`,
`AddressConflict`, `LeaseGranted`, `LeaseExpired`, `ServiceRegistered`, `ServiceRemoved`,
`TopologyBudgetExceeded`. The list may grow in a MINOR release, so switches need a default branch
(DEVICE_API.md §7).

### 2.7 Configuration
`NetworkConfigurator` (api) carries validated change requests: interface admin state, static
IPv4, DHCP mode, hostname, static routes, firewall rules, service configuration. Each request
returns a `ConfigResult` (`ACCEPTED` or a list of validation errors) and takes effect in the next
network phase. **Who** may configure (players, groups, operators) is decided by the M5 security
engine (§9.5). M4 tests the configurator with no caller authorization.

### 2.8 Versioning
- The network API ships as `ApiVersion` **0.2** (MINOR: additions only).
- While MAJOR is 0, breaking changes are allowed in a minor version and are listed (DEVICE_API.md §7). The
  network API is marked *provisional until M5* in its Javadoc, because M5's world integration
  may still change it.
- Persisted ids (`MediaType`, `ServiceType`, policy ids) are permanent, as for device types.
- Unknown service types and media types in saved data stay in raw form, as for unknown device types.

---

## 3. Network identity and addressing (deliverable 3)

### 3.1 Identity
| Thing | Identity | Persisted | Notes |
|---|---|---|---|
| Network device | `DeviceId` (M1 UUID) | yes (keys the network store) | one network entry per device. A copy gets a new id, default config and new MACs |
| Interface | `PortRef(DeviceId, int port)` | yes | `port` = index in `PortSpec` list. A device type must not reorder its ports (migration otherwise) |
| Link | engine `int` handle; M5 maps physical links | no | topology is rebuilt from the world (as for energy) |
| Shared medium | `NamespacedId`-like `MediumId` from M5 | no | |

### 3.2 MAC addresses **[D-7]**
- 48 bits, stored in a `long`. Locally administered unicast prefix **`02:4E:58`** ("NX"), giving 2^24 =
  16 777 216 addresses per world.
- **Allocation:** each new `PortRef` has a *preferred* suffix `h = SplitMix64(DeviceId, port) & 0xFFFFFF`.
  If `h` is taken by another known interface (active or not), probe `h+1, h+2, …` (mod 2^24, skipping
  `000000` and `FFFFFF`) until a free one is found. The result is **persisted**. Allocations happen
  in canonical order (`PortRef` order) within a tick, so they are deterministic.
- **Why hash-preferred:** if the network store is lost, almost every interface gets its old MAC back
  (only probe collisions differ). DHCP reservations and admin notes keep working. A pure counter
  would renumber everything. A pure hash collides: with 10 000 interfaces about 3 collisions are
  expected (birthday bound), so probing is needed anyway.
- **Never reused** while the world has a record for that `PortRef`. After a device is removed, its MACs
  return to the pool. At 16.7 M addresses, reuse is practically never needed.
- **Admin override** (optional, `NetworkConfigurator`): must be unicast (`I/G` bit 0) and unique among
  known interfaces, otherwise the request is rejected.
- Broadcast `FF:FF:FF:FF:FF:FF` is the only group address used in M4. Multicast frames are treated
  as broadcast (§4.4).

### 3.3 IPv4
- `Ipv4Address` wraps an `int`. `Ipv4Prefix(address, length 0..32)` is normalised (host bits cleared).
  `Ipv4Math` provides network, broadcast, host range, `contains` and `overlaps`, all in unsigned
  arithmetic, with no `java.net` dependency.
- **Usable for interfaces** **[D-9]**: any unicast address except `0.0.0.0/8`, `127.0.0.0/8`
  (reserved for each device's loopback), `224.0.0.0/4`, `240.0.0.0/4`, and the network and broadcast
  address of the interface's own prefix. Prefix lengths `/1–/30`, plus `/31` (point-to-point, RFC 3021
  style, no broadcast) and `/32` (single host, no on-link neighbours).
  Defaults and DHCP templates use the private ranges `10/8`, `172.16/12` and `192.168/16`. Public-looking
  ranges are allowed, because nothing leaves the simulation.
- **Per interface:** admin state (`enabled`, persisted), mode `STATIC | DHCP | NONE`, a static address
  and prefix, default gateway (per device, from static config or DHCP), and DNS servers (up to 4).
- **Multiple interfaces per device** are normal (routers). A HOST with several interfaces does not
  forward between them.
- **Interface state** = admin state ∧ link oper state ∧ device available. Only an UP interface with an
  `ASSIGNED` address sends or receives IP.

### 3.4 Address states and conflict detection
```
NONE ──static config / DHCP ACK──▶ TENTATIVE ──no conflict──▶ ASSIGNED
                                      │ conflict                 │ link down / lease expiry / config change
                                      ▼                          ▼
                                   CONFLICT ──holder leaves──▶ TENTATIVE      NONE
```
- **Conflict domain = L2 broadcast domain** (§4.5). `AddressIndex` keeps, per domain, `address →
  holder` for every `ASSIGNED` interface. It is updated incrementally on address changes and on
  domain merges and splits.
- **Rule (deterministic):** the earlier holder keeps the address. "Earlier" means the lower
  `acquiredTick`, then the lower `PortRef` on a tie (UUID order, then port). On a domain **merge**
  that creates a duplicate, the same rule decides. The loser goes to `CONFLICT`: it does not use
  the address, `AddressConflict` is posted, and a DHCP client sends `DECLINE` (§8.3). When the holder
  leaves or the domains split, the loser goes back to `TENTATIVE` and is checked again in the next
  phase.
- TENTATIVE → ASSIGNED happens in the same network phase if there is no conflict: there is no probe
  delay, because the index answers at once.

### 3.5 Allocation, validation, persistence, recovery (summary)
| | Allocated by | Validated | Persisted | Recovered |
|---|---|---|---|---|
| MAC | engine (§3.2) | uniqueness, unicast | network store | from the store. If lost, from the hash (mostly the same values) |
| Static IPv4 | admin | §3.3 rules, overlapping prefixes on one device rejected | network store | from the store. Conflicts are re-evaluated at runtime |
| DHCP address | DHCP server (§8.3) | pool and conflict check | client lease + server lease table | an unexpired client lease is re-requested (INIT-REBOOT), otherwise rediscovered |
| Hostname | admin, or default `<type-path>-<8 hex of UUID>` | RFC 1123 labels, ≤ 63 chars | network store | default if missing |

---

## 4. Layer 2 forwarding (deliverable 4)

### 4.1 Frames
`Frame(srcMac, dstMac, etherType, packet, sizeBytes)`. `sizeBytes = payload + 18` (header + FCS,
counted against bandwidth, never stored as real bytes). Payload ≤ the egress port's MTU (§7.1).
`etherType` is `IPV4`, plus the engine-internal `DISCOVERY`. There are no VLAN tags in M4 (§16, deferred).

### 4.2 Endpoint vs switch vs router
| | HOST | BRIDGE (switch, AP) | ROUTER |
|---|---|---|---|
| Accepts frames | addressed to its MAC, or broadcast | all (promiscuous on bridged ports) | addressed to its MAC, or broadcast |
| Forwards | never | at L2 by destination MAC, within the device's bridged ports | at L3 by destination IP, between its interfaces |
| Has an IP stack | yes | no (a management IP is a later option) | yes, `forwarding = true` |
| Changes the frame | n/a | no | new L2 header per hop, TTL − 1 |
| Ends a broadcast domain | yes | **no** (extends it) | **yes** (each interface is its own domain edge) |

### 4.3 Bridge function (MAC learning)
- Per bridge: `MacTable` (`MAC → port, learnedTick`), with capacity 8 192 entries *(provisional)*.
- **Learning:** every frame received on a forwarding port records `srcMac → ingress port`. A MAC
  that moves to another port is updated (the last frame wins, in processing order, so the result is deterministic).
- **Ageing:** entries older than 6 000 ticks (300 s) are removed lazily on lookup and by a budgeted sweep.
  All entries of a port are flushed when the port goes down or changes spanning-tree state.
- **Full table:** the entry with the oldest `learnedTick` is evicted (tie: lowest MAC). A frame to an
  evicted MAC is flooded, which is correct, only slower.
- **Forwarding decision:** destination known and on another forwarding port → send there. Known and
  on the ingress port → drop (`FILTERED_SAME_PORT`). Unknown unicast or broadcast → **flood** to every
  forwarding port except the ingress port.
- **Storm control:** each port floods at most 64 broadcast or unknown-unicast frames per tick
  *(provisional)*. Excess frames are dropped (`STORM_CONTROL`).

### 4.4 Broadcast and multicast
Limited broadcast (`255.255.255.255`, MAC `FF:…`) stays in its L2 domain. Routers never forward it,
except DHCP through a relay (§8.3). Directed broadcasts are not forwarded. Multicast is treated as
broadcast in M4 (no IGMP).

### 4.5 L2 domains (broadcast domains)
- An **L2 domain** is a connected component of the graph whose vertices are ports and bridge
  functions, whose edges are *up* links and *forwarding* bridge memberships, and whose edges end at
  HOST and ROUTER ports.
- It is maintained incrementally:
  - merge: relabel the smaller domain;
  - split: mark the domain, then run one search at the start of the next phase;
  - only dirty domains are recomputed.
- Domains drive conflict detection (§3.4), on-link address resolution (§5.2), spanning trees (§4.6)
  and wireless cells.

### 4.6 Loop prevention **[D-3]**
- **Recommended: a computed spanning tree per domain ("instant STP").** When a domain is recomputed,
  the engine builds a deterministic spanning tree over its bridges:
  - the root is the bridge with the lowest `(priority, MAC of its lowest port)`;
  - path cost comes from link bandwidth (higher bandwidth means lower cost);
  - ties are broken by the lower designated bridge, then the lower port.

  Redundant bridge-to-bridge links become **BLOCKING**: they carry no frames, and the MAC tables of
  changed ports are flushed. When an active link fails, the next recomputation unblocks an alternative,
  which gives failover. The cost is O(E log V) per dirty domain, and only on topology change.
- **Defence in depth:** each frame carries an internal bridge-hop counter. A frame is dropped after 64
  bridge hops (`L2_HOP_LIMIT`). This makes a broadcast storm impossible even if there is a bug.
- *Alternatives:*
  - (b) simulate an STP protocol with BPDUs: realistic, but convergence takes many ticks and costs
    per-tick traffic for no gameplay benefit;
  - (c) refuse to create loops: breaks redundancy and failover, and the error would show up far
    away from its cause.
- **Flap dampening:** a link that changes state more than 8 times in 200 ticks is held down for
  200 ticks *(provisional)*. This bounds the recomputation churn from a flapping link (§12.2).

---

## 5. Layer 3 routing (deliverable 5)

### 5.1 IP stack
Every HOST and ROUTER has an `IpStack`: interfaces with addresses, a loopback (`127.0.0.1/8`, local
delivery only), a RIB/FIB, and `forwarding = (ROUTER ∈ functions)`.

### 5.2 On-link address resolution **[D-2]**
- **Recommended: resolution by the engine ("ARP oracle").** To send to an on-link next hop, the
  stack looks the address up in its domain's `AddressIndex` (§3.4) and gets the MAC directly. This
  costs no traffic and is O(1).
- If the address is not present: for a host, the packet waits in a per-interface pending queue (8
  packets, 3 ticks) and is then dropped as `HOST_UNREACHABLE`, with an unreachable control message
  sent to the source when the packet came from a router. The short wait covers an address that is
  just being assigned in the same tick.
- This is equivalent to an ARP cache that is always correct. Switch MAC learning stays meaningful,
  because switches still learn from real frames and flood unknown destinations.
- *Alternative:* simulated ARP broadcasts and caches. This is realistic, but costs a flood through
  the whole domain per resolution and per cache expiry (O(domain size)), and gives players no
  visible benefit. It can be added later behind the same `resolve(nextHop)` call.

### 5.3 Routing table (RIB) and route sources
| Source | Admin distance | Created by | Valid when |
|---|---|---|---|
| Connected | 0 | an UP interface with an ASSIGNED address | always while the interface is up |
| Static | 1 (configurable 1–254) | config | next hop is inside an active connected prefix (recursive lookup limited to 1 level), or it is an interface route |
| Default | as static, `0.0.0.0/0` | config or DHCP option | as static |
| (Dynamic) | — | **not in M4** **[D-4]** | — |

**Floating static routes** (a higher distance) give failover across multiple routers without a
dynamic protocol: when the primary next hop's interface goes down, its route becomes invalid and the
backup takes over at the next FIB build. The RIB accepts route sources through an internal interface,
so a later dynamic protocol (for example an engine-computed link-state "managed routing" between
routers that opt in) needs no RIB change.

### 5.4 Route selection, caching, and topology changes
- **Selection:** longest prefix match. Among equal prefixes: lowest admin distance, then lowest
  metric, then lowest next-hop address, then lowest port index. There is **one best route, with no
  ECMP in M4** (§16).
- **FIB:** compiled from the RIB only when the RIB changes (version counter): 33 open-addressed
  hash tables, one per prefix length, probed from /32 down; or a compact binary trie if the benchmark
  prefers it. A lookup is O(33) at worst, typically a few probes. There is no per-destination cache
  (stale-cache risk for little gain at these table sizes).
- **What dirties a RIB:** interface up or down, an address change, a static route edit, or a
  next-hop validity change. These are found from the events of the same phase's topology step. Only
  routers whose own interfaces or next hops are affected are rebuilt. Nothing is rebuilt every tick.

### 5.5 Forwarding a packet (router)
1. Ingress filter (§9.3 INPUT/FORWARD hooks) and source check: a packet whose source address does not
   belong to the ingress interface's connected prefix, and that has no matching route back through that
   interface, is dropped (`SPOOFED_SOURCE`, strict uRPF on by default).
2. Destined to one of this router's addresses → local delivery.
3. `TTL ≤ 1` → drop (`TTL_EXCEEDED`) and send a TIME_EXCEEDED control message to the source.
4. FIB lookup. No route → drop (`NO_ROUTE`) and send NET_UNREACHABLE.
5. `TTL − 1`. Resolve the next hop (§5.2). Check the MTU: a packet larger than the egress MTU is dropped
   (`TOO_BIG`) and PACKET_TOO_BIG (with the MTU) is sent. **There is no fragmentation** **[D-12]**:
   transports use the path MTU.
6. Enqueue on the egress port (§7).

**Control messages** (ICMP-like): ECHO_REQUEST and ECHO_REPLY (ping), TIME_EXCEEDED (traceroute),
UNREACHABLE (net / host / port / admin-prohibited), PACKET_TOO_BIG. Each router may generate at most
16 per tick *(provisional)*, and they are never generated about another control message. Default TTL
is 64, the maximum 255.

---

## 6. Wired and wireless link model (deliverable 6)

### 6.1 Link profile (abstract, no blocks)
| Property | Unit | Default wired *(provisional)* | Bounds |
|---|---|---|---|
| `bandwidth` | bytes per tick (B/t), per direction | 64 KiB/t (65 536 B/t) | 1 … 2^30 |
| `latency` | ticks (int) | 0 | 0 … 1 200 |
| `mtu` | bytes (L3 payload of a frame) | 1 500 | 576 … 9 000 |
| `bufferBytes` | bytes, egress queue per port per direction | 128 KiB | 1 × MTU … 1 MiB |
| `lossPpm` | parts per million | 0 | 0 … 1 000 000 |
| `media` | `MediaType` | `nextech:ethernet` | compatibility class |

- **Compatibility:** ports connect if their media types are equal, or a registered converter pair
  allows it (later: fibre ↔ ethernet media converters as devices, not a rule). An incompatible
  `connect` returns `INCOMPATIBLE` and creates nothing.
- **The effective profile** of a link is the minimum of both ports' capabilities and the link's own
  profile (M5: the cable tier).
- **Availability:** a link is *oper-up* when it is admin-up, both ports are admin-up, and both devices
  are available. A wired point-to-point link is **full duplex**: two independent directions, each
  with its own credit and queue.
- **Bandwidth scale [D-8]:** values are game-scaled, not real-world. 64 KiB/t at 20 TPS is about
  10.5 Mbit/s nominal. Real gigabit rates would mean ~4 000 packets per link per tick and make a
  packet-level simulation impossible at 10 000 devices. The tier values for M5 cables are chosen from
  benchmark results.

### 6.2 Wireless and shared media (practical model, no radio physics)
- A **`SharedMedium`** is a cell (one access point's radio on one channel). Members are wireless ports.
  The AP's wireless port is the medium's bridge member.
- **Airtime pool:** each medium has `airtime` B/t at base rate, *(provisional)* 32 KiB/t. It is
  shared by all members' transmissions in both directions (half duplex, as in real Wi-Fi).
- **Link quality** `q` per member, permille 0–1000, is **supplied by M5** from a cheap formula
  (distance and the number of blocking blocks along a line, evaluated only when a device moves or its
  chunk loads). The engine never computes propagation. `q` maps to:
  - a rate factor `f(q)` (step table, for example 1000 / 500 / 250 / 125 permille, like MCS steps),
    where a frame consumes `size × 1000 / f` bytes of airtime, so slow stations cost more airtime,
    which is the real airtime effect;
  - a frame error rate `e(q)` (step table, for example 0 / 1 % / 5 % / 20 %);
  - `q < 100` means out of range: the station disassociates.
- **MAC retries:** a failed frame is retried up to 3 times. Every attempt consumes airtime.
  Whether an attempt fails is decided by a counter-based hash
  `SplitMix64(engineSeed, mediumId, frameSeq, attempt) < e × 2^64`. The result is the same whatever the
  processing order, because it depends only on identities (§12.3).
- **Channels and interference:** each medium has a channel number (1–14, or an abstract id). M5
  supplies an *overlap relation* `overlap(A, B) ∈ [0, 1000]` permille for nearby media on the same
  channel. Effective airtime this tick:
  `airtime × 1000 / (1000 + Σ overlap(A, B) over co-channel media B that transmitted last tick)`.
  Last tick's activity is used, so the result does not depend on processing order. This is cheap
  (bounded neighbour lists, at most 16) and gives the gameplay effect "put neighbouring APs on
  different channels".
- **Association** (join a medium) is an admission decision (§9.2): SSID match, and an optional key,
  checked against the AP's config. Roaming is "leave A, join B", decided by M5.
- **Scheduling among members:** deficit round robin over members in canonical order, with a
  rotating start (§7.4).

---

## 7. Packet and queue model (deliverable 7, and §3E of the order)

### 7.1 Units (normative)
| Quantity | Unit | Java type | Notes |
|---|---|---|---|
| Time | game tick (t) | `long` engine tick counter | the engine runs once per server tick, with no wall-clock time. A lagging server runs fewer engine ticks per second, but every tick is the same |
| Data size | byte (B) | `int` per packet, `long` counters | |
| Bandwidth, airtime | bytes per tick (B/t) | `long` | 65 536 B/t × 20 t/s = 1.31 MB/s nominal |
| Latency, timeouts, lease times, TTLs of records | ticks | `int` (latency), `long` (absolute times) | 20 t = 1 s at normal TPS. 24 000 t = one Minecraft day |
| Loss, error rates | ppm | `int` | |
| Link quality, overlap | permille | `int` 0–1000 | |
| Rates of events | per tick | `int` | |

Header sizes are counted for accounting, not stored: frame overhead 18 B, IPv4 20 B, datagram 8 B,
stream 20 B.

**Payloads [D-11]** are small **typed, immutable records** implementing `Payload { int sizeBytes(); }`,
as in the earlier sketch: DHCP, name-service, discovery and control messages are records. That keeps
captures inspectable, and the size used for bandwidth is computed from the content, not trusted from
the sender. Application data uses the built-in `BytesPayload` (an immutable copy of real bytes),
because later applications (file transfer, remote administration) must carry content. Every
payload is bounded by MTU − headers. Benchmarks share one immutable buffer, so memory measures
the queues, not test data.

### 7.2 Packet lifecycle
```
socket.send / service / control msg
   │ (SERVICE step)
   ▼
host send queue (per interface, bounded) ─▶ IpStack: route → resolve → filter OUTPUT
   ▼
egress PortQueue (bounded) ─▶ TransmitCredit ─▶ in flight on the link (latency L)
   ▼                                              ▼ L = 0: next round of the same tick
                                                  ▼ L > 0: TimerWheel slot tick+L
ingress queue of the next device (bounded) ─▶ bridge / router / local delivery
   ▼
socket receive queue (bounded) ─▶ application in the next tick's SERVICE step
```

### 7.3 Transmission and latency (deterministic)
- **Credit per direction** (token bucket with a deficit). At the start of each tick:
  `credit = min(credit + bandwidth, bandwidth)`.
  - A frame at the head of the queue is sent if `credit > 0`; then `credit −= frameSize`.
    Credit may go negative, which is how a frame larger than one tick's bandwidth is paid for over
    the next ticks.
  - So over any N ticks, at most `N × bandwidth + maxFrame` bytes leave a port, and a saturated port
    sends at least `N × bandwidth − maxFrame`. This is exact, testable, and needs no fractions.
- **Arrival tick** = `sendTick + latency + serialization`, where `serialization = ceil(size /
  bandwidth) − 1` (0 when a frame fits in one tick's bandwidth).
- **Rounds within a tick [D-1]:** frames with 0 total delay arrive in the *next round of the same
  tick*. Rounds repeat until no device has pending input, or until `maxRoundsPerTick = 16`
  *(provisional)*; remaining input waits for the next tick. So a LAN ping (host → switch → host)
  completes within one tick, and a path through several 0-latency hops still finishes within at most
  16 hops per tick. The round order is canonical (§12.3).
  - *Alternative (simpler):* every hop takes ≥ 1 tick. The engine is simpler (one pass per tick),
    but a 4-link path has a 0.4 s round trip and a stream's throughput falls with the hop count.
    Not recommended, but it is the fallback if the rounds prove too costly in benchmarks.

### 7.4 Queues, buffers, drops, fairness
- **Egress `PortQueue`:** two classes.
  - `CONTROL` holds control messages, DHCP, name service and discovery. It is served first, but
    gets at most 25 % of the port's credit per tick while DATA is waiting, so control traffic cannot
    starve data.
  - `DATA` holds everything else.
  - Each class is FIFO and bounded by bytes (`bufferBytes`, CONTROL fixed at 16 KiB) **and** by count
    (≤ 1 024 frames). A full queue drops the **arriving** frame (`QUEUE_FULL`, tail drop, deterministic).
- **Ingress queue** per device: ≤ 256 frames *(provisional)*. A device processes at most
  `forwardingRate` frames per tick (router default 512, switch 2 048, host 128). The rest wait.
  When the queue is full, arrivals are dropped (`INGRESS_FULL`). This models router CPU limits.
- **Host send queue** per interface: 64 KiB. `send()` returns `WOULD_BLOCK` instead of growing it
  (backpressure to applications). Applications never get unbounded buffering.
- **Fairness:**
  - Hosts schedule their sockets round-robin.
  - Wireless media use DRR over members.
  - Switch and router egress is FIFO per class. Competing senders share in proportion to their
    offered load, and reliable streams back off on loss (§8.2), so they converge to rough fair
    shares.
  - Per-ingress-port DRR at egress is a later option (it costs memory per port pair).
- **Competing traffic and multiple routes:** with one best route (§5.4) there is no load
  splitting. Parallel links between bridges are blocked by the spanning tree (§4.6). Bundling
  ("link aggregation") is a later option.
- **Accounting identity** (checked in tests every tick):
  `created = delivered + Σ dropped[reason] + queued + inFlight`, per packet id, globally.

### 7.5 Drop reasons (closed enum, counted per device, link and tick)
`QUEUE_FULL, INGRESS_FULL, SEND_BUFFER_FULL, LINK_DOWN, DEVICE_UNAVAILABLE, TTL_EXCEEDED, NO_ROUTE,
HOST_UNREACHABLE, PORT_UNREACHABLE, TOO_BIG, FILTERED, SPOOFED_SOURCE, STORM_CONTROL,
L2_HOP_LIMIT, WIRELESS_LOSS, LINK_LOSS, FILTERED_SAME_PORT, ADDRESS_CONFLICT, MALFORMED`.

---

## 8. Transport and service architecture (deliverable 8)

### 8.1 Recommended protocol model **[D-5]**
The smallest coherent model for future applications:

| Layer | Provided | Not provided |
|---|---|---|
| Control (ICMP-like) | echo, unreachable, time exceeded, packet too big | redirects, router discovery |
| **Datagram** (UDP-like) | ports 1–65 535, unreliable, unordered, payload ≤ path MTU − 28 B | fragmentation |
| **Reliable stream** (TCP-inspired, message-oriented) | connections, reliable, ordered **messages** (≤ 64 KiB each, segmented), flow and congestion control | byte-stream semantics, urgent data, half-close, options |

**Why message-oriented:** game applications (file transfer in chunks, remote commands, service
requests) exchange messages. A byte stream would force every application to write its own framing.

### 8.2 Reliable stream (design)
- **Connection id:** `(local IP, local port, remote IP, remote port, nonce)`. The nonce comes from an
  engine counter (deterministic), which rejects segments of an old connection.
- **States:** `CLOSED → OPENING` (OPEN sent) `→ ESTABLISHED` (ACCEPT received, or ACCEPT sent and
  the first ACK or data received) `→ CLOSING` (CLOSE sent or received) `→ CLOSED`. `RESET` from any
  state goes to `ABORTED`. A short quiet period of 2 × RTO after CLOSED drops late segments.
- **Reliability and ordering:**
  - 32-bit segment sequence numbers with serial-number arithmetic, so wrap-around is safe.
  - Cumulative ACK plus a 64-segment selective-ACK bitmap.
  - The receiver buffers out-of-order segments within its window and delivers whole messages in
    order.
- **Retransmission:**
  - RTO from integer SRTT and RTTVAR in ticks (Jacobson, ×8 fixed point).
  - Initial 20 t, minimum 2 t, maximum 200 t, exponential backoff.
  - SACK-indicated holes are retransmitted before new data.
- **Timeouts:**
  - OPEN is retried 4 times.
  - After 8 consecutive retransmissions of one segment → `ABORTED (timeout)`.
  - Keep-alive after 600 t idle. Idle close after 2 400 t without a peer response.
- **Flow control:** the receive window is advertised in segments and bounded by the receive buffer
  (default 64 KiB, maximum 1 MiB).
- **Congestion control:** AIMD in segments. Slow start up to `ssthresh`, then +1 per RTT. On a
  SACK-detected loss, halve; on RTO, `cwnd = 1`. Integer arithmetic only.
- **Limits:**
  - ≤ 256 connections per host *(provisional)*;
  - ≤ 64 pending OPENs per listener (backlog); OPENs beyond it are answered with RESET;
  - the send buffer (default 64 KiB) gives `send()` backpressure.

This is deliberately not a TCP clone: there is no three-way-handshake corner-case semantics, no
byte-stream sequence space, no options and no Nagle. It is enough for file transfer, remote
administration and request/response services, and it reacts to congestion, which datagram-only
traffic cannot test.

*Alternative:* datagrams only in M4, and the reliable stream in M6 together with the first apps. This
is less M4 work, but congestion, fairness and wireless retry behaviour could only be tested with
open-loop traffic, and M6 would have to build transport and applications at once. Recommended: keep
it in M4 as the **last phase (M4.7)**. It is the designated cut line if M4 must be shortened.

### 8.3 Services
- **Hosting:** a service instance belongs to one device's `IpStack`. It is created from a registered
  `ServiceType` when it is configured on that device, or from the device's `defaultServices()`. It
  binds ports through its `ServiceContext`.
- **Running:** `onTick(ctx)` and socket callbacks run in the SERVICE step (§10). Each service gets a
  per-tick work allowance (default 64 operations). An exception is logged (rate-limited), and the
  service is disabled after 3 consecutive failing ticks (`NetworkFault`). It never breaks the tick.
- **Removal:** when the host device becomes unavailable, its services are suspended: sockets are closed,
  and peers see unreachable or timeouts. When the device is removed, the service's persisted state is
  deleted with the device (as for the device state store). On reactivation, services resume from
  their persisted state.

**DHCP (built in):**
- A server instance owns pools. A pool has a range, a prefix, a gateway, DNS servers, a domain
  suffix, a lease time (default 24 000 t), and reservations `MAC → IP`.
- The real message exchange runs as broadcast datagrams in the CONTROL class:
  DISCOVER/OFFER/REQUEST/ACK/NAK/RELEASE/DECLINE.
- **Offer choice (deterministic):**
  1. the reservation for the client's MAC;
  2. else the client's previous lease (sticky by MAC, even if expired, as long as the address is free);
  3. else the lowest free address in the pool.

  "Free" also means "not present in the domain's `AddressIndex`", which is the engine's equivalent
  of a ping check before offering.
- **Client:** renews at T1 = 50 % and rebinds at T2 = 87.5 % of the lease. At expiry it removes the
  address and goes back to DISCOVER. Retries back off (4, 8, 16, 32 t, maximum 64 t). It sends
  DECLINE on a conflict (§3.4).
- **Relay:** a ROUTER interface configured with a relay target forwards DHCP broadcasts as unicast to
  the server, setting `giaddr`, which lets the server pick the pool. This is needed for multiple subnets.
- Leases are persisted with their absolute expiry tick (§11). Game time stops while the server is
  stopped, so a restart never expires leases. A dormant client's lease runs on in game time.

**Names and discovery (built in):**
- A **name server** service holds a zone (domain suffix, default `lan`) with A records
  (`name → IPv4`) and service records (`serviceType, instanceName → IPv4, port`). Records come from:
  - static configuration (persisted);
  - DHCP registrations: when the zone and the DHCP server are on the same device or are configured
    as linked, the lease's hostname is registered automatically, and the record lives as long as the lease;
  - service **registration** messages from hosts, with a lease TTL (default 1 200 t), renewed at half the TTL.
- **Removal:** expiry, explicit deregistration, DHCP release or expiry, or the device being removed.
  Records of unavailable devices **expire normally**: they stay resolvable until their TTL expires,
  as in real DNS. Clients see unreachable meanwhile.
- **Resolver** on each host: queries go to the configured DNS servers by datagram. There is an LRU
  cache bounded to 64 entries, with the TTL from the answer. "Not found" is cached for 100 t.
- **Local discovery:** a broadcast query `who has service type T?` within the L2 domain, answered by
  every host that has a matching service with *discoverable* enabled. Answers are rate-limited (1 per
  service per 20 t). This gives zero-configuration discovery for smart-home devices without a name
  server, and it never crosses a router.
- **No public internet:** there is no upstream resolver and no gateway to anything outside the
  simulation. Unresolvable names are NXDOMAIN.

---

## 9. Permissions and access control (deliverable 9)

### 9.1 Split of responsibilities **[D-10]**
| Concern | Where | Milestone |
|---|---|---|
| Packet filtering (firewall), admission to links and media, service-level checks, anti-spoofing | network engine | **M4** |
| *Who* may change network configuration (players, groups, operators, device pairing): permission node `nextech:network.configure` on the device, as in the earlier sketch | security engine `SecurityService` (ARCHITECTURE.md §8) | M5 |

### 9.2 Admission (topology step)
- **Wireless association:** SSID plus an optional key, as configured on the AP. An optional MAC
  allow/deny list.
- **Wired:** optional port security on a bridge port: at most N learned MACs, or a fixed list.
  Violating frames are dropped (`FILTERED`).

Admission is checked when a link or association is formed, and again when the configuration changes.

### 9.3 Packet filter (forwarding step)
- **Hook points** on each IP stack, in this order:
  1. `INPUT`: to a local address, after the source check;
  2. `FORWARD`: on a router, after the TTL check and before the FIB lookup result is used;
  3. `OUTPUT`: locally generated, before the route lookup.

  Bridges filter only by port security. M4 has no L2 ACLs.
- **Device firewall rules** (persisted per device, at most 256):
  - **match:** chain, ingress/egress port, source/destination prefix, protocol
    (control/datagram/stream), destination port range, and stream state (`NEW` vs `ESTABLISHED`);
  - **action:** `ALLOW`, `DROP` (silent) or `REJECT` (sends admin-prohibited unreachable, or RESET
    for a stream);
  - first match wins, with a default policy per chain (`ALLOW` by default for hosts and routers).

  Rules are compiled into a flat array on change. Evaluation is O(rules) with early exit and a
  precomputed "any rule for this protocol?" bit.
- **Global policies** (`PacketPolicy`, registered by addons) run **after** the device rules, in
  registration order. They see only the immutable `PacketView` (addresses, ports, protocol, size,
  device ids, interfaces), never the payload. `DENY` from any of them wins.
  - They must be fast and side-effect free.
  - An exception or overrun is **fail-closed** for that packet (`FILTERED`), plus a rate-limited
    fault **[D-13]**.
  - Policies are evaluated only for the first packet of a stream connection and for each datagram,
    and accepted connections are cached in the connection state. This bounds the cost.
- **Service permissions:** a stream listener's or datagram service's `accept(peer)` sees the peer's
  verified `(IP, DeviceId)`. The engine knows which device owns a source address (§9.4), so services
  can apply device-to-device rules ("only paired devices may control this lamp").

### 9.4 Spoofing
Packets are created only by the engine's own stacks, with the sender's real addresses. Routers
additionally drop sources that do not match the ingress interface (§5.5). A service's view of
the peer's `DeviceId` is therefore trustworthy within the simulation.

### 9.5 Persistence of permissions
Firewall rules, port security, AP keys and service ACLs are part of the device's network
configuration (§11). Principal-based permissions (players, groups) live in the M5 security store,
not here.

---

## 10. Simulation architecture and tick sequence (deliverable 10, §4 of the order)

### 10.1 Inputs between ticks
Topology and config calls (`addDevice`, `removeDevice`, `setAvailable`, `connect`, `disconnect`,
`setLinkUp`, `joinMedium`, `leaveMedium`, `setQuality`, configurator requests) **only queue
commands**, as in M3, where the vanilla part of the tick only marks devices dirty. They are applied
in submission order at step 1 below, so all state changes happen inside the network phase.

### 10.2 Network phase (`TickPhase.NETWORK`, after POWER) — precise order
```
 1. COMMANDS     apply queued topology/config commands in submission order; validate; mark dirty
 2. TOPOLOGY     a. split searches for marked L2 domains; merges were done in step 1
                 b. spanning trees for dirty domains (§4.6); flush MAC tables of changed ports
                 c. AddressIndex: TENTATIVE → ASSIGNED / CONFLICT (§3.4), PortRef order
                 d. rebuild RIB → FIB of dirty IP stacks only (§5.4)
                 e. port/link oper state; queues of ports that went down are dropped (LINK_DOWN)
 3. TIMERS       fire TimerWheel slots ≤ now, in (dueTick, sequence) order, within budget:
                 arrivals of delayed frames → ingress queues; DHCP T1/T2/expiry; stream RTO /
                 keepalive / idle; name-record expiry; resolver pending timeouts; MAC ageing sweep
 4. SERVICE      for each available host (canonical order, rotating start): services' onTick and
                 socket callbacks for data received last tick; produce packets → host send queues
 5. FORWARD      rounds r = 0 … maxRoundsPerTick-1 while work remains and budget allows:
                   a. each device with pending ingress (canonical order, rotating start):
                      process ≤ forwardingRate frames: filter → local delivery / bridge / route
                      → egress PortQueues
                   b. each port or medium with queued frames (canonical order): transmit while
                      credit > 0 → arrival in the same tick (next round) or the TimerWheel
 6. REPORT       counters, drop totals, budget usage, timings → NetworkTickReport;
                 collected NetworkEvents posted to the EventBus (listeners may only queue commands)
```
- Credits (§7.3) are refilled once per tick, before step 5.
- Data received in step 5 is handed to applications in the **next** tick's step 4, so a
  request/response through a service takes at least one tick per side. This is predictable, and an
  application callback can never run in the middle of forwarding.
- Nothing in the topology step walks all devices. Each sub-step works on dirty sets only.

### 10.3 Device and link lifecycle (engine view)
```
 (unknown) ──addDevice(id, spec, config)──▶ UNAVAILABLE ──setAvailable(true)──▶ ACTIVE
                                               ▲      ◀──setAvailable(false)──┘
 any ──removeDevice(id)──▶ (config deleted, MACs and leases released, records purged)
```
- **UNAVAILABLE** (M5: DORMANT, chunk unloaded or not loaded):
  - the device's ports go oper-down, its queues are dropped (`DEVICE_UNAVAILABLE`), its sockets
    close, its services are suspended, and its links are down;
  - its **configuration, MACs and leases are kept**;
  - its MAC-table entries elsewhere are flushed by the port-down handling of the neighbours, or age out;
  - its peers notice through timeouts and unreachable messages, as with a real device being switched off.
- **Reactivation:** ports up → DHCP INIT-REBOOT with the stored lease, or static addresses
  TENTATIVE → conflict check → ASSIGNED. Services resume.
- **Links:** `connect` creates the link oper-down. It becomes up in the same phase's step 2 if both
  sides are available. `disconnect` and `setLinkUp(false)` drop the link's in-flight frames
  (`LINK_DOWN`) and mark the domain for a split check.

### 10.4 Chunk unloads (M5 contract, fixed now)
- M5's `NetworkWorld` reports a device's availability exactly like `EnergyWorld` does: from
  `DeviceManager`'s live-host listener (which, since the M3 fix, covers chunk level changes).
- A physical link whose path is partly in an unloaded chunk is reported **down**. **The engine never
  asks the world anything and never loads a chunk.**
- Wireless quality and overlap values are recomputed by M5 only for loaded devices. An AP in an
  unloaded chunk is unavailable, so its medium is gone.

---

## 11. Persistence boundaries (deliverable 11)

### 11.1 Persistent vs transient
| Data | Persistent? | Where (M5 file) | Owner |
|---|---|---|---|
| Device network identity: per-port MAC, hostname | **yes** | network store, keyed by `DeviceId` | engine |
| Interface config: admin state, mode, static address and prefix, gateway, DNS | **yes** | network store | admin |
| DHCP client lease (address, server, expiry tick) | **yes** | network store (client device entry) | engine |
| DHCP server pools, reservations, lease table | **yes** | network store (server device's service data) | engine |
| Static routes, relay targets | **yes** | network store | admin |
| Firewall rules, port security, AP SSID and key | **yes** | network store | admin |
| Service configuration and service state (zone static records) | **yes** | network store, service section `{type, version, data}` | service |
| MAC allocator (preferred-hash probe state is derivable; no counter is needed) | derived | — | — |
| Engine seed (for loss hashing) | no: derived by M5 from the world seed, as in the earlier sketch | — | M5 |
| MAC tables, spanning trees, L2 domains, RIB/FIB, AddressIndex | no, rebuilt | — | — |
| Queues, frames in flight, timers, stream connections, resolver caches | no, dropped on restart | — | — |
| Dynamic name records (service registrations) | no, hosts re-register within one TTL | — | — |
| Counters and metrics | no | — | — |

### 11.2 Store **[D-6]**
- **Recommended:** a new global store `nextech_network.dat`, keyed by `DeviceId`, like the device
  registry and the device state store (DATA_SYSTEM.md §2). It follows every M1 convention:
  - schema version, migration chain (`dev.nextech.core.data.MigrationChain`);
  - pass-through codec, validation, quarantine of invalid entries;
  - verified last-known-good copy, backup of unreadable files;
  - unknown keys and unknown service types kept in raw form.
- **Global, not per dimension:** network identity follows the device, and device identity is global
  (relocation between dimensions needs no cross-file move). This differs from the old plan
  ("per dimension") in DATA_SYSTEM.md §2, which would be updated in M5 if approved.
- *Alternative:* store network config in `nextech_device_state.dat` through `DeviceStateSpec`.
  Rejected, because that store has **one spec per device type**. A device with energy and network
  state (a computer) would need a combined state record coupling the two systems.
- **Core/mod boundary:** in M4, core defines `NetworkSnapshot` (immutable records) plus
  `SnapshotValidator` and migrations over a neutral tree. `NetworkEngine.snapshot()` /
  `restore(snapshot)` are tested round trip in pure Java. The NBT codecs and the `SavedData` class are
  M5 (`NetworkStateSavedData`). There is no Minecraft persistence dependency in core.

### 11.3 Restart, missing data, duplicates, stale references
- **Restart:**
  - the config is restored and every device starts UNAVAILABLE until M5 reports it;
  - leases are kept (game time did not advance) and clients use INIT-REBOOT;
  - stream connections are gone, so peers time out or get RESET.
- **Missing entry for a known device** (store lost, or a device placed before M5): default config is
  created and MACs are taken from the preferred hash (§3.2), so most keep their old value. This is
  logged as a repair (like M1's "repaired from host").
- **Duplicate identities:** the store is a map by `DeviceId`, so a duplicate key is a decode error and the
  later entry is quarantined. **Duplicate MACs** in the file (hand-edited or corrupt): the entry with
  the lower `DeviceId` keeps the MAC, the other gets a new one, and the old value goes to quarantine.
  Duplicate static IPs are not a file error: they are handled as runtime conflicts (§3.4).
- **Stale references:**
  - a static route through a port that no longer exists → inactive and reported;
  - a reservation for an unknown MAC → kept, harmless;
  - a DHCP lease of a removed device → released on the `Removed` event;
  - a firewall rule naming a removed device id → kept but inert, shown as stale in diagnostics;
  - a service of an unregistered type → kept in raw form, not run.
- **Removal:** a device's network entry is deleted on M1's `Removed` event, like its device state.

---

## 12. Performance limits, determinism and overload (deliverable 12, §5 of the order)

### 12.1 Hard limits *(provisional values; hard caps, enforced and reported as faults when exceeded)*
| Limit | Value |
|---|---|
| Devices per engine | 2^20 (1 048 576) |
| Ports per device | 256 |
| Links (incl. medium memberships) | 2^22 |
| Members per shared medium | 64 |
| Interference neighbours per medium | 16 |
| MTU | 576 … 9 000 B; frame ≤ 9 018 B |
| Bandwidth per link direction | ≤ 2^30 B/t |
| TTL | default 64, max 255. L2 hop guard 64 |
| Egress buffer | ≤ 1 MiB and ≤ 1 024 frames per port and class |
| Ingress queue | ≤ 256 frames per device |
| `forwardingRate` | 1 … 65 536 frames/tick per device |
| MAC table | ≤ 8 192 entries per bridge |
| Routes | ≤ 4 096 static per stack (connected routes are bounded by ports) |
| Firewall rules | ≤ 256 per device |
| DHCP pool size | ≤ 65 536 addresses; ≤ 16 pools per server |
| Name records | ≤ 65 536 per zone |
| Sockets / connections | ≤ 1 024 / 256 per host |
| Stream message | ≤ 64 KiB; receive and send buffer ≤ 1 MiB |

### 12.2 Per-tick budgets and overload
- **Work units** count algorithm steps, never time, so results are identical on every machine (as for
  the energy work budget, POWER_SYSTEM.md §5.3):
  - 1 per frame processed at a device;
  - 1 per frame transmitted;
  - 1 per timer fired;
  - 1 per service operation;
  - per edge visited in topology searches.
- **Budgets** *(provisional)*: forward + transmit 250 000 units per tick; timers 50 000; service
  operations 64 per service and 20 000 in total; topology 2 000 000.
- **When the forward or timer budget is exhausted:**
  - the step stops at a defined point (between two devices, or between two timer entries);
  - the remaining work **stays where it is** (ingress queues, timer slots) and continues next tick,
    starting with the first unprocessed item, using a **rotating start cursor** that is persisted
    in engine memory for the next tick;
  - nothing is dropped because of the budget itself. Bounded queues may then overflow and drop
    arrivals normally (tail drop, counted);
  - `NetworkTickReport.budgetExhausted` is set, and `TopologyBudgetExceeded` /
    `ForwardBudgetExceeded` counters are reported. Sustained exhaustion (≥ 100 of the last 200 ticks)
    is logged once per minute.
- **Topology budget:** a domain split or spanning-tree computation is **never cut in half** (a
  half-built tree would be inconsistent). If the dirty set needs more than the budget, whole domains
  are processed in canonical order until the budget is used. The remaining domains **keep their old
  state** (their ports are frozen: frames stay queued) until the next tick. Correctness wins over
  latency, and flap dampening (§4.6) bounds how often this can happen.
- **State is never corrupted:** each work unit is atomic. Stopping between units leaves a
  consistent state. Budgets never skip parts of a packet's processing.
- **Integer overflow:**
  - all counters are `long`;
  - credits are clamped to `[−maxFrame, bandwidth]`;
  - every sum over ports fits (`2^22 links × 2^30 B/t < 2^63`);
  - sequence numbers use 32-bit serial arithmetic;
  - absolute times are `long` ticks;
  - `latency + now` is checked against overflow, and a value too large is clamped and reported.

### 12.3 Determinism
- **Canonical orders:**
  - devices by `DeviceId` (UUID: most-significant bits, then least-significant bits, unsigned);
  - ports by `(DeviceId, port)`;
  - links and media by `(lower PortRef, higher PortRef)` and by `MediumId`;
  - timers by `(dueTick, insertion sequence)`.

  Active sets are kept as sorted structures, or indexed by dense ids assigned *in canonical order*,
  so the result does not depend on the order in which M5 happened to add things.
- **Rotating starts** (fairness under budgets) advance by a fixed rule (to the next item after the
  last one processed), not randomly.
- **Randomness** exists only in wireless and link loss, and is a **counter-based hash keyed by
  identities** (`engineSeed, linkId, frameSeq, attempt`), never a shared `Random`.
- **No `HashMap` iteration** where order matters.
- **Required test:** shuffling the order in which devices, links and commands are added, within the same
  tick, yields a byte-identical `NetworkTickReport` digest (§13.3).

### 12.4 Fairness policy (summary)
Control traffic is bounded to 25 % while data waits (§7.4). Devices start at a rotating cursor
under budget pressure. Wireless members get DRR by airtime. Hosts serve their sockets round-robin.
Streams adapt with AIMD. FIFO tail drop at bridges and routers.

### 12.5 Metrics and diagnostics
- **Per tick** (`NetworkTickReport`): frames processed, transmitted and delivered, drops by reason,
  bytes per class, rounds used, budget use per step, timings (µs, for display only, never used in
  decisions), and dirty domains and stacks rebuilt.
- **Per port:** tx/rx frames and bytes, drops by reason, current and maximum queue depth, and
  utilisation (last 20 ticks). Per device: forwarded, ingress drops. Per medium: airtime use,
  retries, and associated members.
- **Capture and tracing:**
  - an opt-in per-interface capture, as in the earlier sketch: a bounded ring buffer of 256 frames
    with typed payloads, admin only in M5;
  - a per-packet trace for ping/trace and tests, with a filter and a bounded ring buffer of 1 024
    entries.

  Both are off by default.
- **Self-check** `verify()` (as `/nextech energy verify`):
  - every L2 domain is connected and labelled consistently;
  - the spanning tree is a tree;
  - every FIB equals a brute-force recomputation;
  - the AddressIndex matches the interfaces;
  - the accounting identity (§7.4) holds;
  - no queue is over its limit.

---

## 13. Testing plan (deliverable 13, §8 of the order)

### 13.1 Levels
- **Unit tests** (`nextech-core`, JUnit, milliseconds) for every class in §1.
- **Engine scenario tests:** multi-device topologies driven through `NetworkEngine` only (no
  Minecraft), with explicit tick counts and exact expected values worked out by hand.
- **Model-based and property tests** against independent reference implementations, seeded and
  repeatable (the same style as `EnergyGridPropertyTest`).
- **Benchmark** (§14). GameTests and the dedicated-server script come in **M5**.

### 13.2 Coverage matrix
| Area | Tests (examples of exact expectations) | Reference / oracle |
|---|---|---|
| MAC allocation | uniqueness over 100 000 ports; preferred hash reproduced after store loss; probe on collision; never broadcast/multicast; override validation | brute-force set |
| IPv4/subnets | network/broadcast/host range for /0–/32, /31 and /32 rules, overlap, invalid addresses | independent `long`/`BigInteger` arithmetic |
| Static addressing | ASSIGNED in the same phase; gateway use; invalid config rejected with the exact error | hand-computed |
| DHCP | DISCOVER→ACK in an exact number of ticks; renewal at T1; rebinding at T2; expiry removes the address; reservations; sticky reuse; pool exhaustion → no offer; DECLINE on conflict; relay across 2 routers; restart with INIT-REBOOT | hand-computed tick schedule |
| Conflicts | two static holders → earlier keeps; domain merge with a duplicate; loser recovers after the holder leaves | rule table |
| Switch learning | first frame floods, reply learned, then unicast only; ageing at exactly 6 000 t; port-down flush; full table eviction order | naive bridge simulator |
| Unknown destination / broadcast | flood to all but ingress; storm control at exactly 64/tick; L2 hop guard | count per port |
| Loops | triangle of switches: exactly one port blocks, a broadcast is delivered once per host; failover after link down | brute-force spanning tree |
| Router forwarding | host→router→host; TTL −1 per router; source-check drop | hand-computed |
| Static/default routes | longest prefix match; tie-break order; floating static failover | brute-force LPM over the route list |
| Multiple routers/subnets | 3 routers, 4 subnets, all-pairs reachability | BFS over the router graph |
| TTL | TTL 3 over 4 routers → TIME_EXCEEDED from router 3; traceroute sequence | hand-computed |
| Link failure/recovery | in-flight frames dropped `LINK_DOWN`; domain split; recovery and re-merge; flap dampening | accounting identity |
| Bandwidth | saturated port sends `N×B ± maxFrame` bytes over N ticks; credit never above B | exact formula |
| Latency | arrival at `t + L + serialization` exactly; 0-latency rounds; round cap → next tick | exact formula |
| Queue overflow | exact frame on which tail drop starts; CONTROL share ≤ 25 % | exact formula |
| Congestion/loss | 2 streams through one bottleneck: total ≤ B, each ≥ 30 % after convergence; wireless loss rate within the binomial bound of the configured `e(q)` | statistical bound |
| Determinism | same seed → same digest over 2 000 ticks; **insertion-order permutations → same digest**; loss hash independent of processing order | digest comparison |
| Permissions | DROP vs REJECT behaviour; first match; default policy; PacketPolicy deny wins; a throwing policy fails closed; spoofed source dropped; admission (wrong key) refused | rule table |
| Services/discovery | registration, TTL expiry, deregistration, purge on device removal; resolver cache TTL; local discovery stays in the domain | hand-computed |
| Topology merge/split | the smaller domain is relabelled; split → exactly the right components; AddressIndex follows | union-find reference |
| Removal/reactivation | unavailable: queues dropped, config kept, leases kept; reactivation: same MACs, same IP (lease), services resume | snapshot compare |
| Persistence/recovery | snapshot round trip is equal; invalid entries quarantined; duplicate MAC resolution; missing entry → repair; unknown service type kept raw; migration chain | equality, validator |
| Budget exhaustion | forward budget 10 → work resumes at the exact device next tick; no packet lost or duplicated; topology budget never splits a domain computation | accounting identity |
| Transport | handshake states; reordering delivered in order; retransmission after RTO; backoff; abort after 8; window limits in-flight; AIMD halves on loss | hand-computed traces |
| Accounting | `created = delivered + dropped + queued + inFlight` every tick in every scenario | per-packet ledger |
| Large networks | see §14 | — |

### 13.3 Mutation checks (as in TESTING.md §3)
- Disable the spanning tree → the loop test must fail (L2 hop guard counts).
- Break the FIB tie-break → the LPM property test must fail.
- Remove the rotating cursor → the budget fairness test must fail.

---

## 14. Benchmark plan (`./gradlew :nextech-core:networkBenchmark`, like `energyBenchmark`)

Fixed seeds; warm-up, then 2 000 measured ticks (500 at 10 000 devices); reports mean / p50 / p95 / max
µs per tick, frames and work units per tick, bytes allocated per tick, budget exhaustion share, and a
determinism digest. Same machine notes as TESTING.md §7.1.

| Topology | 100 | 1 000 | 10 000 devices |
|---|---|---|---|
| **Office LANs:** access switches with 24 hosts, a distribution switch, a router per 4 LANs, DHCP + name server | ✓ | ✓ | ✓ |
| **Campus:** core router, 8 distribution routers, static routes, redundant switch links (blocked ports) | ✓ | ✓ | ✓ |
| **Wireless:** APs with 16–32 stations, 3 channels, overlap | ✓ | ✓ | ✓ |
| **Flat worst case:** one L2 domain, all hosts (broadcast cost) | ✓ | ✓ | ✓ (documents the limit) |

| Workload | Description |
|---|---|
| Idle chatter | DHCP renewals, name registrations, 1 ping per host per 200 t |
| Request/response | 10 % of hosts send 1 small stream request per 20 t to servers |
| Bulk | 1 % of hosts run saturating transfers (congestion, AIMD, tail drop) |
| Broadcast | discovery queries in big domains (storm control engaged) |
| Churn | 1 link flap per 20 t; 1 % of devices toggle availability per 100 t; 1 static route change per 100 t |
| Overload | traffic at 2× the forward budget: checks deferral, fairness, bounded queues |

**Acceptance targets** *(proposed, to be confirmed)*:
- 1 000 devices with realistic mixed traffic: mean ≤ 1 ms per tick and p99 ≤ 5 ms.
- 10 000 devices: mean ≤ 5 ms with the forward budget never exceeded under the "idle + request"
  mix.
- Overload: bounded by the budget (no tick over 2× the time a full budget costs).
- The determinism digest is equal across 2 runs and across insertion-order permutations.

---

## 15. M4 implementation phases with acceptance criteria (deliverable 14)

Every phase ends with `./gradlew --offline clean build` green, no existing test changed, and no
change to energy, device or `nextech-mod` behaviour. Each phase is a separate approval checkpoint.

| Phase | Content | Acceptance |
|---|---|---|
| **M4.1 Addressing & model** | api value types (`MacAddress`, `Ipv4Address`, `Ipv4Prefix`, `PortRef`, `NetworkUnits`); `Ipv4Math`; `MacAllocator`; config model and validation; `NetworkSnapshot`, validator, migrations | §13.2 rows MAC, IPv4, static validation, persistence round trip and recovery |
| **M4.2 Topology, links, L2** | `NetworkEngine` skeleton with the command queue and tick steps 1–2 and 5–6; ports, point-to-point links, credits, latency, rounds, queues; bridge function, MAC learning and ageing, flooding, storm control; L2 domains (merge/split); spanning tree; flap dampening; budgets with deferral; accounting ledger; `verify()` | rows switch learning, unknown/broadcast, loops, link failure, bandwidth, latency, queue overflow, merge/split, budget exhaustion, determinism |
| **M4.3 IP & routing** | `IpStack`, AddressIndex and conflicts, ARP oracle, RIB/FIB, routers, TTL, control messages, MTU and PTB, source check, datagram sockets (needed to test) | rows conflicts, router forwarding, static/default, multiple routers, TTL; FIB property test |
| **M4.4 Wireless** | shared media, airtime, quality tables, retries with hashed loss, channels and overlap, association and admission | wireless rows; loss independent of order |
| **M4.5 Services** | service SPI and `ServiceContext`; DHCP server, client and relay; name server, resolver and local discovery; timers (step 3), service step (step 4) | DHCP, services and discovery rows; restart with leases |
| **M4.6 Policy** | firewall rules (compiled), `PacketPolicy` chain, port security, REJECT and admin-prohibited; `NetworkConfigurator` | permissions rows; mutation check |
| **M4.7 Reliable stream** *(cut line, [D-5])* | stream layer, RTT/RTO, SACK, flow and congestion control, limits | transport rows; congestion fairness |
| **M4.8 Benchmark & exit** | `networkBenchmark`, results in TESTING.md; docs updated; `ApiVersion` 0.2 | §14 recorded; acceptance targets met or explicitly re-negotiated |

**M4 exit** (ROADMAP M4, refined): all engine tests green, mutation checks fail as intended, the
benchmark is recorded for 100 / 1 000 / 10 000 devices, the determinism digests are equal, and no
existing test is changed.

---

## 16. Risks, trade-offs and decisions (deliverable 15)

### 16.1 Decisions requiring approval
| # | Decision | Recommendation | Main alternative |
|---|---|---|---|
| D-1 | Time and latency model | whole-tick latency ≥ 0, with 0-latency hops in bounded rounds within a tick (§7.3) | every hop ≥ 1 tick (simpler, slower gameplay) |
| D-2 | On-link address resolution | engine oracle on the domain's AddressIndex (§5.2) | simulated ARP broadcasts |
| D-3 | Loop prevention | computed spanning tree per domain + L2 hop guard (§4.6) | simulated STP / forbid loops |
| D-4 | Dynamic routing | not in M4: connected + static + floating static; RIB is open for a later source | a simplified link-state protocol in M4 |
| D-5 | Reliable transport | message-oriented reliable stream in M4 as the last, cuttable phase (§8.2) | datagrams only, stream in M6 |
| D-6 | Persistence store | new global `nextech_network.dat` keyed by `DeviceId` (§11.2) | device state store / per-dimension store |
| D-7 | MAC assignment | hash-preferred + probing + persisted (§3.2) | global counter |
| D-8 | Bandwidth scale | game-scaled B/t tiers, values set by the benchmark (§6.1) | real-world rates (infeasible per packet) |
| D-9 | Allowed address space | any non-reserved unicast; private ranges as defaults (§3.3) | private ranges only |
| D-10 | Permissions split | packet filtering and admission in M4; principal authorization in M5 security (§9.1) | all in M5 |
| D-11 | Payloads | typed immutable payload records (earlier sketch), plus `BytesPayload` for application data (§7.1) | size-only virtual payloads / raw bytes only |
| D-12 | Fragmentation | none; PACKET_TOO_BIG + path MTU (§5.5) | IPv4 fragmentation |
| D-13 | Failing third-party policy | fail-closed for that packet + fault (§9.3) | fail-open |
| D-14 | Version control | initialise Git and commit the accepted M3 baseline **before** M4 coding (there is no repository yet) | continue without a baseline |

### 16.2 Unresolved, to be decided later (not needed to start M4.1)
- **Third-party service persistence format:** core is NBT-free. A neutral data tree in api vs a
  codec registered in `nextech-mod` (M5). M4 built-in services use core snapshots.
- **VLANs, ECMP, link aggregation, NAT, IPv6, multicast/IGMP, link-local auto-addressing** (APIPA,
  `169.254/16`): all deferred. The design leaves room (frame header, RIB sources, port model).
- **Management IP on switches and APs** (needed for remote administration in M6+).
- **Final default values** for bandwidth tiers, budgets and buffers: from the benchmark (M4.8).
- **Cable model in M5:** are network cables devices (like energy cables, R17), or identity-free link
  segments? This decision belongs to M5. The engine supports both.

### 16.3 Risks
| Risk | Impact | Mitigation |
|---|---|---|
| Packet-level cost at 10 000 devices | ticks too slow | game-scaled bandwidth, budgets with deferral, rounds cap, benchmark gate before M5 |
| Big flat L2 domains | broadcast and flood cost O(domain) | storm control, discovery rate limits, ARP oracle (no ARP floods), benchmark documents the limit |
| Topology churn (flapping, chunk borders) | repeated spanning-tree and domain work | dirty sets only, flap dampening, topology budget never cuts a domain computation |
| Determinism regressions | desyncs between test runs, unreproducible bugs | canonical orders, identity-keyed hashes, permutation digest test in CI |
| Scope creep toward a TCP/IP clone | M4 never ends | fixed protocol set (§8.1), D-5 cut line, deferrals in §16.2 |
| API churn before M5 | addon breakage | API marked provisional until M5, 0.x versioning, few public types |
| Memory from real payloads | heap pressure | every queue bounded by bytes, per-host limits, benchmark measures allocation |
| No Git baseline | M3 cannot be restored exactly if M4 work goes wrong | D-14 |
