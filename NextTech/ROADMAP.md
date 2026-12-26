# NexTech — Roadmap

Legend: ☐ not started · ◐ in progress · ☑ done **and verified** (build and tests actually run)

Every milestone closes only when all of these are true: `./gradlew build` passes, the relevant tests pass, a dedicated-server smoke test passes (from M1 on), docs are updated, and the open problems are listed below.

---

## M-1 — Analysis and architecture ☑ (2026-12-09)
- ☑ Repository inspected (it was empty). Versions verified (ARCHITECTURE.md §0.1).
- ☑ Architecture approved, with refinements. Decisions: name NexTech, mod id `nextech`, group and package `dev.nextech`.
- ☑ License: MIT (chosen for 0.1.0-alpha.1).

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
- ☑ git repository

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
- ☑ Two-client multiplayer check: automated since (`scripts/multiplayer-test.sh`, TESTING.md §6.0)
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

## M6 — UI framework and first computer ◐ (first increment built 2026-12-10)
- ☑ **Laptop** (deadline increment): energy consumer with an internal battery (device state), network
  endpoint (cable or wireless, like a terminal), real 3D model (closed / open with a lit screen) from
  `design/blockbench/generate_laptop.py`. Screen with four tabs (Status, Network, Messages, Redstone; windows since M8.1)
  over two payloads (`LaptopScreenPayload` S→C, `LaptopActionPayload` C→S, checked on the server for
  distance, power, permission and rate). Laptop-to-laptop messages with receipts, persistent inbox.
  Verified by unit tests, 2 GameTests, the client GameTest and the two-client run (TESTING.md).
- ☑ Crafting recipes for every energy block (generator, battery, both cables, lamp, switch, breaker).
- ☑ **Laptop application framework** (2026-12-10): `LaptopApp` / `AppView` / `AppSession` / `LaptopApps`
  in `nextech-mod` (docs/COMPUTER_SYSTEM.md §2): server-built declarative views drawn by one generic client
  panel, one action and one view payload, per-player sessions. Apps: **Power Monitor** and **Network Config**
  (router faces, access point name/key/range; owner or operator, reachable and powered only).
- ☑ **Device Manager** app (2026-12-10): inventory of the owner's devices near the laptop (unloaded shown as
  such), a page per device, terminal channel and key and laptop hostname through the existing rules;
  explicit per-type operations, server-checked scope, loading and permission.
- ☑ **Redstone Automation** app (2026-12-10): one-shot (game tick) and repeating (20–240,000 ticks)
  signals from a terminal on a channel with a 1–200 tick pulse, run by the server (`dev.nextech.mod.automation`:
  `Automation`, `AutomationSavedData` schema 1 with quarantine, `Automations` due-time index, 32 runs per
  tick); skipped (never deferred, never loaded) when the sender is unavailable; owner or operator.
- ☑ **Event triggers** (2026-12-10): ON_SIGNAL (a terminal receives a signal on a channel) and ON_BATTERY
  (charge falls to / rises to a percentage, edge-triggered with 2-point hysteresis and a baseline after start,
  edit, enable or a gap); automation-sent signals are marked and start nothing; 1 run per second per event
  automation, 256 queued events, 64 handled per tick. Schema 2 (version 1 data reads unchanged).
- ☑ **Direct energy actions** (2026-12-10): an automation's action is a pulse (as before), a power switch on/off
  (`PowerSwitchBlock.setClosed`, the players' path) or a generator enable/disable (new `enabled` in
  `GeneratorState`, persisted with the fuel); schema 3 (older entries are pulses); Device Manager toggles generators.
- ☑ **Energy app** (2026-12-10): `EnergySurvey` (one pass over the owner's devices near the laptop: node statuses and
  network reports, no second accounting) and `EnergyApp` (Summary, List, Problems, device page with direction and
  distance); laptop tabs on two rows.
- ☑ **Battery modes** (2026-12-10): normal / charge only / discharge only / off, the core's existing `StorageMode`, now
  saved in the battery's `EnergyStorageState` (absent: normal) and set by sneak-use or the Device Manager.
- ☑ **Battery mode actions** (2026-12-10): the automation action BATTERY sets a battery's mode through
  `BatteryBlockEntity.setMode`; schema 4 (`battery_mode`; older data unchanged); every trigger; Automate app picker and
  four-mode selector.
- ☑ **Comparator readouts** (2026-12-10): batteries (charge) and generators (fuel) give a comparator signal, 0 only when
  empty, 15 only when full; comparators are told when the 0–15 value changes (SYNC-phase mirror).
- ☑ **Energy connectivity diagnostics** (2026-12-11): `EnergyDiagnostics`, a bounded (4,096-node) walk over the
  energy world's own node links and network ids, on demand only; device connection and Grid page in the Energy app,
  causes in Problems, isolated cable runs, Network Analyzer energy line. No second topology, nothing stored.
- ☑ **Redstone control** (2026-12-11): power switches and generators get `redstone` (ignore / on_when_powered /
  off_when_powered, default ignore) and `powered` block state properties; trapdoor rule (a change acts; choosing a
  mode applies the current input); sneak-use and Device Manager (new power switch page with Open/Close).
- ☑ **Redstone mode actions** (2026-12-11): the automation action REDSTONE sets a power switch's or generator's
  redstone mode (ignore / on while powered / off while powered) through the same `setRedstone` as sneak-use and the
  Device Manager; schema 5 (`redstone_mode`, required for REDSTONE, absent for other kinds; older data unchanged);
  every trigger; Automate app picker (switches and generators only) and three-mode selector.
- ☑ **Laptop alerts** (2026-12-11): the automation action MESSAGE puts a short text (1–48 characters) in one of the
  owner's laptops' inbox (from "automation", one copy per automation and text, so repeats never push other messages
  out) and tells the automation's owner in chat when online; the laptop must be loaded and on; schema 6 (`text`,
  required for MESSAGE); every trigger (door alarms from terminal signals, low-battery alerts, timers).
- ☑ **Switch and breaker triggers** (2026-12-11): ON_SWITCH (opens / closes / either) and ON_BREAKER (trips / resets /
  either), from the grid's actual transitions (`EnergyWorld.refresh`, `putBreakerState`), never on load; schema 7
  (`change`, required); a switch change made by an automation's own action starts nothing; the existing event limits.
- ☑ **Remote breaker control** (2026-12-11): a Circuit Breaker page in the Devices app (state, reason, rating, load;
  Reset / Trip for its owner or an operator, through `EnergyWorld` as by hand) and the automation action BREAKER
  (reset / trip; schema 8; its own transitions start nothing), e.g. an auto-recloser.
- ☑ **Configurable breaker protection** (2026-12-11): per-breaker trip threshold, manual or automatic reset with
  a delay, a load re-check before each automatic attempt and a bounded number of attempts (then a lockout until a
  reset by hand); kept in `BreakerState` (schema 2, optional fields); Devices app Settings view; inspection lines.
- ☑ **Powered networking** (2026-12-10): the generator burns vanilla fuel (device state, hopper input,
  `/nextech energy fuel`); routers, switches and access points need 16 / 4 / 12 FE/t (priority 10,
  all-or-nothing) and are offline without it, keeping their configuration and addresses; dark-light
  block variants; the laptop names the unpowered device. Verified by GameTests, the client GameTest,
  the integration script and the two-client run (TESTING.md).
- ☑ **Solar panel and powered terminals** (2026-12-10): solar panel (32 FE/t × daylight, vanilla daylight
  formula, roof/night/rain aware, 3D model with active glint); terminals need 1 FE/t through the same
  network power gate (dark screen, "No power", no signals); network draw rebalanced to router 8, switch 2,
  access point 6 FE/t. Fix: handlers of a terminal are reinstalled when its power returns.
- Client toolkit, theme, server-validated `UiActionPayload` pipeline, view-model sync
- Desktop and window manager, computer device, apps: Network Config, Power Monitor, Device Manager
- `DataVolume` lazy storage, file browser app

## M7 — Automation, smart home, interop
- ☑ **Presence Sensor** (2026-12-11), the first smart-home device: a powered (2 FE/t) block that counts players
  within a radius (1–32, default 8; its own dimension, from the level's player list, never chunks), redstone 15 while
  someone is present (written only on a change), a Devices page (power, presence, count, radius), and the automation
  trigger ON_PRESENCE (enters / leaves / either; schema 9) with every action; placement, load, power restored and a
  radius change are baselines, never events.
- ☑ **Timed actions** (2026-12-11): an optional delay (0 to 1 h, game ticks) on every automation; the trigger fires
  as before and the action waits as a saved `PendingAction` (64 per owner, 1,024 per world), then runs through the
  existing checks and code; edits, switching off and deleting cancel what waits; schema 10.
- ☑ **Conditional actions** (2026-12-11): one optional condition per automation (switch open/closed, battery at
  least/below a percentage, presence sensor sees someone/nobody), read when the action is about to run (also after
  a delay), unavailable never true; schema 11.
- ☑ **More condition sources** (2026-12-11): circuit breaker tripped/closed, generator fuel at least/below a percentage
  of its store, day/night where the target is (fixed-time dimensions use their fixed time); schema 12.
- ☑ **A second condition, AND** (2026-12-12): an optional "And if" condition beside the "If" one, any condition type,
  both must be available and hold; one condition behaves exactly as before; no OR, no nesting, no third slot; schema 13.
- `Controllable`, a fuller rule engine (OR, more conditions, groups), more smart-home devices
- Energy interop adapters (Team Reborn Energy: **verify a 1.21.9 build first**)
- Public API documentation (Javadoc site) and an example addon project

## M8 — Laptop operating system ◐
- ☑ **M8.1 Desktop foundation** (2026-12-12): the laptop screen is a desktop (shortcuts, taskbar with the Apps
  launcher, an icon per application with running/minimized/focused marks, hostname, time, battery) with a
  client-side window manager (`WindowManager`: open, focus, minimize, restore, close, taskbar toggle, Ctrl+Tab,
  show desktop; one window per application, three cascade positions, only the focused window has widgets).
  Every application runs in a window: the built-in Status, Network, Messages and Redstone and every registered
  `LaptopApp` through the generic `AppWindow`. The server keeps one `AppSession` per running app window
  (`AppSessions`; window lifecycle actions `open`/`focus`/`blur`/`close`/`close_all`) and sweeps sessions of
  closed screens, absent players and laptops that are off, removed or unloaded. `LaptopApp.icon()` (default
  method) names an item as the icon. Nothing persistent changed; nothing added to the public API
  (COMPUTER_SYSTEM.md §2.2).
- ☑ **M8.2 Notifications** (2026-12-12): `Notification` / `NotificationLog` (per laptop, in memory, 16 newest, per-player
  read and dismissed state), toasts (3 shown, 8 waiting, important ones longer and red), a taskbar bell with an
  unread count and a notification center (read, dismiss, clear, open the source application through the window
  manager). Incoming messages and automation alerts notify; the inbox stays the record (COMPUTER_SYSTEM.md §2.3).
- ☑ **M8.3 Settings** (2026-12-12): a Settings app (Notify, General, System); per-player pop-up preferences
  (normal / important pop-ups, Do not disturb with an important exception, per-application mute for Messages and
  Automate) with one precedence rule, applied on the server per note; saved per player in
  `nextech_laptop_prefs.dat` (schema 1, defaults not stored, bounded, malformed entries fall back to defaults);
  automation alerts attributed to Automate; taskbar hostname no longer clipped (COMPUTER_SYSTEM.md §2.4).
- Later increments: file manager and data transfer, contacts and group messaging,
  window dragging and resizing, an application SDK.

## M9 — Communication ◐
- ☑ **M9.1 Conversations with trustworthy senders** (2026-12-12): messages are filed by the sender's device UUID as the
  network engine reports it (hostnames are display only); per-laptop conversations (`ConversationStore` in
  `nextech-core`: 12 conversations, 100 messages, deterministic eviction that never touches a message being sent);
  sent messages sending → delivered (on the receiver's id-carrying receipt) or failed with the reason (network
  refusal, or no receipt in 10 s); retry sends the same message, receivers store a repeat once; read state on the
  receiving laptop only; automation alerts in their own conversation; laptop state schema 2 migrates the old inbox
  into one unverified "Earlier messages" conversation; Messages app with list, conversation and New views.
- ☑ **M9.2 Contacts** (2026-12-12): `Contact` / `ContactBook` in `nextech-core` (device UUID + the laptop's own label;
  32 contacts, names ≤ 24 characters, no eviction, duplicates by device refused, names may repeat); only a laptop
  reachable now can be saved (the server's peer list; initial name = its server-known hostname); rename / remove
  (the conversation stays); contacts reachable / unavailable / gone, never deleted by the device's absence; laptop
  state schema 3 (lenient per-entry decoding, limit enforced on load and logged); Messages **People** view
  (Contacts, Nearby laptops: Chat, Save, Edit).
- ☑ **M9.3 Offline delivery** (2026-12-12): the outgoing queue is the waiting messages themselves (statuses QUEUED and
  EXPIRED added, transitions enforced in core); messages to an unavailable contact are queued; temporary failures
  queue instead of failing; a 40-tick delivery cycle sends up to 4 due messages (backoff 10 s doubling to 2 min),
  fails messages for laptops that no longer exist, expires after 72,000 ticks; 16 waiting (2,048 characters, 8
  laptops), refused when full; same number on every attempt, v3 messages carry a low-water mark so receivers keep
  64 bounded "seen" numbers; a valid receipt always delivers; laptop state schema 4; restart re-queues interrupted
  sends.
- ☑ **M9.4 Group conversations** (2026-12-12): `Group` / `Delivery` in `nextech-core`; a group is a conversation
  kind in the same store (up to 8 laptops, names ≤ 24 characters, 3 groups per laptop), its id bound to the owner's
  device; the owner renames, adds and removes, members write and leave (checked on the server); one message has a
  delivery per recipient (sending / queued / delivered / failed / expired, retried, expired and receipted on its own
  through the M9.3 queue, at most 64 waiting deliveries); receipts only from the intended device; per-author
  duplicate detection; non-members and forged owners refused; history kept on membership changes; laptop state
  schema 5; Messages: groups in the list, New group, Group page, per-recipient Info with Retry.
- Dedicated app icons: done in M12.2.

## M10 — Data transfer and storage ☑ (2026-12-12)
`StoredFile` / `FileStore` / `Transfer` / `TransferLog` / `TransferWire` in `nextech-core` (`dev.nextech.core.storage`):
flat per-laptop files with stable random ids (renaming keeps them), two formats (text; record: flat key/value fields
the laptop writes, view only), names trimmed and checked (≤ 32 characters, no separators or control characters, unique
ignoring case), 24 files, 2,048 bytes each, 16 KB per laptop, all-or-nothing edits, never evicted. Online transfers
over the existing network on `nextech:file` / `nextech:file_ack`: one whole file per message (≤ 3 KB, under the
engine's 4 KB limit, no chunks), stored by the receiver before it answers, completed only by the intended laptop's
answer; refusals with the reason; resends of the same transfer id (3 times, every 5 s), idempotent on the receiver;
Retry, Cancel (final); a sender switched off fails its transfers, a restart fails those in flight; at most 4 in
flight, 32 records. Laptop state schema 6. Files app (list, view, editor, new, rename, info, send, transfers) with
notifications that open the file or the transfers.

## Agreed roadmap after M10 (2026-12-12)
| Milestone | Name | Main objective |
|---|---|---|
| M11 | Network Services and Servers | Make the network useful through hosted services |
| M12 | Hardware and Visual Overhaul | Final models and textures, dedicated app icons everywhere, laptop UI overhaul |
| M13 | Gameplay Completion | Scope decided 2026-12-23: Electric Furnace, Crusher and Charging Pad, then the rough edges; everything else (smart home, more machines, more power) is for addon mods. The three machines are built (POWER_SYSTEM.md §14.1); of the rough edges, laptop windows and waiting files are done (access point range could already be set in the Config app); translating the texts is postponed (decided 2026-12-23) |
| M14 | Integration and API Completion | Plan approved 2026-12-23: 1 device features (built: DEVICE_API.md §8.3), 2 laptop apps, charging and the creative tab (built: §8.4, §8.5), 3 energy cable types (built: §8.6), 4 example addon and guide (built: ADDON_GUIDE.md, `examples/moodlamp`), 5 compatibility check and publishing for other projects (built: ADDON_GUIDE.md §8) |
| M15 | Core Release Preparation | Done 2026-12-23: full test run (0.1.0-beta), second copy of the cable index, faked and flooding laptop requests (`HostileRequestGameTests`), a very large base measured (`scripts/large-base-test.sh`), short README with docs/PLAYING.md. Not done: play on two separate computers |
| 1.0 | Core Mod Completion | Version 1.0.0, addon API 1.0 (stable). New content comes as addon mods; the core gets fixes and what addons need |
| 1.2 | Fluids | Built 2026-12-25: pipes, pumps, tanks, melter, mixer and bottler, `StoredFluid` for addons (docs/FLUID_SYSTEM.md), as the base for a vehicle and industry addon |

Ideas beyond this list are future updates, expansions or addon integrations, not new core milestones.

## M11 — Network Services and Servers ☑ (complete 2026-12-13)
Approved decisions: one standalone Server block; grants bound to authenticated laptop device ids (never a
player id in a payload); service traffic over real network messages; a server's scope is its owner's devices
within 96 blocks; reports saved as `rec` files in the requesting laptop's Files; configuration only locally in
the Devices app; no new public API (reconsidered in M14). The owner's laptops get VIEW automatically, never
CONTROL; CONTROL needs an explicit grant, exposed control points and, on the laptop, its owner or an operator;
the server validates every request itself. Limits: a report at most once per 20 ticks, 8 answers per server per
tick, 1 request per device per 10 ticks, 1 request in flight per laptop and server, 16 grants, 8 waiting
requests, 16 control points.
- ☑ **M11.1 Server and Status** (built 2026-12-12, accepted): Server block (12 FE/t, wired, works without a
  laptop), `ServerState` (device state schema 1), `nextech-core` `dev.nextech.core.service` (`ServiceWire`,
  `ServiceAccess`, `RequestLimiter`, `StatusReport`), the Status service, the laptop's request client
  (`LaptopServices`), the Devices app server page (name, listing, allow / deny / revoke),
  `/nextech net server`. Details: docs/COMPUTER_SYSTEM.md §2.10.
- ☑ **M11.2 Services app** (built 2026-12-12, accepted): Services laptop app (Browse, Find by address, server
  page, Status pages with age and stale marking, Save report to Files), discovery of reachable listed servers (32,
  20-tick reuse, only while Browse is open), saved servers (laptop state schema 7, 8 per laptop), the `info`
  operation (the asker's own access), battery / generator / breaker summaries. Details: docs/COMPUTER_SYSTEM.md §2.11.
- ☑ **M11.3 Control services** (built 2026-12-12, accepted): VIEW / CONTROL grant levels set by the owner in the
  Devices app (owner's laptops VIEW only), up to 16 exposed control points per server (switch, generator, battery mode,
  redstone mode, breaker; each the device's own operation), `controls` / `control` protocol with refusal codes, control
  limits (1 per laptop per 20 ticks, 2 per server per tick) and duplicate replies, the laptop-side player rule (its owner
  or an operator), server state schema 2, the Services app's Controls view. Details: docs/COMPUTER_SYSTEM.md §2.12.
- ☑ **M11.4 Validation and hardening** (2026-12-13, accepted): authorization, lifecycle, persistence and protocol
  audit; two fixes (the player rule enforced at the laptop's only control send path for every caller; the
  reachability walk reused for 20 ticks instead of repeated per view); new GameTests (player boundary, lifecycle),
  persistence tests (newer and corrupted server state fail closed, schema 1 CONTROL grants, every laptop schema to 7),
  the full two-player workflow with B's own laptop; docs corrected. Details: docs/TESTING.md.


## M12 — Hardware and Visual Overhaul ◐ (M12.1 accepted, M12.2 built 2026-12-13)
- ☑ **M12.1 Visual system and asset standards** (built 2026-12-13, accepted): the hardware visual language
  (docs/VISUAL_STYLE.md: graphite ramp, category accents, shared status colours, materials, direction and emissive
  rules), the shared generator module `design/blockbench/nextech_style.py`, `validate_assets.py` (references, unused
  files, conventions, `--regen` reproducibility), and three reference devices to the standard: the laptop (hinge,
  keyboard, trackpad, side ports, power LED, cyan screen), the server (rack front with caddies, handles and teal
  LEDs, distinct back with PSU and ports) and the battery (terminal cap, four-segment amber gauge on all sides; the
  item shows charge 2). No block states, registry ids, shapes or Java logic changed. Client scene
  `HardwareVisualClientTest` (`nextech-hw-*` screenshots). Details: docs/ASSET_PIPELINE.md.
- ☑ **M12.2 App icons** (built 2026-12-13, accepted 2026-12-23): dedicated 16×16 GUI sprite icons (`nextech:app/<name>`,
  one graphite tile, category accents; docs/VISUAL_STYLE.md §8) for all twelve laptop applications and the
  notification bell / fallback, replacing the item icons (`writable_book`, `chest`, `redstone`, `crafter`,
  `comparator`, `bell` and NexTech block items) on the desktop, launcher, taskbar, window title bars, toasts and
  notification center. `AppIcons` constants; `LaptopApp.icon()` also accepts a sprite id (item ids and "" still work
  for other mods' apps); `generate_app_icons.py`, validator and `AppIconsTest` checks. No app behaviour changed.
- ☑ **M12.3 Distinctive device hardware models** (plan approved 2026-12-13; first pass a612065 reviewed; second
  modeling pass built, screenshots in docs/screenshots/m12.3-pass2/): router, network switch, access point, terminal, circuit breaker, power switch
  and presence sensor as distinct hardware models inside their H3 collision boxes, wall models derived from the
  floor models, presence sensor on `nextech_style`, validator checks for boxes, wall derivation and port numbers;
  second pass: lighter shaped-device ramp, real socket openings, redesigned access-point mark, hazard breaker,
  larger presence light, ceiling models with turned markings, item display transforms (docs/VISUAL_STYLE.md §9).
  Third pass (built 2026-12-22, accepted 2026-12-23, docs/screenshots/m12.3-pass3/): the battery's look for all seven and
  the laptop (calm dark bodies, metal edges, black glass), the switch handle, breaker lever and laptop lid as separate
  parts with pivots for the animations that follow; laptops keep their windows until shut down and show them on the
  lid, terminals show their console (docs/COMPUTER_SYSTEM.md §2.2). Animations (built and accepted 2026-12-23): the
  laptop lid, switch handle and breaker lever swing, with the player's arm in first person. Followed on 2026-12-23
  (built, accepted): generator with a screen, solar panel, cables. The electric lamp and the analyzer followed the same day; no player-facing placeholder art is left.

## Machines and industry track
- ☑ **Machine kit** and **diesel generator** (built 2026-12-25, for 1.3.0; docs/MACHINE_KIT.md): frames, parts, upgrades, one base for power, tanks, slots, screen and laptop.
  2026-12-26: build menu with building ideas, smooth shapes (.obj) for parts, panels, fastening parts by hand with a small game and a player animation.
- ☐ **Oil mod** (docs/OIL_DESIGN.md): fields, survey, pumpjack, refinery, deep drill below bedrock.
- ☐ Not planned in detail: item transport, recipe viewers, energy of other mods.

## Hardware and infrastructure track (H, L)
The approved direction for hidden infrastructure, mounting and the laptop's physical form. Each step is planned,
built and reviewed on its own; a planned step is not committed until its plan is approved.
- ☑ **H1 Typed hidden cable data model** (complete, `fba7943`): cable entries carry a layer (network,
  copper energy, reinforced energy; ids 3–7 reserved) in the existing `nextech:cables` attachment; version 1 still
  written for network-only chunks, version 2 only when another layer exists; CRC over the stored version; unknown
  layers kept as damage; a storage cap of 4,096 cells per layer per chunk for new cells. Downgrade to v0.1.0-alpha.1
  verified with the real build. Details: docs/NETWORK_SYSTEM.md §17.12.
- ☑ **H2 Cable tool and layer selection** (complete, `01352d3`): the cable tool item, main hand only; use on a block lays
  a cell of the selected layer before the block's own use, sneak-use removes, sneak-use in air removes the cell
  looked at or selects the next layer; layer from an off-hand cable item, otherwise the tool's
  `nextech:cable_layer` setting (server side). Only network cells are laid or removed; the network cable item is
  unchanged. Details: docs/NETWORK_SYSTEM.md §17.13.
- ☑ **H3 Device mounting and orientation** (built, accepted 2026-12-23): router, switch, access point and presence
  sensor mount on floor, wall or ceiling; terminal, circuit breaker and power switch on floor or wall. The clicked
  face decides the mount (no fallback); support is checked at placement only; ports are defined in the device's
  frame and turn with it; floor / north is the old mapping and the default for saved devices; structure rotate and
  mirror turn front and ports together. The six placeholder cubes became compact generated units. Details:
  docs/NETWORK_SYSTEM.md §17.14.
- ☑ **H4 Hidden energy cables** (built, accepted 2026-12-23): energy cables are cells inside blocks, not blocks or
  devices; the cable tool lays whole runs from device to device; invisible, all shown while the tool or a cable is held;
  old cable blocks convert when their chunk loads. Details: docs/POWER_SYSTEM.md §13.9, docs/NETWORK_SYSTEM.md §17.15.
- ☑ **L5 Portable laptop and stowed identity**: carrying built and accepted 2026-12-23 (break it, carry the item, place it: the
  same laptop; docs/COMPUTER_SYSTEM.md §2.13). Use in the hand with its animations (§2.14)
  built and accepted 2026-12-23.
- ☑ **Battery banks and charged battery items** (docs/BATTERY_BANKS.md §11): phases 0–8 done, accepted 2026-12-22. Adjacent same-owner batteries (up to 64 loaded cells) form one storage node; each cell keeps its
  own energy; charged items carry a one-time claim held in the device state store.

---

## Open problems / risks being tracked
- See ARCHITECTURE.md §12 (R1–R16).
- Overloaded large mesh networks are the expensive energy case (POWER_SYSTEM.md §12).
- Only the developer-only diagnostic device still has placeholder art.
- The Team Reborn Energy version for 1.21.9 is unverified. Not to be added without verification and a decision.
- The extended menu type API name for 1.21.9 is still to be confirmed (needed in M6).
- Devices moved by external tools get a new id (documented behaviour, DEVICE_API.md §4).
- Building needs Mojang domains reachable (ARCHITECTURE.md §0.3).
