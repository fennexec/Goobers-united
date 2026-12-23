# NexTech — Network System (simple global networking)

Status: **M4 design APPROVED 2026-12-09 (with the clarifications in §16). M4.1 (identities and IPv4
addressing), M4.2 (connections and network membership), M4.3 (routing between networks), M4.4
(messages and access control), M4.5 (persistence, lifecycle and events) and M4.6 (benchmarks,
stress tests, review) are IMPLEMENTED. M4 is CLOSED: it is accepted and must stay stable (§17.6).
M5 (the network in the world) is APPROVED AS A PLAN (2026-12-09, §17) and not implemented; each of
its eight sub-milestones (M5.1–M5.8) still needs its own implementation approval.**
Sections 4 to 10 and 12 open with what is implemented. The rest of §11 (the game-facing
`NetworkService` and `NetworkDevice`) and §14's M5 parts are design.
Last updated: 2026-12-09

> **What this is.** A simple, game-oriented network that lets NexTech devices send each other
> messages over wired and wireless connections, across any distance, chunk or dimension, through
> routers. (Only routed reach crosses dimensions: an individual cable or wireless link never does,
> §17.2 M5-Q13.) It is **not** a recreation of real networking protocols. It runs only on the logical
> server, in memory, and is completely separate from Minecraft's own client/server networking
> (`dev.nextech.mod.sync`). Nothing ever reaches the real internet.

This document replaces two earlier designs, kept only for reference in `docs/archive/`:
- the pre-M1 sketch (`NETWORK_SYSTEM-sketch-pre-M4.md`);
- the advanced M4 proposal (`NETWORK_SYSTEM-advanced-proposal-M4.md`).

Neither is planned. §15 lists what was dropped. Open decisions are marked **[Q-n]** and collected in §16.

---

## 1. Scope at a glance

| In M4 (pure-Java engine) | Planned later | Deliberately out of scope |
|---|---|---|
| network devices identified by their permanent `DeviceId` | M5 (plan approved, §17): network capability, plain cable blocks, wireless coverage, router/switch/terminal blocks, commands, owner/operator permissions, world reconciliation | TCP/UDP/IP stack simulation, ARP, DNS, DHCP protocol |
| IPv4 addresses: automatic (router address manager) and static, validation, duplicate prevention, subnets | M6+: computer applications using the message API | MAC addresses and learning, spanning tree |
| wired connections and simple wireless networks (abstract) | later, only if gameplay needs it: transfer capacity enforcement, firewall rules | dynamic routing protocols, complex routing tables |
| routers joining networks; simple deterministic route calculation; global reach through router chains | | fragmentation, reliable streams, retransmission, congestion simulation |
| bounded message delivery with clear results | | wireless physics, channels, interference, propagation |
| simple allow/deny access rules | | router GUIs, operating systems, apps, real internet |
| save/restore model (snapshot), online/offline lifecycle | | |
| tests, benchmark (100 / 1 000 / 10 000 devices) | | |

---

## 2. Architecture and modules

| Module | Package | M4 content |
|---|---|---|
| `nextech-api` | `dev.nextech.api.network` | value types, device description, the `NetworkService` contract, message types, results, events, access-policy SPI (§11) |
| `nextech-core` | `dev.nextech.core.network` | `NetworkEngine` and its internals: device table, address manager, segments, router graph, route cache, message queue, access rules, snapshot/validation |
| `nextech-mod` | `dev.nextech.mod.network` | M4.5: `NetworkStateSavedData` + `NetworkStateNbt` (the world-save file) and a minimal `NetworkWorld` (restore, lifecycle bridge, `NETWORK` phase, events). M5: cable and router blocks, commands, the game-facing service |

- There is no new Gradle module, no shared graph package and no new dependency. The energy engine and the
  device lifecycle are not touched.
- `nextech-core` stays free of Minecraft and Fabric (enforced by the build, ARCHITECTURE.md §1).
- **Package name:** `core.network`, not the older `netsim`. The `Sim*`/`netsim` names in
  ARCHITECTURE.md §3 marked a packet simulator, which this no longer is. The separation from
  `mod.sync` (real Minecraft networking) is unchanged.
- The engine has **no threads** and reads **no wall-clock time**. It advances only when the server
  tick pipeline calls `tick()` in the existing `NETWORK` phase (after POWER, before AUTOMATION).

---

## 3. Concepts

```
   Computer A ──wired──┐                                   ┌──wired── Server B
   192.168.1.10        │                                   │          192.168.2.10
                  [Router A] ═══════ wired uplink ═══════ [Router B]
   Laptop ~~wireless~~┘ 192.168.1.1        (no addresses     192.168.2.1
   192.168.1.11      (LAN group 0)          needed here)    (LAN group 0)
```

### 3.1 Network device
A device known to the engine, keyed by its **permanent `DeviceId`** (the M1 registry UUID; a copied
block gets a new id, so it is a new network device). It has:
- a **role**:
  - `ENDPOINT`: computers, servers, cameras, lights and other smart devices;
  - `BRIDGE`: switches, access points;
  - `ROUTER`;
- 1–64 **interfaces** (wired, wireless client, or wireless access point), declared by the device;
- an **enabled** flag (configuration, persisted) and an **online** flag (runtime, never persisted);
- an optional human-readable **name**. Names are not unique and never used as identity;
- addresses: an `ENDPOINT` or `BRIDGE` has **one** address; a `ROUTER` has one address per LAN
  group (§3.3).

### 3.2 Interfaces and connections
| Interface kind | Connects to | How |
|---|---|---|
| `WIRED` | exactly one other `WIRED` interface | a **connection** (an abstract cable) |
| `WIRELESS_CLIENT` | one wireless network | **association** with a `WIRELESS_AP` interface |
| `WIRELESS_AP` | up to 256 wireless clients | it *hosts* a wireless network (name, optional key) |

- **Interface up** = the device is registered, online and enabled, the interface is enabled, and it is
  connected or associated with a peer interface that is also up.
- **Connection up** = the connection is enabled and both of its interfaces are up.

### 3.3 Networks (segments)
A **network** (internally a *segment*) is a group of interfaces that can talk to each other
directly. It is the connected component formed by:
- up connections and up wireless associations;
- **inside a `BRIDGE`:** all of its interfaces (a switch or AP joins everything plugged into it);
- **inside a `ROUTER`:** the interfaces of the same **LAN group**. Every interface declares a group
  number. A home router might have group 0 = 4 wired ports + Wi-Fi AP, and group 1 = one uplink
  port. Different groups are different networks, and the router forwards between them;
- **an `ENDPOINT`** takes part through one **active interface**: the lowest-index interface that is
  up. It never joins two networks together. A laptop with a cable and Wi-Fi uses the cable while
  it is plugged in.

Loops (two switches joined twice) are harmless. A network is a set, not a path, so nothing
circulates and no spanning tree is needed.

### 3.4 Managed and unmanaged networks
- A network is **managed** when it contains a router LAN group with a subnet (§4.3). That router
  group is the network's **gateway and address manager**. Managed networks can be reached through
  routers.
- An **unmanaged** network (for example a switch with two computers, no router) works only
  internally, with static addresses.
- A router LAN group without a subnet is a **transit** group: it joins router-to-router links and
  needs no addresses (like "Router A ═ Router B" above).

---

## 4. IPv4 addressing (M4.1, integrated with membership in M4.2): IMPLEMENTED

**Implemented, 2026-12-09:**
- **API (`dev.nextech.api.network`):**
  - M4.1: `Ipv4Address`, `Ipv4Subnet`, `NetworkRole`, `AddressMode`, `AddressState`,
    `LanGroupMode`, `LanGroupRef`, `NetworkConfigResult`, `NetworkDeviceInfo`, `LanGroupInfo`,
    `NetworkLimits`;
  - M4.2 additions are listed in §5.
- **Core (`dev.nextech.core.network`):** `NetworkEngine` (device table, topology and addressing),
  `SubnetAllocator` (world-unique router subnets) and `AddressPool` (per-subnet hosts).
- **Engine operations:**
  - identity: `register`, `unregister`, `setOnline`, `setEnabled`;
  - endpoint and bridge addresses: `setStatic`, `setAutomatic`, `releaseAddress`;
  - router groups: `setLanGroupSubnet`, `setLanGroupAutomatic`, `setLanGroupTransit`;
  - queries: `info`, `lanGroup`, `findByAddress`, `subnetOwner`;
  - `verify()` checks every internal invariant.

**How addressing follows network membership (M4.2):**
- **Gateway:** a network's gateway is its router LAN group that has a subnet. If a network contains
  several (two routers' LANs joined by a switch), the lowest `LanGroupRef` manages it, and the other
  groups' subnets host nobody in that network.
- **Re-checks:** whenever a network changes (topology, a static address, a subnet), its endpoints and
  bridges are re-checked in a fixed order:
  1. a device that already holds an address in the gateway's subnet keeps it;
  2. static devices, in assignment-sequence order:
     - in a managed network the address must be a host of the gateway's subnet (otherwise
       `INVALID`) and not held by anyone else, the router's own address included (otherwise
       `CONFLICT`);
     - in an unmanaged network the first device in sequence keeps an address, and later devices with
       the same address are `CONFLICT`;
  3. automatic devices, in `DeviceId` order: their remembered address if free, otherwise the lowest
     free one. In an unmanaged network, or with a full pool, they are `UNASSIGNED`. Automatic
     addresses only ever come from a router (clarification 3, §16).
- **Static validation at request time:** `setStatic` checks the device's current network. A
  managed network needs a free host of the gateway's subnet (`INVALID_ADDRESS`, `ADDRESS_IN_USE`).
  An unmanaged network rejects an address another static device there already uses. An offline
  device's address is checked when it comes back. Any address is allowed in an unmanaged network,
  even one inside a router subnet elsewhere: unmanaged networks are not reachable, so it cannot
  clash.
- **Reservations:**
  - An address held in a router pool stays reserved while the device is offline, disabled or
    unplugged.
  - It is released only when the device gets an address in a different managed network, changes
    mode, is unregistered, or an admin calls `releaseAddress`, or when the router's subnet is
    changed or removed (remembered addresses stay).
  - An offline device reports `ASSIGNED` with its reservation. An online device outside its
    reservation's network reports `UNASSIGNED` (static devices: their state in the current network).
- **Waiting devices:** when a held address is freed, the network that owns it is re-checked, so a
  waiting `CONFLICT` device (or one whose pool was full) gets it.
- **Routers:**
  - A newly registered router gets group 0 in `SUBNET` mode with the next automatic subnet (none if
    all are taken). Its other groups start as `TRANSIT`.
  - Router `NetworkDeviceInfo` reports mode `AUTOMATIC`, no address and `UNASSIGNED`. Its addresses
    are per LAN group in `lanGroups()`.
- **Removed in M4.2:** the M4.1 stand-ins `assignAutomatic(device, gateway)` and "a static address is
  placed by the address alone", and the result codes `NO_SUBNET` and `POOL_EXHAUSTED`, which only
  `assignAutomatic` could return. A full pool now shows as `UNASSIGNED`.
- **Limits:** `NetworkLimits.MAX_DEVICES` (2<sup>20</sup>, configurable lower per engine) and 64 LAN
  groups per router. Allocation cost: lowest free host O(hosts/64); the next automatic subnet is
  amortised by a cursor.
- **Later:** events and persistence came in M4.5 (§9); the `NetworkService` facade is M5. Looking up an address inside an unmanaged network comes with messaging (M4.4):
  `findByAddress` answers only for router subnets.

### 4.1 Values
- `Ipv4Address` wraps an `int` and is written `a.b.c.d`. `Ipv4Subnet` holds an address and a prefix
  length 0–32, normalised (host bits cleared).
- Subnet helpers: network, broadcast, first and last host, `contains`. They use unsigned arithmetic
  and no `java.net` (ARCHITECTURE.md §1).
- **Valid device address:** unicast, not in `0.0.0.0/8`, `127.0.0.0/8`, `224.0.0.0/4` or
  `240.0.0.0/4`, and not the network or broadcast address of its subnet.
- **Valid router subnet:** prefix length `/16` to `/30` *(the range is Q-6)*.

### 4.2 Assignment modes (per device, or per router group)
| Mode | Who assigns | Valid when |
|---|---|---|
| `AUTOMATIC` (default) | the gateway router of the device's current managed network | the device is in a managed network and the pool has a free address |
| `STATIC` | a player or application (`NetworkService.configure…`) | the address is valid, is inside the network's subnet if the network is managed, and is not in use there |

**Address states:**
- `ASSIGNED`: usable.
- `UNASSIGNED`: no managed network for automatic mode, or the pool is full.
- `INVALID`: a static address outside the current network's subnet.
- `CONFLICT`: another device holds the address (§4.4).

Only `ASSIGNED` addresses can send or receive.

### 4.3 Router subnets and default private ranges
- Each router LAN group is `SUBNET` (with a subnet: its own address is the first host, for example
  `192.168.1.1/24`) or `TRANSIT` (no address). By default group 0 is `SUBNET` and the others are
  `TRANSIT`. A device type can declare other defaults.
- An **automatic subnet** is allocated once, persisted, and is **unique in the whole world**
  **[Q-1]**. The allocator takes the lowest free `/24` in this order:
  1. `192.168.1.0/24` … `192.168.254.0/24`;
  2. then `10.0.0.0/24` … `10.255.255.0/24`;
  3. then `172.16.0.0/24` … `172.31.255.0/24`.

  That is about 70 000 router networks before running out.
- **Static subnets** are allowed if they do not overlap another router's subnet anywhere in the
  world. If they do, the change is rejected with `SUBNET_IN_USE`.
- **Why world-unique:** routing then never has to choose between two networks with the same
  address range. Connecting two bases later never creates a clash. No NAT is needed.

### 4.4 Address manager and duplicate prevention
- The **pool** of a router group is its subnet's hosts minus the router's own address. **Choice
  (deterministic):**
  1. the device's **previous** address in this subnet (remembered and persisted), if still free;
  2. otherwise the lowest free address.
- A **reservation** keeps the address while the device is **offline** and still registered **[Q-4]**,
  so devices keep their IP across chunk unloads and restarts. A reservation is released when:
  - the device is unregistered;
  - the device switches to `STATIC`;
  - the device gets an address in a different managed network;
  - an admin explicitly releases it.
- **Duplicates:**
  - A static address already reserved or held by another device in the same managed subnet, or
    held in the same unmanaged network, is **rejected** (`ADDRESS_IN_USE`).
  - Duplicates that appear later, when two unmanaged networks are connected, are resolved
    deterministically: the device that got the address first (a persisted global sequence number)
    keeps it. The other goes to `CONFLICT`, and an `AddressConflict` event is posted. It recovers
    automatically when the clash disappears.
- **IP is never identity:** every internal table is keyed by `DeviceId`. The address index maps
  address → `DeviceId` for lookups only.

---

## 5. Connections (M4.2): IMPLEMENTED

**Implemented (M4.2), 2026-12-09:**
- **API additions:**
  - `InterfaceKind`, `InterfaceSpec`, `InterfaceRef`, `WirelessNetworkConfig` and `WirelessCoverage`;
  - read-only views `InterfaceInfo` and `NetworkInfo`;
  - result codes `INVALID_INTERFACES`, `UNKNOWN_INTERFACE`, `INCOMPATIBLE_INTERFACES`, `SAME_DEVICE`,
    `ALREADY_CONNECTED`, `NOT_CONNECTED`, `NO_WIRELESS_NETWORK`, `WRONG_KEY`, `OUT_OF_RANGE` and
    `ACCESS_POINT_FULL`;
  - `NetworkLimits.MAX_INTERFACES` (64) and `MAX_ACCESS_POINT_CLIENTS` (256);
  - `NetworkDeviceInfo` gains `enabled` and `interfaces`.
- **Engine operations:**
  - `register(id, role, interfaces)` takes 1–64 interfaces, and only routers may use LAN groups
    other than 0. `register(id, role)` is a shorthand for one wired port;
  - `connect`, `disconnect`, `setConnectionEnabled`, `setInterfaceEnabled`, `setEnabled`;
  - `setWirelessNetwork`, `clearWirelessNetwork`, `associate`, `disassociate`;
  - `setWirelessCoverage`, `coverageChanged`;
  - queries: `interfaceInfo`, `networkOf(DeviceId)`, `networkOf(LanGroupRef)`, `sameNetwork`,
    `networks()`.
- **Membership:**
  - A network (§3.3) is maintained incrementally. A change marks the nodes it touches: the device's
    nodes, plus the nodes of every device linked to it, because their active interface may change.
  - Before the operation returns, only the networks containing those nodes, or reached from them,
    are dissolved and searched again. Untouched networks are not visited.
  - A merge is one search over both networks; the design text below proposed relabelling only the
    smaller one. This is simpler, and its cost is bounded by the size of the touched networks.
  - `verify()` compares the result with a from-scratch computation.
- **Differences from the design text below:**
  - incompatible kinds give `INCOMPATIBLE_INTERFACES` rather than `NOT_WIRED`;
  - a client already associated elsewhere moves to the new access point;
  - changing an access point's key keeps old associations remembered but inactive until the client
    associates again with the new key;
  - a coverage callback that throws counts as out of range;
  - the cable `capacity` property is **not implemented** (it would not be enforced in M4 anyway);
  - the device `enabled` flag is implemented (`setEnabled`); the device `name` is not (M4.5).
- **Not in M4.2:** forwarding between LAN groups or routers (M4.3), messages (M4.4), events and
  persistence (M4.5).
- **Cost:** O(nodes + links) of the touched networks per change. In one informal run (not a
  benchmark), toggling a device in a flat network of 4 000 endpoints took about 0.34 ms. The
  `networkBenchmark` (M4.6) will measure 100 / 1 000 / 10 000 devices.


### 5.1 Wired connections
- `connect(InterfaceRef a, InterfaceRef b)`: both must be `WIRED` and registered, on different
  devices, and not already connected. Otherwise it returns a result naming the reason
  (`NOT_WIRED`, `ALREADY_CONNECTED`, `SAME_DEVICE`, `UNKNOWN_INTERFACE`).
- `disconnect`, `setConnectionEnabled(enabled)`. A connection may be created while one or both
  devices are offline. It is **configuration**, kept until it is removed or a device is unregistered.
- **Capacity:** an optional, persisted `capacity` property (messages per tick) is stored and
  shown, but **not enforced in M4**. It is future-ready, as the specification asks.
- **Survives chunk unloads (Q-9):** a saved connection stays configured while its chunks are
  unloaded. When those chunks load again, M5 reconciles it against the cable actually in the world
  (it adds or removes connections). The engine only receives `connect` / `disconnect` calls and
  never looks at the world.
- **Distance and dimension are irrelevant to the engine.** A connection is just a pair of
  interfaces. Whether a cable or uplink is physically possible is decided by M5.

### 5.2 Wireless networks
- A `WIRELESS_AP` interface hosts a **wireless network**: a name (1–32 characters), an optional key
  (game-level access, not cryptography), and an enabled flag. All of it is persisted.
- `associate(client, apInterface, key)` checks that the network exists and is enabled, that the
  key matches, and that it is **in range**. On success the client's association is **remembered**
  (persisted) and re-established automatically whenever both sides are online and in range.
- **Range abstraction:** the engine asks an optional `WirelessCoverage` callback
  `inRange(clientDevice, apDevice)`. It never computes distance itself.
  - M4 default: always in range.
  - M5 implements it (approved, §17.2 M5-Q12): same dimension and within a sphere of the AP's
    configured range (default 64 blocks, 8–256, stored in the AP's M1 device state, not in
    `nextech_network.dat`), evaluated only for loaded devices and only when one of them moves,
    comes online or changes range.
  - A coverage change is reported with `coverageChanged(device)`.
- Out of scope: channels, interference, signal strength, propagation.

---

## 6. Routers and global reach (M4.3): IMPLEMENTED

**Implemented (M4.3), 2026-12-09:**
- **API additions:**
  - `RouteHop(router, ingress, egress)`;
  - `RouteStatus`: `DIRECT`, `ROUTED`, `SOURCE_NOT_FOUND`, `SOURCE_UNAVAILABLE`, `SOURCE_UNMANAGED`,
    `DESTINATION_NOT_FOUND`, `DESTINATION_UNAVAILABLE`, `DESTINATION_UNMANAGED`, `NO_ROUTE`,
    `HOP_LIMIT_EXCEEDED`;
  - `RouteInfo(status, hops)`, with `reachable()` and `routerCount()`;
  - `NetworkLimits.MAX_ROUTER_HOPS` (32) and `DEFAULT_ROUTE_CACHE_ENTRIES` (16 384).
- **Engine operations:**
  - `route(DeviceId source, DeviceId destination)` and `route(DeviceId source, Ipv4Address destination)`;
  - the constructor `NetworkEngine(maxDevices, routeCacheEntries)`.
- **Router connections:**
  - Routers are cabled (or joined through switches) port to port, like any wired interface. A
    cable between two routers' ports forms a small network of the two LAN groups (usually transit).
  - Forwarding is a **separate graph** over networks and usable routers. LAN membership (§3.3) is
    never merged, and a router forwards between all of its own groups.
- **Route rules (§6.2):**
  - Ends: the same network gives `DIRECT`. Otherwise both ends must be managed networks;
    unmanaged and transit networks may only appear in the middle of a route.
  - Destination by address: the network of the router LAN group whose world-unique subnet contains
    it (whether a device holds the address is checked by messaging, M4.4).
  - Source and destination devices must be endpoints or bridges. Routers are reached through their
    LAN-group addresses.
- **Search and tie-break:** breadth-first, from a network to routers in `DeviceId` order (entering
  through their lowest group there), and from a router to its networks in group order. Each router
  and network is visited once, so routes have no loops. Result:
  - the fewest routers wins;
  - among equal routes, the lexicographically smallest sequence of (router `DeviceId`, egress
    group) wins, compared from the source side.

  An earlier router's lower egress group therefore decides before a later router's id. This is the
  rule stated in step 3 below, made exact.
- **Hop limit:** more than 32 routers gives `HOP_LIMIT_EXCEEDED`.
- **Routing domains and cache (§6.3):**
  - A domain is a connected component of the router graph, maintained incrementally like networks.
  - Domains are recomputed only around router groups whose grouping into networks changed, or whose
    router became available or unavailable. A rebuilt domain gets a new version. Devices joining or
    leaving a LAN never touch routing.
  - Ends in different domains give `NO_ROUTE` without a search.
  - Found routes go into a bounded LRU cache keyed by (source gateway group, destination group) and
    tagged with the domain version. A change in another domain leaves them valid. Nothing is
    recomputed eagerly: a stale route is searched again on its next query.
- **`verify()` additionally checks:**
  - each network's router-group list;
  - the domains against a from-scratch computation;
  - every still-valid cached route against a fresh search.
- **Cost:** informal single runs on a 32 × 32 router grid (1 024 routers, 4 096 devices), not a
  benchmark:
  - an uncached route query about 165 µs, a cached one under 1 µs;
  - toggling a router about 0.35 ms;
  - LAN churn caused no route search.

  The `networkBenchmark` (M4.6) will measure this properly.
- **Not in M4.3:** messages and delivery (M4.4), access rules (M4.4), events and persistence (M4.5),
  configurable or static routes (not planned).


### 6.1 The router graph
The engine keeps a small graph whose vertices are **networks** and **routers**. A router group's
membership in a network is an edge. Routes are computed on this graph, not over individual devices
or cables, so it stays small: a 10 000-device world with 200 routers has a few hundred vertices.

### 6.2 Route calculation (simple, deterministic) **[Q-2]**
1. Resolve the destination network: for an `Ipv4Address`, the world-unique managed subnet that
   contains it (§4.3); for a `DeviceId`, the network of its active interface.
2. If it is the source's own network, deliver directly (no router).
3. Otherwise run a breadth-first search from the source network over the router graph. It finds
   the path with the **fewest routers**. Ties are broken by visiting neighbours in ascending
   `DeviceId` order, then by LAN group, so the same topology always gives the same path.
4. A path longer than `maxRouterHops` (default 32) counts as no route. Since BFS paths never revisit
   a vertex, a message can never circulate.
5. **Transit networks** may appear in the middle of a path. Endpoint networks must be managed for
   routed delivery, and an unmanaged network is reachable only from inside itself.
6. **Only online, enabled routers with up interfaces are in the graph.** A broken router or uplink
   simply removes edges.

This is effectively automatic routing that every router "knows". There are no routing tables to
configure, no protocol messages, and no static routes in M4. Example: Computer A (`192.168.1.10`) →
Router A → uplink → Router B → Server B (`192.168.2.10`): 2 routers, found by one BFS, then cached.

### 6.3 Caching and incremental updates
- **Networks** are maintained incrementally:
  - a new connection or association merges two networks (the smaller one is relabelled);
  - a removal or failure marks the network, which is split by one search over that network only,
    before the next query or tick.
- A **routing domain** is a connected component of the router graph. Each domain has a **version**
  that increases on every change inside it.
- **Route cache:** `(source network, destination network) → path`, tagged with the domain version.
  It is LRU and bounded (default 16 384 entries). A stale version means recompute on demand. Nothing
  is rebuilt every tick, and nothing is computed for a message whose cached route is still valid.

### 6.4 Global reach
Distance, chunks and dimensions play no part in routing. Two routers joined by any connection, of
any length and across any dimension, form one routing domain, so every managed network in the
domain can reach every other one. A device that is offline, unaddressed or without a path is
reported as such. "Global" never means "everything is connected": a path must exist.

---

## 7. Messages (M4.4): IMPLEMENTED

**Implemented (M4.4), 2026-12-09.** The design below holds, with these differences and details:
- **API:**
  - Values: `Message`, `MessagePayload` (immutable bytes, never more than 65 536), `SendReceipt`,
    `SendResult`, `DeliveryResult`, `DeliveryOutcome`, `MessageFault`, `MessageTickReport` and
    `MessageLimits`.
  - Callbacks: `MessageHandler` and `DeliveryCallback`.
  - New `NetworkConfigResult` values: `CHANNEL_IN_USE`, `NOT_LISTENING`, `POLICY_IN_USE` and
    `UNKNOWN_POLICY`.
- **Engine operations:**
  - `send(source, DeviceId | Ipv4Address, channel, payload[, callback])`;
  - `listen` and `unlisten`;
  - `tick()`: the message part of the NETWORK phase. `MessageDispatcher` holds the queue, handlers
    and rules; ends and routes come from the engine's M4.3 `route`, with no routing code of its own;
  - `tickCount`, `queuedMessages` and `messageLimits`;
  - the constructor `NetworkEngine(maxDevices, routeCacheEntries, MessageLimits)`.
- **Ends:** sources and destinations are endpoints or bridges. Routers forward and are never ends
  (`NOT_AN_ENDPOINT`), and they cannot listen.
- **Checks at send, in order:**
  1. the source is registered, not a router, online and enabled, and has an `ASSIGNED` address;
  2. the payload size;
  3. the destination is resolved;
  4. the destination is online and enabled, and has an address;
  5. the route: `DIRECT`, or `ROUTED` through managed networks (otherwise `UNMANAGED_NETWORK`,
     `NO_ROUTE` or `HOP_LIMIT_EXCEEDED`);
  6. access (§8);
  7. the source's outbox and the global queue.

  There is no separate "has an up interface" check. A device with no usable interface has no
  address, so it fails the address check.
- **Resolving an address** (the address must belong to a device now; a subnet alone is not enough):
  1. An address that is not usable unicast, or is a router subnet's network or broadcast address,
     gives `INVALID_ADDRESS`.
  2. If the sender's network is unmanaged, a device in that network that uses the address is the
     destination. Unmanaged addresses are only unique inside their network.
  3. Otherwise the address must be in a router subnet; if not, `ADDRESS_UNMANAGED`. Inside the
     subnet, the outcome depends on who holds the address:

     | Who holds the address | Result |
     |---|---|
     | Nobody, or only a reservation by a device not using it now | `ADDRESS_NOT_ASSIGNED` |
     | The router itself | `NOT_AN_ENDPOINT` |
     | An offline or disabled holder | `DESTINATION_UNAVAILABLE` |
     | An online device using it | that device is the destination |
- **Delivery** (`tick()`):
  - Messages are finished in submission order. A tick handles only messages queued **before it
    started**, so replies sent by handlers wait for a later tick.
  - At most `deliveriesPerTick` messages are finished per tick, expired ones included.
  - For each message:
    1. expiry: a message older than `expiryTicks` gets `EXPIRED`;
    2. every send check is repeated against the current world;
    3. the handler is called, and the result is `DELIVERED`, `NO_HANDLER` or `HANDLER_FAILED`;
    4. the optional callback gets the final result.

    The report lists one `DeliveryOutcome` per finished message.
  - A message sent by **address** stays bound to the device resolved at send time. If that device
    no longer uses the address, the result is `ADDRESS_CHANGED`; it is never delivered to a new
    holder. A message sent by **id** follows the device.
  - `Message` carries both addresses as they were when it was sent.
  - There are no retries: a failure is final.
- **Exceptions:** an exception from a handler, a callback or a policy is caught (`Exception`, not
  `Error`) and becomes a `MessageFault` (kind, message id, device, policy id, exception class) in the
  next tick report. At most 64 are listed per report; any further ones are counted. Core does not
  log; M5 will log them, rate-limited. Calling `tick()` from inside a handler throws
  `IllegalStateException`, which counts as a handler failure.
- **Limits** (`MessageLimits.DEFAULT`; every value is validated):

  | Limit | Default | Allowed range |
  |---|---|---|
  | Payload | 4 096 bytes | 1 to 65 536 |
  | Outbox per source | 64 | 1 to the queue size |
  | Global queue | 65 536 | 1 to 2^20 |
  | Messages finished per tick | 10 000 | 1 to 2^20 |
  | Expiry | 200 ticks | 1 to 72 000 |
  | Handlers per device | 64 | |

  Everything else is bounded as well: rules (64 per device), policies (64), faults per report
  (64), and the route cache (§6). Handlers and rules are dropped when a device is unregistered.
  Queued messages from or to an unregistered device fail at delivery with `*_NOT_FOUND`.
- **Cost:** informal single runs on a 32 × 32 router grid (1 024 routers, 3 072 hosts, 10 000
  random sends per round), not a benchmark:
  - a send costs about 160 µs, almost all of it a route search, since random pairs among 1 024
    networks rarely hit the cache;
  - the tick finishes about 8 200 messages in 4–6 ms, about 0.6 µs each, because the re-checks hit
    the cache.

  The other sends of the round (about 18%) were `HOP_LIMIT_EXCEEDED`, because many routes across
  a 32 × 32 grid need more than 32 routers.
- **Not in M4.4:**
  - registration through `NexTechRegistrar` or `NexTechServices.network()`, and the
    `NetworkDevice` capability's default handler (M5);
  - `NetworkEvent`s (M4.5);
  - TCP/UDP-style protocols, DNS, DHCP, retransmission and fragmentation (not planned).


### 7.1 Message
`Message(id, source DeviceId, source address, destination DeviceId, destination address,
channel NamespacedId, payload, sentTick)`. A message carries:
- a **channel**, a namespaced id such as `nextech:ping` or `mymod:camera_frame`, so one device can
  run several features;
- a **payload** of immutable bytes, at most `maxMessageBytes` (default 4 096, configurable 1–65 536).

### 7.2 Sending **[Q-3]**
`send(source, destination (DeviceId or Ipv4Address), channel, payload)` performs steps 1–4 of the
specification **immediately** and returns a `SendReceipt(messageId, SendResult)`:

| Check (in order) | Result if it fails |
|---|---|
| source registered | `SOURCE_NOT_FOUND` |
| source online and enabled | `SOURCE_OFFLINE` |
| source has an up interface | `CONNECTION_UNAVAILABLE` |
| source has an `ASSIGNED` address | `SOURCE_NO_ADDRESS` |
| payload size | `MESSAGE_TOO_LARGE` |
| destination address is valid (when sending by IP) | `INVALID_ADDRESS` |
| destination resolved (id registered / address held by a device) | `DESTINATION_NOT_FOUND` |
| destination online and enabled | `DESTINATION_OFFLINE` |
| destination has an up interface and an `ASSIGNED` address | `CONNECTION_UNAVAILABLE` |
| route exists (§6.2) | `NO_ROUTE` |
| access rules (§8) | `ACCESS_DENIED` |
| source outbox has room (default 64) and the global queue has room (default 65 536) | `QUEUE_FULL` |
| all passed | `ACCEPTED` (the message is queued) |

Nothing is lost silently: a message is either refused with a reason, or queued and later given
exactly one final result.

### 7.3 Delivery (in the `NETWORK` tick phase)
1. Messages are taken from the global queue in **submission order** (a global sequence number), up
   to `deliveriesPerTick` (default 10 000).
2. For each message, the availability, route and access checks are **repeated**, because the world
   may have changed since `send`. A failure becomes the final result (for example
   `DESTINATION_OFFLINE`).
3. The destination's handler for the channel is called (§7.4). The final result is `DELIVERED`, or:
   - `NO_HANDLER` if the device has no handler for that channel;
   - `HANDLER_FAILED` if the handler threw. The exception is logged, rate-limited, and the tick
     continues.
4. The sender's optional `DeliveryCallback` receives the final result, and the message is removed.

**Limits:**
- Messages sent **during** delivery (for example a handler replying) are queued for the **next
  tick**. Chains cannot run away within one tick.
- When the per-tick budget is used up, the remaining messages simply wait, in order, for the next tick.
- A message still queued after `messageTimeoutTicks` (default 200 ticks = 10 s) gets `EXPIRED`.
- There are no hop delays or bandwidth simulation: a routed message arrives in the first network phase that
  processes it.

### 7.4 Receiving
`listen(DeviceId, channel, MessageHandler)` returns a `Subscription`. A device may also provide a
default handler through its capability (§11). At most one handler is allowed per (device, channel); a
second registration is rejected. Handlers run on the server thread during the network phase and
must not block.

---

## 8. Access control (M4.4): IMPLEMENTED

**Implemented (M4.4), 2026-12-09.** One deliberate change from the design below: **any matching
`DENY` wins**, instead of the first matching rule. This is what the approval asked for.
- **Types:**
  - `AccessRule(action, source selector, destination selector, optional channel)`;
  - `AccessSelector`: `ANY`, `device(id)` or `subnet(Ipv4Subnet)`;
  - `AccessList(defaultAction, rules ≤ 64)`.
- **How a list decides:** any matching `DENY` denies. Otherwise any matching `ALLOW` allows.
  Otherwise the default action decides. Rule order never matters, so `ALLOW` rules are only useful
  with a default of `DENY` (an allow list).
- **Where lists apply:** `setAccessList(device, list)` and `accessList(device)`.
  - On an endpoint or bridge, the list applies when it is the **destination**.
  - On a router, it applies to messages whose route **crosses** it. It never applies to traffic
    inside one of its LANs (a direct message crosses no router).
  - Routing ignores access: if a denying router is on the chosen route, the message is denied even
    if another route exists. Routes stay deterministic and policy routing stays out of scope.
- **Global policies:** `addAccessPolicy(id, AccessPolicy)` and `removeAccessPolicy(id)`, at most 64.
  - `AccessPolicy.permits(MessageView)` returns `false` to deny. `MessageView` has the ids,
    addresses, channel, size and routers on the route, but never the payload.
  - Policies run in id order and stop at the first deny. One that throws denies (fail-closed) and
    is reported as a `MessageFault`.
- **Order:** the destination's list, then each router on the route in order, then the policies.
  Everything is checked at send and again at delivery.
- **Not in M4.4:** rules are not persisted (M4.5); who may edit them (M5); registering policies
  through the plugin registrar (M5).


Simple allow/deny rules, extendable later:
- `AccessRule(source selector, destination selector, channel selector, ALLOW | DENY)`. A selector is
  `ANY`, `DEVICE(id)` or `SUBNET(Ipv4Subnet)`. The channel selector is `ANY` or a channel id.
- **Where rules live and the order they are checked in:**
  1. rules on the **destination device** (who may message me);
  2. rules on **each router on the path** (what may cross me);
  3. global `AccessPolicy` callbacks registered by mods through the plugin registrar. These get a
     read-only view: ids, addresses, channel, size, and never the payload.

  In each list the first matching rule wins; no match means allow. Any `DENY` gives `ACCESS_DENIED`.
- Limits: at most 64 rules per device. A policy that throws counts as `DENY` for that message
  (fail-closed), and the exception is logged.
- Rules are persisted with the device's configuration. **Who may edit them** (player permissions)
  is M5.

---

## 9. Persistence, lifecycle and events (M4.5): IMPLEMENTED

**Implemented (M4.5), 2026-12-09.** Where the design text below (§9.1–§9.3 as approved) differs,
this summary wins.

**Where the code lives:**

| Module | What |
|---|---|
| `nextech-api` | `NetworkEvent` (sealed: 8 events) and `ConnectionState`; `NexTechRegistrar.accessPolicy(id, policy)` |
| `nextech-core` | `NetworkSnapshot` (durable configuration), `NetworkEngine.snapshot()` / `restore()` with `RestoreReport`, `NetworkEventTracker` (internal), `NetworkLifecycle` (M1 lifecycle → engine) |
| `nextech-mod` | `network/NetworkStateNbt` (codec), `network/NetworkStateSavedData` (`nextech_network.dat`), `network/NetworkWorld` (the minimal server bridge; not the M5 integration) |

There is no second device registry: the engine is keyed by M1's `DeviceId`, and whether a device is
live is always asked of M1 (`DeviceManager.liveHost`).

### 9.0.1 What is persisted

| Persisted (`NetworkSnapshot`, `nextech_network.dat`) | Not persisted (runtime, rebuilt or registered again) |
|---|---|
| device: id, role, enabled flag | online flag (every device is restored **offline**) |
| interfaces: kind, LAN group, enabled flag | networks (segments), router graph, routing domains |
| address mode, static address, sequence number, reserved address, remembered address | route cache, route search counters |
| router LAN groups: mode, subnet, automatic flag | message queue, pending callbacks, message ids, tick count |
| cables: both interfaces, enabled flag | message handlers (`listen`) |
| access points' wireless networks: name, key, enabled flag | global access policies (code, installed at every start) |
| remembered associations: client, access point, key presented | wireless coverage answers (re-asked when a device comes online) |
| access lists | event baseline (the restored state is the new baseline) |
| the next static-address sequence number | faults, report counters |

The design's device **name** and cable **capacity** were never implemented, so there is nothing to
store; unknown keys keep room for them.

**Messages pending at shutdown are lost by design.** They are never delivered after a restart and
their callbacks are never called; senders that care must send again. A durable-message feature is
not planned and would need its own design and approval.

### 9.0.2 File format and recovery (`nextech_network.dat`)
One global file in the overworld's `data` folder, keyed by `DeviceId`, following every convention of
the M1 stores (docs/DATA_SYSTEM.md): pass-through vanilla codec, `schema_version`, migration chain,
quarantine in the same file, verified last-known-good copy refreshed in `BEFORE_SAVE`, preserved
unreadable files. Top level: `schema_version` (2), `next_sequence`, `devices`, `wired`,
`associations`, `quarantine`, `quarantined_settings` (schema 2, M5.1, §17.7.4). Addresses and subnets
are stored as text (`192.168.1.2`, `10.0.0.0/16`), enums by name.

| Problem | Handling |
|---|---|
| no file | empty network; devices M5 registers get defaults |
| unreadable file | preserved under `nextech/backups/`, last-known-good copy used, otherwise empty (logged) |
| no `schema_version` | treated as the current version (logged) |
| newer `schema_version` | original backed up (`future-vN`), loaded best-effort, unknown keys written back |
| older `schema_version` | original backed up (`pre-migration-vN`), then migrated through the chain. **1 → 2 (M5.1)** adds an empty `quarantined_settings` list and changes nothing else. Version 1 is the first network schema; an older version is unsupported and the whole content is quarantined (kept, not discarded) and the network starts empty |
| an invalid `quarantined_settings` entry (not a compound, unreadable device, scope or index, no `original`) | moved to the general `quarantine` with its original value; valid entries are kept as they are, unknown keys included |
| a device without a readable id, role or interfaces; a cable or association without readable ends; an entry that is not a compound | that entry is quarantined |
| an unreadable static, reserved or remembered address | that value is quarantined and dropped; the rest of the device is kept |
| an unreadable router subnet | quarantined; the group gets a new automatic subnet |
| an unreadable wireless network | quarantined and dropped (associations to it are then rejected) |
| an unreadable access list | quarantined and replaced by **deny everything** (fail-closed, like a failing policy) |
| missing optional fields | defaults: enabled, automatic, sequence 0, no rules, `next_sequence` 1 |
| unknown keys | kept per entry (top level, device, interface, LAN group, cable, association) and written back |

`NetworkEngine.restore` then validates the content (§9.3) and lists every rejected or repaired entry
in its `RestoreReport`; `NetworkStateSavedData.attach` quarantines each with its original value.
The rules, all deterministic:
- a repeated device id: the first entry wins, later ones are rejected (no duplicate identities);
- invalid interfaces, or more devices than the limit: rejected;
- router subnets are placed **static first, then by LAN group**; an invalid or overlapping one is
  replaced by a new automatic subnet (the design said "lower assignment sequence", but groups have
  no sequence);
- a router without data for group 0 gets the default (an automatic subnet); a transit group's
  subnet and router device addresses are dropped;
- an invalid static address: the device falls back to automatic mode;
- reservations are claimed **static devices first, by sequence, then automatic devices by id**. A
  reservation outside every router subnet, different from the static address, or already held is
  dropped, so the loser waits in `CONFLICT` or gets a fresh address when it comes online;
- the sequence counter is raised past every restored sequence, so conflict order survives a lost
  `next_sequence`;
- a cable or association to a missing or wrong interface, a second one on the same interface, or an
  association to an access point without a network: rejected.

### 9.0.3 Lifecycle (`NetworkLifecycle`, reusing M1)
`NetworkWorld` subscribes `NetworkLifecycle` to M1's `DeviceLifecycleEvent`s and to the device
manager's live-host listener. Inputs only record ids; the `NETWORK` phase applies them in id order:

| M1 change | Network effect |
|---|---|
| `Activated`, live host bound | `setOnline(true)`: interfaces up, networks merge, the reserved or static address returns, associations re-checked against coverage |
| `Deactivated` (chunk unload or demotion), `Orphaned` | `setOnline(false)`: configuration, cables, associations and **the address reservation are kept**; routes through it disappear |
| `Relocated` | identity and configuration kept; `coverageChanged` re-checks wireless range |
| `Removed` | `unregister`: its configuration, cables, associations, reservation, handlers and access list are deleted; others keep theirs |
| `Registered` with `DUPLICATE_REASSIGNED` | nothing: the copy's new id is a new, unregistered network device, so addresses and cables are never duplicated |
| any event for a device the engine does not know | ignored |

- Online is always `liveHost(id).isPresent()`, which only looks at loaded chunks. **Nothing loads a
  chunk**, and a cable to an unloaded device just stays configured.
- Router availability changes rebuild the affected routing domains. Cached routes in them carry an
  old domain version and are searched again on their next use (M4.3).
- After a restart, all devices start offline. `recheckAll()` checks every restored device once, and
  then devices come online as their chunks load, in any order. Reservations and static addresses give
  the same addresses whatever the order (tested with shuffled orders).
- **M5.1:** devices are registered by **admission** (§17.7.1), not by hand: the M4.5 hook
  `NetworkWorld.register` was removed. A device is online only while it is **admitted** (its current
  binding passed admission) **and** `liveHost(id)` is present; any exception in that check counts as
  not online. Every registered device found not online loses its message handlers (§17.7.3).
- **One settle per tick (M4.6).** All calls of one `apply` run in one `NetworkEngine.batch`, which
  rebuilds membership, addresses and routing domains once at the end. A chunk that loads 100 devices
  of a 10 000-device LAN costs one rebuild (≈ 1.4 ms) instead of 100 (≈ 136 ms). The result depends
  only on the state before the tick and the set of changes in it, never on their order. It can differ
  from applying them one at a time: a device that goes offline in the same tick as its network
  changes keeps its reservation instead of first being re-addressed by an intermediate state.

### 9.0.4 Events (`NetworkEvent`)

| Event | When |
|---|---|
| `DeviceRegistered(device, role)` | a device joined the engine |
| `AvailabilityChanged(device, role, online, enabled)` | online or enabled changed. With role `ROUTER` it is the router availability change |
| `LanGroupChanged(group, previous mode/subnet, mode/subnet)` | a router LAN group's addressing changed (a new router reports its group 0 subnet) |
| `ConnectionChanged(a, b, wireless, previous, current)` | a cable or association was added or removed (`NONE`), or went `UP` or `DOWN` |
| `MembershipChanged(device, previouslyAttached, previousGateway, attached, gateway)` | an endpoint or bridge became attached or detached, or its network's gateway changed |
| `AddressChanged(device, previous state/address, state/address)` | the reported address or state changed; `kind()` = `ASSIGNED`, `CHANGED`, `RELEASED` or `STATE` |
| `RoutesChanged(gateways)` | the routing domain of these subnet groups now holds a different set of LAN groups (routers or uplinks appeared or disappeared) |
| `DeviceUnregistered(device, role)` | a device left the engine |

Contract:
- **Phase, never immediate.** Changes are marked as they happen and posted once per tick in the
  `NETWORK` phase, after message delivery, on the NexTech `EventBus` (`NexTechServices.events()`).
- **Only real changes.** Each marked device, connection or LAN group is compared with what was last
  posted, so a change undone within the tick (offline then online) posts nothing, and the same state
  is never posted twice. Cost is proportional to what was marked, never to the world size.
- **Fixed order:** Registered, Availability, LanGroup, Connection, Membership, Address, at most one
  Routes, Unregistered. Within a kind, by device id, then interface or LAN group. A device
  unregistered and registered again under the same id in one tick posts its `DeviceUnregistered`
  right before the new `DeviceRegistered`.
- **Removal:** a removed device's connections are posted as `NONE`, then its `DeviceUnregistered`;
  nothing else is posted about it.
- **Chunk unloads:** an offline device keeps reporting its reserved address, so an unload posts
  availability, connection and membership events but no address event.
- **Listener safety:** the bus catches and logs each listener's exception and goes on. A listener may
  change the network; the resulting events are posted in the next tick. A publish from inside a
  listener posts nothing, so dispatch never recurses and each tick posts a bounded number of events.
- **Restore:** loading a world posts no events. The loaded state is the baseline.
- **Not posted:** one event per message (use `DeliveryCallback` or `MessageTickReport`), route
  length changes inside an unchanged domain, interface enable flags and wireless-network edits as
  such (their effects appear as connection events).

**Third-party mods** need only `nextech-api`: subscribe to `NetworkEvent` types on
`NexTechServices.events()`, and register global access policies with
`NexTechRegistrar.accessPolicy(id, policy)` in their `NexTechPlugin` (installed into every server's
engine at start, in id order, at most 64). Device message handlers stay runtime-registered.

### 9.0.5 Not in M4.5
The M5 game integration: blocks, cables, the `NetworkDevice` capability, `NexTechServices.network()`,
commands, player permissions, reconciling saved cables with the world on chunk load (Q-9), and the
wireless range callback. No device registers itself with the network yet, so in a normal game the
network file stays empty. Benchmarks are M4.6.

The text below is the approved design as written before implementation.

### 9.1 Lifecycle
```
 (unknown) ──register(id, spec)──▶ REGISTERED/offline ──setOnline(true)──▶ online
                                         ▲                  │
                                         └─setOnline(false)─┘
 any ──unregister(id)──▶ removed: configuration, reservations, connections, rules deleted
```
- `register` of an id that is already registered returns `ALREADY_REGISTERED` and changes nothing.
  `unregister` of an unknown id is a no-op.
- **Offline** keeps identity, configuration, address reservations, connections and remembered
  associations. The device just stops being up. Messages to it get `DESTINATION_OFFLINE`, and routes
  through it disappear.
- **Back online:** the interfaces come up and the networks merge again. The address comes back from
  the reservation or the static config, associations are re-established, and routes are rebuilt on
  demand.
- **M5 contract:** `NetworkWorld` calls `setOnline` from `DeviceManager`'s live-host listener,
  exactly as `EnergyWorld` does (which, since the M3 fix, also covers chunks that become inaccessible
  without unloading). It calls `unregister` on M1's `Removed` event. **The engine never queries the
  world and never loads a chunk.** Configuration is kept whether or not the chunk is loaded.

### 9.2 What is persisted
> Superseded where it differs from §9.0.1 (what M4.5 actually stores). In particular, wireless
> **range** is not in the network store: M5 keeps it in the AP's M1 device state (§17.2 M5-Q12).

| Persisted (configuration) | Not persisted (runtime) |
|---|---|
| device: id, role, name, enabled flag | online status |
| interfaces: index, kind, LAN group, enabled flag | networks (segments), router graph, domains |
| address mode, static address, remembered address, assignment sequence number | route cache |
| router groups: `SUBNET`/`TRANSIT`, subnet | message queue, in-progress deliveries |
| wired connections: the two interfaces, enabled flag, capacity | handler subscriptions (re-registered by their owners) |
| wireless networks: AP interface, name, key, range, enabled; remembered client associations | coverage answers |
| access rules | counters |
| allocator: next assignment sequence number | |

- **Store (M5):** one **global** file, `nextech_network.dat`, keyed by `DeviceId`. It is not split
  per dimension, as the specification requires, and it follows every M1 convention:
  - schema version and migration chain;
  - pass-through codec, validation, quarantine of invalid entries;
  - verified last-known-good copy, backup of unreadable files;
  - unknown keys kept.
- **In M4:** core defines `NetworkSnapshot` (immutable records), `snapshot()` / `restore(snapshot)`
  and a `SnapshotValidator`. There are no Minecraft types, and the NBT codec is M5.

### 9.3 Restore and recovery rules (validated on `restore`, deterministic)
| Problem in saved data | Handling |
|---|---|
| a device id appears twice | the first entry is kept, later ones quarantined |
| an interface index the device no longer declares | that interface's config is quarantined; its connection is dropped and reported |
| a connection to an unknown device or interface, or a second connection on one wired interface | quarantined (stale) |
| two routers with overlapping subnets | the lower assignment sequence keeps its subnet; the other group gets a new automatic subnet, logged |
| two devices with the same static address in one subnet | the lower assignment sequence keeps it; the other goes to `CONFLICT` |
| an invalid address or subnet | the device falls back to `AUTOMATIC`, the original value is quarantined |
| missing data for a device that M5 registers | default configuration (automatic address, router subnet allocated), logged as a repair |
| a corrupt file | M1 machinery: preserve it, use the last-known-good copy (M5) |

After a restart every device is offline until M5 reports it. Reservations and static addresses
mean devices come back with the same IP.

---

## 10. Performance and determinism (measured and reviewed in M4.6)

**Cost model (as implemented):**
- A configuration change re-searches only the networks it touches, then re-checks those networks'
  addresses and, if routers were regrouped, rebuilds the affected routing domains. One change
  therefore costs O(size of the affected network) and, for router changes, O(size of the routing
  domain). It never scales with the whole world, but a single change inside one very large network
  is not O(1): ≈ 1.4–1.6 ms in a 10 000-device LAN, ≈ 0.8 ms for a router in a 1 000-router domain
  (TESTING.md §7.4).
- Lifecycle changes of one tick are applied in one batch (§9.0.3): one rebuild per tick, however
  many devices loaded or unloaded.
- Routes: a cache hit is ≈ 0.1 µs. A miss is one breadth-first search of the routing domain,
  allocation-free since M4.6 apart from its result: ≤ 1 µs at 10 routers, ≈ 3–5 µs at 100,
  ≈ 35–60 µs at 1 000 routers. The cache holds `routeCacheEntries` (16 384) (source subnet,
  destination subnet) pairs.
- Delivery: ≈ 0.1 µs per message inside a LAN, plus the access rules (≈ 1–4 µs with 64-rule lists
  on hosts and routers), plus a route lookup across routers. A tick never delivers more than
  `deliveriesPerTick`.
- An idle `NETWORK` phase (nothing queued, nothing changed) costs ≈ 0.02 µs.

**Known limits:**
- **Uniform random traffic over many routers misses the route cache.** With 1 000 subnets there
  are a million subnet pairs, against a 16 384-entry cache. The design workload of §12 (45 random
  sends per tick over 1 000 routers, plus churn) costs ≈ 1.7–1.9 ms per tick (p95 ≈ 2.3 ms):
  about 4 % of a 50 ms server tick, but above the proposed 1 ms target. At 100 routers it is
  ≈ 18 µs. Traffic to a
  limited set of destinations (servers, controllers) stays in the cache. Going lower needs a
  different route-cache structure (for example per-destination distance tables). That would be a
  design change for a later milestone, not a fix.
- **Building a large network one change at a time is quadratic.** For example, a 10 000-device LAN
  built device by device takes ≈ 7 s in total, and a 2 000-client wireless network or a 1 000-router
  grid likewise (≈ 0.9 s), because each step rebuilds the whole network or domain. In game, players build at
  player speed, and world loads go through the lifecycle batch (a 10 000-device LAN loads in
  ≈ 40 ms).
- Memory: ≈ 0.8 KB per device in a LAN, ≈ 1.1 KB in a router campus (retained heap, approximate).

**Deterministic:** messages in submission order; BFS neighbours in sorted order; the lowest free
address and subnet; conflicts by assignment sequence; lifecycle batches independent of their
internal order. Hash maps are only iterated after sorting or in `verify()`. A test runs a full
scenario (build, churn, messages, restart) in a second JVM with `-XX:hashCode=2`, where every
identity hash code is the same, and gets the same SHA-256 digest of everything observable.

**Bounded:** message size, outbox per source, global queue, deliveries per tick, expiry, route-cache
entries, hop limit, rules, handlers, policies, interfaces, clients per access point, devices per
engine (2^20), faults per report (64). Counters, sequence numbers, message ids and ticks are `long`.
Since M4.6 the rebuild and search visit marks are `long` too.

### 10.1 Architecture review (M4.6)

| Area | Finding | Action |
|---|---|---|
| Membership rebuilds | One change costs O(affected network), by design. When many devices of one large network loaded together, the lifecycle applied them one at a time, one full rebuild per device: 100 hosts in a 10 000-device LAN took ≈ 136 ms in one tick | **Fixed:** `NetworkLifecycle.apply` runs in `NetworkEngine.batch` (package-private), which settles once (≈ 1.4 ms). Tests count rebuilds and check that the result does not depend on the order inside the batch |
| Route search | A cache miss allocated identity maps over every network it visited (≈ 150 KB per miss at 1 000 routers, 6.6 MB per tick in the design workload) and took ≈ 175 µs | **Fixed:** visit marks on the objects, a group array per router and a reused queue. Same routes (reference tests). A miss now takes ≈ 36 µs and allocates ≈ 0.7 KB, its result. The design workload went from 6.9 ms to ≈ 1.8 ms per tick, and from 6.6 MB to 0.11 MB allocated per tick. A test bounds the bytes per search |
| Rebuild marks | `epoch` and `domainMark` were `int`, compared for equality. After 2³² rebuilds (≈ 25 days at 2 000 rebuilds/s), a node last visited exactly 2³² rebuilds earlier looked already visited and was left out of its network | **Fixed:** `long`. The regression test makes the marks collide in `int` arithmetic; with `int` marks it fails |
| Iteration order | No result depends on hash or identity-hash order | No change; cross-JVM digest test |
| Bounded collections | route cache (LRU), queue and outboxes, faults, event marks (proportional to changes; published state removed with its device, link or group), lifecycle inputs (cleared every tick) | No change; limits re-tested at 10 000 devices |
| Stale cache entries | Routes carry their domain's version. A stale entry is never used and the LRU bound evicts it | No change |
| Identifiers | ids, sequences, versions and ticks are `long`; `MAX_DEVICES` 2²⁰; 69 886 automatic subnets, then `SUBNETS_EXHAUSTED` | No change |
| Limits at the boundary | device limit, access-point clients (256), queue, outbox, delivery budget, expiry, hop limit and route cache, checked exactly at scale | No change |
| Persistence | The quarantine is unbounded by design (M1: never discard), but repairs do not recur: load, save, load adds nothing (tested). Network entries of devices that M1 deleted while no server was running stay, offline, because a later host repair may bring the same id back | No change; listed as a limitation |
| Public API | Nothing found that needs a change | No API change in M4.6 (API 0.2) |

## 11. Public API (`dev.nextech.api.network`, API version 0.4)

| Type | Purpose |
|---|---|
| `Ipv4Address`, `Ipv4Subnet`, `InterfaceRef(DeviceId, int index)` | values |
| `NetworkRole` {ENDPOINT, BRIDGE, ROUTER}; `InterfaceKind` {WIRED, WIRELESS_CLIENT, WIRELESS_AP}; `InterfaceSpec(kind, lanGroup)` | device description |
| `NetworkDevice` (capability `nextech:network_device`, **implemented in M5.1**, API 0.3) | returns the role and interfaces (§17.7.1). **This is how any mod's device becomes network-capable** (no class checks, ARCHITECTURE.md §1.3). The design's optional default `MessageHandler` is not part of it: handlers come from `MessageReceiver` (M5.2) |
| `MessageReceiver` (capability `nextech:message_receiver`, **M5.2**, API 0.4) | the device's handlers by channel (≤ 64). NexTech installs them when the device is admitted and online and removes them on every offline or rebind path; there is no manual registration (§17.8) |
| `NetworkSender` (capability `nextech:network_sender`, **M5.2**, API 0.4) and `NetworkEndpoint` | the device sends through an endpoint NexTech gives it in `attached(endpoint)`, bound to its own `DeviceId`: a caller cannot choose or spoof the source (§17.8) |
| `NetworkService` (from `NexTechServices.network()`, empty without a server; **M5.2**, API 0.4) | **read-only in M5.2:** `device`, `isOnline`, `networkOf`, `route` (to a device or an address), `messageLimits`. Server thread only; a service kept past its server's stop throws. Sending is only through a device's own `NetworkEndpoint`; `listen` is replaced by `MessageReceiver`. *Not in M5.2:* the design's name/address lookups and configuration requests (later sub-milestones, with permissions, §17.3 S3) |
| `Message`, `MessagePayload`, `MessageHandler`, `SendReceipt`, `SendResult`, `DeliveryResult`, `DeliveryOutcome`, `DeliveryCallback`, `MessageFault`, `MessageTickReport`, `MessageLimits` | messaging (implemented in M4.4) |
| `NetworkDeviceInfo`, `NetworkInfo`, `RouteInfo` (with `RouteHop`, `RouteStatus`) | read-only inspection (`RouteInfo` implemented in M4.3) |
| `NetworkEvent` (sealed): `DeviceRegistered`, `AvailabilityChanged`, `LanGroupChanged`, `ConnectionChanged` (with `ConnectionState`), `MembershipChanged`, `AddressChanged`, `RoutesChanged`, `DeviceUnregistered` | observation through the existing `EventBus`, posted in the network phase (implemented in M4.5, §9.0.4; the design's `DeviceOnlineChanged`, `AssociationChanged` and `AddressConflict` became `AvailabilityChanged`, wireless `ConnectionChanged` and an `AddressChanged` to `CONFLICT`). Not one event per message |
| `AccessPolicy`, `MessageView`, `AccessList`, `AccessRule`, `AccessSelector`, `AccessAction` | access rules and the global access-policy SPI (implemented in M4.4 on the engine; `NexTechRegistrar.accessPolicy(id, policy)` implemented in M4.5 and installed into the server's engine at start) |
| `WirelessCoverage` | range callback, implemented by M5 (§5.2) |
| `NetworkLimits` | constants and limits |

- The API names no machine types (no "computer", "camera", "router" classes). Routers are just
  devices with the `ROUTER` role.
- Internal classes (segments, router graph, cache, queue) stay in `nextech-core` and are not exposed.
- **Versioning:** additions only: 0.2 (M4.1 value types), 0.3 (M5.1 `NetworkDevice`), **0.4** (M5.2 `MessageReceiver`, `NetworkSender`, `NetworkEndpoint`, `NetworkService`, `NexTechServices.network()`; DEVICE_API.md §7). While
  MAJOR is 0, breaking changes are possible but are listed in the changelog. The network API is
  marked provisional until M5 has used it in the world. Persisted ids (channels, policy ids) are
  permanent.
- **Player permissions:** M5. In M4 the API itself performs no caller authorization. M5 adds no
  security engine: configuration requires operator level 2 or the device's recorded owner, fail-closed
  (§17.2 M5-Q7, §17.3 S3).

---

## 12. Testing (implemented; M4.6 completed it)

Pure-Java JUnit tests in `nextech-core` (no Minecraft), Minecraft-type tests and GameTests in
`nextech-mod`. Expectations are worked out by hand, and critical parts are checked against
independent references: `ReferenceRoutes` (routes by a different algorithm), a message model
(delivery, ordering, results), an event model (state rebuilt from events only) and set-based address
checks. The suites, counts and mutation checks are listed in TESTING.md §2. M4.6 added
`NetworkScaleTest`, which covers:
- the reference checks at benchmark scale: 1 000 routers and 10 000 devices, with router failures
  and recovery;
- 20 000 messages delivered once and in order;
- unique addresses through 12 unload/reload cycles of a 10 000-device LAN;
- restarts in shuffled load orders;
- limits at their boundary;
- events at scale;
- the cross-JVM determinism digest.

**Benchmarks** (not part of `build`):
- `./gradlew :nextech-core:networkBenchmark` (add `-Pquick` for 100 and 1 000 only, or `-Psteady`
  for the design workload only): builds, topology, addressing, routing, messaging and persistence
  workloads at 100, 1 000 and 10 000 devices.
- `./gradlew :nextech-mod:networkSaveBenchmark`: encoding, compression and loading of
  `nextech_network.dat`.

Method, hardware and results: TESTING.md §7.4.

The design workload, as specified: on the campus topology (routers in a grid, 9 hosts each),
- 10 % of the hosts send one message every 20 ticks to random hosts, half by id and half by
  address;
- every 20 ticks a router uplink is toggled;
- every 100 ticks 1 % of the devices go offline or come back.

Proposed targets and results:
- **a full 10 000-delivery tick under 10 ms:** met (≈ 1.2 ms);
- **steady traffic at 10 000 devices under 1 ms per tick:** met at 100 and 1 000 devices, not at
  10 000 (≈ 1.7–1.9 ms per tick with uniform random traffic over 1 000 routers; §10).

## 13. Implementation phases (each one stops for approval)

| Phase | Content | Done when |
|---|---|---|
| **M4.1** Identities and IP addressing **(DONE 2026-12-09)** | api value types and enums; `Ipv4` maths and validation; engine device table (register / unregister / duplicate); address manager (automatic + static, sticky, reservations), subnet allocator, duplicate prevention | identity + IP rows of §12 green; clean build |
| **M4.2** Connections **(DONE 2026-12-09)** | interfaces, wired connections, wireless networks + association + `WirelessCoverage`; networks (segments) with merge/split; bridges; endpoint active interface | connection rows green |
| **M4.3** Routers and global reach **(DONE 2026-12-09)** | router groups (`SUBNET`/`TRANSIT`), router graph, BFS routes, hop limit, route cache with domain versions | router + global rows green; brute-force route cross-check |
| **M4.4** Message delivery **(DONE 2026-12-09)** | `Message`, send checks, queue, per-tick delivery, results, handlers, callbacks, expiry; access rules + `AccessPolicy` | message + access rows green |
| **M4.5** Persistence and lifecycle **(DONE 2026-12-09)** | online/offline, re-association, reservations; `NetworkSnapshot`, restore, validator, recovery rules; events; the world-save file | persistence + lifecycle rows green |
| **M4.6** Tests, benchmarks, docs **(DONE 2026-12-09)** | remaining tests, determinism digest, `networkBenchmark` results in TESTING.md, acceptance report (`ApiVersion` became 0.2 in M4.1, with the first additions) | all of §12 green; benchmark recorded |

M4 is closed. The M5 sub-milestones and their gates are in §17.5.

---

## 14. Tick integration (implemented in M4.5 by `NetworkWorld`)

```
LIFECYCLE → TOPOLOGY → POWER → NETWORK → AUTOMATION → SYNC     (ARCHITECTURE.md §11)
                                  │
                                  ├─ 1. NetworkLifecycle.applyRemovals: Removed → unregister            (M5.1)
                                  ├─ 2. NetworkAdmission.run: queue, then re-check sweep, ≤ budget      (M5.1)
                                  ├─ 3. NetworkLifecycle.apply: online = admitted ∧ live; offline → unlistenAll; coverageChanged
                                  ├─ 4. NetworkEngine.tick(): deliver queued messages (≤ deliveriesPerTick, in order)
                                  ├─ 5. publishEvents: post the collected NetworkEvents on the NexTech bus
                                  └─ (before each save, not each tick) mark nextech_network.dat dirty if its content changed
```
Removals run before admission so that a host claiming a deleted device's id in the same tick
(M1 `REPAIRED`) starts from defaults instead of inheriting the deleted configuration. Admission runs
before availability so that no device is online before it is admitted. Steps 1–3 each run in one
engine batch; events are diffs against what was last published, so nothing between them is ever
posted.
Configuration calls and `send` can happen at any time on the server thread. Membership and
addresses are settled before each configuration call returns (M4.2), so there is no separate split
or re-association step. Delivery happens only in step 2, and events are posted only in step 3.

---

## 15. What was dropped from the earlier designs (and why)

The following are **not part of M4** (specification §14). Some may return if gameplay needs them:
- MAC addresses and MAC learning, spanning tree, ARP;
- DHCP and DNS protocols, the name service, service discovery;
- TCP/UDP-like transports, reliable streams, retransmission;
- per-link bandwidth, latency, queues and congestion; packet rounds; fragmentation;
- wireless airtime, link quality, channels, interference;
- firewall chains and rule compilation;
- routing tables, static routes, dynamic routing.

The earlier step-counted budgets became one simple budget (deliveries per tick).

**Kept from the earlier designs:**
- identity by `DeviceId` and a global store keyed by it (not per dimension);
- the never-query-the-world rule, and availability from the M1 lifecycle (like `EnergyWorld`);
- canonical ordering and determinism tests;
- bounded everything;
- the separation from Minecraft networking.

---

## 16. Decisions (approved 2026-12-09)

**Outcome:**
- Q-1 to Q-8 are approved as recommended.
- **Q-9 is approved with a clarification:** connections survive chunk unloads, and devices keep
  their network configuration. When the relevant chunks load again, M5 **reconciles** the saved
  physical cable connections against the actual world state: a saved connection whose cable is
  really gone is removed, and a cable present in the world but missing from the store is added.
  Nothing is force-loaded, and reconciliation only looks at chunks that are already loaded.
  M5 makes this precise with three-state reconciliation (§17.3 S1, M5-Q3/Q4): only a positively
  observed empty port removes a saved connection; unknown or unloaded observations keep it.
- Q-10 is done: Git history was created with the M3 baseline commit, followed by this design.

**Further clarifications:**
- Automatic addresses come only from routers. Networks without an address-assigning router need
  manual addresses (§3.4, §4.2).
- Access control stays minimal: basic allow/deny (§8), no firewall or security framework in M4.
- The limits on routing complexity, message size, queues and processing (§6, §7, §10) stay as
  designed.

The table below is the decision record as proposed.

| # | Question | Recommendation | Alternative |
|---|---|---|---|
| Q-1 | Router subnets unique world-wide or per routing domain? | **World-wide** (automatic allocator + overlap rejection), so connecting networks later never clashes | unique per connected domain; clashes on merge need conflict handling and confuse players |
| Q-2 | Route choice | **Fewest routers** by BFS, ties by `DeviceId`; no configurable routes in M4 | static routes / metrics (more to configure and debug) |
| Q-3 | Send semantics | **Checks immediately + queued delivery in the network phase**, final result by callback. Bounded, ordered, no re-entrancy | synchronous delivery inside `send` (handlers could recurse without bound) |
| Q-4 | Address reservations of offline devices | **Kept** while registered (stable IPs across chunk unloads and restarts) | released when offline (pools stay emptier, IPs change) |
| Q-5 | Messaging without an address | **Not allowed**: both ends need an `ASSIGNED` address, even in an unmanaged network | allow id-only delivery inside one network |
| Q-6 | Router subnet sizes | **/16 to /30**, default /24 | allow /8 |
| Q-7 | Result names | the specification's list plus `ACCEPTED`, `SOURCE_NOT_FOUND`, `SOURCE_NO_ADDRESS`, `QUEUE_FULL`, `NO_HANDLER`, `HANDLER_FAILED`, `EXPIRED` | only the specification's list (some failures would be indistinguishable) |
| Q-8 | Package name | `dev.nextech.core.network` / `dev.nextech.api.network` | keep the older `netsim` name |
| Q-9 | Persisted connections vs M5 cables | connections are **engine configuration** (persisted, survive unloaded chunks). M5 cable blocks create and remove them. A cable path through an unloaded chunk is not re-checked | rebuild links from loaded cable blocks (as energy does). This breaks the "works without loaded chunks" requirement |
| Q-10 | Version control | initialise Git and commit the M3 baseline before M4.1 (there is still no repository) | continue without |

---

## 17. M5 — Network in the world (plan APPROVED 2026-12-09; M5.1 and M5.2 accepted; M5.3–M5.5 built in deadline mode 2026-12-10, §17.10)

M5 connects the closed M4 engine to the game: blocks, cables, wireless coverage, commands and
permissions. **The plan and the answers to M5-Q1 to M5-Q14 are approved.** M5.1 (§17.7) is
accepted. M5.2 (§17.8, design revision 6.1) is accepted. M5.3.1, the cable core (§17.9), is
implemented and awaits review; nothing of M5.3.2 or later is implemented. Each
sub-milestone (§17.5) is implemented only after its own explicit approval, and each one ends with a
stop for review, its own tests and its own commit.

### 17.1 Status and gating
- **M4 is closed.** M5 builds on it and does not redesign it (§17.6).
- **M5 is approved as a plan only.** Approval of the plan does not authorize implementation of any
  sub-milestone. M5.1 starts only when it is approved on its own, and so does every later step.
- Every sub-milestone ends with `./gradlew --offline clean build`, its tests (unit, GameTest and,
  where the world is involved, the dedicated-server script), updated docs and a stop for approval.
  Compiling is not enough to close one.

### 17.2 Approved decisions (M5-Q1 to M5-Q14)

| # | Topic | Decision |
|---|---|---|
| M5-Q1 | Cable identity | Network cables are **plain blocks**, not device records. They have no `DeviceId`, no M1 registry entry and no network-store entry. Only the devices at their ends are network devices; a traced cable becomes an M4 `connect` between two interfaces |
| M5-Q2 | Branching | A cable run is a simple path between two device ports. **Cable branches are invalid**; **switches** provide branching |
| M5-Q3 | Tracing and chunks | Cable tracing uses **non-loading** chunk lookups. An unloaded or otherwise unavailable position is **unknown**, which is distinct from **empty** (loaded, and positively without cable) |
| M5-Q4 | Empty live port | A **positively observed empty** live port removes its saved connection, **even if the far end is unloaded**. An unknown observation never removes anything (§17.3 S1) |
| M5-Q5 | Interface reconfiguration | When a device's declared interfaces change, compatible configuration (addresses, connections, LAN-group settings) is **preserved**, matched by stable interface attributes: index, kind and LAN group. Incompatible configuration is quarantined or reported (§17.3 S2) |
| M5-Q6 | Message handlers | Runtime message handlers are **removed when a device goes offline** and **reinstalled when it becomes active** again. Handlers are never persisted (as in M4, §9.0.1) |
| M5-Q7 | Security | Configuration is allowed for **operator level 2** or the device's **recorded owner**. **No full security engine in M5** (no `core.security` module, no `SecurityService`, no pairing) |
| M5-Q8 | User interface | **Commands and inspection** are sufficient. GUIs are deferred (M6 or later) |
| M5-Q9 | Routers | A router block has **six faces, each an independent LAN group**. Subnet and transit (`SUBNET`/`TRANSIT`) configuration is done with **commands** |
| M5-Q10 | Energy | **No FE integration** for networking devices in M5. They need no power |
| M5-Q11 | Orphan records | Network records of devices that no longer exist in the world are **retained and reported**. Purging them requires an **explicit, authorized** action (§17.3 S3) |
| M5-Q12 | Wireless range | Default **64 blocks**, **spherical**, **same dimension only**. Configurable from **8 to 256** blocks, stored in the access point's **M1 device state** (not in `nextech_network.dat`) |
| M5-Q13 | Dimensions | **No cross-dimensional cable or wireless links.** Routed reach between dimensions through router chains (M4, §6.4) is unchanged |
| M5-Q14 | Cable length | The **maximum cable run is 256 blocks**, enforced during traversal (§17.3 S5) |

### 17.3 Mandatory implementation safeguards

These are binding on every M5 sub-milestone. A sub-milestone that touches the area cannot be
accepted without tests for the safeguards that apply to it.

- **S1 — Three-state cable reconciliation.** Every observation of a port or cable run is one of
  **connected**, **positively empty** or **unknown**. Only a positively empty observation may remove
  a saved connection. Unknown, unloaded or incomplete observations (including a trace that ran out
  of budget or reached an unloaded chunk) **preserve** the saved configuration.
- **S2 — Preserve compatible configuration.** Interface reconfiguration keeps compatible addresses
  and connections (matched by index, kind and LAN group, M5-Q5). Incompatible configuration is
  **quarantined or reported, never silently discarded** (consistent with the M4 recovery rules,
  §9.3).
- **S3 — Fail-closed permissions.** An unowned device is **not** configurable by everyone: it needs
  operator authority. Configuration requires operator level 2 unless the requester is the recorded
  owner. This applies to every mutating and destructive command, including **orphan purges**.
- **S4 — Handler lifecycle cleanup.** Runtime handlers are removed on **every** offline path,
  including chunk unload, chunks that become inaccessible without unloading, block removal, orphaning,
  unregistering, server stop, and exceptional or failed lifecycle transitions. Handlers and services
  keep **no stale block-entity or device references**.
- **S5 — Bounded tracing.** Cable tracing is **bounded per tick**, **resumable** across ticks,
  **non-loading**, and enforces the **256-block maximum during traversal** (it stops at the limit
  instead of tracing further and checking afterwards). Results are deterministic, independent of
  the order in which chunks load.
- **S6 — Keep M4 stable.** M4 extensions that M5 needs (for example a `reconfigure` operation or an
  `unlistenAll` handler cleanup; both added in M5.1, §17.7.5) must be **additive**, **separately tested** and
  **documented** in this file and as `ApiVersion` additions (DEVICE_API.md §7). No routing redesign,
  no change to M4 semantics, and no unrelated refactoring.

### 17.4 Exclusions (not in M5)
- GUIs or screens for network configuration (M5-Q8; commands and inspection only).
- A security engine: `core.security`, `SecurityService`, pairing, roles or group permissions (M5-Q7).
- FE power use by networking devices (M5-Q10).
- Cables as device records, cable branches, and cable runs longer than 256 blocks (M5-Q1, Q2, Q14).
- Cross-dimensional cable or wireless links (M5-Q13).
- Automatic purging of orphan network records (M5-Q11).
- Force-loading chunks for any reason, including tracing and reconciliation.
- Redesigning M4: routing, addressing, message semantics or the save format, beyond additive,
  separately approved extensions (S6).
- Everything §1 and §15 already list as out of scope (protocol stacks, MAC, DHCP/DNS, wireless
  physics, firewalls, dynamic routing).

### 17.5 Sub-milestones (each needs separate implementation approval)

| Step | Content | Depends on |
|---|---|---|
| **M5.1** Network capability and device registration | the `NetworkDevice` capability on content; registering network devices with the engine through `NetworkWorld`; ownership recorded for S3; interface reconfiguration that preserves compatible configuration (M5-Q5, S2) | M4 (closed) |
| **M5.2** `NetworkService`, handlers and registrar integration | `NexTechServices.network()`; runtime handlers installed when active (M5-Q6); registrar integration for addons. *Handler removal on every offline path (S4) and `unlistenAll` were moved into M5.1 (decision D4)* | M5.1 |
| **M5.3** Plain cable blocks and wired reconciliation | plain cable blocks (M5-Q1); no branches (M5-Q2); bounded, resumable, non-loading tracing up to 256 blocks (M5-Q3, Q14, S5); three-state reconciliation (M5-Q4, S1) | M5.1, M5.2 |
| **M5.4** Wireless access and coverage | `WirelessCoverage` implementation: spherical, same dimension, 64 blocks default, 8–256 in M1 device state (M5-Q12, Q13) | M5.1, M5.2 |
| **M5.5** Router, switch and terminal blocks | router with six independent LAN-group faces (M5-Q9); switch as the branching device (M5-Q2); terminal endpoint; no FE (M5-Q10) | M5.3 (M5.4 for wireless-capable variants) |
| **M5.6** Commands, permissions and diagnostics | `/nextech net` inspection and configuration, router subnet and transit commands (M5-Q9); operator level 2 or owner, fail-closed (M5-Q7, S3); orphan reporting and authorized purge (M5-Q11) | M5.5 |
| **M5.7** Persistence reconciliation and restart behaviour | world reconciliation of saved configuration across chunk loads and restarts; orphans retained; no configuration lost on unknown observations (S1, S2) | M5.3–M5.6 |
| **M5.8** Multiplayer, real delivery, performance and acceptance | real message delivery between in-world devices, dedicated-server and multiplayer checks, tracing and coverage cost measured against the per-tick budget, acceptance report | M5.1–M5.7 |

The dependency column was reconstructed on 2026-12-09 from the approved sub-milestone list and
decisions; any correction by the owner takes precedence.

### 17.6 M4 stays stable
M4 is closed. M5 uses the M4 engine through its existing API (§11) and `NetworkWorld`. Any M4
change M5 needs is an additive extension under S6, approved and tested on its own, recorded here
and as `ApiVersion` additions (DEVICE_API.md §7). The M4 test suite, `networkBenchmark` and the
M0–M3 tests must keep passing in every M5 sub-milestone.

### 17.7 M5.1 — Network capability and admission (implemented and accepted 2026-12-09)

Approved decisions for M5.1: **D1** online needs a live M1 host *and* a valid, admitted
`NETWORK_DEVICE` capability; **D2** the diagnostic device is one wired endpoint; **D3** fully
transactional reconfiguration; **D4** handler cleanup and `unlistenAll` belong to M5.1; **D5**
admission budget 256 per tick, configurable 1–4096 with a hard bound; **D6** a test-only router;
**D7** schema 2 with a migration from schema 1; **D8** at most 64 quarantined settings per device
and 4 096 in all, never evicted. M1 is unchanged; ownership for S3 is M1's existing recorded owner
(nothing new is stored in M5.1).

#### 17.7.1 Admission (`NetworkAdmission`, nextech-core)
A device takes part in the network only through its live host's `nextech:network_device`
capability (`NetworkDevice`: `role()`, `interfaces()`; position in the list is the permanent
interface index; the declaration holds no network configuration). `NetworkWorld` queues a device
whenever its host is bound or unbound (live-host listener, `Registered`, `Activated`); queueing
revokes the device's admission, so a new binding is always checked again. `Removed` forgets it.
A declaration can also change or start failing **without** a new binding, so admitted devices are
re-checked continuously by a bounded sweep (below).

For each queued id, in the `NETWORK` phase:

| Situation | Outcome | Engine |
|---|---|---|
| host not live | `NOT_LIVE` | nothing |
| live, no capability, not registered | `NO_CAPABILITY` (not a network device) | nothing |
| live, no capability, registered | `NETWORK_ORPHAN`: reported, kept offline (M5-Q11) | record unchanged |
| a lookup or the declaration throws or returns null | `LOOKUP_FAILED`: reported, not admitted | record unchanged |
| not registered, valid declaration | `REGISTERED`, admitted | `register` |
| not registered, invalid declaration or engine limit | `INVALID_DECLARATION` / `REFUSED` | nothing |
| registered, same declaration | `ADMITTED` | handlers removed (new binding) |
| registered, invalid declaration | `INVALID_DECLARATION`, not admitted | record unchanged |
| registered, different declaration | quarantine room reserved, then `commitReconfigure`: `RECONFIGURED` (reservation committed), `QUARANTINE_FULL` or `RECONFIGURE_FAILED` (reservation cancelled), not admitted on failure | §17.7.2 |

Every failure **fails closed**: the device stays offline and its stored configuration is unchanged.
No device is online before it is admitted, because availability is applied after admission in the
same tick (§14). A previously admitted device loses its admission as soon as its host is bound or
unbound, or the sweep finds its capability missing, failing, invalid or impossible to apply, and goes
offline in that tick's availability step.

**Queue.** Two sorted sets (the round in progress and the next round): an id is held at most once,
never dropped, processed in `DeviceId` order within a round; ids arriving during a round wait for
the next one, so low ids cannot starve others.

**Re-check sweep.** Every device whose live host exposed the capability is *watched* (until it is
forgotten, or its host shows no capability and it has no network record). Each tick the sweep
re-checks up to 16 watched devices in `DeviceId` order, continuing where it stopped, skipping ids
that are queued or were processed this tick. An unchanged device keeps its admission and its
handlers and publishes nothing; a changed declaration is reconfigured as if rebound; a failure
revokes the admission; a device that passes again is admitted again without a rebind. Only a change
of admission (or a registration or reconfiguration) is reported. With *n* watched devices each is
re-checked at least every ⌈*n* / 16⌉ ticks while the queue leaves the sweep its reserve.

**Budget (hard bound).** Two limits cover the queue and the sweep **together**: at most `budget`
checks that read a declaration (registering, comparing or reconfiguring), and at most `8 × budget`
checks of any kind, cheap ones (not live, no capability, failed lookups) included: 32 768 at the
maximum. The sweep has a reserve of `min(16, budget / 8)` units (none below a budget of 8) and looks
at no more than 128 ids per tick, skipped ones included. The budget is
`network.admissionBudgetPerTick` (default 256), clamped to [1, 4096] where it is used, whatever the
config file says. What is left of the queue carries over in order.

#### 17.7.2 Reconfiguration (`planReconfigure` / `commitReconfigure`, M5-Q5, S2)
`planReconfigure(id, role, interfaces)` changes nothing and lists what would be set aside.
Interface *i* of the new declaration keeps stored interface *i* (enabled flag, cable, wireless
network, associations) when both have the **same kind and LAN group**. The device keeps its
`DeviceId`, enabled flag and access list. It keeps its address configuration unless the role changes
to or from `ROUTER` (`ENDPOINT` ↔ `BRIDGE` keeps it); a router keeps the LAN groups it still declares
(group 0 always), with their mode and subnet. Everything else that is not a default is listed, in
this order: `ADDRESSING` (non-router becoming a router with non-default addressing), `LAN_GROUP`
(dropped groups with a subnet or a non-default mode), `INTERFACE` (dropped interfaces that were
disabled or held a wireless network), `WIRED`, `ASSOCIATION` (as a client, or a client of a dropped
access point).

`commitReconfigure(plan[, onApplied])` plans again and refuses (`STALE_PLAN`) if anything differs,
so what is quarantined is exactly what is removed. It then changes the device in place (same
identity; kept interfaces keep their objects), removes the device's message handlers, runs
`onApplied` and settles. Every individual change is journaled before it is made; on **any**
`Throwable` (a `RuntimeException`, a checked exception or an `Error`) everything is undone in
reverse: links, handlers, groups, subnets, claims and reservations, addressing, role, interfaces,
the subnet allocator's search position and the engine's change counter. A `RuntimeException` then
gives `FAILED`; an `Error` is rethrown after the rollback. (If the rollback itself fails, that
failure propagates with the original attached; the engine is then not guaranteed consistent.)

**Atomic with the quarantine.** Admission reserves quarantine room **before** the engine changes
and stores the settings in `onApplied`, i.e. **inside** the engine transaction: if storing fails,
the engine change is rolled back; if the engine change fails, nothing is stored. Storing is itself
all-or-nothing (a failure partway removes what it added; the game time is read when reserving). The
reservation is cancelled on every path that does not apply, including an `Error`. So a failed or
refused reconfiguration leaves engine state, configuration and the quarantine store unchanged.

**Events and the save file.** Events are diffs against the last published state, so neither the
attempt nor a rolled back state is ever posted. When admission fails, failing closed then takes the
device offline: what is published is exactly what taking that device offline publishes, nothing
more (tested against a control engine). `nextech_network.dat` is marked dirty only when its content
would change (below), so a failed reconfiguration does not cause a rewrite. A role change to or from `ROUTER` is posted as `DeviceUnregistered` for
the old role followed by `DeviceRegistered` for the new one (same `DeviceId`).

#### 17.7.3 Handler cleanup (S4, moved from M5.2 by D4)
`NetworkEngine.unlistenAll(id)` removes every handler of a device (access list and queued messages
untouched). It runs: for every registered device found not online in the availability step (chunk
unload, dormancy, orphaning, host unbound, a failed admission or re-check, or any exception while
checking liveness), on every admission of a rebound device (a new binding), on every successful
reconfiguration, on unregistering (M4), and for every device when the server stops
(`unlistenAllDevices`). It is idempotent and posts nothing. The sweep never removes the handlers of
an unchanged device. After a failed admission the device has no handlers, because it is offline;
the engine-level rollback restores handlers only for direct callers of `commitReconfigure` whose
device stays online. Installing handlers is M5.2 (§17.8).

#### 17.7.4 Quarantined settings (schema 2)
`quarantined_settings` entries: `seq`, `device`, `scope`, `index`, `cause` (`reconfigure`), `from`
and `to` (role and interfaces), `game_time`, `original` (in the same form as the rest of the file).
An entry equal to one already kept (same device, scope, index and original) is not stored again.
Limits: 64 per device, 4 096 in all, **counting reservations not yet committed**; when a
reconfiguration needs more room it is refused and nothing changes. Nothing is evicted. Nothing reads
the entries back in M5.1; they exist so that no player configuration is lost silently.

**When the file is written (M5.1).** The engine's change counter only says that something *may*
have changed (it also moves for runtime changes such as devices going online or offline). Before
every save (Fabric `BEFORE_SAVE`, which runs for autosaves, `save-all` and the save on server stop),
`NetworkWorld` compares the engine's configuration with what the file holds (what was last written
or restored) and marks the file dirty only if they differ. Stored settings mark it dirty at once.
The comparison keeps one snapshot of the configuration in memory and costs one snapshot per save
(≈ 0.2 ms at 1 000 devices, §12 / TESTING.md §7.4).

#### 17.7.5 M4 additions (additive, S6)
`NetworkEngine.planReconfigure`, `commitReconfigure` (with and without `onApplied`), `unlistenAll`,
`unlistenAllDevices`, `handlerCount`;
`ReconfigurePlan`, `ReconfigureResult`, `QuarantinedSetting` (core);
`NetworkLifecycle.applyRemovals` and `apply(live, offline)` (the old `apply(live)` delegates to it);
`NetworkAdmission`. No existing method changed behavior. M4 routing, addressing, messaging and the
existing save fields are untouched.

#### 17.7.6 Content
- `nextech:diagnostic_device` declares `NETWORK_DEVICE`: `ENDPOINT` with one wired interface (D2).
  Its diagnostics add a read-only `network:` line (online/offline, address state and address) so the
  dedicated-server script can observe admission.
- `nextech-gametest:test_router` (GameTest mod only, D6): a `ROUTER` with one wired interface whose
  declaration a test can change. NexTech itself ships no router before M5.5.

#### 17.7.7 Known limitation: orphan reclamation (existing M1 identity behaviour)
M1 decides identities (`DeviceRegistry.reconcileHost`); M5.1 does not change it. When a device's
original host is still known (ACTIVE or DORMANT), a copy elsewhere is `DUPLICATE_REASSIGNED` and gets
a new id, so it starts with default network configuration. But when the record is **ORPHANED**, any
host elsewhere that claims the id **reclaims** it (`RECLAIMED_ORPHAN`): M1's host report carries no
provenance, so it cannot tell a legitimately moved block from a copy. The network configuration
follows the identity in that case. **It is therefore not true that every copied block claiming an
orphaned id receives a new identity.** What does hold: at most one host has an id at any time, and
an original host that returns later is `DUPLICATE_REASSIGNED` and gets a new id with defaults
(tested in `NetworkAdmissionTest`).

### 17.8 M5.2 — Message receivers, sender endpoints and `NetworkService` (implemented 2026-12-10, accepted)

Implements the approved design revision 6.1. API 0.4 (additions only): `MessageReceiver`
(`nextech:message_receiver`), `NetworkSender` (`nextech:network_sender`), `NetworkEndpoint`, the
read-only `NetworkService` and `NexTechServices.network()`. The M4 engine, dispatcher and lifecycle are
unchanged; M5.1 admission is unchanged except an additive listener (§17.8.2). Nothing new is saved.

#### 17.8.1 Binding identity (`HostBinding`, `BindingToken`)
- Every `DeviceHostBlockEntity.bind` creates a new `HostBinding` (`nextech-mod`, implements the core
  interface `BindingToken`); `unbind` clears it. It is read through a package-private **final**
  accessor by `DeviceManager.binding(id)` (present only for an ACTIVE record whose host is live).
- `capabilities()` stays public and overridable (D-R5-1 withdrawn). `DeviceDirectory.capability` and
  M5.1 admission still use it; **everything in M5.2** (identity checks, discovery, placement,
  validation, and reading the receiver and sender) uses the token, compared by identity. An override
  of `capabilities()` therefore cannot change what M5.2 installs (risk R12).
- An "absent" lookup can be trusted because a binding starts only as `live.put` → `bind` →
  `notifyLive` in `DeviceManager.reconcile` (risk R13; locked by `BindingTokenArchitectureTest`).

#### 17.8.2 Installation (`HandlerInstaller`, nextech-core)
- **Inputs** (server thread): `liveChanged` for every M1 live-host notification (revokes at once and
  queues sender discovery); `needsInstallation` from the new `NetworkAdmission.Listener` (fresh binding
  admitted, registered, reconfigured or re-admitted); `offline` from the availability step (replaces
  M5.1's `unlistenAll` call); `forget` on M1 `Removed`; `close` at server stop. Off-thread
  notifications are handed to the server thread and logged.
- **Order in the network phase:** admission → availability (offline cleanup) → **installation** →
  message delivery. The installer's failures are caught and logged; delivery continues.
- **One installation per device** = its handlers plus, with a sender, its endpoint, created together:
  handlers are snapshotted from `handlers()` once, registered in channel order, then `attached` is
  called with a **provisional** endpoint; the installation commits only if nothing changed during
  `attached` (no revocation, same token and sender, still online and admitted, sole claim). Any
  failure, exception or `Error` removes every handler first (never a partial device).
- **Pending order:** two rounds of `DeviceId`-ordered sets; a device waiting for sender discovery is
  deferred to the next round at cheap-check cost.
- **Validation:** > 64 handlers, a null map, key or value, a duplicate channel, or a router exposing a
  receiver or sender is `INVALID_DECLARATION` (retried on the next binding, reconfiguration or
  re-admission). A throwing `handlers()`, `listen` or `attached` is `INSTALL_FAILED`, retried after
  20, 40, … up to 1 200 ticks. Registrar: a `DeviceType` declaring a receiver or sender without
  `nextech:network_device` is refused at registration.
- **Revocation** is immediate on every path (notification, offline, reinstall, stale use, conflict,
  forget, close): the installation is dropped, its epoch advances and `unlistenAll` runs. Handlers and
  endpoints check liveness on use: a handler whose binding is no longer live is blocked (M4 records
  `HANDLER_FAILED`) and revoked as stale; this covers silent unbinds (token cleared without a
  notification).

#### 17.8.3 Endpoint states
| State | `isValid()` | `send` |
|---|---|---|
| provisional (during `attached`) | false | `SOURCE_UNAVAILABLE`; nothing queued, no revoke |
| committed and usable | true | passed to the M4 engine as this device |
| committed, suspended (gate closed, §17.8.4) | false | `SOURCE_UNAVAILABLE`, no revoke |
| committed, stale or conflicted | false | revoked, then `SOURCE_UNAVAILABLE` |
| revoked | false | `SOURCE_UNAVAILABLE` |
| server stopped | false | `IllegalStateException` |
| off the server thread | `IllegalStateException` | `IllegalStateException` |

#### 17.8.4 Shared senders (`SenderIndex`)
- A **sender object exposed by two live bindings** gives neither an endpoint (nor handlers) until one
  remains. Every live binding exposing a sender has a *claim*; claims of the same object (identity,
  never `equals`) share an *entry*. A conflict starting (1 → 2) revokes the committed holder in O(1).
- **Structure:** doubly linked buckets keyed by `identityHashCode`; one placement at a time per bucket
  (its FIFO head), and only it appends; a node is unlinked only when empty, never relinked, and keeps
  `next`, so a resumable placement cursor on an unlinked node still reaches every later linked node
  (unlinked nodes visited cost one unit and are skipped). No tombstones, no compaction.
- **Resolution items** `(seq, claim, entry)` are created when an entry goes 2 → 1, at most one per
  claim, FIFO by `seq`, 64 per tick; an item applies only if the claim object is still current, still
  in that entry, the entry linked and its only claimant; otherwise it is dropped with no effect.
  Failure records carry their claim, so stale work cannot clear another claim's failure.
- **Discovery** never drops a notification: every one queues the id; the flag `mayHaveBinding`
  (lookup present *or threw*) decides whether it holds the gate. A lookup that throws during
  processing re-queues the id with the flag (fail closed).
- **Gate:** open ⇔ no flagged discovery queued and no placement outstanding. While closed, committed
  endpoints are *suspended*, not revoked.
- **Validation:** 16 claims per tick, round-robin, removes claims whose binding is no longer the live
  one (silent unbinds). Stale checks compare tokens, so they never depend on garbage collection.

#### 17.8.5 Work per tick (install budget `B`, config `network.handlerInstallBudgetPerTick`, default 256, clamped 64–4096)
| Work | Unit | Limit per tick |
|---|---|---|
| discovery step (a failed lookup included) | 1 | 8B (at most one round swap per tick) |
| placement: node visit or placement retired | 1 | 8B |
| resolution item (valid or stale) | 1 | 64 |
| claim validation | 1 | 16 |
| cheap checks (pending entries, due retries) | 1 | 8B |
| handler registrations | 1 per handler, a device without handlers costs 1; a device is never split | B (≥ 64, so the first device always fits) |
| callback allocate / release / suppress | O(1) | per send or completion |

#### 17.8.6 Delivery callbacks (revision 6.1)
- `Installation` holds a fixed table `Object[maxOutbox]` (64) of callbacks and a stack of free slots.
- `GuardedCallback` (what M4 holds) has **exactly** the fields `Installation inst`, `int slot`,
  `long generation`, `boolean done`: never the table or the callback.
- **Send:** take a slot, store the callback, hand M4 the wrapper; a refused send releases the slot at
  once. **Completion:** a `done` wrapper returns; otherwise `done` is set, the table is read through
  the installation; if it is null (revoked, aborted, server stopped) the callback is suppressed;
  otherwise the slot is cleared and released (exactly once, before any user code), and the callback
  runs only if the installation is still committed, current and live — else it is suppressed and the
  installation revoked as stale. **Revoke, abort and close** set the table and free list to null in
  O(1), so the table and every callback become unreachable at once even while messages are queued.
- M4 still catches `Exception` from a called callback as a `CALLBACK` fault; an `Error` propagates
  (unchanged).

#### 17.8.7 Diagnostics
- Per device (`HandlerInstaller.status`, the diagnostic device's `handlers:` line): offline;
  awaiting installation (pending / sender discovery); installed, no handlers; installed, *n* handlers;
  installation failed (reason; retry); shared sender (*n* devices, retry when resolved); plus the
  endpoint state (usable / suspended).
- Changes worth reporting are logged once per change (first 64 per tick, the rest counted); a
  rate-limited summary reports devices without handlers. Cumulative counters: suppressed callbacks,
  blocked stale handlers, suspended sends, conflict revocations, lookup failures, installs, reentrant
  aborts, conflicts, stale claims removed, stale resolution items.

#### 17.8.8 Invariants (checked by `HandlerInstaller.verify` / `SenderIndex.verify` in tests)
I1 claim ↔ entry membership; I2 no linked entry without claimants; I3 one linked entry per sender
object; I4 coverage (bucket and chain shape); I5 placement counter; I6 at most one queued resolution
item per claim, markers consistent; **I7** for a live installation slots in use + free slots = 64, and
once revoked table and free list are null; I8 the gating counter equals the flagged queued ids.

#### 17.8.9 Measured (InstallerBenchmark, TESTING.md §7.5)
See TESTING.md §7.5 for the 1 000 and 10 000-device measurements (cold install at B = 64/256/4096,
steady state, 1 % churn, collisions, retained heap) and their limits.

#### 17.8.10 Known limitations
- The gate can stay closed for long under adversarial hash collisions or a binding lookup that keeps
  throwing (fail closed, R8/R14); endpoints are suspended meanwhile, never revoked.
- A backlog larger than 8B notifications in one tick briefly suspends endpoints (R9).
- A false conflict can last up to ⌈claims/16⌉ ticks after a silent unbind until validation finds it
  (R11).
- `NetworkService` is read-only; name/address lookups and configuration requests are later work.

### 17.9 M5.3.1 — Cable core: topology, tracing, reconciliation and the chunk log (implemented 2026-12-10, awaiting review)

M5.3 is split into three separately gated steps: **M5.3.1** core (this section, pure Java in
`dev.nextech.core.network.cable`), **M5.3.2** the cable block and chunk attachments, **M5.3.3**
integration (world view, triggers, config, commands). Nothing of M5.3.2 or M5.3.3 exists yet: no
block, item, attachment, rendering, overlay or command. M1, M4, M5.1 and M5.2 contracts and
`ApiVersion` are unchanged.

#### A. Scope and boundaries
- Cable cells are plain world infrastructure: a position and a 6-bit link mask. They have no
  `DeviceId`, M1 record or network-store entry.
- The algorithms read the world only through `CableView` (wrapping the mod's `CableWorld`) and the
  engine only through `MeteredLinks` (wrapping `CableLinkOps`). Both charge one work unit per
  call, so no work happens outside the counters. Only `EngineCableLinks` knows `NetworkEngine`,
  and it uses public methods only. No addon code runs during tracing. Nothing loads chunks.
  `CableArchitectureTest` checks all of this in the source.

#### B. Cells and effective links
- A link needs reciprocal bits: two cells with matching bits, or a cell bit pointing at a bound
  device host whose cached face table maps that face to a WIRED interface.
- Placement keeps every cell at two links or fewer. There are no branches; switches branch
  (M5-Q2).
- Known inconsistencies (correction 3):
  - a bit toward a clean cell that does not point back (one-sided);
  - a bit toward a known empty position (dangling);
  - a bit toward a known host face that is not a WIRED port.

  They are INVALID in traces and ABORT in placement walks. They are never an ordinary open end,
  and they are never repaired automatically.
- Unknown positions stay unknown: unloaded chunks, damaged positions, unbound hosts and pending
  face mappings.

#### C. Tracing and placement
- **C1 Work units.**
  - `R`: one position read. `E`: one host lookup. `M`: one face-table lookup. `G`: one engine read.
  - A trace costs `2L + 27` units for a connected run of `L` cells.
  - Caps: trace 560, probe 1 060, placement 1 084 (`CableLimits`).
  - Measured worst cases: trace 539 (543 with the reconciler's apply reads), probe 1 040,
    constructed worst placement 1 034. In random adversarial worlds: trace 525, probe 605,
    placement 523.
- **C2 Placement** (`CableEditor`, `CableWalk`).
  - A new cell links only to proven candidates:
    - a neighbouring cell with at most two links and at most one link other than toward the new
      position;
    - a free WIRED port of a bound device.
  - Each candidate's component is walked in full, at most 255 cells. The walk proves the end is
    open or a free port, and finds no unknown, obstruction, over-linked cell, one-sided or dangling
    bit, taken port, loop or run over 256 cells.
  - Joining two candidates also proves the two components disjoint. The second walk forbids the
    first walk's cells and has the remaining length, and the join is refused when both ends reach
    the same device.
  - With three or more candidates, only the last placed cell is linked. When a join fails, a
    single link is tried instead.
  - `addLink` follows the same rules. `removeLink` and `removeCell` are always allowed at known
    positions and clear only the known sides.
- **C3 Trace results** (`CableTracer`).
  - **CONNECTED** to a far WIRED port (registered, the far end's other faces free), **EMPTY** (no
    cable at the port's faces), **INVALID** with a reason, or **UNKNOWN** with a reason.
  - UNKNOWN wins unless a monotone proof was already found: an inconsistency met before any
    unknown is INVALID, and an unknown met first is UNKNOWN.
  - Two cables at one port (at either end) are INVALID.
  - Tracing never writes anything.

#### D. Three-state reconciliation (`CableReconciler`)
- **D2** Observations are stored per port. POSITION and HOST_PENDING unknowns are indexed by chunk
  and re-queued when that chunk becomes accessible.
- **D4 Actions.**
  - CONNECTED creates the M4 link, or keeps an unchanged link with its enabled flag.
  - Positively EMPTY or INVALID removes a saved link (decision 5: the near end's observation is
    enough, even with the far end unloaded).
  - UNKNOWN never changes anything.
- **Replacement** (P linked elsewhere, the cable says P–Q) needs three mutations: disconnect P,
  disconnect Q, connect P–Q.
  - On a failed step, the completed steps are undone in reverse and a disabled flag is restored.
  - A throw or a failed undo suspends the reconciler (no more mutations) and reports the
    resulting topology.
  - After three failures a port waits for a new trigger.
- **M4 events (correction 4).** M4 posts the difference from the state it last reported, once per
  tick. So a successful replacement posts the old links down and the new link up. A fully undone
  replacement posts no connection events. A replacement whose undo failed posts the links that
  really went down. The reconciler never ticks the engine, so no message is delivered between
  steps.
- Quarantined wired settings are reported, never changed.

#### E. Work per tick
- `tick(budget, mutationCap)` runs work in this order:
  1. probes (cell edits);
  2. device expansions;
  3. port traces from two alternating sorted rounds;
  4. a slow sweep that re-queues one live device per tick.
- An operation starts only if its whole cap still fits (`used + cap ≤ budget`). The first
  operation always runs. So a tick never exceeds its budget.
- **Budget.** `network.cableTraceBudgetPerTick` defaults to 4 096 and is clamped to 1 100–32 768.
  The minimum fits the largest operation. The constants are in `CableLimits`; wiring the mod
  config is M5.3.3.
- **Mutations.** At most 32 M4 mutations per tick. A replacement needs 3 remaining, otherwise the
  port is deferred to the next tick.
- Processing order does not depend on trigger order.

#### F. The cable chunk log and completeness anchor (`CableChunkLog`) — SUPERSEDED

> **Superseded on 2026-12-10 (deadline mode):** the two-slot anchor log below was replaced by the
> simpler `CableChunkIndex` (§17.10 C). The text is kept as the record of the reviewed design.

- **Purpose.** Each dimension has one append-only log listing every chunk that may hold cable
  data. A chunk's first cell is committed only after its record is acknowledged. So a chunk whose
  attachment is lost is still listed, and its positions read UNKNOWN, never EMPTY.
- **Format.**
  - Log `nextech_cable_chunks.log`: a 32-byte header (magic, version, log id, dimension hash,
    CRC), then 16-byte records (magic, chunk x, chunk z, CRC).
  - Anchor `nextech_cable_chunks.anchor`: 8 KiB with two slots, at 0 and 4 096. Each slot holds
    magic, version, log id, a count S and a SHA-256 chain over the header and the first S records,
    plus a CRC. Count S lives in slot `S mod 2`.
- **Append.** Appends are serialized on one IO thread (`CableLogService`). The server thread never
  blocks. The steps:
  1. check both file sizes;
  2. write the record;
  3. force the log;
  4. write the next slot from a cloned digest;
  5. force the anchor;
  6. acknowledge;
  7. only then is the cell committed.

  Any failed or uncertain step makes the log **FAILED**: no acknowledgement, no count advance, no
  retry, no additions.
- **Startup.** Every inconsistency or ambiguity is **DEGRADED**. Nothing is truncated or rebuilt
  except as listed here, and a missing or invalid log or anchor is never replaced.
  - **Accepted:** a log of S records with the newest valid slot S, or S + 1 records (the record
    whose anchor write never finished).
  - **The extra record** is covered by extending the anchor, but only after the whole prefix
    chain and the record itself check.
  - **One valid slot** requires exactly S + 1 records.
  - **Torn tail.** A trailing fragment under 16 bytes is a torn write: it is truncated, forced and
    size-checked. A fragment of 12 bytes or more with a valid magic is re-appended.
  - **Corruption is DEGRADED:**
    - a complete bad record, even the final one (correction 1);
    - fewer records than anchored (clean truncation);
    - more than one extra record;
    - both slots invalid;
    - slot id, parity or adjacency errors;
    - a chain mismatch;
    - a missing, unreadable, mismatched or other-dimension log;
    - a locked file.
- **Bootstrap** (correction 2):
  1. B1: write the log tmp, then B1a: write the anchor tmp.
  2. B2 and B2a: rename both.
  3. B3: force the directory.
  4. The log is **AWAITING_ID** until the network file durably records its id.
  5. Only then (`confirmIdRecorded`) does it become **READY**.

  Without a recorded id, only a zero-record log with an empty anchor is replaced; anything else is
  DEGRADED. Where directory sync is unavailable, an unforced creation can be lost after the id is
  recorded. The log then reads LOG_MISSING and is DEGRADED: it fails closed (stated limitation).
- **States.**
  - READY: additions allowed.
  - AWAITING_ID and FAILED: no additions, records trusted for detection.
  - DEGRADED: no additions, records not trusted.
  - Removals stay allowed in every state; that gating is M5.3.3's.
  - DEGRADED dominates and is never left at runtime.
- **F1 Chunk data and classification** (`CableChunkData`, `CableChunkClassifier`).
  - **Attachment format.** Entries pack local x and z, a y offset and a mask; reserved bits must
    be zero. A CRC covers the version, generation, log id, `logSeq` and cells.
  - **Damage is kept.** Reserved bits, out-of-range y and duplicates are kept as damaged entries.
    A CRC mismatch is written back verbatim, and an unknown version is kept whole. Repairs are
    explicit, per position or per chunk.
  - **No attachment.** The chunk is known empty only if the log's records are trusted and do not
    list it. A listed chunk without an attachment is UNKNOWN.
  - **Data that depends on the log** must carry the log id and a `logSeq` whose acknowledged
    record names exactly this chunk; a bound check alone is not enough. Otherwise the chunk is
    UNKNOWN and the log is degraded (WORLD_MISMATCH).

#### G. Tests and measurements
See TESTING.md (M5.3.1 test list) and §7.6 (`cableBenchmark`).
- **Acceptance (M5.3 plan).** The worst tick at the default budget must be at most 2 ms. Measured:
  0.819 ms at 10 000 ports, met. The provisional 4 096 / 1 100 budgets are kept.

#### H. Deviations from the approved plan and known limitations
- **Enabled flag.** M4 has no accessor for a link's enabled flag. `EngineCableLinks` derives it
  from `activeLinks`, otherwise from one `snapshot()` cached until the next mutation. Each read is
  still charged as one `G` unit; there is no engine change.
- **LOOP.** The trace reason `LOOP` cannot be reached, because the link-count check fires first.
  It is kept as a defence.
- **Overload.** Probes go first and each reserves its full 1 060-unit cap, while traces reserve
  560. Sustained edits faster than the budget allows grow the backlog. Traces then starve while
  the edit load lasts. Ticks stay bounded and nothing changes on unknown observations.
  - Measured at 10 000 ports with 256-cell runs: 1 cell per tick at the default budget is
    sustainable; at the minimum budget, 1 cell per 4 ticks is.
  - Mass chunk reloads that re-queue many ports, for example when all runs cross the same chunk,
    behave the same way.
- **Directory sync.** It is unavailable on some platforms (reported by
  `directorySyncUnsupported()`); see F.

### 17.10 Deadline build: playable cables, network blocks and wireless (2026-12-10)

On 2026-12-10 the owner switched to deadline mode: a playable build by 2026-12-11 16:00, M1–M5.2
frozen, the cable log simplified, wireless and network blocks next. This section records what was
built, where it departs from §17.2–17.5, and what is known not to work.

#### A. What exists
- **Network Cable item** (`nextech:network_cable`). Cells are hidden: a 6-bit link mask per
  position, stored in a persistent Fabric chunk attachment (`nextech:cables`, `CableAttachment`,
  the M5.3.1 `CableChunkData` format), so a cable can run inside any block and never changes it.
  Use places a cell inside the clicked block (or in front of it when the block is a network device
  or already holds a cell); sneak-use removes it and returns the item. Placement uses the M5.3.1
  `CableEditor` (proven links only, at most two per cell, no loops, 256-cell runs). Players
  holding a cable see cells within 12 blocks as dust particles (server-sent to that player only).
- **Reconciliation**: `CableNetwork` holds one `CableService` per dimension (index, a non-loading
  `LevelCableWorld`, the M5.3.1 `CableReconciler`), ticked in the NETWORK phase before message
  delivery with `network.cableTraceBudgetPerTick` (default 4096, 1100–32768). Triggers: edits,
  chunk load and entering FULL, devices coming online, devices unregistered.
- **Face rule** (mod-internal, no API change): face i (down, up, north, south, west, east) uses
  wired interface `i mod k` of a device with k wired interfaces.
- **Blocks** (M5.5): Router (`ROUTER`, six wired interfaces in LAN groups 0–5, one per face),
  Network Switch (`BRIDGE`, six wired ports), Wireless Access Point (`BRIDGE`, one wired port on
  every face plus an access point interface), Terminal (`ENDPOINT`, one wired port on every face
  plus a wireless client; message receiver and sender). No FE use (M5-Q10).
- **Wireless** (M5.4, `NetworkBlocks`): `WirelessCoverage` is spherical, same dimension, live hosts
  only (nothing is loaded); range 64 by default, 8–256 in the access point's M1 device state
  (`AccessPointState`). A new access point gets an open network named `NexTech-XXXX`. Every 20
  ticks a terminal without a cable joins the nearest in-range access point whose network is open
  or uses the terminal's key; a terminal that gets a cable leaves its wireless network.
- **Terminal gameplay**: channels `nextech:ping`/`pong` (use: status and ping the other online
  terminals, nearest 64) and `nextech:signal` (a rising redstone edge sends the terminal's channel 0–15 to
  every other terminal; receivers on that channel light up and emit redstone for 10 ticks).
  Handlers find the terminal by device id when a message arrives, so they hold no block entity.
- **Network Analyzer** (`nextech:network_analyzer`): use on any block to see its cable and, on a
  device, its status and where each wired port's cable leads (read-only, for everyone). Network
  blocks let the cable and analyzer items act instead of running their own use action.
- **Commands** (operator level 2): `/nextech cable info|place|remove|stats|reset-index [confirm]`,
  `/nextech net status|wifi|terminal|router`.

#### B. Deviations from the approved plan
- **Cables are hidden chunk data, not blocks** (M5-Q1 said "plain blocks"). They still have no
  `DeviceId`, no M1 record and no network-store entry; only devices at their ends are network
  devices. This was the approved hidden-cable direction before the deadline switch.
- **Persistence simplified** (owner's instruction): the two-slot SHA-256 anchor log (§17.9 F) is
  replaced by `CableChunkIndex` (C below).
- **Router faces get automatic subnets**: a new router sets LAN groups 1–5 to automatic once (group
  0 already is), recorded in its device state (`RouterState`) so later command choices are kept.
  Without this a fresh router addresses only its bottom face. Faces can be set to transit by command.
- **Permissions** (M5-Q7, S3): commands need operator level 2. In the world, an access point or
  terminal is configured by its recorded owner or an operator: a renamed Name Tag on an access
  point sets an open network with that name, a renamed Paper on an access point sets its key, a
  renamed Paper on a terminal sets the key it presents. Unowned devices need an operator (fail
  closed). Router faces and ranges stay command-only.
- **Cable-managed devices only**: the reconciler manages a device only if a cell (or an unknown
  position) touches one of its faces, or an edit happened next to it. Links made through the M4 API
  between devices with no cable near them are not removed (they are not positively empty cable
  ports). This keeps the M4/M5.2 GameTests and addon-made links working.
- The M5.2 architecture guard (`BindingTokenArchitectureTest`) now flags *reads* of
  `MESSAGE_RECEIVER`/`NETWORK_SENDER` (`get(KEY)`, `capability(id, KEY)`) rather than any mention,
  so content can declare these capabilities as addons do.

#### C. Cable persistence: the chunk index
- One file per dimension: `<dimension folder>/data/nextech_cable_chunks.idx`. Format: magic
  `NXCI`, version 1, a random index id (UUID), a hash of the dimension id, the number of chunks, the
  chunk keys, CRC32 over everything. Rewritten atomically (write a temporary file and force it,
  move it over the old file, force the directory); a leftover temporary file is deleted at start.
- A chunk is added to the index **before** its first cell is written; each chunk's attachment
  carries the index id and the chunk's sequence number. The index answers "should this chunk have
  cable data": a listed chunk with no attachment reads **unknown** (MISSING), an unlisted chunk
  without data reads **known empty**. Attachment data with a bad CRC or unknown version is kept
  verbatim and reads unknown.
- A chunk whose valid data names another index (a restored backup, a copied region) is re-listed
  when it loads.
- **States**: READY; DEGRADED (corrupt file, unknown version, other dimension, unreadable): cables
  still trace where chunk data is valid and listed chunks stay unknown, but no cable can be added
  until an operator runs `/nextech cable reset-index confirm` (the bare command only explains the
  consequences; `confirm` first copies the index file to `nextech_cable_chunks.idx.bak-<time>`); FAILED (a write failed): no additions.
  Removals are always allowed.
- **Second copy** (1.0): `nextech_cable_chunks.idx.copy`, written after every change of the first file. If the first is missing or
  corrupt at start, a valid copy replaces it (READY, problem RESTORED, a warning in the log; the corrupt file is kept as `.damaged`).
  A server death between the two writes can leave the copy one chunk short; that chunk re-lists itself from its own data. A copy that
  cannot be written stops nothing. An unknown version, another dimension's file or a read error is never replaced.
- **Limitations, accepted for this build**: after a reset, a listed
  chunk whose cable data was lost reads known empty, so its devices' cable links can be removed
  (the log/anchor design existed to prevent exactly this); the index only grows (chunks whose
  cells were all removed stay listed).

#### D. Known issues and limits
- No GUIs; terminals talk through chat and redstone only.
- Unmanaged networks (no router) have no automatic addresses, so terminals need a router.
- Two routers cabled face to face work with default (automatic) faces in tests; complex router
  meshes and transit configuration were only checked by command, not by a GameTest.
- Terminal pings and signals go to the nearest 64 online terminals (signals only to those on the
  sender's channel); terminals beyond that are not reached.

#### E. Evidence
- Server GameTests (`CableGameTests`, `NetworkBlockGameTests`): cables inside a stone block link
  two devices; removal unlinks; a replaced device relinks; placement into a device is refused and
  a loop is never closed; terminals cabled to a router get addresses in different subnets and pass
  redstone; a terminal without cable joins an access point and receives a signal; terminals
  behind two cabled routers reach each other.
- Client GameTest (`NexTechClientGameTest`, `./gradlew :nextech-mod:runClientGameTest`): a real
  client builds a network, pings and signals, then saves, closes and reopens the world; cables,
  links, terminal addresses (identical), access point name, terminal channel and the wireless
  client survive. Screenshots: `docs/screenshots/`.
- Dedicated server: `scripts/server-integration-test.sh` 80/80 with the new content loaded.

### 17.11 Service channels (M11.1, 2026-12-12)
Servers use the existing engine like every other endpoint: `nextech:service` (laptop → server) and
`nextech:service_reply` (server → laptop), at most 128-byte requests and 4,000-byte replies, under
the 4,096-byte message limit. The server takes the requester from `Message.source()` (authenticated,
generation-bound); no identity is ever read from a payload. Routing, power, access lists, dormancy and
dimensions apply as for any message. This is not an Internet or TCP/IP model: one request, one reply,
no sessions. Protocol, access and limits: COMPUTER_SYSTEM.md §2.10.

**M11.2 additions**: the `info` operation (the server's name, services and the asking laptop's own
access, no side effect), and discovery on the laptop: online servers the engine tracks, in the
laptop's level, with `route(laptop, server).reachable()`, discoverable, at most 32, computed only
while the Services Browse view is open and reused for 20 ticks. Discovery reads the network's own
state; it sends no messages and loads nothing.

**M11.3 additions**: operations `controls` (the exposed control points and their state) and `control
<point> <value>` (one operation), and the replies `not_exposed`, `target_unavailable`, `target_invalid`,
`unsupported`, `rate_limited`. A control request names a point the server exposes and a value, never a
sender, player, level or owner. Control operations are limited to one per laptop per 20 ticks and two
per server per tick, after the M11.1 limits; a repeated request id from the same laptop gets the same
reply without running again. Details: COMPUTER_SYSTEM.md §2.12.

**M11.4 audit**: no path submits an old control request after a restart (pending messages are dropped
at shutdown, §9.0.1; the laptop never resends a control request and saves nothing about requests).
A message reaches a server's handler only for that server (the handler also checks the destination);
the laptop's reachability walk (one route per online server) is reused for 20 ticks.

### 17.12 Typed hidden cable layers (H1, 2026-12-13)
H1 is a data-model milestone only. It changes how cable cells are stored, not how they behave: nothing
places, traces or powers anything but network cells yet. The cable tool (H2), the overlay (H3) and hidden
energy (H4) come later.

H1 adds no new attachment, index or registry. It extends the existing `nextech:cables` chunk attachment
(`CableAttachment`, `CableChunkData`), and `CableChunkIndex` stays `NXCI` version 1. The three-state
reconciliation and every network behaviour are unchanged.

#### A. Entry layout
One `int` per cell:

| Bits | Content |
|---|---|
| 0–3 | local x |
| 4–7 | local z |
| 8–19 | y offset from the world bottom |
| 20–25 | link mask |
| 26–28 | layer (`CableLayer`): 0 `NETWORK`, 1 `ENERGY_COPPER`, 2 `ENERGY_REINFORCED`; 3–7 cables of other mods (§17.16) |
| 29–31 | reserved, must be zero |

- A cell is identified by its position and layer. A position may hold one cell per layer, so a network
  cell and an energy cell can share a block.
- Entries are stored sorted by layer, then by position.

#### B. The eight stored fields (frozen)
The attachment keeps exactly the v0.1.0-alpha.1 fields and NBT tag types:

| Field | Tag type |
|---|---|
| `version` | int |
| `gen` | long |
| `log_msb` | long |
| `log_lsb` | long |
| `log_seq` | long |
| `crc` | int |
| `cells` | int array |
| `damaged` | int array (optional) |

- **Never add, rename or retype a field.**
  - Fabric skips an attachment whose codec fails ("Skipping invalid attachments"), so the chunk is saved
    without it.
  - The record codec drops keys it does not know.
  - Minecraft's `NbtOps` silently cuts a long array down to ints.

  All three were reproduced against the frozen alpha.1 codec (`CableAttachmentCompatTest`).
- New information goes into the entry bits or a new format version, never a new field.

#### C. Versions and CRC
- **Version 1** holds network cells only. Bits 26–31 must be zero. An entry with any of them set is
  damage without a position: the whole chunk reads unknown, as before layers. Version 1 decoding is
  unchanged.
- **Version 2** is written **only when the data needs it**:
  - a cell of another layer, or
  - damage that only version 2 can place (positioned damage of another layer).

  Otherwise version 1 is written, so network-only chunks stay readable by older builds. Removing a chunk's
  last energy cell writes version 1 again.
- **Damage in version 2:** bits 29–31 are damage without a position. Layer ids 3–7 were damage *at their position* until M14.
- **CRC:** the CRC32 covers the **stored** version, generation, log id, `log_seq` and the cell entries in
  stored order. Alpha.1 hashed the constant 1. That is identical for every version 1 chunk, so existing
  CRCs still match.
- A CRC mismatch is written back verbatim: stored version, entries and CRC.
- Versions other than 1 and 2 stay opaque and are kept whole (unchanged rule).

#### D. Damage and unknown layers (nothing is dropped)
- **Positioned damage** (a duplicate (position, layer), a y offset outside the world)
  makes **that position unknown for every layer**, and never positively empty. The rest of the chunk
  stays usable.
- **Unpositioned damage**, a CRC mismatch or an opaque value makes the whole chunk unknown.
- Damaged entries are kept in `damaged` and written back. On a re-encode, a damaged entry moves from
  `cells` to `damaged` (alpha.1 did the same). An untouched attachment is written back exactly as read.
- Only the explicit repairs remove damage. `repairPosition` now keeps other layers' cells at the
  repaired position.

#### E. Storage cap
- A layer may hold at most **4,096 cells per chunk** (`CableChunkData.CAP`) when cells are **added**.
- This is a storage limit for attachment size only, **not a performance guarantee**. Hidden energy limits
  are decided by H4's benchmarks.
- `CableService` checks the cap for a whole edit before writing anything (index or attachment), so an
  edit is applied whole or not at all. The refusal message is "This chunk already holds N network cables,
  the most a chunk can take (4096)".
- Changing an existing cell's links and removing cells are always allowed.
- **Data already over the cap** (an older build, a hand edit) is read, kept, used and written back
  whole. It is never cut and never read as empty. It is not damage.
- **Diagnostics:** `/nextech cable info` and the Network Analyzer show a `chunk layers` line for chunks
  that hold another layer, were read as version 2, or are over the cap. Example:
  `chunk layers: format v2, network 4, energy copper 1, energy reinforced 1`, with
  `(over the cap of 4096: no more can be added)` after an over-cap layer. Network-only chunks under the
  cap show nothing new.

#### F. Downgrade (verified against the real v0.1.0-alpha.1 build)
`scripts/cable-compat-test.sh` runs the tagged release, extracted with `git archive`, on a world written
by this build.

**What alpha.1 does with version 2:** it parses the eight fields without error, keeps the chunk
**opaque**, and treats it as unknown.
- Network cables in a version 2 chunk do not trace in alpha.1.
- Their saved links are **kept**: an unknown observation never removes a link (S1).
- Cable placement and removal in that chunk are refused.
- Alpha.1 writes the identical attachment back when it saves the chunk, whether after an unrelated
  block change or after a plain load and unload.

**Version 1 chunks** keep working in alpha.1 unchanged.

**Back in the new build:** every field, value, tag type and saved link is identical. The energy cells
are back and the network cables connect again.

**Limitation:** while an older build runs, version 2 chunks are frozen (unknown, no cable edits). No
version 2 data exists until a later milestone writes a non-network layer; H1 itself writes only
version 1.

#### G. Tests
- `CableLayerFormatTest` (core, 14): layout, versions, CRC, other mods' cables, reserved bits, duplicates,
  CRC mismatch, the cap.
- `CableAttachmentCompatTest` (mod, 9): the frozen alpha.1 codec reading and writing every case, both
  directions, and the hazards.
- GameTests `typedCellsLiveBesideNetworkCables` and `theStorageCapRefusesNewCellsAndKeepsExistingOnes`.
- `scripts/cable-compat-test.sh`: the real alpha.1 server.

Results: TESTING.md.

### 17.13 Cable tool and layer selection (H2, 2026-12-13)
H2 adds the **cable tool** (`nextech:cable_tool`, one per stack, crafted from a network cable, two iron ingots
and two sticks). It works on the typed layers of §17.12, but changes nothing in their storage, the chunk index,
the CRC rules, reconciliation, tracing or saved topology. It lays and removes **network cells only**: the energy
layers can be selected, and their cells are recognised, but laying or removing them is refused until H4
(**since H4 all layers are laid and removed, see §17.15**). The
**network cable item is unchanged**: same placement, removal, off-hand use and order relative to the block's own
use. It stays for at least one compatibility release.

#### A. Interaction (main hand only)

| Action | Result |
|---|---|
| Use on a block | Lays a cell of the selected layer in the clicked block. If that block is a network device or already holds a network cell, the cell goes in the block beside the clicked face (as with the cable item). This runs **before the block's own use**, so a chest is not opened and a lever is not pulled. |
| Sneak-use on a block | Removes the selected layer's cell in the clicked block, otherwise the one beside the clicked face (for example next to a device). |
| Sneak-use in air | Walks the look ray (`CableRay`, within the player's block reach) and removes the first selected-layer cell it meets. |
| Use in air | Shows the selected layer. |

**Sneak-use in air, in detail:**
- **Another layer met first:** the tool reports it and removes nothing ("That cable is on the energy copper
  layer; the tool is set to network. Nothing was removed").
- **A solid block met without a cell:** stops with "A block is in the way".
- **Unknown or damaged data met:** stops with a message.
- **Nothing met:** selects the next layer (network → copper energy → reinforced energy → network).

**Supplies (survival):**
- Laying uses one network cable from the off hand, else from the inventory. Without one: "You need a
  network cable in your inventory".
- Removing gives one back.
- Creative mode uses and returns nothing.
- Adventure mode and protected areas are refused.

**Feedback:** every outcome is an action-bar message. That covers laid, removed, layer changed, layer shown,
wrong layer, block in the way, no cable here, no supply, energy layer not yet available, unknown setting and
service refusals (taken from `CableService`, for example the storage cap of §17.12 E).

The tool shows hidden cables as particles, like the cable item does.

#### B. Layer selection and validation
1. **A cable item in the off hand selects its layer:**
   - network cable → network;
   - copper cable → copper energy;
   - reinforced cable → reinforced energy.

   While it does, sneak-use in air meeting nothing does not cycle and says the off hand selects the layer.
2. **Otherwise, the tool's item component `nextech:cable_layer`** holds a layer name (`network`,
   `energy_copper`, `energy_reinforced`). A new tool has none, which means network.
3. **Server authority:**
   - The layer is resolved only on the server, from the server's copy of the items. No packet carries a layer,
     and there is no key binding or custom packet.
   - The client only sends vanilla's use packets (hand, hit, look direction) and shows the name the server's
     item data gives ("Cable Tool (Copper Energy)").
   - A creative client can hand the server a tool with any setting; that setting is then validated like any
     other.
4. **Validation:**
   - An unknown name (a later build's layer, a typo, anything over 32 characters) is kept unchanged, works as
     network, and every message starts with "Unknown layer setting "…", using network.".
   - Only an explicit layer change replaces it, with `network`.
   - A value that is not text (an int, a compound) is read as `invalid`, with a log line. It is not rejected,
     so the item is never lost on load. It then works as an unknown name.

`CableLayerSetting` (codec), `CableToolSelection` (rules, core).

#### C. No fallthrough, no off-hand use, no accidental cycling
Minecraft 1.21.9 tries the main hand, then the off hand, and within a hand, the block before use in air.
It stops at the first result that is a success or a failure; only a *pass* goes on. So:
- **Fabric's `UseBlockCallback`** (runs before the block's own use, on both sides):
  - On the client, with the tool in the main hand, it always returns **success**, which sends the click to the
    server and ends the client's search (the client has no cable data to decide with).
  - On the server it returns **success** or **failure** for every outcome, never pass.
  - For an **off-hand** use while the tool is in the main hand it returns **failure** (a modified client could
    send one). A `UseItemCallback` does the same in air.
- **The tool's own methods:**
  - `useOn` returns failure from the main hand (it is reached only if the hook did not run) and pass from the
    off hand.
  - `use` returns pass from the off hand, so the tool held there does nothing and the main hand's item works
    as usual.
- **Holding the use button** repeats a use every 4 ticks. A use within 5 ticks of the player's previous tool
  use is a repeat: it still lays or removes, but never changes the layer. Only a new click does.

#### D. Tests
- `CableRayTest` (core, 5) and `CableToolSelectionTest` (core, 4): the ray walk and the selection rules.
- `CableLayerSettingTest` (mod, 2): the codec.
- `CableToolGameTests` (8): the server's real interaction pipeline (Fabric hook, block use, item use), with
  a test player recording its messages.
- The client GameTest's cable-tool step: real key presses on a chest with a network cable in the off hand.

Results: TESTING.md.

### 17.14 Device mounting and orientation (H3, 2026-12-13)
Seven devices can be mounted on a floor, a wall or a ceiling and face one of four directions. Their ports turn
with them. Code: `dev.nextech.core.device.DeviceOrientation` (the pure orientation maths) and
`dev.nextech.mod.device.DeviceMounting` (block state properties, placement, support, shapes, rotate and mirror).

#### A. Devices and mounts
| Device | Floor | Wall | Ceiling | Floor shape (px) | Wall depth (px) |
|---|---|---|---|---|---|
| Router | ✓ | ✓ | ✓ | 12 × 12 × 8 | 8 |
| Network switch | ✓ | ✓ | ✓ | 12 × 12 × 6 | 6 |
| Wireless access point | ✓ | ✓ | ✓ | 12 × 12 × 4 (+ antennas) | 4 |
| Terminal | ✓ | ✓ | — | 12 × 12 × 6 | 6 |
| Circuit breaker | ✓ | ✓ | — | 12 × 12 × 4 | 4 |
| Power switch | ✓ | ✓ | — | 12 × 12 × 4 | 4 |
| Presence sensor | ✓ | ✓ | ✓ | 8 × 7 × 8 (its existing model) | 7 |

Not mounted: laptop, server, generator, battery, solar panel, electric lamp, energy cable blocks and the
diagnostic blocks. The laptop and server keep their own `facing` rule.

**Block state:** `face` (vanilla `attach_face`: `floor`, `wall`, `ceiling`) and `facing` (horizontal). The
floor-and-wall devices use a `face` property with only `floor` and `wall`, so a ceiling terminal is not a valid
state at all: commands, structures and saved data cannot produce one. The default state is `face=floor,
facing=north`.

#### B. Placement and support
The clicked face decides the mount, with no fallback:
- the top of a block → floor, front toward the player;
- the bottom of a block → ceiling, front toward the player;
- the side of a block → wall, front facing away from the wall, whichever way the player looks.

Support is checked once, at placement, on the block clicked:
- **floor**: the block below must support something at its centre (`Block.canSupportCenter`: a full block, a
  fence or wall post, a top slab; not a bottom slab);
- **ceiling**: the same for the block above (a bottom slab, a fence post; not a top slab);
- **wall**: the clicked face must be fully sturdy (`SupportType.FULL`: not a fence, a slab's side or glass pane).

A refused placement places nothing, keeps the item, and tells the player why in the action bar: *This device
cannot be mounted on a ceiling* / *needs a solid surface below it* / *above it* / *needs a full solid wall face*.
Commands (`setblock`), structures and other code may set any valid state without support.

A placed device never checks its support again and never pops off (no `canSurvive`, no neighbour check).

#### C. Orientation and ports
A device is described in its own frame: front = north, top = up. `DeviceOrientation(mount, facing)` maps that
frame to the world:
- **floor**: turn about the vertical axis so the front points at `facing`;
- **wall**: the same: the back (south) is against the wall, the top stays up;
- **ceiling**: first turn upside down about the front-back axis (up ↔ down, east ↔ west), then turn as on the
  floor. The front still points at `facing`.

Floor / north is the identity. `toWorld` and `toLocal` are inverse proper rotations (unit-tested on every
orientation, including the cross product).

**Ports.** Before H3 a wired port was chosen by the world face: `wiredIndex(face) = face.ordinal() % wired
count`. Now `LevelCableWorld.wiredInterfaceAt` first turns the world face into the device frame
(`orientation.toLocal(face)`), then applies the same rule. So:
- a device's port N is always on the same face of the device, however it is mounted;
- floor / north gives exactly the old mapping: every device saved before H3 keeps its links;
- only the router (six distinct ports) and the switch (six wired ports) see a difference. Devices with one
  wired port have it on every face.

A turned device is the same device: changing its state in place keeps the block entity and identity; the cable
link is traced again by the existing reconciliation.

**Energy and redstone are unchanged.** No device closes an energy face (`energyFace` is never overridden), so a
mounted breaker or switch joins the grid from any side. Redstone output is omnidirectional and the power switch
reads `hasNeighborSignal`.

**Visual = functional.** Blockstate rotations are written from the same maths (floor: `y = yaw`; wall: the
`_wall` model with `y = yaw`; ceiling: the floor model with `x = 180, y = yaw + 180`). `MountedModelRotationTest`
checks every variant against `DeviceOrientation.toWorld`, so the drawn front is always the functional front.

#### D. Structures
- **Rotate**: `facing` turns with the structure; the mount stays. Every port's world face turns exactly as the
  structure does.
- **Mirror**: as vanilla does for facing blocks: `state.rotate(mirror.getRotation(facing))`. A device is never
  made mirror-image; the front goes where the mirror puts it and the ports follow that orientation.

#### E. Shapes and models
Outline and collision shapes are the compact unit in each orientation, precomputed per state. The devices are
no longer full cubes: they use `noOcclusion`, do not conduct redstone through themselves and cannot be stood on as
a full block. The six placeholder cubes became compact units generated by `generate_mounted_devices.py` on
`nextech_style` (front art unchanged, casing with port marks; docs/ASSET_PIPELINE.md). The presence sensor gained
`_wall` models. Item models show the floor unit.

#### F. Compatibility
- **Saved before H3**: a device block saved without `face` and `facing` loads as `floor, north` (vanilla fills
  missing properties with their defaults), which is the identity port mapping. Device identity, network, cable
  and energy data are untouched; no persistence format changed.
- **Invalid saved values** (an unknown or unsupported `face`, a vertical `facing`): the default value, the block
  kept.
- **Downgrade to v0.1.0-alpha.1** (verified with the real build in `scripts/cable-compat-test.sh`): alpha.1
  ignores the unknown properties and sees a plain router; when it saves the chunk again they are gone. Back on
  this build the device is the same device, at `floor, north`. Its ports are then the old world mapping.
- **Visible change for existing worlds**: saved devices now render as compact floor units facing north.

#### G. Tests
- `DeviceOrientationTest` (core, 6), `MountedModelRotationTest` (mod, 2).
- `MountingGameTests` (9): placement through the server's item pipeline for every device and mount,
  refusals, support, support removal, explicit, saved, legacy and invalid states, shapes, port mapping for all
  12 orientations, a real cable trace to a mounted router, structure rotation and mirror (also a real
  template), energy through a wall breaker.
- `MountedDeviceClientTest`: rendering of every device and mount, all router orientations, day and night, and
  a wall mount by real key presses.
- `scripts/cable-compat-test.sh`: a ceiling router through alpha.1 and back.

Results: TESTING.md.
### 17.15 Routes, client view and energy layers (H4, 2026-12-23)
This changes §17.13: the tool edits **all three layers**, and the particles are gone.

- **Routes** (`CableRoutes`, core `CableRouter`): use the tool on a device that takes the selected cable to start, then on
  another device, a block or an existing cable to lay the run. A start lasts 120 s; using the start again or sneak-use in
  air stops it. After a plain block the route goes on from there.
- **Existing cables** are ends too: a route may start or end at one (an energy cable branches there; a network cable only at an
  open end, otherwise the tool says to use a switch). Two adjacent cells that are not linked are linked by picking both.
- **The way** is a best-first search over loaded blocks only: a hiding block costs 10, one that hides partly 14, open
  air 20, a bend 1; device blocks and foreign cables are closed. It gives up after 60,000 positions. The result is the same
  for the same world.
- **All or nothing:** the run is checked as one edit (`CableEditor.route` for network cable, `EnergyCablePlan` for
  energy). Too few items, a protected block or a full chunk lays nothing. The cells link to each other and
  the two ends only.
- **Client view:** the attachment is synchronised with its chunk (`CableAttachment.VIEW`: packed cells, at most 30,000
  bytes; a chunk above that is not shown, but works). `CableRenderer` shows all cells within 24
  blocks through walls while the tool or a cable is in hand, and otherwise draws nothing, in open air neither (user decision). **Every client
  is therefore sent where cables run**, whether or not the player holds the tool.
- `/nextech cable place|remove` still edit network cells only.

### 17.16 Energy cables of other mods (M14, 2026-12-23)
An addon registers an `EnergyCableType` (DEVICE_API.md §8.6). A cell has room for five more layer ids (3–7), so **a world can hold five
kinds of other mods' cables**, all addons together.
- **Which layer is which kind** belongs to the world, not to the installed mods: `CableSlots` (core) and `CableTypes` (mod), stored
  as DATA_SYSTEM.md §8.2 says. At server start, kinds already laid keep their layers and the other installed ones get
  the free layers in order of registration. A sixth kind cannot be laid; the log and the item say so.
- **Clients** are told on joining (`CableTypesPayload`), for the colour and the names.
- **Everything else is shared** with copper and reinforced cable: one energy cell per position, routes, branches, the
  cable tool (sneak-use in air also goes through the installed kinds), the off hand, drops when a device takes its place.
- **Its mod is not installed:** the cells stay stored, are no part of the grid and are drawn grey. No other energy cable can lie there. The
  tool takes them out on any energy layer (nothing comes back). With the mod back, they carry again.
- `/nextech cable info` lists the kinds of the world.
