# NexTech — Technical Architecture

Status: **Approved foundation. M0, M1, M2 and M3 implemented, tested and accepted. M4 completed,
accepted and formally closed. M5 plan approved (docs/NETWORK_SYSTEM.md §17); M5.1 and M5.2
accepted; M5.3.1 (cable core) implemented and awaiting review; later steps not yet authorized** (see ROADMAP.md,
docs/TESTING.md).
Last updated: 2026-12-10

Detailed subsystem documents:
[DEVICE_API](docs/DEVICE_API.md) · [DATA_SYSTEM](docs/DATA_SYSTEM.md) · [POWER_SYSTEM](docs/POWER_SYSTEM.md) · [FLUID_SYSTEM](docs/FLUID_SYSTEM.md) ·
[NETWORK_SYSTEM](docs/NETWORK_SYSTEM.md) · [COMPUTER_SYSTEM](docs/COMPUTER_SYSTEM.md) ·
[ASSET_PIPELINE](docs/ASSET_PIPELINE.md) · [TESTING](docs/TESTING.md)

---

## 0. Project identity and toolchain

| | |
|---|---|
| Project | NexTech (never "NextTech") |
| Mod id | `nextech` |
| Maven group / base package | `dev.nextech` |

### 0.1 Verified toolchain (2026-12-09)

| Component | Pinned version | Verification |
|---|---|---|
| Minecraft | **1.21.9** | Fabric meta `/v2/versions/game` |
| Java | **21** (`options.release = 21`) | local OpenJDK 21.0.13 |
| Fabric Loader | **0.20.1** | latest *stable* in Fabric meta. Java 8 bytecode, so it runs on 21 |
| Fabric API | **0.134.1+1.21.9** | newest `+1.21.9` artifact on maven.fabricmc.net |
| Fabric Loom | **1.17.21** (`net.fabricmc.fabric-loom-remap`) | see 0.2 |
| Gradle wrapper | **9.5.1**, with `distributionSha256Sum` pinned | exists on services.gradle.org. Loom 1.17 needs ≥ 9.5.0 |
| Mappings | **Mojang official** (`loom.officialMojangMappings()`) | the only Yarn build for 1.21.9 is `+build.1`, Yarn ends after 1.21.11, and Mojang names ease a port to unobfuscated 26.x |
| JUnit | 5.14.5 | Maven Central. Fabric Loader JUnit 0.20.1 for tests that need Minecraft classes |

### 0.2 Why Loom 1.17.21 + Gradle 9.5.1 (not 1.19.7 + 9.8.2)
The pre-approval draft named Loom 1.19.7 with Gradle 9.8.2, taken from the *current* Fabric
template. Checking the published Gradle module metadata showed that **Loom 1.18.x and 1.19.x
require a Java 25 JVM to run Gradle** (`org.gradle.jvm.version: 25`). That conflicts with the
Java 21 requirement. Loom 1.17.x is the newest line that runs on Java 21. Fabric's own
`fabric-example-mod` branch `1.21.9` used exactly **Loom 1.17 + Gradle 9.5.1** (commits from
June–September 2026), which makes this a known-compatible, stable pairing. The release `1.17.21`
is pinned rather than the template's `-SNAPSHOT`.

### 0.3 Build environment note
Loom downloads Minecraft from `piston-meta`/`piston-data.mojang.com` and `libraries.minecraft.net`.
During M0 those domains were blocked by the local DNS resolver and had to be unblocked. The first
build on any machine needs them reachable.

---

## 1. Architectural principles

1. **Simulation logic is plain Java.** `nextech-api` and `nextech-core` have **no** Minecraft,
   Fabric or third-party dependencies. The compiler enforces this, they are unit-testable in
   milliseconds, and they can be ported.
2. **A device is not a block entity.** A device is a registry record with a permanent UUID. A
   block entity is only its *host* and stores nothing but the id.
3. **Engines know capabilities, never device classes.**
4. **The server is authoritative.** All simulation runs on the logical server. Clients render and
   send requests, and the server validates everything.
5. **Incremental, dirty-tracked work.** Nothing walks the whole world, and no chunk is ever loaded
   just to validate data.
6. **Every persisted structure** has a schema version, validation, migration, error recovery and
   quarantine. Nothing is discarded silently.
7. **Extension through explicit points:** the `nextech` plugin entrypoint, registries,
   capability keys and events. Addons never need mixins into NexTech.
8. **Determinism:** fixed tick phase order, canonical iteration order, no reliance on
   `HashMap` order where the outcome depends on it.

---

## 2. Modules

```
NexTech/
├── settings.gradle / build.gradle / gradle.properties
├── nextech-api/     java-library, pure Java     → artifact dev.nextech:nextech-api
├── nextech-core/    java-library, pure Java     → artifact dev.nextech:nextech-core (internal)
├── nextech-mod/     Fabric Loom                 → the mod jar "nextech" (bundles api + core, jar-in-jar)
├── nextech-oil/     Fabric Loom                 → a mod of its own, "nextech_oil"; uses NexTech like any addon
│   ├── src/main      common/server-safe code
│   ├── src/client    client-only code (Loom split source sets)
│   ├── src/test      JUnit with Minecraft classes (Fabric Loader JUnit)
│   └── src/gametest  Fabric GameTests (not shipped)
├── design/blockbench/
├── docs/  scripts/
```

```mermaid
graph LR
  MOD[nextech-mod<br/>Fabric integration] --> CORE[nextech-core<br/>pure Java logic]
  MOD --> API[nextech-api<br/>pure Java contracts]
  CORE --> API
  CLIENT[nextech-mod client source set] --> MOD
  ADDON[third-party addon] --> API
  ADDON -. base classes .-> MOD
```
- **nextech-api**: interfaces, value types, events, registries, the plugin entrypoint, the
  compatibility contract (docs/DEVICE_API.md §7).
- **nextech-core**: reusable domain implementations (device registry, event bus, registries,
  capability containers, migration chain, config spec). Internal, so addons should not depend on it.
- **nextech-mod**: Fabric glue, block entities, persistence, commands, payloads, content, client.
  It also hosts the Minecraft-facing extension base classes (`DeviceHostBlock`,
  `DeviceHostBlockEntity`, `DeviceStateSpec`).
- No circular dependencies. Client classes cannot be reached from common code.

---

## 3. Package structure

### Implemented (M1, M2, M3)
```
nextech-api   dev.nextech.api
  ApiVersion, NexTechApi, NexTechServices
  id/          NamespacedId
  device/      DeviceId, DeviceLocation, DeviceType, DeviceInfo, DeviceStatus, OrphanReason,
               DeviceDirectory, DeviceLifecycleEvent (sealed)
  capability/  CapabilityKey, CapabilityContainer, DeviceDiagnostics, NexTechCapabilities
  energy/      EnergyProducer, EnergyConsumer, EnergyStorage, EnergyConnector, EnergyTransferService, EnergyUnits  (M2)
  registry/    Keyed, Registry
  event/       EventBus
  plugin/      NexTechPlugin, NexTechRegistrar

nextech-core  dev.nextech.core
  device/      DeviceRegistry, DeviceRecord, HostReport, HostResolution, ChunkKey
  registry/    SimpleRegistry
  event/       SimpleEventBus
  capability/  SimpleCapabilityContainer
  data/        Migration, MigrationChain, MigrationException
  config/      ConfigSpec, ConfigValue
  energy/      EnergyGrid, SimpleEnergyStorage, StorageMode, DeviceEndpoints, BreakerSettings, reports  (M2)
               internal: CompiledNetwork, NetworkSolver, FlowNetwork, GridNode/Link/Network
  network/     NetworkEngine, NetworkSnapshot, RestoreReport, NetworkLifecycle, ...   (M4)

nextech-mod   dev.nextech.mod
  NexTech (entrypoint), NexTechRuntime, NexTechLog
  config/      NexTechConfig (JSON file)
  platform/    Ids, NexTechServicesImpl, tick/{TickPhase, ServerTickPipeline}
  device/      DeviceManager (+ live-host listener, M3), DeviceHostBlock, DeviceHostBlockEntity
  device/persist/  DeviceRegistrySavedData, DeviceRecordNbt
  device/state/    DeviceStateSavedData, DeviceStateSpec
  persist/     DataFiles (known-good copies, backups), Quarantine
  energy/      EnergyStorageState (M2); EnergyWorld, BreakerState, EnergyDescriber,
               EnergyNodeHost / EnergySwitchHost / EnergyBreakerHost / EnergyMirrorHost   (M3)
  network/     NetworkStateSavedData, NetworkStateNbt, NetworkWorld   (M4.5)
  sync/        DeviceSnapshotPayload (REAL Minecraft networking)
  command/     NexTechCommands, EnergyCommands (M3)
  content/     NexTechBuiltinPlugin, NexTechContent, diagnostic/ (DEV ONLY),
               energy/ (M3: EnergyContent, EnergyDeviceTypes, CableTier, generator, battery, cables,
                        electric lamp, power switch, circuit breaker blocks and block entities)
dev.nextech.client   NexTechClient (client source set)
```

### Planned (later milestones)
```
core:  network/  security/  automation/  computer/   (energy/ and network/ stay separate: no shared graph package)
api:   network/ data/ control/ security/ automation/ ui/ (capability interfaces and contracts)
mod:   network/ data/ security/ automation/ ui/ + client ui toolkit, desktop, apps
```
Naming rules: no `I` prefix. `*Engine` = pure-Java facade in core. `*World`/`*Manager` = per-server
adapter in mod. `*SavedData` = persisted store. `*Payload` = Minecraft packet. `network` packages =
NexTech's in-game device network, kept apart from `sync` (real Minecraft networking) on purpose.
(The older `Sim*`/`netsim` names belonged to the archived packet-simulator design.)

---

## 4. Device Engine (implemented)

Full contract: docs/DEVICE_API.md. Summary:

- **Identity:** `DeviceId` (UUID) is permanent. `DeviceRegistry` (core) decides which host owns
  which id, from facts reported by `DeviceManager` (mod).
- **Rules:** location is authoritative, so a copy elsewhere gets a new id even if the original is
  unloaded. One device per location (a displaced record → ORPHANED(REPLACED)). Missing records are
  repaired from hosts. Unloading never deletes. Chunk-load validation orphans missing hosts without
  ever loading chunks. A liveness sweep catches hosts removed with block flag 256. Explicit
  `relocate` supports moves between dimensions.
- **Lifecycle:** `ACTIVE ⇄ DORMANT`, `→ ORPHANED` (kept, reclaimable), deleted only on removal or purge.
- **Deferred reconciliation:** hosts queue themselves from `setLevel`/`loadAdditional`, and the
  queue is processed in the LIFECYCLE tick phase. This is needed because vanilla `/clone` calls
  `setBlock` (flags 816, which skip block-entity side effects) and only then `loadCustomOnly`.
- **Capabilities:** `CapabilityKey<T>` (typed, id-equal). `DeviceType` declares keys, and live
  containers reject undeclared ones. Lookup goes through `DeviceDirectory.capability(id, key)` (ACTIVE only).
- **Extension:** the `"nextech"` entrypoint (`NexTechPlugin`). NexTech runs its own plugin first,
  then the others in mod-id order, then freezes the registries.

```
 BlockEntity.setLevel / loadAdditional ──queue──▶ DeviceManager.pendingHosts
 ServerChunkEvents.CHUNK_LOAD ─(records in chunk?)─▶ pendingChunks (a set: once per tick)
 ServerChunkEvents.CHUNK_UNLOAD ──────────────────▶ registry.markDormant (immediate)
 ServerChunkEvents.CHUNK_LEVEL_TYPE_CHANGE:
     FULL+ → INACCESSIBLE ────────────────────────▶ same as CHUNK_UNLOAD
     INACCESSIBLE → FULL+ ─(records in chunk?)────▶ same as CHUNK_LOAD
 BlockEntity.preRemoveSideEffects ────────────────▶ registry.remove (immediate)
 END_SERVER_TICK → LIFECYCLE phase:
     reconcile pending hosts (budgeted) → validate pending chunks → liveness sweep (budgeted)
 DeviceRegistry ── events ──▶ DeviceManager: setDirty, state cleanup, logging ──▶ EventBus (addons)
```
A chunk whose ticket level rises above 33 becomes INACCESSIBLE (`getChunkNow` returns null) but stays
in memory until its level passes `ChunkLevel.MAX_LEVEL`. Only then does Fabric fire `CHUNK_UNLOAD`.
If it becomes FULL again first, the same block entities return and `CHUNK_LOAD` does not fire.
NexTech therefore treats crossing the FULL boundary as the unload and load for devices. This was found
by the dedicated-server script on 2026-12-09: a battery whose chunk returned from level 34 stayed DORMANT.


---

## 5. Energy Engine (core M2, world integration M3, both implemented)

**Architecture change (2026-12-09):** the realistic electrical model (voltage, current, resistance,
nodal analysis, AC, heat) was **cancelled**. NexTech uses a graph-based FE distribution engine.
The normative specification is **docs/POWER_SYSTEM.md**. In summary:

- **Units:** FE (`long`) and FE/t, so one engine step = one game tick = `R` FE moved at `R` FE/t.
  Hard limits keep every sum inside a `long`.
- **Model:** connectors (cables, distribution blocks), switches, breakers and devices (producer,
  consumer and storage roles) joined by connections. Devices never relay energy. A connector's
  capacity limits its total throughput.
- **Topology:** incremental. Merges relabel the smaller network, splits run one search over the
  affected network at the next tick, and only changed networks are recompiled (series runs
  collapsed into single edges).
- **Allocation:** priority tiers, producers before storage, proportional sharing within a tier,
  storage charging only from producer surplus, all-or-nothing consumers, optional transfer losses
  charged to the sender, and an exact balance audit every tick.
- **Limits:** the cheapest valid path is chosen per network per tick: shared pool (no limit can
  bind), reuse, spanning-tree check, one max-flow check, or the constrained router (lexicographic,
  push-relabel max-flow). A deterministic work budget bounds the cost, with a documented degraded
  mode beyond it.
- **API:** `EnergyProducer`, `EnergyConsumer`, `EnergyStorage`, `EnergyConnector` (capabilities
  `nextech:energy_*`) and an optional `EnergyTransferService` for interoperability. No third-party
  energy API is a dependency.

**World integration (M3, POWER_SYSTEM.md §13):**

```
 DeviceManager ──live-host listener (id only)──▶ EnergyWorld.dirty
 block break / chunk unload / bind (LIFECYCLE) ─┘        │
                                                         ▼ TOPOLOGY phase
   stale-host check (isRemoved) · switch check · auto-reset · dirty devices:
   capabilities → node kind; position index (loaded, active nodes only) → 6 face links
                                                         ▼ POWER phase
                            EnergyGrid.tick() (M2, unchanged) → breaker trips persisted
                                                         ▼ SYNC phase
                            block-state mirrors (lit / charge / active / tripped) → clients
 BEFORE_SAVE: live battery charge → DeviceStateSavedData (keyed by UUID)
```
- One `EnergyWorld` per server owns the only `EnergyGrid`. Hosts are found through capabilities.
  Switch and breaker roles, faces and client mirrors come from small optional host interfaces.
- Neighbours are looked up in the energy world's own index of loaded, active nodes. The world is
  never queried for adjacency, so no chunk is loaded.
- Persistence: battery charge (cache while live, store otherwise) and breaker state in the device
  state store. Switch state is the switch's block state. Topology is rebuilt, never saved.

---

## 6. Network Engine (simple global networking: M4.1–M4.6 implemented and benchmarked; M4 accepted and closed; M5.1 and M5.2 accepted, M5.3.1 cable core implemented, later M5 steps not implemented)

See docs/NETWORK_SYSTEM.md. This is a game-oriented message network, not a protocol simulator:
- **Engine:** pure Java, `dev.nextech.core.network.NetworkEngine`. Contracts are in
  `dev.nextech.api.network`.
- **Devices:** identified by their M1 `DeviceId` and declared through the `nextech:network_device`
  capability. Roles are ENDPOINT, BRIDGE and ROUTER.
- **Addresses:** IPv4, assigned automatically by a router's address manager or set statically.
  Router subnets are unique world-wide, and duplicates are prevented.
- **Connections:** abstract wired connections and simple wireless networks. Range comes from an M5
  callback.
- **Routing:** routers join networks, and routes are a fewest-routers BFS over a small graph of
  networks and routers, cached per routing domain. Messages reach any distance, chunk or dimension
  through router chains.
- **Messages:** bounded, checked at send time, delivered in order in the `NETWORK` tick phase with
  a clear result.
- **Access control:** simple allow/deny rules.
- **Persistence and availability (M4.5):** the durable configuration (`NetworkSnapshot`) is saved
  in one global store, `nextech_network.dat`, keyed by `DeviceId`, with the M1 conventions (schema
  version, migration, quarantine, known-good copy). Messages, handlers and routes are not saved.
  `NetworkLifecycle` maps M1 lifecycle events to online/offline/unregister; the engine never loads
  chunks.
- **Events (M4.5):** `NetworkEvent`s are posted on the NexTech `EventBus` once per tick in the
  `NETWORK` phase, only for real changes and in a fixed order (NETWORK_SYSTEM.md §9.0.4).
- **Performance (M4.6):** a change costs O(affected network or routing domain), never O(world).
  Lifecycle changes of a tick settle once. Route searches allocate nothing but their result.
  Benchmarked at 100, 1 000 and 10 000 devices and 1 000 routers (`networkBenchmark`,
  NETWORK_SYSTEM.md §10, TESTING.md §7.4).

Earlier, more advanced designs are archived in `docs/archive/` and are not planned.

---

## 7. Data Engine (implemented foundation)

See docs/DATA_SYSTEM.md. Key facts:

| Category | Store | Status |
|---|---|---|
| World-level device registry | `nextech_devices.dat` (global, in overworld data) | M1 |
| Individual device state and config | `nextech_device_state.dat` (global, keyed by UUID) | M1 |
| Battery charge, breaker trip state | device state store (`EnergyStorageState`, `BreakerState`) | M3 |
| Switch state | the switch block's `closed` block state (chunk data) | M3 |
| Block entity | `nextech:device_id`, `nextech:host_version` only | M1 |
| Power topology | not persisted: rebuilt from loaded hosts | M3 |
| Network configuration | `nextech_network.dat` (global, keyed by `DeviceId`) | M4.5 |
| Security / computer volumes | separate stores | later |

Two vanilla behaviours shaped this design (verified in the 1.21.9 sources):
1. `DimensionDataStorage` writes saved data **in place, not atomically**, and a decode failure
   makes vanilla create an **empty** instance that later overwrites the file.
   → NexTech uses a pass-through codec (vanilla never rejects the file), validates everything
   itself, keeps a **verified last-known-good copy** (`*.dat.nextech-bak`, refreshed in
   `BEFORE_SAVE` only if the current file reads back), and preserves unreadable files under
   `<world>/nextech/backups/`.
2. `readTagFromDisk` always calls `DataFixTypes.update`, so the type must not be null.
   → `SAVED_DATA_COMMAND_STORAGE` is used. It is a `DSL.remainder` type that no vanilla fixer rewrites.

---

## 8. Security and permissions (designed; not scheduled)

> Not part of M5. The approved M5 plan has no security engine: configuration requires operator
> level 2 or the device's recorded owner, fail-closed (docs/NETWORK_SYSTEM.md §17, M5-Q7, S3). The
> fuller design below is not assigned to a milestone.

Principals (player, group, device, server), namespaced permission nodes, ACLs with explicit deny
beating grant, owner and operator override, a `PermissionProvider` SPI, device pairing through
expiring one-time codes, PBKDF2-hashed in-game accounts, and protected volumes (game access
control, not real cryptography). M1 already records device **ownership** (the placing player) in
the registry. `/nextech` commands require permission level 2.

---

## 9. Automation (designed, M7)

`Controllable` devices publish a typed `ControlSchema`. Rules take the form
`Trigger → Condition* → Action+`, evaluated in the AUTOMATION phase with budgets and a depth limit.

---

## 10. UI framework and computers (designed, M6)

See docs/COMPUTER_SYSTEM.md: clear boundaries between physical device, hardware capabilities, OS
state, user profiles, application runtime, VFS (volume files, never block-entity NBT), the window
manager (client only), input, and network apps. An application registration API is provided
(server `ComputerApp` plus client `AppViewFactory`). All actions are validated `UiActionPayload`s.

M1 lays the sync foundation: block-entity update tags carry id and status, and
`DeviceSnapshotPayload` (S2C, size-bounded) carries the server's authoritative view. The client only displays it.

---

## 11. Server tick pipeline

`ServerTickEvents.END_SERVER_TICK` → `ServerTickPipeline`, phases in fixed order:

```
1. LIFECYCLE   device identity: bind/unbind hosts, chunk validation, liveness sweep   (M1)
2. TOPOLOGY    EnergyWorld.tickTopology(): the ONLY place the energy graph changes    (M3)
3. POWER       EnergyWorld.tickPower(): EnergyGrid.tick(), breaker trips persisted   (M3)
4. NETWORK     NetworkWorld.tick(): lifecycle changes → message delivery (bounded) → events → mark dirty  (M4.5, NETWORK_SYSTEM.md §14)
5. AUTOMATION  rules                                                                 (M7+)
6. SYNC        EnergyWorld.tickSync(): client-visible block-state mirrors            (M3)
```
Phases without work are skipped. A failing task is logged and doesn't stop later phases.

Rules (M3):
- During the vanilla part of the tick (block changes, chunk events, player use, commands) NexTech
  only queues hosts or marks devices dirty. Breaker trip and reset requests are persisted at once
  but reach the grid in TOPOLOGY.
- LIFECYCLE runs before TOPOLOGY, so a host bound this tick is in the grid for this tick's POWER phase.
- Persistence: `BEFORE_SAVE` first writes live battery charge into the device state store, then
  refreshes the known-good copies. Vanilla then writes the saved data.
- The full table is in POWER_SYSTEM.md §13.3.

### Example: client inspects a device (implemented)
```mermaid
sequenceDiagram
  participant P as Player (client)
  participant B as DiagnosticDeviceBlock (server)
  participant M as DeviceManager
  participant S as DeviceStateSavedData
  P->>B: right-click (vanilla use packet)
  B->>M: find(id), capability(id, DIAGNOSTICS)
  B->>S: get/put DiagnosticState (server-authoritative counter)
  B-->>P: DeviceSnapshotPayload (S2C)
  P->>P: compare with client block-entity mirror, show "in sync"
```

---

## 12. Risks

| # | Risk | Mitigation / status |
|---|---|---|
| R1 | Large cable networks | series compression, network-local rebuilds. Benchmarked to 10 000 nodes (POWER_SYSTEM.md §11) |
| R2 | Ticking cost | engines tick graphs. Device block entities have **no ticker** (true in M1) |
| R3 | Unloaded chunks inside grids | DORMANT = open circuit, no force-loading. **Tested in M3** with a real chunk unload across a grid (dedicated-server script) |
| R4 | Identity duplication (`/clone`, structures, pick-block NBT, external tools) | location-authoritative rule, no integration API needed. **Tested** with real `/clone` and `/data` |
| R5 | Message floods from devices or addons | message size limit, per-source outbox, global queue, deliveries per tick, expiry (NETWORK_SYSTEM.md §7, §10). **Tested at scale** in M4.6 (exact refusal and expiry counts with 3 000 devices) |
| R13 | Very large networks and routing domains | per-network rebuilds, lifecycle batching, route cache. Benchmarked to 10 000 devices and 1 000 routers; random traffic over 1 000 routers misses the cache (NETWORK_SYSTEM.md §10) |
| R6 | Client sync spam | sync only on change. View models only to viewers |
| R7 | Client classes on a dedicated server | split source sets. **Tested**: dedicated server and production jar start |
| R8 | Spoofed client actions | server validation. Payload size limits (snapshot decoder tested) |
| R9 | Save corruption | pass-through codec, quarantine, known-good copy, backups. **Tested** with a corrupted file |
| R10 | Energy solver cost on huge overloaded meshes | pool/reuse/tree fast paths, push-relabel, deterministic work budget with degraded mode. Measured in POWER_SYSTEM.md §11 |
| R11 | Scope | strict milestones, engines proven before content |
| R12 | Version churn | Mojang mappings. Minecraft surface confined to `nextech-mod` |
| R13 | Concurrent config edits | revision counters (M5/M6) |
| R14 | External move tools give moved devices a new id | documented (DEVICE_API.md §4). Integrations can call `relocate` |
| R15 | Liveness sweep latency on very large servers | budgeted. Detection takes `liveDevices / checksPerTick` ticks, configurable |
| R16 | Dedicated servers pause when empty (1.21.2+) | no correctness impact (nothing ticks), but automated tests must set `pause-when-empty-seconds=0` |
| R17 | Every cable is a device (registry record + UUID) | acceptable at the measured scale (TESTING.md §7.2). Identity-free connectors are a possible later decision |
| R18 | Battery charge between saves | written at every save and on unload, like vanilla chunk data. A crash loses changes since the last save |
