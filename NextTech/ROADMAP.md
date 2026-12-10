# NexTech — Roadmap

Legend: ☐ not started · ◐ in progress · ☑ done **and verified** (build and tests actually run)

Every milestone closes only when all of these are true: `./gradlew build` passes, the relevant tests pass, a dedicated-server smoke test passes (from M1 on), docs are updated, and the open problems are listed below.

---

## M-1 — Analysis and architecture ☑ (2026-12-09)
- ☑ Repository inspected (it was empty). Versions verified (ARCHITECTURE.md §0.1).
- ☑ Architecture approved, with refinements. Decisions: name NexTech, mod id `nextech`, group and package `dev.nextech`.
- ☐ License: **still open**, all rights reserved until the owner decides.

## M0 — Project skeleton ☑ (2026-12-09)
- ☑ Gradle wrapper **9.5.1** (checksum pinned), Loom **1.17.21** (`fabric-loom-remap`), Mojang mappings,
  Loader 0.20.1, Fabric API 0.134.1+1.21.9, Java 21. *Deviation from the draft (Loom 1.19.7 / Gradle 9.8.2):
  Loom 1.18+ needs a Java 25 Gradle JVM.* See ARCHITECTURE.md §0.2.
- ☑ Modules `nextech-api` and `nextech-core` (pure Java) and `nextech-mod` (Fabric, bundles both as jar-in-jar). Split client source set.
- ☑ Main and client entrypoints, `nextech` plugin entrypoint, loggers, JSON config framework (`ConfigSpec` + `config/nextech.json`)
- ☑ Run configs: `runClient`, `runServer`, `runGameTest`, `runIntegrationServer`. JUnit 5 + Fabric Loader JUnit + GameTest source set
- ☑ `.gitignore`, `.editorconfig`, README, LICENSE placeholder
- ☑ 1.21.9 API surface checked against decompiled sources (`ValueInput`/`ValueOutput`, `SavedDataType`, payloads, `preRemoveSideEffects`)
- ☑ **Exit verified:** clean `./gradlew build` passes. A headless dedicated server starts and stops (GameTest
  server, integration script, production launcher). `runClient` starts and builds all atlases.
- ☐ git repository: not initialised (waiting for the owner)

## M1 — Foundation: device identity ☑ (2026-12-09)
- ☑ api: `DeviceId`, `DeviceLocation`, `DeviceType`, `DeviceInfo`, `DeviceDirectory`, `CapabilityKey`/`CapabilityContainer`,
  `DeviceLifecycleEvent`, `EventBus`, `Registry`, `NexTechPlugin`/`NexTechRegistrar`, `NexTechApi`
- ☑ core: `DeviceRegistry` (identity rules, duplicates, orphans, relocation, restore), `MigrationChain`, `ConfigSpec`, registries, event bus
- ☑ mod: `DeviceHostBlock`/`DeviceHostBlockEntity`, `DeviceManager` (deferred reconcile, chunk validation, liveness sweep),
  `DeviceRegistrySavedData` + `DeviceStateSavedData` (versioned, quarantine, known-good copies), `ServerTickPipeline` (6 phases),
  `DeviceSnapshotPayload` sync, `/nextech` commands
- ☑ Development-only diagnostic device
- ☑ Tests: 94 unit, 9 GameTests, 19-check dedicated-server script (restart, real chunk unload, real `/clone`, corruption, deleted registry)
- ☑ **Exit verified:** identity survives restarts on a dedicated server. Clone and orphan handling are proven (docs/TESTING.md §7)
- Not done in M1 (moved): generic `graph` package → M2 (its first consumer). In-game right-click and the two-client check were **not run** (manual procedures in TESTING.md §5–6)

## M2 — Energy Engine (FE, simulation only) ☑ (2026-12-09)
- **Scope change (2026-12-09):** the realistic electrical model was cancelled and replaced by a graph-based FE
  engine. No voltage, current, resistance, AC or heat (docs/POWER_SYSTEM.md).
- ☑ api `dev.nextech.api.energy`: `EnergyProducer`, `EnergyConsumer`, `EnergyStorage`, `EnergyConnector`,
  `EnergyTransferService`, `EnergyUnits`. Four capability keys registered by the built-in plugin
- ☑ core `dev.nextech.core.energy`: `EnergyGrid` (incremental topology, series compression, allocation policy,
  push-relabel router, spanning-tree and routability fast paths, work budget and degraded mode, balance audit),
  `SimpleEnergyStorage`, switches, breakers, optional losses, reports
- ☑ mod: `EnergyStorageState` (storage persistence through the device state store)
- ☑ Tests: 59 energy tests in core + 3 in mod. All M0/M1 tests, GameTests and the dedicated-server script still pass
- ☑ Benchmarks recorded for 100 / 1 000 / 10 000 nodes (docs/POWER_SYSTEM.md §11, docs/TESTING.md §7)
- Not done (deliberately): the generic `graph` package was not extracted. Topology code lives in `energy/` until
  the network engine (M4) needs the same structure
- Known limits: overloaded mesh-like networks cost 2–7 ms per tick at 1 000–10 000 nodes and use degraded mode above
  the work budget. Recompiling a 10 000-node network allocates about 9 MB

## M3 — Energy in the world ☑ (implemented and tested 2026-12-09; accepted)
**Status: completed and accepted by the owner before M4 development began (project repository
baseline commit `a7c8f8b`). The two-client check below was not run and remains open.**
- ☑ `EnergyWorld` (mod): one `EnergyGrid` per server, fed by a live-host listener on `DeviceManager`.
  Nodes come from capabilities, connections from face adjacency of loaded, active nodes. Topology
  changes only in the TOPOLOGY phase, then POWER, then SYNC (POWER_SYSTEM.md §13.3). The M2 engine
  is unchanged
- ☑ Chunk lifecycle: unloaded devices leave the grid (open circuit), no force-loading. Reload
  rebuilds connections across chunk borders. Duplicate nodes or storages are prevented by id and
  position indexes and a per-UUID storage cache
- ☑ Persistence: battery charge and breaker trip state in the device state store (keyed by UUID,
  validated codecs). Switch state is the switch's block state. Nothing energy-related is in
  block-entity NBT. Topology is rebuilt
- ☑ Breakers: hard limit 1024 FE/t, trip at ≥ 512 FE/t for 20 consecutive ticks, manual trip and
  reset, optional deterministic automatic reset (off by default), all configurable. Switches truly
  remove their node from the topology
- ☑ Content: generator, battery, copper and reinforced cable, electric lamp, power switch, circuit
  breaker. Client-visible state through block-state mirrors. **Art is placeholder** (generated
  textures, Blockbench sources for cable geometry only), so per the placeholder policy the content
  is functional, not final. No recipes
- ☑ Debug commands `/nextech energy stats|networks|network|node|verify` (read-only) and
  `switch|breaker` (same validated paths as players)
- ☑ Tests: 15 energy GameTests + 4 new mod unit tests. The dedicated-server script was extended with
  energy checks (real cross-border chunk unload, verified from the server's chunk state, restart,
  registry corruption and deletion) and a 4 303-node performance session: 65/65 checks. All M0/M1/M2
  tests still pass (TESTING.md §8)
- ☑ Fixed 2026-12-09: a chunk that leaves FULL status without leaving memory, then comes back, left
  its devices DORMANT. Fabric fires neither `CHUNK_UNLOAD` nor `CHUNK_LOAD` for it; NexTech now also
  handles `CHUNK_LEVEL_TYPE_CHANGE` (TESTING.md §7.3)
- ☐ **Two-client multiplayer check: NOT RUN** (procedure in TESTING.md §6). This was the stated exit
  criterion. It needs two real game clients and has not been done
- Not done (deliberately): GUIs, recipes, item-held battery charge, identity-free cables, generic
  `graph` package extraction

## M4 — Network Engine (simple global networking) ☑ CLOSED (2026-12-09)
**Status: simplified design approved 2026-12-09 (docs/NETWORK_SYSTEM.md §16, Q-9 with chunk-reload
reconciliation of cable connections in M5). Git baseline created. M4.1 (identities and IPv4
addressing), M4.2 (connections, wireless, bridges, network membership), M4.3 (routing between
networks), M4.4 (messages and access control), M4.5 (persistence, lifecycle and events) and M4.6
(benchmarks, stress tests, review, acceptance report) DONE 2026-12-09. M4 is accepted and formally
closed: it must stay stable, and M5 may extend it only additively (NETWORK_SYSTEM.md §17.3 S6,
§17.6).** Results: docs/TESTING.md §7.4 and docs/NETWORK_SYSTEM.md §10. Known limit:
uniform random traffic over ~1 000 routers misses the route cache (≈ 1.7–1.9 ms per tick in the
design workload, above the proposed 1 ms target); a different route-cache structure is a candidate for
later.
It replaces the advanced proposal, which is archived and not planned.
- Pure Java in `core.network` + `api.network`. Covers:
  - devices by `DeviceId`;
  - IPv4 assigned automatically by routers or statically, duplicate prevention, subnets;
  - wired connections and simple wireless networks;
  - routers with fewest-routers BFS routes and global reach;
  - bounded messages with clear results;
  - allow/deny rules;
  - snapshot persistence and the online/offline lifecycle.
- Phases, each ending with `./gradlew --offline clean build` and a stop for approval:
  1. **M4.1** identities and IP addressing
  2. **M4.2** connections
  3. **M4.3** routers and global reach
  4. **M4.4** message delivery and access control
  5. **M4.5** persistence and lifecycle
  6. **M4.6** tests, benchmark, docs, acceptance report
- Nothing changes in the energy engine or the device lifecycle. M4.5 adds to `nextech-mod` only the
  network save file and a minimal `NetworkWorld` (restore, lifecycle bridge, `NETWORK` phase, events).
- **Exit:** the test matrix in NETWORK_SYSTEM.md §12 is green, `networkBenchmark` is recorded for
  100 / 1 000 / 10 000 devices, determinism checks pass, and all M0–M3 tests still pass.

## M5 — Network in the world ☐ (plan approved 2026-12-09; M5.1 and M5.2 accepted; M5.3–M5.5 built as a playable increment 2026-12-10)

**Deadline mode (2026-12-10 to 2026-12-11 16:00):** the owner asked for a playable build first.
M5.3 (cables), M5.4 (wireless) and M5.5 (router, switch, terminal) were built and tested as one
increment without separate approval gates; the cable log was simplified to a chunk index. Details,
deviations and known limitations: NETWORK_SYSTEM.md §17.10.

**Status: the M5 plan and the answers to M5-Q1 to M5-Q14 are approved (docs/NETWORK_SYSTEM.md §17).
Approval of the plan does not authorize implementation: each sub-milestone below needs its own
explicit approval, ends with a stop for review, and is committed on its own.** M4 is closed and is
not redesigned.
- Sub-milestones (dependencies in NETWORK_SYSTEM.md §17.5):
  1. **M5.1** network capability and device registration (after M4) — **implemented and accepted
     2026-12-09** (NETWORK_SYSTEM.md §17.7): `NetworkDevice` capability,
     admission with fail-closed checks and a bounded queue, transactional reconfiguration with
     quarantined settings (schema 2), handler cleanup on every offline path, diagnostic device as a
     wired endpoint, test-only router
  2. **M5.2** `NetworkService`, handler installation and registrar integration (after M5.1; handler
     removal moved into M5.1) — **implemented 2026-12-10 (design revision 6.1), accepted**
     (NETWORK_SYSTEM.md §17.8): API 0.4 `MessageReceiver`, `NetworkSender` with sender-bound
     `NetworkEndpoint`, read-only `NetworkService`; budgeted handler installation after admission;
     shared-sender detection with a fail-closed discovery gate; binding tokens; guarded callbacks
  3. **M5.3** plain cable blocks and wired reconciliation (after M5.1, M5.2), in three separately
     gated steps:
     - **M5.3.1** cable core — **implemented 2026-12-10, awaiting review** (NETWORK_SYSTEM.md
       §17.9): pure-Java topology, bounded tracing (256 cells), proven placement, three-state
       reconciliation with rollback, chunk data format, append-only cable chunk log with an
       independent completeness anchor; crash, property (10 000 seeds) and benchmark results in
       TESTING.md
     - **M5.3.2** cable item and chunk attachments — **built 2026-12-10 (deadline mode, §17.10)**
     - **M5.3.3** world integration, triggers, config and commands — **built 2026-12-10 (§17.10)**
  4. **M5.4** wireless access and coverage (after M5.1, M5.2) — **built 2026-12-10 (§17.10)**
  5. **M5.5** router, switch and terminal blocks (after M5.3; M5.4 for wireless variants) — **built
     2026-12-10 (§17.10)**
  6. **M5.6** commands, permissions and diagnostics (after M5.5)
  7. **M5.7** persistence reconciliation and restart behaviour (after M5.3–M5.6)
  8. **M5.8** multiplayer, real delivery, performance and acceptance (after M5.1–M5.7)
- Approved decisions (full table: NETWORK_SYSTEM.md §17.2):
  - Q1 network cables are plain blocks, not device records;
  - Q2 cable branches are invalid; switches provide branching;
  - Q3 tracing uses non-loading chunk lookups; unknown/unloaded is distinct from empty;
  - Q4 a positively observed empty live port removes its saved connection, even if the far end is unloaded;
  - Q5 interface reconfiguration preserves compatible configuration by index, kind and group;
  - Q6 runtime handlers are removed when a device goes offline and reinstalled when it is active;
  - Q7 security is operator level 2 or the recorded owner; no full security engine in M5;
  - Q8 commands and inspection only; GUIs deferred;
  - Q9 routers have six faces, each an independent LAN group; subnet and transit set by commands;
  - Q10 no FE integration for networking devices;
  - Q11 orphan network records are retained and reported; purging needs an explicit authorized action;
  - Q12 wireless range 64 blocks default, spherical, same dimension, 8–256, stored in M1 device state;
  - Q13 no cross-dimensional cable or wireless links;
  - Q14 maximum cable run 256 blocks.
- Mandatory safeguards (NETWORK_SYSTEM.md §17.3): S1 three-state cable reconciliation; S2 preserve
  compatible configuration, quarantine or report the rest; S3 fail-closed permissions, including
  orphan purges; S4 handler cleanup on every offline path, no stale references; S5 bounded,
  resumable, non-loading tracing with the 256-block limit enforced during traversal; S6 M4 stays
  stable, extensions additive, separately tested and documented.
- Not in M5 (NETWORK_SYSTEM.md §17.4): GUIs, a security engine (`core.security`, `SecurityService`,
  pairing), FE for networking devices, cable devices, branches and runs over 256 blocks,
  cross-dimensional links, automatic orphan purges, force-loading, M4 redesign.
- **Exit:** every sub-milestone accepted; M5.8 acceptance report with real in-world delivery,
  dedicated-server and multiplayer checks; all M0–M4 tests still pass.

## M6 — UI framework and first computer
- Client toolkit, theme, server-validated `UiActionPayload` pipeline, view-model sync
- Desktop and window manager, computer device, apps: Network Config, Power Monitor, Device Manager
- `DataVolume` lazy storage, file browser app

## M7 — Automation, smart home, interop
- `Controllable`, rule engine, scheduler, first smart-home devices
- Energy interop adapters (Team Reborn Energy: **verify a 1.21.9 build first**)
- Public API documentation (Javadoc site) and an example addon project

## M8+ — Content expansion
Servers, distribution panels, more device families, server administration UI, storage arrays. Each one is built only on top of the proven engines.

---

## Open problems / risks being tracked
- See ARCHITECTURE.md §12 (R1–R16).
- Overloaded large mesh networks are the expensive energy case (POWER_SYSTEM.md §12).
- Every energy cable is a registered device. Saved-data size and load-time reconciliation grow with
  cable count (measured in TESTING.md §7.2). M5 network cables are plain blocks (M5-Q1).
- M3 content art is placeholder. The two-client check has not been run.
- The Team Reborn Energy version for 1.21.9 is unverified. Not to be added without verification and a decision.
- License not chosen.
- The extended menu type API name for 1.21.9 is still to be confirmed (needed in M6).
- Devices moved by external tools get a new id (documented behaviour, DEVICE_API.md §4).
- Building needs Mojang domains reachable (ARCHITECTURE.md §0.3).
