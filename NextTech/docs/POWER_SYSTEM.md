# NexTech — Energy System (FE)

Status: **M2 engine implemented** (`nextech-core`, API in `nextech-api`). **M3 world integration implemented**
(`nextech-mod`, §13–§15).
Last updated: 2026-12-09

> **Scope.** NexTech's energy system is a graph-based distribution model in FE units, like the
> energy networks of other Minecraft technology mods. **NexTech does not simulate voltage, current,
> resistance, Kirchhoff's laws, nodal equations, AC waveforms or heat.** The earlier realistic
> electrical specification was cancelled on 2026-12-09 and is not part of the project.

---

## 1. Units

| Quantity | Unit | Type |
|---|---|---|
| Energy (stored, moved) | FE | `long` |
| Production, consumption, charge/discharge rate, transfer capacity | FE/t (FE per game tick) | `long` |
| Efficiency, transfer loss | ppm (parts per million, 1 000 000 = 100 %) | `int` |

**FE/t vs stored energy.** The engine runs exactly once per server tick (`EnergyGrid.tick()`). A rate
of `R` FE/t moves exactly `R` FE in that tick. A storage that charges at 40 FE/t for 5 ticks
gains 200 FE (minus its own conversion loss). There are no fractional ticks and no wall-clock time: a
lagging server still moves one tick's worth per tick.

**Limits** (`EnergyUnits`): one endpoint or connector rate is at most `MAX_RATE = 2^40` FE/t, and
one storage holds at most `MAX_ENERGY = 2^60` FE. One grid has at most `2^22` nodes, so every sum
of rates fits in a `long`. Values above a limit are clamped and reported as faults. Products that
could overflow use 128-bit-safe helpers (`EnergyMath.mulDivFloor/Ceil`). Nothing ever wraps around.

FE is NexTech's **internal** accounting unit. Conversion to other mods' energy systems belongs to an
optional `EnergyTransferService` (§9), never to the engine.

## 2. Model

```
 [Generator]──cable──cable──┬──cable──[Machine]          node kinds: CONNECTOR (cable, distribution block)
                            │                                        SWITCH, BREAKER (connectors with state)
 [Battery]──────────────junction──[switch]──[Lights]                 DEVICE (producer / consumer / storage roles)
```
- **Nodes** are joined by **connections**. A connected group of active nodes is a **network**.
- **Devices** have one or more energy roles (`EnergyProducer`, `EnergyConsumer`, `EnergyStorage`).
  A device **never passes energy through itself**: a machine between two cables does not join them
  electrically. (The two cables still form one *flow problem*, but no energy crosses the device.)
- **Connectors** (`EnergyConnector`) carry energy. `transferCapacity()` limits the **total** energy
  passing through the connector per tick, whatever the number of neighbours, so a junction cannot
  multiply its rating. A connection may have its own limit too (`connect(a, b, capacity)`, for
  example one output of a distribution panel).
- **Compatibility:** two connectors connect only if both agree (`canConnect`). By default this means
  equal `channel()` ids, or one side is `nextech:universal`. Devices connect to anything.
- **Switches** carry nothing while open. **Breakers** carry nothing while tripped (§8).
- Energy is never stored in cables: there is no buffer, and a network holds energy only in storages.

## 3. API and implementation

| Layer | Type | Purpose |
|---|---|---|
| api `dev.nextech.api.energy` | `EnergyProducer`, `EnergyConsumer`, `EnergyStorage`, `EnergyConnector` | what devices implement. Exposed as capabilities `nextech:energy_producer/consumer/storage/connector` |
| | `EnergyTransferService` | optional bridge to foreign energy systems (§9) |
| | `EnergyUnits` | units and limits |
| core `dev.nextech.core.energy` | `EnergyGrid` | topology and simulation |
| | `SimpleEnergyStorage`, `StorageMode` | reference battery |
| | `DeviceEndpoints`, `BreakerSettings`, `ConnectResult` | inputs |
| | `EnergyTickReport`, `NetworkReport`, `NodeStatus`, `EnergyFault`, `BreakerEvent` | published results |
| mod `dev.nextech.mod.energy` | `EnergyStorageState`, `BreakerState` | persistence of storage and breaker state (§10) |
| | `EnergyWorld` | the server's only `EnergyGrid`, fed from the device manager (§13) |
| | `EnergyNodeHost`, `EnergySwitchHost`, `EnergyBreakerHost`, `EnergyMirrorHost` | optional host interfaces: faces, switch/breaker role, client-visible mirror |
| | `EnergyDescriber` | read-only text views used by commands and inspection |
| mod `dev.nextech.mod.content.energy` | generator, battery, two cable tiers, electric lamp, power switch, circuit breaker | first content (§14) |

`EnergyGrid` is pure Java with no Minecraft or Fabric types and no knowledge of block classes. M3
connects it to the world through device capabilities (§13). The engine was not changed in M3.

## 4. Topology updates

- Topology calls (`add*`, `removeNode`, `connect`, `disconnect`, `setConnectionEnabled`,
  `setSwitch`, `tripBreaker`, `resetBreaker`, `refresh`) change the graph **immediately**.
- **Merging** (a new active connection between two networks) relabels the smaller network, which
  costs O(size of the smaller one).
- **Splitting** (removing a node or connection, opening a switch, a breaker tripping) only marks the
  network. At the start of the next tick a marked network gets one breadth-first search over its
  own nodes, and its parts become networks (the part with the lowest node id keeps the id).
- Only **changed networks are recompiled**. Nothing walks the whole grid.
- **Compilation** (`CompiledNetwork`):
  - collapses series runs: a connector with exactly two active links carries the same energy as its
    neighbours, so a run becomes one edge with the run's smallest capacity;
  - builds a flow graph: a junction with a finite capacity becomes an in/out vertex pair joined by
    an arc of that capacity, and a device becomes an output vertex fed by the source and an input
    vertex draining to the sink, with no arc between them;
  - precomputes the facts used every tick: endpoint arrays in node-id order, the smallest finite
    limit, whether the shared pool is exact, a spanning tree, and per-endpoint transfer loss.

## 5. Allocation policy

All steps are deterministic: endpoints are ordered by node id, consumers by (priority descending,
node id ascending), and networks by id.

### 5.1 Inputs (validated every tick)
- Producers: `offer()` clamped to `[0, maxProduction()]`. Consumers: `request()` clamped to
  `[0, maxConsumption()]`. Storages: `chargeLimit()` and `dischargeLimit()` clamped to `[0, MAX_RATE]`.
- `enabled() == false`, or an exception thrown by an endpoint, means 0 for this tick. Every
  correction is reported as an `EnergyFault`.

### 5.2 Order of service
1. **Priority tiers.** Higher `priority()` first. A tier is served before the next tier gets anything.
2. **Within a tier: producers first, then storage.** The tier takes what producers can give, then
   storages cover the rest.
3. **Equal priority shares in proportion to requests.** If a tier can get `M` FE in total, consumer
   *i* gets `floor(M × room_i / Σ room)`, where room is what it still needs. The few FE left by
   rounding go one each to the consumers earliest in node-id order. Sources are drawn the same way, in
   proportion to what each can still give, so generators share load proportionally. Example: 90 FE
   for requests of 100 and 50 gives 60 and 30. 10 FE for three requests of 10 gives 4, 3 and 3.
4. **Storage charges last, only from producers.** After all consumer tiers, what producers can still
   give charges storages, in proportion to their charge limits. A storage never charges from another
   storage.
5. **All-or-nothing consumers** (`acceptsPartial() == false`) get their full request or nothing. If
   one would get a partial amount, the one with the lowest priority (then the highest node id) is
   excluded and the network is solved again. This repeats, and after 16 passes all remaining partial
   ones are excluded at once.
6. **Unused offers are not produced.** A producer is told what was taken (`onProduced`). A consumer
   never receives more than it requested.
7. **Storage netting.** A storage cannot charge and discharge in the same tick. If routing made it do
   both, only the net exchange is applied (`charge(net)` or `discharge(net)`).

### 5.3 Transfer limits and how paths are chosen
Energy may take any path. The engine guarantees that no connector, junction, breaker or connection
ever carries more than its limit. It does not prefer short paths (losses are handled separately, §5.4).
The solver path is chosen per network per tick, cheapest first:

| Path | When | Cost | Result |
|---|---|---|---|
| **Shared pool** | every supply reaches every demand through conductors **and** `min(total supply, total demand)` is below the smallest limit in the network, so no limit can bind. All conductors must hang together and every device touch one; devices that touch each other as well only add ways | O(endpoints) | exact policy result |
| **Reuse** | limits could bind, but every input equals the previous tick's and the topology is unchanged | O(endpoints) | previous result |
| **Tree check** | the unlimited policy result is routed along a spanning tree, where edge flows are fixed by subtree sums. If every edge and node fits, that is a valid flow | O(nodes) | exact policy result |
| **Beside a known flow** | an earlier max-flow left a quarter of every limit free, and the difference between its amounts and today's goes along the spanning tree within that room. No breaker may be over its threshold this way | O(nodes) | exact policy result |
| **Routability with room** | one max-flow as below, with every limit a quarter lower; its flow is kept for the row above. After a failure not tried for 20 ticks | one max-flow | exact policy result |
| **Routability check** | one max-flow with every endpoint capped at its unlimited-policy amount. If all of it routes, the result stands | one max-flow | exact policy result |
| **Constrained router** | a limit really binds. For each step of §5.2 (tier × producers/storage, then charging): (a) a trial max-flow finds the step's achievable total `M`; (b) `M` is shared proportionally and routed; (c) undelivered remainder is re-shared (2 rounds); (d) a final unrestricted max-flow guarantees exactly `M`. Lexicographic: no tier ever loses energy to a lower one | several max-flows | policy result under limits |
| **Degraded mode** | the constrained router exceeded the **work budget** (default 1 000 000 arc visits per network per tick) | already computed | the largest routable part of the unlimited-policy allocation. Every endpoint gets at most its unlimited share, limits and conservation hold, all-or-nothing is respected, priorities are approximate. The network stays degraded for 20 ticks or until its topology changes, then tries again. Reported as `NetworkReport.degraded` |

Max-flow uses FIFO push-relabel with global relabelling, run from whichever side (supply or demand)
has the smaller residual total (`FlowNetwork`). Dinic's algorithm is kept and cross-checked in tests.
The work budget counts algorithm steps, not time, so results are reproducible on any machine.

### 5.4 Optional transfer losses
- Each connector may declare `lossPpm()`. A route's loss is the **sum** of the losses of the
  connectors it crosses, capped at 100 %.
- For each consumer, the loss rate is the cheapest route from the **nearest** supply (any producer or
  storage). For each storage, it is the cheapest route from the nearest producer. These are computed
  with Dijkstra when the network is compiled, and only if some connector is lossy.
- **The sender pays.** To deliver `net` FE over loss `L`, the network moves
  `gross = ceil(net × 10^6 / (10^6 − L))`, and the consumer receives
  `floor(gross × (10^6 − L) / 10^6)`, which is exactly `net` for a full delivery. All capacity checks
  use gross amounts, so losses can never be used to bypass a limit.
- This is a "distance tax" (like the loss models of other technology mods), not a physical model.
  The actual routed path may differ from the cheapest one, but the loss is always the cheapest
  route's, and that is documented behaviour.

## 6. Tick sequence

Refined from the order in the M2 brief (steps 3–7 of the brief are one allocation phase, so storage
is reserved and used consistently):

1. **Topology:** run pending split checks, then recompile changed networks only.
2. For each network in id order:
   1. Read and validate producer offers, consumer requests and storage limits (§5.1).
   2. Convert requests and charge limits to gross amounts with the endpoint's loss rate.
   3. **Allocate** (§5.2–5.3). Storage discharge counts as a source only after producers within each
      tier. Charging uses only what producers have left, so stored energy is never double-counted
      and never moves between storages.
   4. Verify flow conservation inside the allocator (Σ sources = Σ sinks), otherwise throw.
   5. Apply: `onProduced` for every producer, `onReceived(received, requested)` for every consumer,
      and the net `charge`/`discharge` for every storage.
   6. **Audit** the balance (§7). A violation is an engine bug and throws.
   7. Update breakers: overload counters, automatic trips (effective next tick).
3. Publish the `EnergyTickReport`: per-network balances, faults and breaker events. `status(node)`
   gives the last-tick view of any node.

## 7. Energy accounting

For every network and every tick, exactly:

```
produced + storageOut = consumed + storageIn + losses
```
- `produced`: energy taken from producers. `consumed`: energy delivered to consumers.
- `storageIn` / `storageOut`: net network-side storage exchange.
- `losses`: transfer losses (gross − net).

The allocator also checks Σ source flow = Σ sink flow. **No step creates energy:**
- offers that are not taken are not produced;
- rounding always truncates in favour of conservation;
- storages refuse input beyond their room;
- discharge costs are rounded up.

Inside `SimpleEnergyStorage` the conversion loss is separate from network accounting:
- charging `x` FE stores `x × η_charge`, and the sub-FE fraction is carried in `chargeRemainder`
  (micro-FE), so small inputs are not rounded away tick after tick;
- discharging `y` FE removes `ceil(y / η_discharge)`.

## 8. Switches and breakers

- **Switch:** `setSwitch(id, closed)`. An open switch is removed from the topology. It splits
  networks if it was a bridge, or removes one path if parallel paths exist.
- **Breaker:**
  - its connector capacity is a hard transfer limit while closed;
  - with `autoTrip`, a load `>= tripThreshold` for `tripTicks` consecutive ticks trips it, and
    the trip takes effect from the next tick (reported as `BreakerEvent.TRIPPED`);
  - a load below the threshold resets the counter;
  - `tripBreaker` trips by hand, and only `resetBreaker` closes it again (manual reset);
  - `setBreakerSettings` replaces its settings (a new threshold): the overload count restarts and its
    network is recompiled, since the threshold is one of the limits the fast path uses;
  - a tripped breaker carries nothing.
- The breaker's load is measured from the routed flow. On the shared-pool path the load is certainly
  below every limit (that is the condition for using it), so no trip can be due.

## 9. Interoperability

FE is internal. External energy systems connect only through an optional `EnergyTransferService`,
which adapts a foreign handler into a NexTech endpoint with a documented FE ratio and rounding that
never creates energy. **No third-party energy API is a dependency.** Team Reborn Energy, or any
other API, will only be added after its 1.21.9 compatibility has been verified and the decision has
been discussed.

Other mods can register their own producers, consumers, storages and connectors by exposing the
four capabilities through the device API (DEVICE_API.md §9). No mixins or NexTech internals are needed.

## 10. Persistence

- **Storage state** (`stored`, `chargeRemainder`) is saved through the existing device state store
  (`EnergyStorageState.spec(deviceType)`, schema 1, DATA_SYSTEM.md §7):
  - it is keyed by device UUID, never in block-entity NBT;
  - invalid values fail to decode, so the raw data is kept and the device starts empty, and this is
    logged. The undecodable entry is quarantined when it is next overwritten;
  - an amount above capacity is clamped when applied, and the removed energy is logged.
- **Breaker state** (`BreakerState`: tripped, reason `none`/`overload`/`manual`, trip game time, trip
  load) is saved in the same store under `BreakerState.spec(deviceType)` (schema 2). Inconsistent
  values (for example "closed" with a reason, a negative load) fail to decode: the breaker starts
  closed, the raw entry is kept and the error is logged. Schema 2 adds, all optional (schema 1 entries
  read unchanged and are written back as 2 by an identity migration): `config` (the owner's
  `BreakerConfig`: `threshold`, `auto_reset`, `delay`, `retries`; absent = the server default), and the
  automatic reset's progress `reset_at`, `attempts`, `last_auto_reset`, `locked_out` (a pending attempt
  or a lockout only for an overload trip; anything else fails to decode). A `config` that does not decode
  (out of bounds) is ignored by itself (`lenientOptionalFieldOf`): the breaker keeps its trip state and
  uses the server default, which protects.
- **Switch state** is the switch block's `closed` block state, which is world data saved with the chunk.
  It is the only copy.
- **Topology** is not saved. It is rebuilt from loaded device hosts (§13.4).
- Exactly who owns which state, and when it is written, is in §13.5.

## 11. Performance (measured 2026-12-09)

`./gradlew :nextech-core:energyBenchmark`, Java 21.0.13, x86-64, 16 cores, single-threaded engine,
fixed seeds. Times are per `tick()` and include all topology processing. Node counts include
cables and devices (80 % / 20 %). "Mesh" is a square cable lattice with loops everywhere, which is a
stress shape. "Wiring" is a backbone with branches and about 2 % loop links, which is the shape of
real bases.

| Workload | 100 nodes | 1,000 nodes | 10,000 nodes | Solver path |
|---|---|---|---|---|
| mesh, stable, unlimited cables | 5.0 µs | 12.5 µs | 56 µs | pool |
| mesh, stable, limited cables | 3.6 µs | 12 µs | 39 µs | reuse |
| mesh, varying inputs, unlimited | 3.1 µs | 13 µs | 100 µs | pool |
| wiring, varying inputs, normal capacity | 0.6 µs | 12 µs | 154 µs | pool / tree check |
| wiring, varying inputs, **overloaded** | 136 µs | 3.1 ms | 3.2 ms | constrained → degraded at 10k |
| mesh, varying inputs, **overloaded** | 284 µs | 2.2 ms | 6.8 ms | constrained → degraded |
| mesh, a bridging switch toggled **every tick** (split + merge) | 47 µs | 229 µs | 2.1 ms | pool + recompile |
| wiring, one connection toggled every tick + varying inputs | 4.8 µs | 21 µs | 0.95 ms (p50 145 µs) | pool + recompile |

Steady-state ticks allocate about 400 bytes per tick. Recompiling a network allocates memory
proportional to its size (about 9 MB per tick when a 10 000-node network is recompiled every tick).
Full figures, including p50, p95 and max, are in docs/TESTING.md §7.

## 12. Engine limitations

- **Overloaded mesh-like networks are the expensive case.** When limits bind across a large,
  highly meshed network, the constrained router needs several max-flows. Above the work budget the
  network runs in degraded mode with approximate priorities. Typical cost in the benchmark is
  3–7 ms per tick at 10 000 nodes.
- Fairness under binding limits is proportional per step plus re-sharing. It is not exact max-min
  fairness when consumers sit behind different bottlenecks.
- Losses use the cheapest route from the nearest supply, not the routed path.
- Recompiling a very large network allocates memory proportional to its size.
- The engine is single-threaded by design (determinism). Networks are independent and could be
  solved in parallel later if measurements require it.

## 13. World integration (M3)

### 13.1 Components
- `EnergyWorld` (mod, one per server, created with the `DeviceManager` when the overworld loads,
  dropped when the server stops) owns the server's only `EnergyGrid`, for all dimensions.
- `DeviceManager` gained a **live-host listener** (`addLiveListener`) and `liveHost(id)`. Every change
  of a device's live host (bound, bound again with fresh capabilities, removed, unloaded, orphaned,
  lost) calls the listener synchronously, and the listener only records the id as *dirty*. No other
  device-registry behaviour changed.
- Hosts are found **only through capabilities**. The energy world knows no block classes. Optional
  host interfaces add what capabilities cannot express:
  - `EnergyNodeHost`: which faces connect;
  - `EnergySwitchHost`: `switchClosed()`;
  - `EnergyBreakerHost`: `breakerSettings()` and the persistence spec;
  - `EnergyMirrorHost`: client-visible block state.

### 13.2 How blocks map to the graph
| Live host of an ACTIVE device exposes | Grid node |
|---|---|
| `nextech:energy_connector` | `CONNECTOR`, or `SWITCH` if the host implements `EnergySwitchHost`, or `BREAKER` if it implements `EnergyBreakerHost` |
| any of `nextech:energy_producer` / `_consumer` / `_storage` | one `DEVICE` node with those roles |
| a connector **and** endpoints | `DEVICE` (devices never relay energy). A warning is logged once |
| none of them | no node |

- **Connections:** two nodes connect when their blocks are face-adjacent in the same dimension and
  both accept that face (`EnergyNodeHost.energyFace`, default: every face). Connector channel
  compatibility still applies (`canConnect`). Each connection has no limit of its own. The connectors'
  capacities limit the flow.
- Adjacency is looked up only in `EnergyWorld`'s **own index of loaded, active nodes**
  (dimension + block position). The world is never read to find neighbours, so no chunk is ever loaded.
- **Invariants** (checked by `EnergyWorld.verify()` and `/nextech energy verify`):
  - at most one node per device id and per block position, and the three indexes (id, position,
    grid node id) agree with the grid's node count;
  - every node's host is the live host of an ACTIVE device in a loaded chunk;
  - links are symmetric and only between adjacent nodes. Every allowed adjacent pair is linked;
  - every live storage device's node uses the one cached storage object of its id.
- **Hidden cables** (§13.9) are `CONNECTOR` nodes without a device; they connect only on the sides their cell links.

### 13.3 Tick ordering
All NexTech work runs in `END_SERVER_TICK`, in the fixed `TickPhase` order (ARCHITECTURE.md §11):

| # | Phase | Energy work | May change the grid? |
|---|---|---|---|
| — | vanilla tick (before) | block placement/removal, chunk load/unload, player use, commands. NexTech only **marks devices dirty** or queues hosts. Breaker trip/reset requests are persisted at once | no |
| 1 | LIFECYCLE | `DeviceManager.tick()`: pending hosts are bound (capabilities built, battery storage taken from the cache or the store), chunk validation, liveness sweep. Live-host changes mark devices dirty | no |
| 2 | TOPOLOGY | `EnergyWorld.tickTopology()`: (1) solar panels whose turn it is read the daylight (each once a second, spread over the ticks); hosts that were removed in any way marked themselves dirty (`DeviceHostBlockEntity.setRemoved`); (2) switches whose host state differs from the grid become dirty; (3) due automatic breaker resets; (4) dirty devices in UUID order: removed, added or rebuilt, switch/breaker state applied, six connections re-checked; (5) storages of devices that are no longer live are written to the store and evicted | **yes, only here** |
| 3 | POWER | `EnergyWorld.tickPower()`: `EnergyGrid.tick()` (split checks, recompilation of changed networks, allocation, §6), then automatic breaker trips are persisted | engine-internal only (an automatic trip opens the breaker from the next tick) |
| 4 | SYNC | `EnergyWorld.tickSync()`: block-state mirrors that changed are written (flag `UPDATE_CLIENTS`) | no |
| — | `BEFORE_SAVE` | `EnergyWorld.flushAll()` writes live storage charge into the store, before vanilla writes the saved data and before the known-good copies are refreshed | no |

So every POWER phase sees the world's topology at the end of the same tick. A cable broken, a
switch opened or a chunk unloaded during tick *t* stops energy in tick *t*'s POWER phase.

### 13.4 Chunk lifecycle
- **Unload:** the device manager marks the chunk's devices DORMANT (M1). Their nodes are removed in
  the next TOPOLOGY phase, which splits networks at the border. Storages are written to the store and
  evicted. Neighbours in loaded chunks lose those connections. **Nothing is force-loaded**, and an
  unloaded device is an open circuit (R3).
- **Missed unload or silent removal:** a removed block entity is flagged by vanilla at once
  (`isRemoved()`), so its node is dropped in the next TOPOLOGY phase, before the M1 liveness sweep
  orphans the record. A host replaced at the same position always replaces the node.
- **Reload:** chunk validation re-binds the hosts with their saved UUIDs (M1). Each becomes dirty,
  its node is added and connected to every active neighbour, including neighbours across the chunk
  border, and its storage is restored from the store.
- **No duplicates:**
  - nodes are indexed by device id and by position, and adding a node first removes any node
    holding either;
  - a storage exists once per device id in `EnergyWorld`'s cache, so rebinding the same device
    returns the same object;
  - a copy (`/clone`) gets a new UUID (M1) and therefore an empty storage.

#### Battery banks
2 to 64 touching, loaded batteries with the same known owner (or all known to be unowned) are **one DEVICE
node** over a `StorageBank` (core): the members' storages keep the energy, the bank only sums and allocates.
The details are in docs/BATTERY_BANKS.md; what the grid sees:
- **One charge or discharge call per bank per tick**, already netted. Limits are the sums over the members that
  their modes allow (at most 64 × 512 = 32,768 FE/t); the bank splits the amount over its cells exactly (§6 there).
- **One edge per neighbour node,** however many faces touch it. A cable on any cell serves the whole bank.
- **Two banks never exchange energy** (storage never charges from storage), so touching banks of two owners stay
  apart even when cables join them.
- **`BatteryBanks` groups cells in TOPOLOGY.** Group walks stop at 65 cells and share a budget of 4,096 visits per
  tick; a cell that leaves or changes owner leaves its bank at once, a merge waits for its walk. Nothing about
  membership is saved, and no chunk is loaded for it.

| Group status | When | Grid |
|---|---|---|
| SINGLE | one cell | its own node |
| PENDING | waiting for its walk | as before the change |
| COMPLETE | 2–64 cells, every neighbour known | one bank node |
| PARTIAL | a member faces an unloaded chunk or an unbound battery | one bank node over the loaded members |
| OVERSIZED | more than 64 loaded cells | every cell its own node (red rings) |
| OWNERSHIP_UNKNOWN | the owner was lost (DATA_SYSTEM.md §7.4) | its own node, never grouped |

### 13.5 Persistence ownership
| State | Authoritative while the device is live | While it is not live | Written |
|---|---|---|---|
| Battery charge | the `SimpleEnergyStorage` in `EnergyWorld`'s cache (keyed by UUID) | device state store | `BEFORE_SAVE` (every save, autosave and stop) and when the device stops being live (then evicted). Never written for a removed device |
| Breaker trip state | device state store | device state store | at once on every trip, reset or automatic reset |
| Switch state | switch block state (`closed`) | same (chunk data) | by vanilla with the chunk |
| Topology, flows, overload counters | `EnergyGrid` (memory) | — | never (rebuilt; an overload counter restarts at 0 after a rebuild) |
| Client-visible mirrors (`lit`, `charge`, `active`, `tripped`) | derived from the above in SYNC | saved with the chunk, rewritten on the next SYNC | — |

Block-entity NBT holds no energy: `nextech:device_id`, `nextech:host_version` and the claims named below. A crash
between two saves loses the battery charge changes since the last save, as vanilla loses block
changes since the last save. A battery placed from a charged item also keeps the item's claim id in its
block entity (`BatteryClaims` holds the energy, DATA_SYSTEM.md §7.3), and every host its placement claim.

### 13.6 Breakers
- **Limit:** the breaker's connector capacity (`energy.breakerCapacity`, default 1024 FE/t) is a hard
  transfer limit while it is closed.
- **Overload detection:** after each POWER phase the engine compares the breaker's routed load with
  `energy.breakerTripThreshold` (default 512 FE/t). A load **≥ threshold** counts as an overloaded
  tick. A load below it resets the counter to 0. The threshold is part of the engine's
  "smallest limit", so whenever the load could reach it the network is routed and the load is
  measured (§5.3, §8).
- **Trip timing:** after `energy.breakerTripTicks` (default 20 = 1 s) **consecutive** overloaded ticks
  the breaker trips at the end of that POWER phase. The trip is persisted (`overload`, game time, load)
  and carries nothing **from the next tick on**. Tested: it trips after exactly 20 overloaded ticks.
- **Manual trip:** sneak-use with an empty hand, or `/nextech energy breaker <pos> trip` (`manual`).
- **Manual reset:** use a tripped breaker, or `/nextech energy breaker <pos> reset`.
- **Applying changes:** trips and resets are persisted at once and applied to the grid in the next
  TOPOLOGY phase.
- **Per-breaker settings** (`BreakerConfig`, set in the Devices app by the owner or an operator, through
  `EnergyWorld.configureBreaker`, the only setter): trip threshold 16 FE/t up to the breaker's capacity
  (stored up to 10⁹; the threshold applied is never above the capacity, so a breaker always protects);
  reset policy manual or automatic; automatic delay 20–72,000 ticks; attempts 1–10. A breaker nobody
  configured uses `BreakerConfig.serverDefault()`: `energy.breakerTripThreshold` (512), automatic only if
  `energy.breakerAutoResetTicks` > 0 (with that delay; else 200 ticks), 3 attempts. A new threshold
  reaches the grid at once (`EnergyGrid.setBreakerSettings`).
- **Automatic reset** (TOPOLOGY phase, loaded breakers only; game time): an overload trip under the
  automatic policy plans an attempt at `trippedAt + delay` (`reset_at`). When it is due, the load the
  breaker would carry is estimated from last tick's reports of the networks on its sides
  (`EnergyWorld.estimateBreakerLoad`: for each pair of sides, the generation one offered but did not use
  against the other's unmet consumer requests plus its storages' remaining charge room; the largest).
  If that is still ≥ the threshold the attempt is **deferred** (counted, the next one a delay later; no
  transition, no event); otherwise the breaker **closes** (counted; one reset event). A trip within
  `STABLE_TICKS` (1,200 ticks) of the last automatic reset continues the episode; one later starts a new
  count. When the attempts are used up the breaker is **locked out**: tripped, nothing planned, until a
  reset by hand (player, command, Devices app, automation), which also clears the count. A battery's
  possible output is not in the estimate, so an overload fed by batteries closes the breaker and trips
  again; the attempts bound that. Manual trips never reset by themselves. An unloaded breaker is not
  in the grid, so nothing is attempted while it is dormant; a due attempt runs (with the load re-check)
  when it is loaded again. Game time is saved with the world, so a restart neither advances nor
  repeats an attempt. (Before per-breaker settings, `energy.breakerAutoResetTicks` closed every
  overload-tripped breaker after the delay without a load check or limit; such servers now get the
  checked, bounded behaviour with the same delay.)
- **Client view:** the `tripped` block state only mirrors the store. Editing it does not trip or
  reset the breaker. It is restored in the next SYNC phase (tested).
- **Settings changes:** a breaker's own settings apply at once. A change of the server config applies
  to breakers without their own settings when they join the grid (placed, loaded or after a restart).

### 13.7 Switches
- The `closed` block state is the switch state. An open switch is removed from the topology. It splits
  its network if it was a bridge, or removes one path if parallel paths exist (engine §8), so energy
  cannot cross it (tested: networks separate, nothing delivered).
- **Changing it:** a player uses the switch, or `/nextech energy switch <pos> open|close` uses the same
  code path.
- Any other change of the block state (`/setblock`, structures) is detected in the next TOPOLOGY
  phase, because the energy world compares every switch node with its host each tick.
- New switches are placed **open**, like a lever.

### 13.8 Debug commands (permission level 2)
| Command | Shows | Mutates? |
|---|---|---|
| `/nextech energy stats` | node, network, pending and cached-storage counts; last-tick totals; rebuilt and degraded network counts; phase timing (mean/max over 200 ticks, max since start); topology changes, automatic trips, endpoint faults | no |
| `/nextech energy networks [page]` | every network simulated last tick: nodes, solver path (pool, reused, routed, constrained, degraded), produced, consumed/requested, storage in/out, losses | no |
| `/nextech energy network <pos>` | membership by kind, smallest connector limit, stored/capacity, solver path and degraded status, full accounting (offered, produced, requested, consumed, unmet, storage in/out, losses, balanced) | no |
| `/nextech energy node <pos>` | device id and type, kind, network, connections per face, transfer limit and channel, switch state, breaker state, trip reason, tick and load, last-tick breaker load and trip rule, producer/consumer flows, battery charge/capacity (this cell) and last exchange (whole bank), and the battery's bank | no |
| `/nextech energy claims …`, `/nextech energy strand …` | charged-item claims and energy without a live battery (docs/BATTERY_BANKS.md §10) | `give`, `restore`, `purge` and `reclaim`; logged |
| `/nextech energy verify` | the invariants of §13.2 and of battery banks | no |
| `/nextech energy switch <pos> open\|close` | — | yes, through the switch's own code path. Logged to operators |
| `/nextech energy breaker <pos> trip\|reset` | — | yes, through `EnergyWorld.tripBreaker/resetBreaker` (the same path as a player). Logged to operators |

The inspection commands only read state (tested: no topology change, no energy change, no extra
tick). Using an energy block with an empty hand sends the same node view to that player
(`DeviceSnapshotPayload`).

### 13.9 Hidden energy cables (H4, 2026-12-23)
An energy cable is a cell in the chunk's `nextech:cables` attachment (NETWORK_SYSTEM.md §17.12): a kind (copper,
reinforced or another mod's, NETWORK_SYSTEM.md §17.16) and a mask of linked sides. It is not a block and not a device: no UUID, no registry record, no owner.
- **One node per cell**, at most one energy cell per position, up to six links (branches are allowed). Two cells connect
  when both link each other; a cell and a device when the cell links the device and the device accepts that face.
- **Laying** (NETWORK_SYSTEM.md §17.15): a single cell links every energy cell and device it touches; a route links only its ends.
- **A newly placed device** links to the cells it touches. Loading or repairing a device never adds a link. A device
  placed where a cell lies takes its place: the cell drops as an item and its neighbours lead to the device, so
  a switch or breaker set on a cable interrupts it.
- **Chunks:** cells enter the grid with their chunk and leave with it; a link into an unloaded chunk stays saved.
- **Old cable blocks** become cells in the TOPOLOGY phase, at most 256 per tick: the tier, the sides saved in the block
  state and those of present neighbours are kept; nothing drops. **This cannot be undone, and an older build treats
  these chunks' cable data as damaged.** Where the cell cannot be written (damaged data, a full chunk), the block stays and works.
- **Consequence for the laptop apps:** cables have no owner, so the Energy app and Device Manager no longer count or list
  them (*Isolated cable run* included). A device's grid page still counts the cables of its grid; the analyzer reads any cable.

## 14. First content (M3)
| Block | Device type | Role | Values |
|---|---|---|---|
| Generator | `nextech:generator` | producer | up to 128 FE/t while fuelled. Burns vanilla furnace fuel: burn ticks × 80 FE (coal 128,000 FE), store up to 2,560,000 FE in its device state (`GeneratorState`). Only the energy the grid takes is burned. Fuel by use (sneak: as many as fit; a lava bucket gives the bucket back), by hopper (Fabric item transfer, insert only), or `/nextech energy fuel <pos> [FE]`. `active` mirrors "energy taken last tick" |
| Battery modes | `nextech:battery` | storage | `StorageMode` BOTH / INPUT_ONLY (charge only) / OUTPUT_ONLY (discharge only) / DISABLED; the grid's charge and discharge limits are 0 where the mode forbids; saved as `mode` in the battery's `EnergyStorageState` (absent in older data: BOTH); sneak-use cycles it, the Device Manager sets it, both for one cell; the Device Manager's "Set whole bank" and the `BATTERY_BANK` action set every cell (`BankModes`) |
| Comparator output | `nextech:battery`, `nextech:generator` | redstone | `EnergyDeviceBlock.comparatorSignal(have, max)`: 0 only when empty, 15 only when full, `1 + 14·have/max` (at most 14) between; battery: charge/capacity of its bank (its own when single, OVERSIZED or of unknown ownership; the loaded cells' when PARTIAL), generator: fuel/`MAX_FUEL`; an unbound device reads 0; the device's `mirror` (SYNC phase) notifies comparators once per change of the value (`ComparatorOutput`, loaded chunks only) |
| Connectivity diagnostics | all energy nodes | read only | `EnergyDiagnostics.trace(world, node)`: bounded walk (4,096 nodes) over `Node.link` and `networkOf`; power sources are generators, solar panels and batteries; edges where a face points into an unloaded chunk or a dormant device; used by the Energy app and the Network Analyzer, never by the simulation |
| Redstone control | `nextech:power_switch`, `nextech:generator` | redstone | block state `redstone` = `RedstoneControl` (`ignore` default, also for older chunks; `on_when_powered`; `off_when_powered`) and `powered` (the last input, `hasNeighborSignal`); `neighborChanged` and a tick after placement update `powered`; unless ignored, a change sets the switch (`PowerSwitchBlock.setClosed`) or generator (`GeneratorBlockEntity.setEnabled`, stored at once); `setRedstone` applies the current input at once; sneak-use with an empty hand cycles it; the Device Manager sets it (owner or operator); an automation's REDSTONE action sets it through the same `setRedstone` (owner or operator, re-checked at each run); a switch's transitions (and a breaker's trips and resets) can start automations (ON_SWITCH, ON_BREAKER; COMPUTER_SYSTEM.md) |
| Solar Panel | `nextech:solar_panel` | producer | up to 32 FE/t: `32 × daylight / 15`, where daylight is what a vanilla daylight detector would read above the panel (sky light minus rain/thunder darkening, shaped by the sun angle; 0 in dimensions without sky). Read on the server once a second; nothing stored. `active` mirrors "has daylight" |
| Router / Switch / Access Point / Terminal | `nextech:router` … | consumer | 8 / 2 / 6 / 1 FE/t (rebalanced 2026-12-10 from 16 / 4 / 12 / 0), **priority 10, all-or-nothing**. Not fully supplied: offline on the network (`NetworkEngine.setOnline(false)`, as for an unloaded chunk: configuration, cables, wireless settings and address reservations kept) and `powered=false` (dark lights); back online when supplied |
| Server (M11) | `nextech:server` | consumer | 12 FE/t, priority 10, all-or-nothing like the network devices above; without it the server is offline and answers nothing (settings kept) and its front lights are dark. M11.3: it can expose its owner's switches (on/off, redstone mode), generators (enable/disable, redstone mode), batteries (mode) and breakers (reset/trip) to laptops with CONTROL access; each operation is the device's own (COMPUTER_SYSTEM.md §2.12) |
| Battery | `nextech:battery` | storage (`SimpleEnergyStorage`) | 100 000 FE, 512 FE/t in and out, lossless. The block state mirrors what it shows: `charge` 0–8 (its part of the gauge over its bank's height, or its own when it works singly), a flag per face joined to its bank, and `fault` in a group over 64 cells (docs/BATTERY_BANKS.md §5.2) |
| Copper Cable | `nextech:copper_cable` | connector | 256 FE/t |
| Reinforced Cable | `nextech:reinforced_cable` | connector | 4 096 FE/t |
| Electric Lamp | `nextech:electric_lamp` | consumer | 32 FE/t, priority 0, partial delivery allowed. `lit` (light 15) when fully served |
| Power Switch | `nextech:power_switch` | switch | 4 096 FE/t while closed |
| Circuit Breaker | `nextech:circuit_breaker` | breaker | 1 024 FE/t limit, trips at ≥ 512 FE/t for 20 ticks (config) |
| Automation actions on energy devices | switches, generators, batteries, breakers | automation | immediate or after a delay (COMPUTER_SYSTEM.md): the same setters at the moment the action runs, the target checked then; a delayed switch or breaker change is still the automation's own change |
| Automation conditions | power switches, batteries, presence sensors, circuit breakers, generators | read only | an automation's conditions (one or two, both must hold) read a switch's closed state, a battery's stored/capacity, a sensor's reading, a breaker's saved trip state or a generator's stored fuel against `MAX_FUEL` (not its output) when the action is about to run; nothing is written, no event is sent |
| Presence Sensor | `nextech:presence_sensor` | consumer | 2 FE/t, priority 0. Powered = fully served by the grid in the last 2 ticks (its `onReceived`); only then does it read, every 10 ticks, the players of its own level within its radius (`PresenceSensorState`, 1–32, default 8, device state; a sphere around the block centre, boundary included; spectators skipped; mobs and other entities never looked at; no chunk read or loaded). Block state `active` (powered, reading) and `present` (redstone 15 on every side, weak); written only when they change, with neighbour updates only when `present` changes. Unpowered: both false, no event; the first reading after placement, load, power restored or a radius change is a baseline. Nothing about players is stored |

- **Extensibility:** a new cable tier is a `CableTier` constant plus a block registration. A new
  machine is a `DeviceHostBlockEntity` that declares and exposes energy capabilities, optionally with
  `EnergyMirrorHost`. Addons do the same through the `nextech` plugin entrypoint. No change to
  `EnergyWorld` is needed.

### 14.1 Machines (M13)

| Block | Device type | Takes | Does |
|---|---|---|---|
| Electric Furnace | `nextech:electric_furnace` | 96 FE/t | every smelting recipe, 48 FE per tick of its furnace time: twice as fast as a furnace at full power, 9,600 FE for a usual item (coal: about 13) |
| Crusher | `nextech:crusher` | 64 FE/t | recipes of type `nextech:crushing`: raw iron, gold and copper to 2 dusts, cobblestone to gravel to sand, a bone to 5 bone meal |
| Charging Pad | `nextech:charging_pad` | 256 FE/t | fills the laptop on it (120,000 FE, about 24 seconds from empty) |

- **Energy, not time:** a recipe costs FE. With less power a machine is slower; without power it keeps its progress.
- **Hoppers:** into furnace and crusher from the top and sides, out below. The pad gives a laptop to a hopper only when it is full.
- **Saved with the block:** items, progress, experience, on/off. Breaking a machine drops its items.
- **`Machine` capability** (`NexTechCapabilities.MACHINE`, API 0.5): on/off, redstone mode, a status line. The Devices and Energy
  apps, the `MACHINE` and `REDSTONE` automation actions and the server controls use only this, never a class of the
  three machines, so an addon's machine works in all of them.
- **Crushing recipes are data:** `{"type": "nextech:crushing", "ingredient": …, "result": {"id": …, "count": 2}, "energy": 12800}`;
  `energy` is optional (default 12,800 FE).
- **Charging:** the pad knows no item, only registered `Charger`s (internal until M14). Energy goes into the laptop's stored
  state once a second and whenever the laptop leaves. A laptop never used gets its own identity with the first charge; an outdated copy is refused.

### 14.2 Twin and quad generators

| Size | Blocks | Output | Fuel store | Good pulls to start |
|---|---|---|---|---|
| Generator | 1 | 128 FE/t | 2,560,000 FE | none |
| Twin Generator | 2 side by side | 320 FE/t | 5,120,000 FE | 3 |
| Quad Generator | 2 wide, 2 high | 800 FE/t | 10,240,000 FE | 5 |

- **Forming:** the block state `part` (`GeneratorPart`, default `single`) says what is built. `EnergyWorld` builds the biggest shape that fits
  only when a generator is placed, or from what is left when one is broken; so generators of older worlds stay as they are. Same facing
  and same owner are required.
- **One device:** all cells share one grid node and one `GeneratorGroup` (the producer). The oldest cell leads: its device stands for all.
  The others store it as `lead` in their `GeneratorState` and are left out of `Site.nearby`, so the laptop apps, server controls and
  automations offer one device, also while the chunk is unloaded.
- **Fuel** is pooled and stored evenly over the cells; a broken block takes its share with it. 1 FE of fuel stays 1 FE of energy.
- **Starting:** `GeneratorStarter` runs on the server. The client sends the tick it saw; it counts if it is at most 12 ticks old. `started` ends
  when the fuel is used up or a block is added or removed; switching off (hand, redstone, automation) keeps it.
- **Chunks:** a generator across a chunk border gives nothing until all of it is loaded, and then goes on.

### 14.3 Slanted solar panels

The block state `slope` (`SolarSlope`, default `flat`) is set at placement from straight, upright stairs below: the side they rise to. The panel lies at
45 degrees and joins with panels of the same slope beside it and one step up or down the roof (checked once a second). Output is that of a flat panel.

## 15. Performance in the world
See TESTING.md §7.2 for the measured figures (dedicated server, large grid of about 4 300 energy
blocks) and the method.

What keeps a server with many large factories fast, so that nobody undoes it by accident:

- **Read, solve, apply.** `EnergyGrid.tick` first asks all devices, then solves the networks, then gives out the results. Solving uses only
  numbers of its own network. From 4,000 nodes on, the networks are solved on several threads; the results are the same to the last FE
  (`networksSolvedAtOnceGiveTheSameAsOneAfterTheOther`). Devices are only ever called on the server thread.
- **Nobody is looked at just in case.** A removed host reports itself. A mirror whose block changes only now and then says so
  (`EnergyMirrorHost.mirrorsEveryTick`), and calls `EnergyWorld.mirrorSoon` when it is due. The solar panels do it like this and have no block entity ticker.
- **No searching in the tick.** The SYNC phase holds a `EnergyGrid.Handle` to each node.
- **A laptop's view asks for each battery bank once** (`EnergyWorld.reading`), however many batteries it lists.
- **Saving:** ownership data is kept in order, with what is written for it. Only what changed is encoded again.

## 16. Known limitations
- **Unloaded chunks are open circuits.** A grid spanning unloaded chunks splits, and devices in
  unloaded chunks neither produce nor consume (by design, no force-loading).
- **A battery removed without a drop loses its charge** (creative break, a failed explosion roll, `/setblock`,
  `/fill`); the log names the amount. Otherwise the drop carries it (docs/BATTERY_BANKS.md §3).
- **A charged item gives its energy at most once.** A crash can strand the energy in the device state file until
  an operator reclaims it (docs/BATTERY_BANKS.md §4.3, §10).
- Battery charge changes since the last save are lost on a crash (like vanilla block changes).
- Breaker settings are read when the breaker joins the grid. Config changes do not affect breakers
  already in the grid.
- An overload counter restarts when a breaker's node is rebuilt (for example after a chunk reload).
- `/nextech energy network` and `verify` walk all nodes (debug only).
- Mirrors are block states: a battery's gauge has 8 steps per layer of its bank, and exact values need
  inspection or commands.
- Pistons cannot move energy blocks (`PushReaction.BLOCK`), because a moved host would get a new identity.
- The two-client multiplayer check is a manual procedure (TESTING.md §6). See TESTING.md §8 for
  whether it has been run.
