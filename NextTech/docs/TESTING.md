# NexTech — Testing

Rule: **a test is reported as passed only if it was actually executed**, and the results below
list the date, the command and the outcome. Anything not executed is marked **NOT RUN**.

## 1. Test levels

| Level | Location | Runner | Needs Minecraft? |
|---|---|---|---|
| Unit (pure Java) | `nextech-api/src/test`, `nextech-core/src/test` | JUnit 5 (`./gradlew test`) | no |
| Energy benchmark | `nextech-core/src/benchmark` | `./gradlew :nextech-core:energyBenchmark` (not part of `build`) | no |
| Unit (Minecraft types) | `nextech-mod/src/test` | JUnit 5 + Fabric Loader JUnit | classes only (no world) |
| In-world integration | `nextech-mod/src/gametest` | Fabric GameTest on a headless dedicated server (`./gradlew :nextech-mod:runGameTest`) | yes |
| Dedicated-server end-to-end | `scripts/server-integration-test.sh` | real server process, driven via its console, 5 sessions | yes |
| Production jar smoke test | manual procedure §4 | Fabric server launcher + release jar | yes |
| Client | manual procedure §5 | `./gradlew :nextech-mod:runClient` | yes |
| Multiplayer (2 clients) | manual procedure §6 | dedicated server + two clients | yes |

## 2. What is covered

### Pure Java (`nextech-core`, `nextech-api`): 665 tests (84 from M0/M1, 59 energy, 522 network)
- `DeviceRegistryTest` (18): creation, idempotent reconcile, unload → DORMANT → reload with the
  same id, copy of a loaded device, **copy of an unloaded device** (original never loaded),
  repair of missing records, type mismatch, replacement at the same location, chunk validation,
  orphan reclaim (same and other location, chunk index updated), removal location check,
  relocation across dimensions, purge, restore with conflicts (duplicate id rejected, duplicate
  location orphaned, ACTIVE → DORMANT), deterministic snapshot order, id-collision avoidance.
- `DeviceRegistryInvariantTest` (50 seeded runs × 400 random operations): after every
  operation there is at most one non-orphan record per location, the location and chunk indexes
  are consistent, and the status counts add up.
- `MigrationChainTest` (5), `ConfigSpecTest` (5), `SimpleRegistryTest`, `SimpleEventBusTest`,
  `SimpleCapabilityContainerTest` (2), `NamespacedIdTest` (2).

### Energy engine (`nextech-core/src/test/.../energy`): 59 tests
Every test checks results against amounts computed by hand or by independent code, never against
the engine's own report alone. The recording test endpoints fail if a producer is told it delivered
more than it offered, or a consumer received more than it requested.

| Class | Tests | Covers |
|---|---|---|
| `EnergyGridTest` | 42 | single generator and consumer; multiple generators (proportional load); multiple consumers; insufficient energy (proportional shares, rounding remainder rule); priorities; all-or-nothing consumers; disabled endpoints; variable production; batteries: charging from surplus, discharging after producers, several batteries, empty, full, never battery to battery, input/output modes, charging until full; cable capacity; weakest cable in a run; parallel paths; junction throughput; per-connection limit; capacity-limited high priority not blocking low priority; devices not relaying; channel compatibility; splitting; merging; disabled connections; switches (incl. one of two parallel paths); breakers: hard limit, automatic trip after N ticks, counter reset, manual trip, manual reset; transfer losses (sender pays, additive along a route, rounding never creates energy); invalid values and throwing endpoints; overflow with 50 × `Long.MAX_VALUE` offers; result reuse; degraded mode keeping limits and all-or-nothing; node status |
| `EnergyGridPropertyTest` | 8 | **conservation** under random topology churn (40 seeds × 60 ticks: switches, breakers, connections, node removal, new devices), checked against stored-energy changes read from the batteries; **exact loss accounting** (30 seeds); **determinism** (10 seeds, two identical runs, identical logs); **shared pool = router** in non-binding networks (30 seeds); **reuse = recompute** (10 seeds); **delivered total = independent Edmonds–Karp max-flow** on the uncompressed graph (60 seeds); degraded mode conserves energy and never exceeds the max-flow |
| `FlowNetworkTest` | 1 | push-relabel and Dinic agree over 300 random graphs with incremental capacity raises, leave no excess, and leave no augmenting path |
| `SimpleEnergyStorageTest` | 6 | rate and room limits, charge-efficiency remainder, discharge rounding against the storage, no overfill, restore clamping reported, invalid construction |
| `EnergyMathTest` | 2 | overflow-safe mul-div, saturation, `grossFor`/`afterLoss` are exact inverses |

### Minecraft types (`nextech-mod/src/test`): 40 tests
- `DeviceRegistrySavedDataTest` (6): NBT round trip keeping unknown keys, field-level rejection
  reasons, corrupt-entry quarantine (malformed, wrong type, duplicate id, location conflict),
  quarantine surviving save/load, future-schema backup, unsupported old schema quarantined whole,
  sorted output and round trip.
- `DeviceStateSavedDataTest` (3): round trip, per-type migration on access, undecodable and
  unknown-type entries kept verbatim, quarantine before overwrite.
- `DeviceSnapshotPayloadTest` (1): codec round trip, encoder truncation, decoder rejects oversized lists.
- `EnergyStorageStateTest` (3): battery state (with charge remainder) round trip through the device state store, invalid values rejected by the codec, energy above capacity reported when applied.
- `BreakerStateTest` (4, M3): breaker state round trip through the device state store (closed by
  default, overload and manual trips), six kinds of inconsistent values rejected by the codec, a
  corrupt stored entry falls back to "closed" and is kept, and the automatic-reset decision is
  deterministic (game time only), disabled at 0 and never applies to manual trips.
- `NetworkStateSavedDataTest` (8, M4.5): `nextech_network.dat`. Covers:
  - every durable setting (static address, reservations, subnets, transit group, cables with flags,
    wireless network and association, access rules) surviving save and load, and load-then-save
    writing the same compound; configuration made after attaching is saved;
  - unknown keys at the top level and in devices, interfaces, LAN groups, cables and associations
    written back;
  - corrupt content: non-compound entries, a missing id, an unknown role and an unreadable cable
    quarantined; an unreadable remembered address dropped alone; an unreadable subnet replaced by an
    automatic one; an unreadable access list failing closed (deny all); restore rejections (a
    duplicate device, a second cable on the same interface) quarantined too, and the quarantine
    surviving save and load;
  - missing data and missing optional fields taking defaults;
  - a newer schema backed up and loaded best-effort; an unsupported older schema backed up and
    quarantined whole; migration through an injected test chain (v0 → v1) with a pre-migration
    backup.
- `QuarantinedSettingsTest` (9, M5.1): schema 2. A real schema 1 file migrates to 2 with a
  `pre-migration-v1` backup and an unchanged configuration, and is not migrated again; reserved
  settings are stored only on commit (with seq, device, scope, index, cause, from/to, game time,
  original) and survive save and load; equal settings are not stored twice; the sequence continues
  after the highest loaded; a cancelled reservation stores nothing and leaves the file clean; the
  per-device (64) and global (4 096) limits count pending reservations and never evict; malformed
  entries go to the general quarantine while valid ones keep unknown keys. Review fixes: a commit
  that fails partway (here: marking the file dirty) leaves the store exactly as before and the
  reservation pending until cancelled; the file is marked dirty only when its content would change
  (online/offline and a failed reconfiguration do not; a cable, an applied change and stored
  settings do).
- `NexTechServicesImplTest` (1, M4.5): access policies through the registrar, in id order,
  duplicates rejected, the map read-only, nothing accepted after the freeze, at most 64.

### GameTests (`runGameTest`): 36 NexTech tests (9 identity + 15 energy + 12 network, +1 vanilla `always_pass`)
| Test | What it proves |
|---|---|
| `placed_device_gets_identity_and_exposes_capabilities` | UUID generation, registration, capability discovery through `NexTechApi` only |
| `breaking_device_deletes_record_and_state` | device removal deletes the record and its state |
| `cloned_device_gets_new_identity` | real `/clone`: copy gets a new UUID, original unchanged |
| `clone_over_existing_device_orphans_replaced_record` | `/clone` onto a device (flag 256, no removal callback): replaced record → ORPHANED(REPLACED) |
| `corrupt_id_in_block_entity_data_is_replaced_not_trusted` | real `/data merge` with an invalid UUID: new identity, old record orphaned, nothing deleted |
| `missing_registry_entry_is_repaired_with_same_id` | lost record rebuilt from the host with the same UUID |
| `silently_removed_host_is_detected_by_liveness_sweep` | block removed with flag 256 → HOST_LOST via the sweep |
| `chunk_unload_handler_keeps_device_dormant_and_reload_restores_it` | NexTech's unload/load handlers on a real chunk (the real unload is covered by the script) |
| `registry_and_state_survive_serialization_round_trip` | registry and state serialization from a live world |
| `network_follows_the_device_lifecycle_and_posts_events` | (M4.5; M5.1: no manual registration) a placed diagnostic device is admitted through its `nextech:network_device` capability (ENDPOINT, one wired interface) and comes online; `DeviceRegistered` is posted exactly once, then `AvailabilityChanged`; breaking the block (M1 `Removed`) unregisters it, posts `DeviceUnregistered` and forgets its admission |
| `devices_without_the_network_capability_are_never_registered` | (M5.1) a bound battery is never registered or admitted |
| `dormant_devices_keep_their_address_and_come_back_with_it` | (M4.5, isolated batch; M5.1: the router is the test-only `nextech-gametest:test_router`) both admitted; NexTech's real chunk-unload handler makes both offline, **removes the host's handler** and revokes its admission, while the host keeps its address and cable; the reload brings both back with the same address. With the offline cleanup removed from `NetworkWorld` (mutation) it fails at *"handlers are removed when the device goes offline"* |
| `a_changed_declaration_reconfigures_through_the_lifecycle` | (M5.1, isolated batch) the test router's declaration changes and its host is rebound through the chunk handler: a compatible change (a port in a new LAN group) keeps the host's address, creates the group, sets nothing aside and posts no `DeviceUnregistered`; an incompatible one (port 0 moves to LAN group 1) removes the cable, stores one quarantined setting and marks the file dirty |
| `a_declaration_that_starts_failing_takes_the_device_offline_without_a_rebind` | (M5.1 review fix, isolated batch) the test router's declaration starts throwing with no rebind: the re-check sweep revokes its admission and it goes offline with its record unchanged; when the declaration works again it is admitted again, still without a rebind |
| `a_host_rebound_without_the_capability_stays_offline_and_keeps_its_record` | (M5.1 review fix, isolated batch) the test router is rebound through the chunk handler without the capability: never online, not admitted, record retained and unchanged, its LAN has no gateway; rebound with the capability it comes back and the host is addressed again |
| `configuration_is_saved_through_the_world_save_file` | (M4.5; M5.1: admitted devices, schema 2; dirty marking as before a save) a configuration change marks `nextech_network.dat` dirty; what the server would write (schema 2) restores cleanly into a fresh engine with an equal snapshot, offline devices and no stored messages |
| `messages_flow_through_installed_handlers_and_endpoints` | (M5.2) two `nextech-gametest:test_endpoint` blocks (receiver + sender; their host overrides `capabilities()` to return a new container on every call, so this also proves M5.2 uses the binding token): both cabled to the test router and addressed, both installed (the router installs without handlers), the endpoint is attached once and bound to its own device; a message sent through it reaches the other's handler with the right source and a `DELIVERED` callback; API 0.4; `NexTechServices.network()` reads the engine (online, same route); the endpoint and the service refuse other threads |
| `breaking_the_block_ends_its_endpoint_and_handlers` | (M5.2) the diagnostic device installs without handlers; breaking a test endpoint ends its endpoint and handlers at once (send refused `SOURCE_UNAVAILABLE`), then the device is unregistered and reported offline |
| `devices_sharing_a_sender_object_are_refused_until_one_remains` | (M5.2) two endpoints exposing the same sender object get no handlers or endpoint and stay `shared sender` over time; replacing one with air installs the other with a usable endpoint |
| `an_invalid_declaration_installs_nothing_and_keeps_the_device_online` | (M5.2) 65 handlers: `installation failed`, the device stays online, no handlers, no endpoint |
| `unloading_ends_the_installation_and_reloading_gives_a_new_one` | (M5.2, isolated batch `chunk_isolated_messaging`) NexTech's real chunk unload ends the endpoint and handlers before any tick and the devices go offline; the reload installs again with a new working endpoint, the old one stays dead (`SOURCE_UNAVAILABLE`) |

**Energy GameTests (M3, `EnergyGameTests`)** use the real blocks, device manager and tick pipeline.
Expected values are worked out by hand from the content values (generator 128 FE/t, lamp 32 FE/t,
battery 512 FE/t, copper 256 FE/t, reinforced 4 096 FE/t, breaker trip ≥ 512 FE/t for 20 ticks).
Every test ends with `EnergyWorld.verify()` (no duplicate or stale nodes, symmetric links, one
storage per UUID). Tests run concurrently, so assertions only look at the test's own positions.
Tests that fire the chunk handlers run in their own test environments (`chunk_isolated_*`), each
of which is its own batch. The M1 chunk test was moved to such an environment too. In M5.2
`silently_removed_cable_is_dropped_from_the_grid_at_once` moved to `isolated_silent_cable`: until the
next energy tick its silently removed cable is a stale node, which the global `verify()` of energy
tests running in the same batch reported (a pre-existing race that the new GameTests' timing exposed).

| Test | What it proves |
|---|---|
| `generator_powers_lamp_through_cables` | real delivery: lamp 32/32, generator produced 32, one network of 4 nodes, balanced report, lamp block state lit |
| `battery_charges_from_surplus_and_discharges_without_generator` | charging at exactly 96 FE/t (960 FE in 10 ticks) with the lamp served first. After the generator is removed, discharge at exactly 32 FE/t (320 FE in 10 ticks) feeds the lamp |
| `cable_capacity_limits_transfer_and_tiers_differ` | a copper run carries exactly 256 of 384 FE/t, a mixed run is still limited by its copper cable, an all-reinforced run carries all 384 |
| `broken_cable_splits_network_and_replacement_reconnects` | breaking a cable removes its node and splits the network (nothing delivered, lamp unlit). Placing it back merges and delivers again |
| `silently_removed_cable_is_dropped_from_the_grid_at_once` | a cable removed with flag 256 (no removal callback, registry still ACTIVE) is out of the grid one tick later |
| `switch_disconnects_and_reconnects` | a placed switch is open, not conducting, in no network, and separates the networks. Player use closes it, `/nextech energy switch … open` opens it, and a raw block-state edit is honoured too |
| `breaker_trips_after_sustained_overload_and_resets_manually` | load 512 FE/t is measured every tick. The breaker trips after **exactly 20** overloaded ticks (`overload`, load 512), carries nothing from then on, its block state shows it, and it stays open for 30 more ticks (no automatic reset by default). Player use resets it |
| `breaker_manual_trip_persists_and_blocks_energy` | no trip below the threshold. Sneak-use trips it (`manual`), the trip is in the device state store under the breaker's UUID, it blocks energy, and the reset command restores the flow |
| `battery_charge_survives_chunk_unload_and_reload` | chunk unload: node removed, record DORMANT, store holds exactly 54 321 FE + 250 000 µFE. Reload: a **new** storage object with exactly that charge, same UUID |
| `chunk_leaving_and_reentering_full_status_without_unload_reactivates_devices` | **regression test for §7.3.** It fires Fabric's real `CHUNK_LEVEL_TYPE_CHANGE` event step by step: ENTITY_TICKING → … → INACCESSIBLE, then INACCESSIBLE → … → ENTITY_TICKING, with **no** `CHUNK_UNLOAD`/`CHUNK_LOAD` and the same block entities. The battery goes DORMANT, leaves the grid, and the store holds 12 345 FE + 125 000 µFE. It stays DORMANT for 5 more ticks, then comes back ACTIVE with the same UUID and exact charge, one node per block, and the battery-cable connection rebuilt. With the listener removed (mutation) it fails: *"INACCESSIBLE chunk did not make the battery dormant"* |
| `reloaded_chunks_rebuild_the_same_topology_without_duplicates` | unload and reload all chunks of a circuit: every node is removed, then rebuilt one per block. Battery charge, open switch and manual breaker trip are kept, the connections are rebuilt and the battery feeds the lamp again |
| `rebinding_and_cloning_never_duplicate_nodes_or_energy` | block-entity NBT holds only the id and host version. Rebinding the same host keeps the same storage object and charge. A `/clone` copy gets a new UUID and an **empty** battery, while the original keeps 40 000 FE |
| `separate_grids_stay_independent` | two grids get different network ids. An overloaded grid (160 of 128 FE/t, proportional 25/26 shares, unmet 32) does not affect the other, and removing its generator does not either |
| `client_visible_state_follows_the_server_and_cannot_drive_it` | lamp and battery mirrors follow the server. The update tag sent to clients holds only id and status. Forged `tripped` and `charge` block states change nothing and are restored. A trip is mirrored |
| `inspection_commands_are_read_only` | `energy node`, `network`, `stats`, `networks` and `verify` change no topology, energy or tick count |

### Dedicated-server end-to-end (`scripts/server-integration-test.sh`): 80 checks (20 identity + 45 energy + 15 network)
A flat throw-away world in `nextech-mod/run/integration`, 5 server sessions. Network checks (2 from
M4.6, 8 from M5.1, 5 from M5.2: API 0.4 reported at startup; the diagnostic device, its clone, the
reloaded device and both after the restart show `handlers: installed, no handlers`), through the diagnostic device's read-only `network:` line: the device and its
clone are admitted and online; the reloaded device is admitted again; after the restart
`nextech_network.dat` restores both (`Network ready: 2 devices`), with no restore or migration issue,
and both come online again; after the registry files are deleted the network keeps both records and
the repaired device is admitted again. The offline state while DORMANT is not visible from the
console (diagnostics are shown only for ACTIVE devices); the GameTests check it.
1. Startup. `/setblock` creates a device with a UUID (ACTIVE). Real `/clone` gives the copy a
   different UUID. **Real chunk unload** (`/forceload remove`): the server reports chunk [625, 625]
   unloaded (`/nextech chunk`: `loaded=false`, holder gone), then → DORMANT. Reload → ACTIVE with
   the same UUID.
2. **Restart:** both UUIDs persist. The last-known-good copy is written.
3. **Corrupted `nextech_devices.dat`** (random bytes): the original is preserved in
   `nextech/backups/`, the registry is recovered from the known-good copy, and UUIDs are intact. The
   corrupt file is never copied over the known-good copy.
4. **Registry files deleted:** records are repaired from the hosts with their original UUIDs.

Energy (M3). **Circuit A** is generator, copper cable with a lamp on top, switch and copper cable in
chunk x=627, then reinforced cable and battery in chunk x=628 (it crosses the border x=10048).
Chunk 625 stays force-loaded, so chunks 626 and 627 can never unload (see §7.3). Chunk 627 is at
distance 2 from it, level 33: loaded but not ticking, like the edge of a player's view. Chunk 628
is at distance 3, so it unloads once its own forceload is removed.
**Circuit B** is four generators, breaker, cable and battery (512 FE/t, so it overloads):
- Session 1:
  - delivery 32/32, battery +96 FE/t, the cross-border cable in the same network as the battery,
    `verify` OK with 15 nodes;
  - the breaker trips on overload, then nothing flows. A manual reset restores +512, and it trips again;
  - the switch opens: the battery is isolated (+0) and the lamp stays powered;
  - **real unload of chunk 628** (`/forceload remove`). `/forceload query` and `/nextech chunk` are
    printed before and after. The DORMANT checks run only once the server reports
    `loaded=false` (level 34, INACCESSIBLE, no holding ticket, no player). Chunk 627 stays loaded.
    The battery goes DORMANT and is no longer a node, `verify` is OK with 13 nodes, the lamp stays
    powered, and **10 s later the chunk is still unloaded and the battery still DORMANT** (NexTech
    does not load the chunk);
  - reload: the server reports `loaded=true`, then the battery is ACTIVE with the same UUID, the
    device record total is unchanged (17), the charge is **exactly the same**, `verify` is OK with
    15 nodes, and after the switch closes the battery charges again (the cross-border connection is
    rebuilt).
- Sessions 2, 3 and 4 (restart, corrupted registry, deleted registry): the battery charge is the same
  to the FE, the breaker is still tripped (overload), the switch is still open, the lamp is powered,
  and `verify` is OK with 15 nodes. The repaired battery keeps its UUID, and with it its charge.
- Session 5 (performance): a 64 × 64 copper cable plane (4 096 cables) with 64 generators, 64
  batteries and 64 lamps placed by `/fill` (4 303 energy nodes in total). The script records
  `/nextech energy stats`, `/tick query` and `/nextech energy networks`, and checks `verify`.

There must be no errors or exceptions in sessions 1, 2, 4 and 5. The only exception allowed is vanilla's
Yggdrasil public-key fetch, which fails without internet access and is not needed with
`online-mode=false`. Run it offline with `NEXTECH_GRADLE_FLAGS=--offline scripts/server-integration-test.sh`.

### Network (M4.1–M5.3.1): 545 tests, IMPLEMENTED
522 pure Java (149 from M4.1–M4.4, 50 from M4.5, 14 from M4.6, 48 from M5.1, 74 from M5.2, 187 from
M5.3.1) and 23 Minecraft-type (above; 9 from M5.1, 5 from M5.2).
- **M5.3.1 cable core** (`nextech-core/src/test/.../network/cable`, 187 tests, NETWORK_SYSTEM.md
  §17.9; the real M4 engine wherever links are involved):
  - **Tracing and placement.**
    - `CableTracerTest` (29): every C3 case. Runs of 256 and 257 cells, turns and climbs,
      one-sided, dangling and no-port bits, unknown before or after an inconsistency, two cables at
      either end, same device, pending hosts and mappings. Tracing never writes.
    - `CableEditorTest` (31): placement candidates, extending open ends, parallel runs never
      merged, unknown neighbours never linked, taken ports, joins and shared cells, the same device
      on the same or different interfaces, malformed meeting cells, existing cycles, three or more
      candidates, run and join length boundaries (255 to 257), `addLink`, `removeLink`,
      `removeCell`.
    - `CableProbeTest` (5).
  - **Bounds and architecture.**
    - `CableBoundsTest` (8): exact unit counts. Trace 2L + 27; worst trace 539, or 543 with the
      apply reads; worst probe 1 040; constructed worst placement 1 034. One unit per view call.
      300 random adversarial worlds of long runs with defects (maxima: trace 525, probe 605,
      placement 523), all under the caps.
    - `CableArchitectureTest` (5): only java.* and NexTech imports; algorithms never hold the raw
      world; engine reads metered; only `EngineCableLinks` knows `NetworkEngine`; no device
      identity for cables.
  - **Reconciliation.**
    - `CableReconcilerTest` (14): D4 actions, far-end dedup, the near end's EMPTY removes a link
      with the far end unloaded, UNKNOWN preserved and retried on chunk load, unchanged link keeps
      its enabled flag, stale and gone devices, quarantine reported only, mutation cap and budget
      respected and resumed, probes, order independent of triggers.
    - `CableReconcilerMutationTest` (11): replacement order and drained M4 events. A failure at
      each of the three steps restores the snapshot and posts **no** connection events. A disabled
      flag is restored. A failed undo suspends with events matching the real topology. A throw
      suspends. Retry, three failures, the 3-mutation reserve. The reconciler never ticks the
      engine.
  - **Chunk data and classification.**
    - `CableChunkDataTest` (9): round trip, the CRC covers `logSeq`, a CRC mismatch is written
      back verbatim, reserved bits and out-of-range y and duplicates are kept as damage, per
      position and per chunk repairs, opaque data.
    - `CableChunkClassifierTest` (10): KNOWN_EMPTY only with a trusted log that does not list the
      chunk; MISSING; LOG_UNTRUSTED. A `logSeq` naming another chunk within the count is a
      mismatch that degrades the log, and so are another dimension's log id, a sequence beyond the
      count and cells without a record.
  - **The chunk log.**
    - `CableChunkLogTest` (28): the five correction 1 tests
      (`corruptAcknowledgedFinalRecordDegrades`,
      `corruptAcknowledgedFinalRecordWithMissingAttachmentRemainsUnknown`,
      `shortTrailingFragmentCanBeTruncatedAndForced`, `completeBadFinalRecordIsNeverTruncated`,
      `validRecordThenInvalidBytesDegradesAndPreservesFile`). Also: fragment salvage, truncation
      failure, the id rules of correction 2, the write order, a failure at each write step (FAILED,
      no acknowledgement, no count advance, no retry, clean restart), partial writes, size
      mismatch, world mismatch, the IO-thread service.
    - `CableLogAnchorTest` (21): clean truncation by 1, 2 or all records; anchor ahead; anchor one
      behind (covered) or two behind (detected); missing, short or unreadable anchor; both or one
      slot corrupt; slot of another log; chain mismatch in the newest or older slot; non-adjacent
      slots; wrong parity; the unacknowledged record covered only after the whole chain checks;
      anchor extension failure; fragment beside an unacknowledged record; startup force failure.
    - `CableLogAnchorCrashTest` (3): a crash at every append step (2 anchor parities and 11 torn
      lengths × both disk images: 330 cases) always restarts READY with every acknowledged
      record; a crash at every recovery step; no append after a failed append.
    - `CableLogBootstrapCrashTest` (6): a crash at every creation step (B1, B1a, B2, B2a, B3)
      never becomes READY without a recorded id; after the id is recorded the log is READY with
      that id; without directory sync it fails closed; a later bootstrap is never adopted.
    - `NioCableLogFilesTest` (3): the real file system (create, append, reopen, lock, torn tail).
  - **Property tests (10 000 seeds each).**
    - `CableSafetyPropertyTest` (3):
      - tracer monotonicity (42 905 positive traces, each unchanged under 3 completions of the
        unknown);
      - reconciler justification (2 395 links added, 13 769 removed, 955 kept, each justified by
        a positive observation);
      - placement and edit invariant (106 016 link ends).
    - `CableLogPropertyTest` (1): appends, crashes with torn writes, injected IO failures,
      restarts from both images, crashes during recovery, and at most one piece of outside damage
      per run. Totals: 64 163 acknowledged records, 30 535 restarts, 5 239 crashes, 5 345 failed
      writes, 4 779 runs degraded by damage. No acknowledged chunk was lost while the records were
      trusted, and the log was never DEGRADED without damage. Excluded double failures: a
      consistent rollback of both files, or a record rewritten so that its CRC and the SHA-256
      chain both still match.
- **M5.2** `HandlerInstallerTest` (41, real engine; simulated bindings, admission and server thread;
  invariants checked after every tick): installation of admitted online devices only; provisional
  endpoint during `attached` (sends refused, nothing queued, no revoke); a device never split, a
  device without handlers costs 1; budget clamping; id order over several ticks; invalid
  declarations (> 64, null key/value/map) not retried until the next binding; routers refused;
  throwing `handlers()`/`attached` retried at 20 then 40 ticks; an `Error` in `attached` leaves no
  handler and propagates; reentrant revocation during `attached`; immediate revocation on
  notification; rebind, silent unbind and changed sender detected on use; forget; shared senders
  refused until one remains and a later sharer revoking the holder; suspension while a new binding
  is checked; a failing lookup keeps the gate shut; other-thread and post-close behaviour; the
  service reads the engine. **Callbacks (rev 6.1):** structural field check of `GuardedCallback`
  (exactly `Installation`, `int`, `long`, `boolean`; acceptance test); GC reachability of the callback
  and table while the message is queued (supplementary; aborted, not failed, if no collection in 20
  attempts; collected in every run so far); no call after revoke or close (queued and delivered);
  stale wrappers vs a later installation's slot 0 and vs a reused slot; 63 → 64 exactly once,
  duplicates and refusals; reentrant callbacks (revoke own installation, send again, complete another
  wrapper, throw an `Exception` → `CALLBACK` fault, throw an `Error` → propagates, slot released
  first in both); silent unbind (cleared and replaced token) → suppressed, revoked STALE.
  Lifecycle: reconfiguration reinstalls without rediscovery; unload/reload gives fresh handlers and
  endpoint.
- **M5.2** `SenderIndexTest` (19): identity not equality, collisions never merge; bounded resumable
  placement (exact node-visit count); cursors on one and on two consecutive unlinked nodes (no match,
  match further on, end unlinked); cancelled placement; resolution items dropped on rebind, on a new
  claimant, on removal; 64 per tick FIFO by creation with valid and stale mixed; one item per claim
  over repeated 2 → 1 → 2 → 1; discovery fail-closed, absent bindings not gating, a later bind raising
  the flag, a failing lookup not starving others; validation of silent unbinds; GC-independent stale
  claims (weak references that never clear give the same answers); random churn against a model (20
  seeds); **the gate never opens over an undiscovered sender binding** (30 seeds × 600 steps with
  random lookup failures, brute-force reference, invariants after every unit).
- **M5.2** `HandlerInstallerWorkloadTest` (10): 1 000 and 10 000 devices at B = 64/256/4096 (and
  collision-heavy runs with 8 or 64 hash buckets): registration, 50 idle ticks (no work), 200 ticks of
  1 % churn (unload, reload with a new declaration, reconfiguration, silent unbind/rebind notified a
  tick later, offline/online); every tick's report within its limits; final state equals a
  brute-force model (installed / shared sender / offline, handler counts, usable endpoints).
- **M5.2** `NetworkAdmissionTest` (+4): the listener hears each fresh admitted binding once,
  reconfiguration and re-admission by the sweep; a throwing listener is counted and changes nothing;
  admission is identical with and without it.
- **M5.2** `NexTechServicesImplTest` (+1): a receiver or sender capability without
  `nextech:network_device` is refused at registration. `BindingTokenArchitectureTest` (4, source
  checks): `reconcile` keeps `live.put` → `bind` → `notifyLive`; the token is set in `bind`, cleared in
  `unbind`, read through a package-private final accessor while `capabilities()` stays overridable;
  the installer gets `DeviceManager::binding` and nothing in the mod reads receivers or senders
  elsewhere; every `capabilities()` call in `HandlerInstaller` and `SenderIndex` is on a
  `BindingToken`.
- **M5.1** `NetworkReconfigureTest` (18): planning (unchanged, invalid, unknown); kept configuration
  (added interface keeps address, cable and access list; a removed interface quarantines only its
  cable with its enabled flag; a kind change at the same index is incompatible; a dropped access
  point quarantines its wireless network and associations; a disabled dropped interface; a router
  keeps the groups it still declares and frees the dropped subnet; ENDPOINT → BRIDGE keeps the
  address); role changes to and from ROUTER (addressing or groups quarantined, the reservation
  released, `DeviceUnregistered` then `DeviceRegistered`); handlers removed on commit; stale and
  foreign plans refused without change; repetition sets nothing aside twice. **Failure injection
  (review fix: every change, not only every step):** for each of 5 scenarios the fault hook's calls
  in a successful commit are counted, then the commit is failed at **every** call in turn and in
  the `onApplied` callback; after each, the snapshot, every device's info, the networks, the handler
  counts, the change counter, the subnet allocator's position and the published events are exactly
  as before, `verify()` passes, and the same change then succeeds. An `Error` at the first, middle
  and last fault point is rolled back the same way and rethrown. A failed change followed by the
  device going offline publishes exactly what going offline publishes on an identical engine. A seeded random run of 300 operations (connects, availability,
  reconfigurations) passes `verify()` after each and is identical across two runs. Every committed
  state restores into a fresh engine without issues to the same snapshot. With the rollback removed
  (mutation) the failure-injection and admission tests fail.
- **M5.1** `NetworkAdmissionTest` (30, with the real M1 `DeviceRegistry`, in the server's order:
  removals, admission, availability): registered once and online; no capability → never
  registered; a registered device whose live host loses the capability is retained offline with its
  record unchanged; five lookup failures (exception, null role, null list, null element, throwing
  role) fail closed, also for a registered device; invalid declarations fail closed; no device
  online before its turn; dormancy, removal, relocation; break and paste in the same tick
  (`REPAIRED`) starts from defaults; copies of live and dormant devices get new identities and
  defaults; **orphan reclamation keeps identity and configuration and a returning original gets a
  new id** (the documented M1 limitation, NETWORK_SYSTEM.md §17.7.7); budget clamping (0, negative,
  above 4 096, `Long` extremes) with 5 000 devices; carry-over in order and new arrivals waiting their
  round; cheap checks bounded and the queue deduplicated; handlers removed on dormancy, rebind,
  orphaning and failed admission, with a single offline event and no flicker; the offline callback;
  `applyRemovals`; reconfiguration through admission stored once, refused when the quarantine is
  full, and cancelled with no change and no event when the commit fails. Review fixes: a declaration
  that starts failing, a capability that disappears and a declaration that changes, all **without a
  rebind**, are found by the re-check sweep (offline with the record unchanged and back again; offline
  and retained; reconfigured once, staying online); 100 devices are all re-checked within ⌈100/16⌉
  ticks, unchanged ones keep their handlers and publish nothing; 200 seeded churn ticks with random
  budgets never exceed the unit or check bounds and never leave a device online that is not admitted
  and live; the sweep looks at no more than 128 ids after 4 080 were processed; a store that fails
  inside the transaction rolls the engine change back and releases the reservation; a failed
  re-admission publishes exactly an offline transition (compared with a control engine) and leaves
  no handlers; server stop removes every handler, idempotently.
- `Ipv4AddressTest` (24, api): parse and print; 10 000 random round trips; 19 malformed strings
  (leading zeros, signs, spaces, non-ASCII digits, too many or few octets...); unsigned order;
  reserved ranges.
- `Ipv4SubnetTest` (18, api): /24, /16, /30, /31, /32 and /0 maths; 20 000 random subnets checked
  against an independent `long`-arithmetic reference; overlap and containment; 11 malformed or
  unnormalised strings; `LanGroupRef` bounds.
- `NetworkValuesTest` (4, api, M4.2/M4.3): `InterfaceSpec` / `InterfaceRef` bounds and order;
  `WirelessNetworkConfig` name and key limits; views copy their lists; `RouteHop` / `RouteInfo`
  validation.
- `AddressPoolTest` (5): router holds the first host; lowest free; /30 and /24 exhaustion; /16
  bounds; invalid claims and releases; 50 000 random claims and releases against a set-based model.
- `SubnetAllocatorTest` (5): candidate order 192.168.1–254 → 10.x.y → 172.16–31.x; candidate index
  against brute force for 308 subnets; lookup and overlap; skipping static subnets and reusing
  freed ones; all 69 630 remaining candidates filled until exhausted, then 400 random
  release/allocate steps against brute force.
- `NetworkEngineAddressingTest` (24): the M4.1 tests, ported in M4.2 so devices get addresses by
  being cabled into a router's network (the M4.1 stand-in `assignAutomatic` was removed). Covers:
  - identity: duplicate registration, unregister (also removes cables), fresh state on
    re-register, offline keeps the reservation, the device limit;
  - router subnets: world-unique automatic subnets and their reuse; static subnet validation and
    `SUBNET_IN_USE`; `SUBNETS_EXHAUSTED`; transit groups;
  - automatic addresses: lowest free in join order; bridges; sticky addresses across networks and
    after a router is replaced; admin release; a full pool leaves the device `UNASSIGNED` until an
    address frees up; role and mode errors;
  - static addresses: reservation; 8 invalid addresses; `ADDRESS_IN_USE` (offline holder, router
    address, static holder); unmanaged statics; mode switches;
  - conflicts and changes: `CONFLICT` in assignment order, first in an unmanaged, then a managed
    network, with recovery; router-address collision and `INVALID`; re-addressing on subnet change;
    router removal.
- `NetworkTopologyTest` (20, M4.2):
  - interfaces: list validation; several interface kinds on one device;
  - cables: creation and removal; 9 invalid connects (unknown, incompatible, same device,
    duplicate); cabling offline devices; disabled interfaces and cables; offline and disabled
    devices leaving and rejoining with the same addresses;
  - membership: a loop plus a parallel cable (each device once, unique addresses), cut step by
    step until the network splits; split and rejoin keep addresses; router LAN groups as separate
    networks, and two groups merged through an outside switch (lowest group manages); merging two
    managed networks;
  - endpoints: an endpoint joining through its lowest up interface only, and falling back; a peer's
    active-interface change noticed across networks;
  - wireless: association with keys, `WRONG_KEY`, `NO_WIRELESS_NETWORK`, disassociation;
    compatibility (`INCOMPATIBLE_INTERFACES`, `SAME_DEVICE`); remembered associations re-established
    after the AP returns; disabled network; key change; `clearWirelessNetwork`; range through the
    coverage callback (`OUT_OF_RANGE`, `coverageChanged`, a throwing callback); 256-client limit and
    moving between APs;
  - addresses: static addresses validated against the device's actual network; simultaneous joins
    addressed in id order whatever the build order (4 orders).
- `NetworkRoutingTest` (14, M4.3). Every route is also compared with `ReferenceRoutes`, an
  independent reference built only from the public views: it computes distances backwards from the
  destination, then walks forward taking the smallest router id, then egress group, that gets one
  step closer. Covers:
  - reach: two networks through two routers (by device, by address, to the router's own address;
    LAN membership not merged); one router forwarding between its LAN groups; a 5-router chain with
    all host pairs;
  - choice of route: fewest routers beats a longer path, and the long way returns after the
    shortcut is cut; `DeviceId` tie-break between two routers in the same network; an earlier
    router's lower egress group deciding first; the lower of two egress groups into the same
    network;
  - loops: a ring of 8 routers with double chords (shortest way round, no router twice);
  - failures: routing around offline and disabled routers, a disabled uplink interface, a disabled
    cable, an unregistered bypass, and recabling;
  - ends: unmanaged source or destination, unknown devices and addresses, routers as ends,
    unavailable ends, separate islands;
  - hop limit: 32 routers routed, 33 give `HOP_LIMIT_EXCEEDED`, and a shortcut brings them back
    within the limit;
  - cache: hits, LAN churn keeping routes, a router change in another domain keeping them, no
    search across domains, invalidation and recomputation in the changed domain; the LRU bound;
  - large: a 15 × 15 router grid (225 routers, 300 random pairs and corner to corner) and cutting
    off a corner;
  - random: 6 seeds × 400 topology changes (router cables, switch uplinks, offline routers, disabled
    interfaces, subnet and transit groups, disabled hosts), with 6 route checks by device and by
    address after every change against the reference, and `verify()` every 10 steps.
- `MessageValuesTest` (5, api, M4.4): payload immutability and bounds; receipt and fault
  validation; selectors; any deny wins whatever the rule order; `MessageLimits` ranges.
- `NetworkMessagingTest` (24, M4.4). Covers:
  - delivery: direct (managed and unmanaged), across one router, across five routers, to itself;
  - addressing: by `DeviceId` and by address; router, network, broadcast and invalid addresses;
    free and reserved addresses; unmanaged addresses; offline, unplugged and moved holders;
    messages that stay bound to the device when its address passes to another; a local unmanaged
    address winning over a router subnet;
  - availability: offline and disabled sources and destinations at send and at delivery;
    unregistered ends; routers as ends; no address;
  - unreachable: no route, unmanaged networks, 33 routers;
  - routes broken before delivery (a cable, a router offline, an alternative path appearing);
    disabled router and host interfaces;
  - handlers: missing, registration errors and limits, dropped on unregister; exceptions in
    handlers and callbacks (contained, reported once, bounded to 64 per report); re-entering the
    tick; replies handled one tick later (ping-pong);
  - access: destination deny, allow list, deny over allow in both orders, channel rules, rules
    changed before delivery; router rules on crossing traffic only, routing ignoring access, a
    denying bypass after a reroute; global policies (id order, no payload, re-asked at delivery,
    fail-closed with a fault, limits);
  - limits: payload size, outbox and global queue, expiry, deliveries per tick, identical results
    for identical runs, invalid limits and arguments.
- `MessageDeliveryRandomizedTest` (2, M4.4): 8 seeds × 1 500 steps of random router cabling,
  router and host availability, host moves (including to an unmanaged switch), disabled interfaces,
  random access lists on hosts and routers, static and automatic addresses, handlers added and
  removed, hosts unregistered and re-added, random sends (by id and by address, all channels, sizes
  over the limit, bursts that fill the queues) and calm and busy tick phases. An independent model,
  built only from the public views and `ReferenceRoutes`, predicts:
  - every send result;
  - every tick's outcomes, in order;
  - every callback;
  - the fault count.

  Replies are sent from inside handlers during the tick. The walk must produce every `SendResult`
  and `DeliveryResult` except `HOP_LIMIT_EXCEEDED` (covered by `NetworkMessagingTest`). A second
  test checks that identical seeds give identical logs.
- `NetworkEngineRandomizedTest` (4): random walks over every operation, including cables, wireless,
  coverage and enable flags:
  - 8 seeds × 4 000 steps, with `verify()` after every step. It checks that the incrementally
    maintained networks equal a from-scratch computation, plus every pool and address rule, and
    duplicate-freedom and membership through the public view;
  - a 60 000-step walk that must produce every result code (except three limit results with their
    own tests);
  - identical results for the same seed;
  - identical networks for 6 registration and cabling orders.
- Mutation checks (2026-12-09). Each was run against the network tests and then undone:

  | Mutation | Failing tests |
  |---|---|
  | (M4.1) `setStatic` duplicate check disabled | 2 |
  | Peers of a changed device no longer marked | 1 (the targeted test, written after this mutation first went undetected) |
  | Networks reached during a rebuild no longer dissolved | 2 |
  | The endpoint active-interface rule ignored | 2 |
  | Address re-checks disabled | 35 |
  | (M4.3) Routers visited in descending instead of ascending order | 16 |
  | (M4.3) Hop limit off by one (`>=` instead of `>`) | 1 |
  | (M4.3) Changes in router grouping not marked for routing | 16 |
  | (M4.3) Cached routes used without checking the domain version | 6 |
  | (M4.3) A router's own groups not linked in the domain graph | 13 |
  | (M4.3) The online/enabled check on routers in the search removed | 0: an *equivalent* mutation. An unavailable router's groups are always isolated in single-group networks (M4.2), so the search cannot reach them. The check stays as a safeguard |

  M4.4 mutations, each run against the api tests and the core network tests (168 tests), then
  undone:

  | Mutation | Failing tests |
  |---|---|
  | First matching rule wins instead of any deny | 2 |
  | Route not re-checked at delivery | 5 |
  | Access not re-checked at delivery | 5 |
  | Messages sent during a tick handled in the same tick | 3 |
  | Expiry off by one (`>=` instead of `>`) | 2 |
  | Outbox slots never released | 22 |
  | Address ownership not checked (any pool holder accepted) | 3 |
  | Router rules skipped | 3 |
  | Handler exceptions not caught | 3 |
  | A throwing policy allows (fail-open) | 3 |
  | No lookup in the sender's own unmanaged network | 4 |
  | Global queue bound ignored | 1 |

M4.5 tests (`nextech-core`):
- `NetworkPersistenceTest` (24). Covers:
  - an exact, deterministic snapshot round trip; restored devices offline with the same identity
    and addresses;
  - static addresses, automatic reservations not reassigned (newcomers get the next free address),
    router subnets (static and automatic, new routers avoiding restored ones), cable flags,
    wireless networks and associations (coverage re-checked), access rules;
  - any load order giving the same addresses; pending messages never delivered after a restart (no
    callbacks); handlers registered again; the static sequence counter continuing, also when
    `next_sequence` is lost;
  - missing data and a default group 0; restoring into a non-empty engine refused;
  - recovery: duplicate ids (first wins), overlapping subnets (static first, then lower group),
    invalid statics, conflicting reservations, stale connections, inconsistent entries, the device
    limit, each listed in the `RestoreReport`;
  - random topologies (6 seeds) surviving a restart unchanged.
- `NetworkLifecycleTest` (12; the 12th, from M4.6, checks that one `apply` rebuilds membership
  once however many devices changed), driven by the real M1 `DeviceRegistry` events: unload and reload
  keeping the address; a middle router unloading (`NO_ROUTE`, one `RoutesChanged`) and coming back;
  deletion cleaning up only that device; relocation keeping identity and re-checking range; orphan
  and reclaim; a copied device (`DUPLICATE_REASSIGNED`) never duplicating an address or cable;
  unknown devices ignored; `apply` asking only about changed ids; restarts in shuffled load orders;
  devices already live at start.
- `NetworkEventsTest` (14): exact event lists for each kind and all eight in one drain, contract
  order, duplicate and undo suppression, chunk unloads without address events, unregistration
  order, re-registration under the same id, `RoutesChanged`, wireless connections, no events from a
  restore, listener exceptions, no recursion from listeners, determinism, record validation.
- `NetworkEventsRandomizedTest` (1): 6 000 random steps with restarts every 500. A model built only
  from the events must equal the engine's state after every drain; every event kind occurs at least
  20 times.

M4.5 mutation checks (2026-12-09), each run against the core network tests (148) or the mod tests
(26), then undone. All were caught:

| Mutation | Failing tests |
|---|---|
| Reservation not saved in the snapshot | 4 |
| Restored reservations not claimed | 6 |
| Restored devices come back online | 3 |
| Duplicate device ids not rejected (last wins) | 1 |
| Subnet repairs place automatic subnets before static ones | 1 |
| Static sequence counter not raised past restored sequences | 1 (the targeted test, written after this mutation first went undetected) |
| Restore does not reset the event baseline | 2 |
| Removed device only taken offline (not unregistered) | 1 |
| Dormant device unregistered instead of taken offline | 3 |
| Lifecycle ignores whether the host is live | 5 |
| Relocation does not re-check coverage | 1 |
| Unchanged availability still reported (no duplicate suppression) | 7 |
| Address reports not marked for events | 5 |
| Links of a changed device not marked for events | 3 |
| Event publishing re-entrant | 1 |
| Routing-domain changes not marked for events | 5 |
| (mod) Unknown keys not written back | 2 |
| (mod) Unreadable access list fails open | 1 |
| (mod) Unreadable subnet not replaced by an automatic one | 1 |
| (GameTest) `NETWORK` tick phase not registered | 3 of 28 required GameTests |

M4.6 tests (`nextech-core`):
- `NetworkScaleTest` (13), at benchmark scale. Covers:
  - routes in a 1 000-router, 10 000-device campus equal `ReferenceRoutes` before, during and after
    5 % of the routers fail together, and recovery in two batches; the hop limit at 39 routers;
  - the route cache stays at its bound (1 000) over 6 000 random queries, and routes stay correct;
  - an uncached route search allocates less than 4 KiB, its result only (≈ 150 KB before M4.6);
  - a 10 000-device LAN: every host addressed, addresses unique and found by `findByAddress`;
    12 cycles of 1 000 random hosts (and sometimes a bridge with its subtree) unloading and coming
    back in shuffled halves give exactly the same addresses, and newcomers never take a reservation;
  - a 10 000-device campus with statics, disabled devices and disabled cables: restore is exact, and
    three restarts with shuffled load orders in uneven batches give the same network;
  - 20 000 messages over a 256-router grid: each delivered once, in global send order, to its
    destination's handler, and no tick over its budget;
  - limits: outbox (4) and global queue (5 000) with exact refusal counts, 500 deliveries per tick,
    expiry exactly after 5 ticks (2 500 delivered, 2 500 expired), outbox slots released; device limit
    (10 000) and access-point clients (256) at their boundary;
  - events at scale: 40 lifecycle batches over a 3 000-device campus; the event model equals the
    state after every drain, no event twice, nothing left over;
  - lifecycle batches: the same result for any order inside the batch (6 seeds × 60 ticks, mixed
    topology with wireless, statics and conflicts), equal to a plain call for a single change, and
    one membership rebuild per batch;
  - rebuild marks never wrap around: each step makes the next mark equal, in `int` arithmetic, to the
    mark of nodes no rebuild has visited since;
  - determinism: a full scenario (build, churn, cable changes, 12 000 sends, restart) gives the same
    SHA-256 digest twice in the same JVM and once in another JVM with `-XX:hashCode=2`.

M4.6 mutation checks (2026-12-09), each run against the core network tests (162) or the mod tests
(26), then undone. The 19 M4.5 mutations above were run again and all were caught again. New:

| Mutation | Failing tests |
|---|---|
| `batch()` settles after every call | 3 |
| Lifecycle `apply` not batched | 1 |
| Rebuild marks truncated to `int` | 1 (after the test was strengthened: the first version did not detect it) |
| Route cache bound ignored | 3 |
| Route search marks reused between searches | 29 |
| Router group array not updated when a group is created | 127 |
| Route hops stored in reverse order | 17 |
| Outbox limit ignored | 3 |
| Delivery budget ignored | 5 |
| Expiry off by one | 3 |
| (GameTest) `NETWORK` tick phase not registered | 3 of 28 required GameTests |

M5.3.1 (2026-12-10, `./gradlew --offline :nextech-core:test --tests 'dev.nextech.core.network.cable.*'`):

| Mutation | Cable tests failing |
|---|---|
| Reconciler acts on UNKNOWN observations too | 2 (`unknownPreservesTheLinkAndRetriesWhenTheChunkLoads`, `reconcilerChangesOnlyWhatAPositiveObservationJustifies`) |
| Log accepts fewer records than anchored | 5 (`cleanTruncationOfAcknowledgedRecordsIsDetected` ×3, `anchorAheadOfTheLogIsDetected`, `acknowledgedChunksAreNeverLost`) |

The M4.1–M4.4 mutation sets were not re-run one by one (their scripts were not kept). The four
message-limit mutations above repeat the most critical M4.4 ones.

## 3. Mutation check
To confirm the GameTests can fail, `devices.livenessChecksPerTick` was set to 0. The liveness
test then failed with *"sweep has not orphaned it yet: ACTIVE on tick 202"*. Config restored afterwards.

M3 (2026-12-09): with the `CHUNK_LEVEL_TYPE_CHANGE` registration in `NexTech.java` removed,
`chunk_leaving_and_reentering_full_status_without_unload_reactivates_devices` failed with
*"INACCESSIBLE chunk did not make the battery dormant on tick 2"* (1 of 25 required tests). The
registration was restored afterwards (§7.3).

## 4. Production jar smoke test (procedure)
1. Download the Fabric server launcher for 1.21.9 / Loader 0.20.1 (`meta.fabricmc.net`), plus Fabric API 0.134.1+1.21.9.
2. Put `nextech-<version>.jar` and Fabric API into `mods/`, accept the EULA, start with `nogui`.
3. Console: `forceload add 0 0`, `setblock 0 -60 0 nextech:diagnostic_device`, `nextech device at 0 -60 0`.
4. Expect: the mod list shows `nextech` with nested `nextech-api` and `nextech-core`, plus
   "NexTech API … ready", a device UUID, status ACTIVE, and `nextech:diagnostics [live]`.

5. Client: `./gradlew :nextech-mod:prodClient -PprodClientArgs="--username Tester --quickPlayMultiplayer localhost:<port>"`
   runs the real client with only the release jar and Fabric API (fresh `build/run/prodClient`).
   On a fresh run directory set `onboardAccessibility:false` in its `options.txt` first, or the
   accessibility screen blocks quick play.

## 5. Client check (procedure)
`./gradlew :nextech-mod:runClient`, then check `run/client/logs/latest.log`: all texture
atlases are built and there are no missing-model, missing-texture or blockstate errors mentioning
`nextech`. In-game: get the block with `/give @s nextech:diagnostic_device`, place it, right-click
it. Chat shows the server snapshot and "client mirror: in sync".

### 5.1 Client GameTest (automated, opens a window)

`./gradlew --offline :nextech-mod:runClientGameTest` starts a real client (about one minute, needs
a display), creates a flat singleplayer world, builds a network with commands (terminals, router,
switch, access point, a cable inside glass), pings and sends a redstone signal, then saves, closes
and reopens the world and checks that cables, links, addresses, wireless and settings came back.
Screenshots go to `nextech-mod/build/run/clientGameTest/screenshots/` (copies in
`docs/screenshots/`). It is not part of `build`. Running `runGameTest` afterwards deletes the run
directory.

## 6. Multiplayer check (procedure, two clients)

### 6.0 Automated two-client run (network content, 2026-12-10)

`NEXTECH_GRADLE_FLAGS=--offline scripts/multiplayer-test.sh` starts a real dedicated server
(`runMpServer`, flat world, offline mode, port 25599, PlayerA operator via `ops.json`) and two real
clients (`runMpClientA`, `runMpClientB`, client test mode with the network synchronizer disabled),
which join it over the network. `NexTechMultiplayerClientTest` drives them: PlayerA (operator,
owner of what it places) acts and orchestrates; PlayerB (ordinary player) acts when asked through
files in `run/mp-sync`. Actions are real key presses (use, sneak-use, hotbar) or chat commands;
checks read what each client actually received (chat, action bar, its own block states). The script
restarts the server half-way. Two game windows open for about five minutes. Logs and screenshots:
`nextech-mod/run/mp-results/`; copies in `docs/screenshots/multiplayer/`.

Result on 2026-12-10, 35/35 checks (both clients exit 0; no server log line with ERROR or an
exception mentioning NexTech):

- PASS A: the router placed by A's real input is in A's client world
- PASS A: the access point placed by A's real input is in A's client world
- PASS A: real use of a cable on the glass lays a cable (action bar)
- PASS A: the analyzer shows the cable inside the glass as linked
- PASS B: B's analyzer shows the cable A laid inside the glass as linked
- PASS A: T2 behind router and switch answers a ping {-6 -60 8=192.168.4.3, 5 -60 0=192.168.6.3}
- PASS A: T3 (wireless, no cable) answers a ping {-6 -60 8=192.168.4.3, 5 -60 0=192.168.6.3}
- PASS A: T4 at 70 blocks (outside 64) does not answer {-6 -60 8=192.168.4.3, 5 -60 0=192.168.6.3}
- PASS A: T4 outside the access point's range is not connected
- PASS A: after range 128, T4 joins the access point
- PASS A: T2 lights up in A's client after a redstone pulse into T1
- PASS B: T2 lights up in B's client after A's redstone pulse into T1
- PASS B: B takes A's cable out with a real sneak-use (action bar)
- PASS A: the cable B removed is gone on the server
- PASS A: with the cable cut, T2 no longer answers, T3 still does {-6 -60 8=192.168.4.3, 70 -60 3=192.168.4.4}
- PASS A: with the cable back, T2 answers again {-6 -60 8=192.168.4.3, 5 -60 0=192.168.6.3, 70 -60 3=192.168.4.4}
- PASS B: a renamed paper from B (not owner, not operator) on A's access point is refused
- PASS B: /nextech is not available to B (not an operator): Unknown or incomplete command. See below for error
- PASS A: the owner secures the access point with a renamed paper
- PASS A: T3 without the key loses the secured wireless network
- PASS A: an operator sets T3's key with a renamed paper
- PASS A: with the key, T3 joins the secured network
- PASS A: on the secured network T3 (key) answers, T4 (no key) does not {-6 -60 8=192.168.4.3, 5 -60 0=192.168.6.3}
- PASS A: the network's chunk unloads when both players are away (not kept loaded by NexTech)
- PASS A: a router in an unloaded chunk is reported as not loaded (and not loaded for it): That position is not loaded
- PASS A: after the reload the same terminals answer with the same addresses {-6 -60 8=192.168.4.3, 5 -60 0=192.168.6.3} -> {-6 -60 8=192.168.4.3, 5 -60 0=192.168.6.3}
- PASS B: B reconnects and sees the network blocks again
- PASS B: B's analyzer shows the cable A laid inside the glass as linked
- PASS B: T2 lights up in B's client after A's redstone pulse into T1
- PASS B: B rejoins after the server restart
- PASS A: after a server restart the same terminals answer with the same addresses {-6 -60 8=192.168.4.3, 5 -60 0=192.168.6.3} -> {-6 -60 8=192.168.4.3, 5 -60 0=192.168.6.3}
- PASS A: the access point keeps its secured network: Wireless Access Point |  status: online |  address: 192.168.4.2 |  wireless: "NexTech-CB14" (secured), 2 clients |  connected: cable -> Wireless A
- PASS A: T3 rejoins with its stored key after the restart
- PASS A: the cable inside the glass survived the restart
- PASS B: a renamed paper from B (not owner, not operator) on A's access point is refused

Not covered by the automated run: survival-mode crafting and item consumption (both players are
creative), more than two clients, and network latency beyond localhost.

The manual procedure below (identity and energy) is unchanged.

Reproducible setup on one machine:
1. Set `online-mode=false` in `nextech-mod/run/server/server.properties` (created by the first start,
   with `eula=true` in `run/server/eula.txt`), then `./gradlew :nextech-mod:runServer`.
2. Start two clients from two terminals. Each has its own run directory and name:
   `./gradlew :nextech-mod:runClient --args="--username PlayerA"`, and once that window is up,
   `./gradlew :nextech-mod:runClient2` (run directory `run/client2`, name `PlayerB`).
   Join `localhost` from both. In the server console: `op PlayerA`, `op PlayerB`, then
   `gamemode creative PlayerA` and `gamemode creative PlayerB`.

Identity (M1):
3. Player A places a diagnostic device, and both players right-click it. Both see the same UUID and "in sync".
4. Player B breaks it: `/nextech device stats` shows 0 devices, and both clients stop showing the block.
5. Player A `/clone`s a device. Both clients see the copy, and its UUID differs from the original.

Energy (M3). The items are in the creative tab "Redstone Blocks":
6. Player A builds generator → copper cable → copper cable → electric lamp. **Both** clients see the
   lamp turn on (light level 15) within a second, and the generator's front lights up.
7. Player B places a battery next to a cable. Both clients see its bars rise from empty. Player A
   right-clicks the battery with an empty hand: the chat shows the server snapshot (`battery: N / 100000 FE`,
   `+96 FE` exchange) and "client mirror: in sync". Player B does the same and sees the same UUID.
8. Player B puts a power switch into the line and right-clicks it: both clients see the lever
   texture flip and the lamp go out. Player A right-clicks it: the lamp turns on again for both.
9. Player A builds four generators around a reinforced cable → circuit breaker → reinforced cable →
   battery. After about one second **both** clients see the breaker show "tripped". Player B
   right-clicks it: it resets for both, then trips again a second later. Sneak-right-click trips it by hand.
10. Player B breaks the middle cable of step 6. The lamp goes out for both. Player A puts it back,
    and the lamp turns on for both.
11. Note the battery's charge with `/nextech energy node <battery pos>`, open the switch so it is
    isolated, then both players fly more than 12 chunks away (beyond view distance) and wait 30 s.
    Then they return. `/nextech energy node <battery pos>` shows exactly the same charge,
    and `/nextech energy verify` is OK.
12. Stop the server (`stop`), start it again, rejoin both clients. The battery charge, breaker trip
    and switch position are unchanged, and `/nextech energy verify` is OK.
13. Check `run/server/logs/latest.log` and both client logs for errors mentioning `nextech`.

## 7. Energy benchmark and investigations

### 7.1 Energy benchmark (latest run)

Command: `./gradlew :nextech-core:energyBenchmark` (fixed seeds; warm-up, then 2 000 measured ticks,
or 500 at 10 000 nodes). See docs/POWER_SYSTEM.md §11 for how to read it.

```
NexTech energy benchmark — Java 21.0.13.1, amd64, 16 cores
workload                              nodes   mean µs    p50 µs    p95 µs    max µs bytes/tick  solver path (share of network-ticks)
mesh: stable, unlimited                 100       5.0       4.8       5.6      31.9        520  pool 100%
mesh: stable, unlimited                1000      12.5      12.2      17.7     646.0        488  pool 100%
mesh: stable, unlimited               10000      55.6      53.5      69.9     135.5        392  pool 100%
mesh: stable, limited                   100       3.6       3.5       4.0      28.3        392  reused 100%
mesh: stable, limited                  1000      12.4      16.3      20.4     169.1        392  reused 100%
mesh: stable, limited                 10000      38.7      33.2      79.8     114.3        392  reused 100%
mesh: varying, unlimited                100       3.1       2.8       3.3     164.4        392  pool 100%
mesh: varying, unlimited               1000      13.2      13.0      16.8     164.4        392  pool 100%
mesh: varying, unlimited              10000      99.6      98.6     118.3     850.9        392  pool 100%
mesh: varying, limited, overloaded      100     284.1     283.9     371.0     692.1        392  constrained 100%
mesh: varying, limited, overloaded     1000    2203.1     622.6    5521.5    6600.2        392  constrained 35% degraded 65%
mesh: varying, limited, overloaded    10000    6827.5    6156.7    9726.3   21192.5        392  degraded 100%
wiring: varying, normal capacity        100       0.6       0.6       0.7       7.1        392  pool 100%
wiring: varying, normal capacity       1000      12.4      11.8      16.2      48.7        392  fits 100%
wiring: varying, normal capacity      10000     154.2     137.1     330.4     396.9        392  fits 100%
wiring: varying, overloaded             100     135.9     134.3     171.1     354.3        392  constrained 100%
wiring: varying, overloaded            1000    3082.4    3060.1    3464.9    3882.1        392  constrained 100%
wiring: varying, overloaded           10000    3248.0    2867.7    3612.3   11890.5        392  degraded 100%
mesh: switch toggled every tick         100      47.0      43.0      69.3     472.8      83940  pool 100%
mesh: switch toggled every tick        1000     229.4     206.5     370.3    2945.8     685267  pool 100%
mesh: switch toggled every tick       10000    2092.3    2193.8    2519.2    5998.1    8924176  pool 100%
wiring: connection churn every tick     100       4.8       4.4       8.3      38.5       5178  pool 100%
wiring: connection churn every tick    1000      21.0      20.6      27.5      83.3      19717  pool 100%
wiring: connection churn every tick   10000     950.2     145.2    2152.1    7058.4    1509312  pool 99% fits 1%
```

### 7.2 Dedicated-server measurement (integration script, session 5)

**Procedure (reproducible).** Run `NEXTECH_GRADLE_FLAGS=--offline scripts/server-integration-test.sh`.
Session 5:
1. Force-loads chunks 625..628 × 625..628 (`forceload add 10000 10000 10063 10063`).
2. Uses `/fill` to place a 64 × 64 copper cable plane at y=110 (4 096 cables), 64 generators (8 192 FE/t)
   on its first row, 64 batteries on its middle row and 64 lamps on its last row (y=111).
3. Waits 15 s, then records `/nextech energy stats`, `/tick query` and `/nextech energy networks`, and
   checks `/nextech energy verify`.
4. Stops the server, which saves the world. The file sizes below are from `nextech-it-world/data/`
   after that stop.

Hardware: the same machine as §7.1 (Java 21.0.13.1, amd64, 16 cores). The server is headless, with
no players, view and simulation distance 4.

**Results of the run of 2026-12-09 11:56 (after the §7.3 fix):**

| Quantity | Value |
|---|---|
| Energy nodes | 4 303 (4 288 in the plane network + 15 from sessions 1–4), 5 networks, `verify` OK |
| Device records | 4 305 (4 288 + 17) |
| Last tick | produced 8 224 FE, consumed 2 080 FE, 6 144 FE into storage, 0 losses |
| NexTech phase timing, last 200 ticks (mean / max µs) | topology 171.1 / 526.5, power 33.9 / 115.4, sync 55.0 / 188.2 |
| Since start (max µs) | topology 7 981.6, power 7 227.4; 12 761 topology changes (the `/fill` burst) |
| `/tick query` (whole server, 100 samples) | mean 0.5 ms; P50 0.2 ms, P95 0.6 ms, P99 22.3 ms |
| `nextech_devices.dat` after save | 129 092 bytes (≈ 30 bytes per record) |
| `nextech_device_state.dat` after save | 1 838 bytes |

The max and P99 values come from the tick in which `/fill` placed thousands of devices at once.
The steady-state values are the "last 200 ticks" row.

**Not measured:** load-time reconciliation of these 4 305 records. The world is not started again
after session 5, so the cost of binding 4 288 hosts on chunk load (budgeted by
`devices.reconcileBudgetPerTick`, default 512) has no number yet.

### 7.3 Dedicated-server chunk unload investigation (2026-12-09)

**Symptom.** One integration run gave 52 passes and 4 failures, all from the battery unload in
session 1. After `forceload remove 10016 10000` the battery stayed ACTIVE and remained an energy
node. `verify` found 15 nodes instead of 13, and the delayed DORMANT check also failed. There were
no server errors, and the GameTest unload/reload scenario passed.

**Diagnostics added.** `/nextech chunk <pos>` (read-only; it never loads a chunk or changes a
ticket) reports:
- whether `getChunkNow` returns the chunk;
- the chunk holder's ticket level and full status;
- every force-loaded chunk;
- every loading ticket within 32 chunks whose propagated level (ticket level + Chebyshev distance)
  keeps the chunk FULL (≤ 33);
- the player count and the nearest player.

The script prints `/forceload query` and `/nextech chunk` before and after each `forceload remove`.

**Procedure.** A reduced copy of session 1, run on the integration server (offline):
1. Force-load chunks 625 and 626 and place a reinforced cable, a battery and a copper cable across the border.
2. Remove the forceload of 626 and wait 15 s.
3. Remove the forceload of 625 too and wait 15 s.

**Result, cause 1 (test layout).** After step 2 the server reported chunk [626, 625] as
`loaded=true level=32 status=BLOCK_TICKING`. The only holding ticket was
`minecraft:forced level 31 at [625, 625] (distance 1) -> level 32 here`, there were 0 players, and
the battery was ACTIVE with 3 nodes. Vanilla gives forced chunks ticket level 31 and propagates it
+1 per chunk. The chunk that held the identity test device stays forced, so its neighbour
can never unload. After step 3 the chunk reported `loaded=false level=null`, and all three devices
went DORMANT in the same tick (lifecycle log 11:44:30), with `verify` showing 0 nodes. So the
unload handling itself worked. The battery was simply never unloaded.

**Result, cause 2 (implementation).** With circuit A moved to chunks 627/628, the first run gave
58 passes and 7 failures. Chunk 628 was reported `loaded=false level=34 status=INACCESSIBLE` and
the battery went DORMANT (13 nodes). After `forceload add`, the chunk was reported `loaded=true`, but
the battery **never became ACTIVE again** (13 nodes, the charge unreadable, sessions 2–4 failing as a result).
The chunk had stayed in memory at level 34. Fabric (fabric-lifecycle-events-v1 2.6.9) fires
`CHUNK_UNLOAD` only when a chunk leaves memory (level above `ChunkLevel.MAX_LEVEL`). By its own
javadoc it does not fire `CHUNK_LOAD` "for chunks that become accessible without previously being
unloaded". The same block entities came back, so nothing queued them. Only NexTech's liveness-sweep
fallback had noticed the demotion. The identity test passed because its chunk was dropped from memory
completely (`level=null`). The GameTests passed because they call the handlers directly.

**Fix.**
- `DeviceManager.chunkLevelTypeChanged`, registered on `ServerChunkEvents.CHUNK_LEVEL_TYPE_CHANGE`:
  leaving FULL is handled as an unload and entering FULL as a load (validation at the end of the tick).
- Pending chunk validations are a set, so the `CHUNK_LOAD` and promotion events of a fresh load validate a chunk once.

There is no force-loading, M2 allocation is unchanged, and grid removal still happens only in the
TOPOLOGY phase: the event marks the device dormant and the live listener only marks it dirty.

**Regression coverage.**
- GameTest `chunk_leaving_and_reentering_full_status_without_unload_reactivates_devices`, which
  fails with the listener removed.
- The script's session 1 now unloads a chunk that stays in memory (level 34). The identity test
  unloads one that leaves memory (`level=null`).

**Verification.** `NEXTECH_GRADLE_FLAGS=--offline scripts/server-integration-test.sh` gave **65 passed,
0 failed** (§8). Excerpt from session 1:
```
[before battery unload] 2 force loaded chunks were found in minecraft:overworld at: [625, 625], [628, 625]
[before battery unload] Chunk [628, 625] of 10049, 100, 10008: loaded=true level=31 status=ENTITY_TICKING
PASS  server reports chunk [628, 625] unloaded
[after battery unload] Chunk [628, 625] of 10049, 100, 10008: loaded=false level=34 status=INACCESSIBLE
[after battery unload]  tickets keeping it loaded: 0; propagated loading level: 34 (full chunk if <= 33)
[after battery unload]  players: 0, none in this dimension
PASS  chunk 627 (generator side) stays loaded
PASS  real chunk unload makes battery A DORMANT
PASS  unloaded battery is no longer an energy node
PASS  invariants hold with half the circuit unloaded (Energy verify: OK (13 nodes, 13 live energy hosts, 1 storages))
PASS  NexTech does not load the chunk again (still unloaded 10 s later)
PASS  battery A still DORMANT 10 s later
PASS  server reports chunk [628, 625] loaded again
PASS  chunk reload restores battery A as ACTIVE
PASS  battery A keeps its UUID through unload and reload
PASS  unload and reload create or lose no device record (17 total)
PASS  battery A charge preserved exactly through the real unload (32544 FE)
PASS  reload rebuilds all 15 nodes without duplicates (Energy verify: OK (15 nodes, 15 live energy hosts, 2 storages))
PASS  cross-border connection rebuilt: battery A charges again (+96)
```

**Not covered.** Players were never online in these runs, so player tickets are reported but not
exercised (the two-client check, §6, is still NOT RUN). Chunks dropped from memory and chunks demoted
to level 34 are both covered. A demotion followed by a real drop (`CHUNK_UNLOAD` after the level-type
event) is covered only implicitly by the identity test.

### 7.4 Network benchmark (M4.6, 2026-12-09)

**How to run:** `./gradlew --offline :nextech-core:networkBenchmark` (about 12 minutes; add
`-Pquick` for 100 and 1 000 only, or `-Psteady` for the design workload only), and
`./gradlew --offline :nextech-mod:networkSaveBenchmark`. Neither is part of `build`.

**Machine:** Intel Core Ultra 7 255H, 16 cores, 14 GiB RAM, Linux (Arch, kernel 7.3), OpenJDK
21.0.13.1 (HotSpot 64-Bit Server VM, G1, `-Xms2g -Xmx2g`). Single-threaded workloads; the machine
was otherwise idle. No other Gradle work ran during the recorded runs.

**Method:**
- Every topology is built from a fixed seed.
- Each workload runs 2 warm-up rounds, then 5 measured rounds on the same engine. A round has 100 to
  1 000 samples, depending on scale and cost.
- A sample is one operation. Sub-microsecond operations are timed in batches of 100, and the batch
  time is divided by 100.
- Work that only prepares or undoes an operation (for example re-connecting a cable after a timed
  disconnect) runs outside the timer.
- Reported: median (p50) and p95 per operation over all measured samples, ops per second of timed
  work, and bytes allocated per operation on the benchmark thread (`ThreadMXBean`). The allocation
  figure includes the workload's untimed work, so for paired operations it covers both halves.
- Builds are repeated 20 times (5 at 10 000 devices, 3 for the slow one-at-a-time builds).
- The whole benchmark ran twice in separate JVMs (runs 3 and 4, both on the final code). The tables
  show run 3 with p95 in brackets, plus run 4's p50 at the largest scale. Across all 135 workloads,
  run 4's p50 is a median 1.03× run 3's (10 % of workloads below 0.91×, 10 % above 1.16×). The
  largest differences, 15–25 %, are in a few workloads at 1 000 and above (for example a delivery
  tick at 10 000: 119 vs 151 µs).
- Runs 1 and 2 (before the M4.6 fixes) agreed just as closely (median 1.00×).
- Treat differences under about 25 % between workloads as noise.

**Topologies:**
- **LAN:** one router whose group 0 is a /16, a tree of 64-port bridges, and endpoints; "devices"
  counts all of them.
- **Campus:** routers in a square grid, joined through transit uplink groups (so every path has
  many equal-length alternatives and the tie-break decides), with 9 hosts per router: 10 devices per
  router, so 1 000 routers at 10 000 devices.
- **Wireless:** one router with access points of 200 clients each, at most 2 000 devices for the
  per-operation workloads.

**Results** (p50, with p95 in brackets):

**steady**

| workload | 100 | 1 000 | 10 000 | run 4, largest scale | bytes/op, largest scale |
|---|---|---|---|---|---|
| design workload: steady traffic + churn, per tick | 2.27 µs (6.58 µs) | 18.2 µs (29.1 µs) | 1.89 ms (2.23 ms) | 1.72 ms | 111 016 |

**build**

| workload | 100 | 1 000 | 10 000 | run 4, largest scale | bytes/op, largest scale |
|---|---|---|---|---|---|
| LAN, world load (offline, then one batch) | 1.2 ms (2.0 ms) | 2.9 ms (3.1 ms) | 41.9 ms (44.6 ms) | 47.1 ms | 120 949 409 |
| LAN, one device online at a time | 2.8 ms (3.3 ms) | 71.0 ms (72.8 ms) | 7.58 s (7.59 s) | 7.83 s | 23 363 467 920 |
| campus (router grid, 9 hosts per router) | 1.0 ms (7.6 ms) | 8.4 ms (12.6 ms) | 886.5 ms (932.9 ms) | 911.1 ms | 1 147 861 344 |
| wireless, one client at a time (access points, 200 clients each) | 1.7 ms (2.5 ms) | 78.7 ms (80.5 ms) | 9.91 s (10.03 s) | 10.11 s | 19 568 249 512 |

**topology**

| workload | 100 | 1 000 | 10 000 | run 4, largest scale | bytes/op, largest scale |
|---|---|---|---|---|---|
| endpoint register + online + cable (joins LAN) | 25.4 µs (30.1 µs) | 120 µs (130 µs) | 1.45 ms (1.53 ms) | 1.47 ms | 8 747 280 |
| endpoint unregister (leaves LAN) | 24.2 µs (26.9 µs) | 127 µs (139 µs) | 1.49 ms (1.60 ms) | 1.56 ms | 8 747 280 |
| endpoint cable disconnect | 24.2 µs (27.1 µs) | 135 µs (143 µs) | 1.57 ms (1.65 ms) | 1.61 ms | 8 683 830 |
| endpoint cable disable/enable (alternating) | 14.9 µs (23.9 µs) | 59.1 µs (126 µs) | 1.40 ms (1.52 ms) | 1.47 ms | 3 933 221 |
| bridge uplink cut (half the LAN splits off) | 23.7 µs (30.2 µs) | 65.0 µs (68.7 µs) | 1.33 ms (1.43 ms) | 1.35 ms | 7 599 352 |
| bridge uplink restore (half the LAN rejoins) | 23.9 µs (30.8 µs) | 71.6 µs (76.0 µs) | 1.35 ms (1.45 ms) | 1.40 ms | 7 599 352 |
| wireless associate | 19.4 µs (23.8 µs) | 143 µs (154 µs) | 2 000: 321 µs (344 µs) | 335 µs | 1 592 488 |
| wireless disassociate | 11.3 µs (12.7 µs) | 146 µs (155 µs) | 2 000: 327 µs (348 µs) | 338 µs | 1 592 488 |
| router offline (domain of devices/10 routers) | 9.64 µs (13.0 µs) | 48.3 µs (53.1 µs) | 787 µs (834 µs) | 833 µs | 2 167 622 |
| router online (domain of devices/10 routers) | 9.78 µs (11.0 µs) | 50.8 µs (62.2 µs) | 789 µs (840 µs) | 838 µs | 2 167 624 |
| router-to-router cable toggle | 4.05 µs (4.59 µs) | 39.5 µs (42.8 µs) | 759 µs (805 µs) | 809 µs | 1 070 188 |

**addressing**

| workload | 100 | 1 000 | 10 000 | run 4, largest scale | bytes/op, largest scale |
|---|---|---|---|---|---|
| set static (free address) | 5.05 µs (5.80 µs) | 60.5 µs (63.9 µs) | 1.07 ms (1.24 ms) | 1.10 ms | 426 280 |
| set automatic (pool assignment) | 5.01 µs (5.71 µs) | 59.7 µs (63.0 µs) | 803 µs (875 µs) | 826 µs | 426 280 |
| set static refused (address in use) | 0.20 µs (0.22 µs) | 0.04 µs (0.05 µs) | 0.19 µs (0.38 µs) | 0.18 µs | 24 |
| device returns into a conflict (CONFLICT) | 11.7 µs (14.4 µs) | 121 µs (128 µs) | 1.57 ms (1.75 ms) | 1.52 ms | 9 113 599 |
| find by address (hit) | 0.03 µs (0.03 µs) | 0.02 µs (0.03 µs) | 0.03 µs (0.03 µs) | 0.02 µs | 32 |
| find by address (miss) | 0.02 µs (0.03 µs) | 0.02 µs (0.02 µs) | 0.02 µs (0.02 µs) | 0.02 µs | 16 |
| subnet owner (devices/10 subnets) | 0.03 µs (0.09 µs) | 0.03 µs (0.03 µs) | 0.04 µs (0.05 µs) | 0.04 µs | 16 |
| device info (address read) | 0.11 µs (0.13 µs) | 0.06 µs (0.07 µs) | 0.07 µs (0.08 µs) | 0.06 µs | 456 |

**routing**

| workload | 100 | 1 000 | 10 000 | run 4, largest scale | bytes/op, largest scale |
|---|---|---|---|---|---|
| route query, cached (1 000 random pairs) | 0.05 µs (0.07 µs) | 0.08 µs (0.09 µs) | 0.10 µs (0.11 µs) | 0.10 µs | 24 |
| route query, uncached, random pairs | 0.66 µs (1.11 µs) | 2.73 µs (5.28 µs) | 35.7 µs (66.1 µs) | 38.5 µs | 665 |
| route query, uncached, 2 routers (neighbours) | 0.27 µs (0.33 µs) | 0.18 µs (0.20 µs) | 0.21 µs (0.23 µs) | 0.17 µs | 216 |
| route query, uncached, longest path within the hop limit | 0.74 µs (0.88 µs) | 4.54 µs (4.94 µs) | 56.5 µs (66.8 µs) | 67.4 µs | 1 176 |
| route query, no route (separate domain) | 0.06 µs (0.08 µs) | 0.02 µs (0.02 µs) | 0.03 µs (0.03 µs) | 0.02 µs | 32 |
| cache invalidation: uplink toggle + re-query | 4.61 µs (5.37 µs) | 50.2 µs (54.1 µs) | 883 µs (919 µs) | 833 µs | 1 069 580 |

**messaging**

| workload | 100 | 1 000 | 10 000 | run 4, largest scale | bytes/op, largest scale |
|---|---|---|---|---|---|
| send (accepted, same LAN) | 0.07 µs (0.16 µs) | 0.07 µs (0.08 µs) | 0.16 µs (0.21 µs) | 0.16 µs | 766 |
| tick: deliver ~1 000 messages, same LAN, handler | 5.97 µs (6.73 µs) | 71.8 µs (78.2 µs) | 119 µs (160 µs) | 151 µs | 765 559 |
| tick: deliver ~1 000 messages across routers (cached) | 12.6 µs (14.3 µs) | 220 µs (231 µs) | 737 µs (1.15 ms) | 709 µs | 1 733 473 |
| tick: ~1 000 messages, 64-rule lists on hosts and routers | 67.1 µs (73.3 µs) | 1.43 ms (1.50 ms) | 3.61 ms (4.10 ms) | 3.78 ms | 1 732 627 |
| send across routers, random pairs (mostly cache misses) | 0.69 µs (1.04 µs) | 1.46 µs (2.40 µs) | 30.8 µs (55.1 µs) | 33.2 µs | 1 402 |
| send with 64-rule lists (accepted) | 0.66 µs (0.71 µs) | 1.43 µs (1.59 µs) | 2.95 µs (3.66 µs) | 2.94 µs | 834 |
| idle NETWORK phase (tick + drain events, nothing to do) | 0.02 µs (0.02 µs) | 0.02 µs (0.02 µs) | 0.02 µs (0.02 µs) | 0.02 µs | 64 |
| tick: ~1 000 expired messages | 3.31 µs (8.76 µs) | 20.5 µs (23.0 µs) | 2 000: 20.7 µs (22.8 µs) | 21.2 µs | 1 134 601 |
| send refused (queue full) | 0.06 µs (0.07 µs) | 0.06 µs (0.07 µs) | 2 000: 0.06 µs (0.07 µs) | 0.07 µs | 288 |

**persistence**

| workload | 100 | 1 000 | 10 000 | run 4, largest scale | bytes/op, largest scale |
|---|---|---|---|---|---|
| snapshot (campus) | 20.3 µs (23.4 µs) | 176 µs (190 µs) | 1.70 ms (2.03 ms) | 1.51 ms | 4 589 464 |
| restore (campus, clean) | 196 µs (252 µs) | 1.58 ms (1.72 ms) | 20.40 ms (21.36 ms) | 20.51 ms | 34 404 456 |
| restore (LAN) | 160 µs (183 µs) | 1.08 ms (1.13 ms) | 14.54 ms (15.88 ms) | 14.23 ms | 24 660 600 |
| restore with 10 % invalid entries | 195 µs (240 µs) | 1.53 ms (1.59 ms) | 21.98 ms (23.27 ms) | 21.88 ms | 34 555 272 |

**lifecycle** (LAN; 100 hosts need at least 1 000 devices)

| workload | 100 | 1 000 | 10 000 | run 4, largest scale | bytes/op, largest scale |
|---|---|---|---|---|---|
| lifecycle: 100 LAN hosts online, one batch | — | 102 µs (109 µs) | 1.42 ms (1.52 ms) | 1.46 ms | 7 675 208 |
| lifecycle: 100 LAN hosts online, one at a time | — | 6.86 ms (7.06 ms) | 136.27 ms (140.62 ms) | 140.68 ms | 379 574 425 |

**full delivery budget** (LAN; needs at least 1 000 devices)

| workload | 100 | 1 000 | 10 000 | run 4, largest scale | bytes/op, largest scale |
|---|---|---|---|---|---|
| tick: 10 000 deliveries (full budget) | — | 727 µs (771 µs) | 1.22 ms (1.37 ms) | 1.29 ms | 7 569 877 |

**Design workload** (NETWORK_SYSTEM.md §12) on the campus. One sample is a whole tick of network
work: sends, lifecycle batch, cable change, delivery and event drain.
- 10 % of the hosts send every 20 ticks to random hosts, half by id and half by address.
- An uplink is toggled every 20 ticks, and 1 % of the devices go offline or come back every 100
  ticks.
- Route searches per tick: 0.3 at 100 devices, 4.3 at 1 000, 44 at 10 000. At 10 000 the cache is
  full (16 384 entries).
- At 10 000 devices, 23 530 of 126 000 sends (19 %) were refused, and 102 452 of the 102 470
  accepted messages were delivered. The benchmark doesn't break refusals or the other 18 results
  down by kind. Expected causes are the hop limit (the grid's far corners are more than 32 routers
  apart) and devices or uplinks taken away by the churn.
- Proposed target: under 1 ms per tick at 10 000 devices. **Met at 100 (2.3 µs) and 1 000 (18 µs);
  not met at 10 000 (1.7–1.9 ms)** with uniform random traffic over 1 000 routers (NETWORK_SYSTEM.md
  §10).
- Before the M4.6 search fix the same workload measured 6.9 ms (p95 8.3 ms) with 6.6 MB allocated
  per tick. That was a separate `-Psteady` run.

**Save file** (`networkSaveBenchmark`; campus; 3 warm-up and 10 measured repetitions per step,
median):

| devices | cables | encode | gzip | file size | gunzip | decode | restore | whole load |
|---|---|---|---|---|---|---|---|---|
| 100 | 103 | 0.41 ms | 1.61 ms | 2.1 KiB | 0.25 ms | 0.71 ms | 0.81 ms | 1.8 ms |
| 1 000 | 1 080 | 2.76 ms | 3.42 ms | 16.3 KiB | 2.68 ms | 2.53 ms | 2.88 ms | 8.1 ms |
| 10 000 | 10 936 | 18.1 ms | 29.0 ms | 149 KiB | 13.9 ms | 6.1 ms | 26.6 ms | 46.5 ms |

The save-file run was taken before the final route-search change, which doesn't touch the
save path. "Restore" is `attach` (validation, restore, settling) minus decoding. The round trip was
checked equal at every size.

**Memory** (retained heap after a build, `System.gc`, approximate): LAN 841 B per device (8.0 MiB
at 10 000), campus 1 157 B per device (11.0 MiB at 10 000).

**Limits found:**
- A single change in one very large network costs O(that network): about 1.5 ms in a
  10 000-device LAN.
- Building such a network one change at a time is therefore quadratic: 7.6 s for a LAN, 9.9 s for
  wireless, 0.9 s for the campus at 10 000. A world load is batched instead (42 ms).
- Uniform random traffic over 1 000 routers misses the route cache.
- None of these workloads became impractical: every scale listed ran in full.

### 7.5 Installer benchmark (M5.2, 2026-12-10)

**How to run:** `./gradlew --offline :nextech-core:installerBenchmark` (about 40 s; `-Pquick` for
1 000 devices at B = 256 only). Not part of `build`.

**Setup:** Intel Core Ultra 7 255H (16 logical CPUs), 15 GiB RAM, OpenJDK 21.0.13.1, `-Xms2g -Xmx2g
-XX:+UseG1GC`, Linux. Each device is an online endpoint with a receiver of 4 handlers and its own
sender; bindings, admission and the server thread are simulated as in the unit tests. Times are the
benchmark thread's CPU time per `HandlerInstaller.tick` (M4 delivery not included). *gate*: ticks
that ended with endpoints suspended; *idx*/*inst*: ticks that used the whole index / install budget;
*peak MiB*: largest used heap seen after a tick without forcing a collection (includes garbage and
earlier runs in the same JVM, so it is an upper bound, not a footprint). Cold install: best of 3
runs after a warm-up (median total in *total ms*).

```
workload                            N     B   ticks    p50 ms    p99 ms    max ms   total ms     gate      idx     inst  peak MiB
cold install                     1000    64      64     0.033     0.987     0.987        6.1        1        1       62         5
cold install                     1000   256      16     0.073     1.070     1.070        2.2        0        0       15         5
cold install                     1000  4096       1     1.927     1.927     1.927        2.0        0        0        0         5
steady, idle                     1000    64     300     0.004     0.004     0.007          -        0        0        0        12
steady, 1% rebound per tick      1000    64     300     0.043     0.317     0.331          -        0        0        0        24
    churn 10 devices/tick: endpoints suspended between the notifications and the tick in 400 of 400 ticks; still suspended after the tick in 0 of 300 measured ticks; 0 devices waiting at the end (install capacity 16 devices/tick)
steady, idle                     1000   256     300     0.003     0.004     0.007          -        0        0        0        30
steady, 1% rebound per tick      1000   256     300     0.028     0.049     0.286          -        0        0        0        42
    churn 10 devices/tick: endpoints suspended between the notifications and the tick in 400 of 400 ticks; still suspended after the tick in 0 of 300 measured ticks; 0 devices waiting at the end (install capacity 64 devices/tick)
steady, idle                     1000  4096     300     0.003     0.004     0.035          -        0        0        0        48
steady, 1% rebound per tick      1000  4096     300     0.029     0.288     0.313          -        0        0        0        60
    churn 10 devices/tick: endpoints suspended between the notifications and the tick in 400 of 400 ticks; still suspended after the tick in 0 of 300 measured ticks; 0 devices waiting at the end (install capacity 1024 devices/tick)
collisions: 64 buckets           1000  4096       1     2.710     2.710     2.710        2.7        0        0        0         5
collisions: one bucket (worst)   1000  4096      16     0.533     2.358     2.358       12.7       15       15        0        10
cold install                    10000    64     644     0.033     0.688     1.024       36.0       19       19      625        42
cold install                    10000   256     161     0.112     2.780     2.799       31.1        4        4      156        42
cold install                    10000  4096      10     1.662    10.526    10.526       25.4        0        0        9        39
steady, idle                    10000    64     300     0.008     0.013     0.013          -        0        0        0       104
steady, 1% rebound per tick     10000    64     300     0.207     0.249     0.265          -        0        0      300       108
    churn 100 devices/tick: endpoints suspended between the notifications and the tick in 400 of 400 ticks; still suspended after the tick in 0 of 300 measured ticks; 8200 devices waiting at the end (install capacity 16 devices/tick)
steady, idle                    10000   256     300     0.004     0.006     0.016          -        0        0        0       112
steady, 1% rebound per tick     10000   256     300     0.235     0.411     0.636          -        0        0      300       174
    churn 100 devices/tick: endpoints suspended between the notifications and the tick in 400 of 400 ticks; still suspended after the tick in 0 of 300 measured ticks; 3514 devices waiting at the end (install capacity 64 devices/tick)
steady, idle                    10000  4096     300     0.005     0.008     0.014          -        0        0        0       148
steady, 1% rebound per tick     10000  4096     300     0.279     0.365     0.391          -        0        0        0       235
    churn 100 devices/tick: endpoints suspended between the notifications and the tick in 400 of 400 ticks; still suspended after the tick in 0 of 300 measured ticks; 0 devices waiting at the end (install capacity 1024 devices/tick)
collisions: 64 buckets          10000  4096      34     4.132    12.687    12.687      139.2       24       24        9       112
collisions: one bucket (worst)  10000  4096    1536     2.381     2.961     6.599     3701.1     1526     1526        9      1234
collisions: one bucket (worst)  10000   256   24573     0.606     0.804     2.282    14449.8    24416    24416      156      1236
retained heap,   1000 devices: engine 0.7 MiB; bindings (test tokens) 0.5 MiB; installations + claims + engine handlers 1.7 MiB (1734 bytes per device with 4 handlers and a sender)
retained heap,  10000 devices: engine 6.8 MiB; bindings (test tokens) 5.2 MiB; installations + claims + engine handlers 16.5 MiB (1726 bytes per device with 4 handlers and a sender)
```

**Reading:**
- Cold install takes ⌈4N / B⌉ ticks (each device costs 4 units); the costliest tick at 10 000
  devices was 10.5 ms at B = 4096 (one tick installs 1 024 devices), 2.8 ms at the default 256.
- Idle steady state costs a few µs per tick at both scales.
- **1 % of the devices rebound every tick** (10 or 100 rebinds per tick, a heavy synthetic load):
  0.03–0.3 ms per tick. At 10 000 devices this exceeds the install capacity at B = 64 (16
  devices/tick) and B = 256 (64 devices/tick): the pending backlog grew to 8 200 and 3 514 devices
  after 400 ticks; endpoints of waiting devices are simply not installed yet. B = 4096 kept up. In
  every steady run endpoints were suspended between the notifications and the tick (the gate closes
  on any new sender binding) but never after the tick.
- **Collisions:** 64 buckets at 10 000 devices: 34 ticks, max 12.7 ms. The adversarial worst case,
  every sender in one bucket (identity hash codes all equal, which does not happen with real
  objects), is quadratic as designed: 1 536 ticks at B = 4096 and 24 573 ticks at B = 256, with
  endpoints suspended throughout (fail closed, NETWORK_SYSTEM.md §17.8.10).
- **Retained heap** for installations, claims and the engine's handler maps: about 1.7 KiB per
  device with 4 handlers and a sender (1.7 MiB at 1 000, 16.5 MiB at 10 000), measured as the
  difference in used heap after forced collections.
- **Limits of the method:** a synthetic single-threaded harness, not a game server (no world, chunk
  or block-entity cost, no M4 delivery); one machine and JVM; CPU time per call via
  `ThreadMXBean`; heap from `Runtime` after `System.gc()`, which is approximate. No figures beyond
  10 000 devices were measured or are implied.

### 7.6 Cable benchmark (M5.3.1, 2026-12-10)

**How to run:** `./gradlew --offline :nextech-core:cableBenchmark` (about 2 minutes; `-Pquick` for
1 000 ports only). Not part of `build`.

**Setup:**
- **Machine.** Same machine as §7.5. JVM flags `-Xms3g -Xmx3g -XX:+UseG1GC`.
- **What is timed.** The benchmark thread's CPU time per `CableReconciler.tick`, including the M4
  `connect` and `disconnect` calls it makes. The world is an in-memory map, so the mod's chunk
  attachment lookups are not included.
- **Layout.** Ports come in pairs joined by straight runs of 64 layers.
- **Warm-up.** One warm-up pass is run and not reported.
- **Acceptance (M5.3 plan).** The worst tick at the default budget is at most 2 ms.

```
NexTech M5.3.1 cable benchmark — Java 21.0.13.1 (OpenJDK 64-Bit Server VM), Linux amd64, 16 cores, max heap 3072 MiB
ticks: ticks run (cold: until the backlog is empty); conv: tick of the last link change; units, maxop: largest units in a tick and in one operation; backlog: largest and final queued work
workload                              ports  run     B  ticks   conv   p50 ms   p99 ms   max ms  units maxop backlog   final ns/unit   muts
cold start                             1000   50  1100    118    107    0.064    0.357    0.403   1099   129    1000       0     121    500
cold start                             1000   50  4096     20     20    0.200    0.563    0.563   4095   129    1000       0      72    500
cold start                             1000  256  1100   1000    506    0.055    0.100    0.217   1099   541    1000       0      98    500
cold start                             1000  256  4096     79     74    0.191    0.664    0.664   4095   541    1000       0      59    500
churn 1 cell/tick + chunk/5 ticks      1000   50  4096    600    596    0.015    0.269    0.318   3662   129     396       0      49    668
churn 1 cell/tick + chunk/5 ticks      1000  256  4096    600     20    0.055    0.299    0.347   3849   522    1620    1515      26     16
churn 1 cell/2 ticks + chunk/5 ticks   1000  256  4096    600     85    0.060    0.268    0.398   4027   522    1120    1021      26     11
churn 1 cell/3 ticks + chunk/5 ticks   1000  256  4096    600     70    0.041    0.311    0.427   3886   490     885     809      27      9
churn 1 cell/2 ticks + chunk/5 ticks   1000  256  1100    600      9    0.004    0.029    0.178    792   522    1085    1085      17      3
churn 1 cell/4 ticks + chunk/5 ticks   1000  256  1100    600      5    0.004    0.023    0.137    792   522     870     870      19      1
churn 1 cell/6 ticks + chunk/5 ticks   1000  256  1100    600      7    0.004    0.038    0.237    891   490     783     783      24      1
churn 4 cell/tick + chunk/5 ticks      1000  256  4096    600     10    0.043    0.262    0.285   3684   490    3781    3760      19     29
adversarial (replace + invalid)        1000  256  1100    659    381    0.038    0.274    0.319   1099   542     875       0      52    375
adversarial (replace + invalid)        1000  256  4096    101     91    0.134    0.384    0.391   4095   542     875       0      47    375
cold start                            10000   50  1100   1175   1065    0.033    0.259    0.422   1099   129   10000       0      65   5000
cold start                            10000   50  4096    199    196    0.208    0.331    0.355   4095   129   10000       0      58   5000
cold start                            10000  256  1100  10000   5064    0.043    0.126    1.402   1099   541   10000       0      95   5000
cold start                            10000  256  4096    787    732    0.275    0.724    0.819   4095   541   10000       0      86   5000
churn 1 cell/tick + chunk/5 ticks     10000   50  4096    600    600    0.044    0.114    0.305   1873   129       0       0      79   1134
churn 1 cell/tick + chunk/5 ticks     10000  256  4096    600    600    0.277    0.629    0.769   4057   541      40       0     109   1079
churn 1 cell/2 ticks + chunk/5 ticks  10000  256  4096    600    600    0.148    0.360    0.418   4015   541      23       0      94    576
churn 1 cell/3 ticks + chunk/5 ticks  10000  256  4096    600    599    0.101    0.334    0.393   3980   541      20       0      98    385
churn 1 cell/2 ticks + chunk/5 ticks  10000  256  1100    600     -1    0.090    0.200    0.227   1069   540     595     594     117      0
churn 1 cell/4 ticks + chunk/5 ticks  10000  256  1100    600    513    0.066    0.195    0.286   1076   541      49      30     102      2
churn 1 cell/6 ticks + chunk/5 ticks  10000  256  1100    600    422    0.060    0.195    0.207   1076   541      45       0     103     12
churn 4 cell/tick + chunk/5 ticks     10000  256  4096    600    233    0.099    0.245    0.497   4092   541    4223    4223      35      8
adversarial (replace + invalid)       10000  256  1100   6588   3806    0.076    0.179    0.252   1099   542    8750       0      92   3750
adversarial (replace + invalid)       10000  256  4096   1010    908    0.264    0.680    0.740   4095   542    8750       0      73   3750
retained heap,   1000 ports: reconciler with full backlog 0.15 MiB; after convergence 0.08 MiB (observations kept per port); includes M4 link growth
retained heap,  10000 ports: reconciler with full backlog 1.44 MiB; after convergence 2.18 MiB (observations kept per port); includes M4 link growth
worst tick at the default budget: 0.819 ms (acceptance: at most 2.0 ms) — MET
```

**Results:**
- **Acceptance met: 0.819 ms worst tick at the default budget.** The provisional 4 096 / 1 100
  budgets are kept unchanged. About 15–120 ns per unit, below the 0.1–0.5 µs planning estimate.
- **Budgets and caps hold.** Every tick stayed within its budget (largest 4 095 and 1 099). The
  largest operations were 541 for a trace (542 with replacement reads) and 522 for a probe, under
  the 560 and 1 060 caps.
- **Cold start converges.**
  - 10 000 ports with 256-cell runs: 732 ticks at the default budget, 5 064 at the minimum (one
    trace per tick, because two traces would reserve 1 120).
  - The adversarial mix: 908 and 3 806 ticks.
- **Churn at 10 000 ports.** Removing one cell per tick (put back the next tick) plus a chunk
  reload every 5 ticks is sustainable at the default budget: the backlog stays at 40 or less and
  ends empty. At the minimum budget, one cell every 4 ticks is about the limit. One every 2 ticks
  starves the traces (probes go first and each reserves 1 060), so the backlog grows with no link
  changes while that load lasts.
- **Churn at 1 000 ports.** All 500 runs cross the same 17 chunks, so every chunk reload re-queues
  every port. The backlog grows at every rate. Nothing changes on these unknown traces (16 or
  fewer link changes), and ticks stay bounded. This is the overload case in NETWORK_SYSTEM.md
  §17.9 H.
- **Saturating churn** (4 cells per tick) grows the backlog at both sizes.
- **Retained heap** of the reconciler: 1.4 MiB with 10 000 ports queued, 2.2 MiB after convergence
  (observations per port, plus the M4 link growth). Measured with `Runtime` after `System.gc()`,
  so approximate.
- **Limits of the method.** A synthetic single-threaded harness: one machine and JVM, no world,
  chunk or block-entity cost. No figures beyond 10 000 ports were measured or are implied.

## 8. Latest results

| Date | Command | Result |
|---|---|---|
| 2026-12-09 | `./gradlew clean build :nextech-api:javadoc :nextech-core:javadoc` (M1) | **PASS**: 94 unit tests (84 pure Java + 10 Minecraft-type), `-Werror`, no Gradle deprecations |
| 2026-12-09 | `./gradlew --offline clean build :nextech-api:javadoc :nextech-core:javadoc` (M2) | **PASS**: 156 unit tests (api 2, core 141, mod 13), 0 failures, `-Werror` |
| 2026-12-09 | `./gradlew --offline :nextech-mod:runGameTest` (M2) | **PASS**: 9/9 NexTech GameTests (+ vanilla `always_pass`), no regression |
| 2026-12-09 | `NEXTECH_GRADLE_FLAGS=--offline scripts/server-integration-test.sh` (M2) | **PASS**: 19/19 checks, no regression |
| 2026-12-09 | `./gradlew :nextech-core:energyBenchmark` (M2) | recorded in §7 |
| 2026-12-09 | `./gradlew :nextech-mod:runGameTest` | **PASS**: 9/9 NexTech GameTests (+ vanilla `always_pass`) |
| 2026-12-09 | `scripts/server-integration-test.sh` | **PASS**: 19/19 checks |
| 2026-12-09 | Production jar smoke test (§4) | **PASS**: loaded with nested jars, device created, capability live |
| 2026-12-09 | Client check (§5), log part | **PASS**: client started, all atlases built, no NexTech asset errors. In-game right-click **NOT RUN** |
| 2026-12-09 | `NEXTECH_GRADLE_FLAGS=--offline scripts/server-integration-test.sh` (M3, before the fix) | **FAIL**: 52 passed, 4 failed (battery chunk unload in session 1; investigation in §7.3) |
| 2026-12-09 | same, circuit A moved to chunks 627/628, implementation not yet fixed | **FAIL**: 58 passed, 7 failed (battery not reactivated after reload from level 34; §7.3 cause 2) |
| 2026-12-09 | `./gradlew --offline :nextech-mod:runGameTest` with the new level-type listener removed (mutation) | **FAIL as intended**: 1 of 25 required tests failed (`chunk_leaving_and_reentering_full_status_without_unload_reactivates_devices`) |
| 2026-12-09 | `./gradlew --offline :nextech-mod:runGameTest` (M3 fix) | **PASS**: all 25 required tests (24 NexTech + vanilla `always_pass`) |
| 2026-12-09 | `NEXTECH_GRADLE_FLAGS=--offline scripts/server-integration-test.sh` (M3 fix) | **PASS**: 65 passed, 0 failed; no errors or exceptions in sessions 1, 2, 4, 5 |
| 2026-12-09 | `./gradlew --offline clean build` (M3 fix) | **PASS**: 160 unit tests (api 2, core 141, mod 17), 0 failures |
| 2026-12-09 | `./gradlew --offline clean build` (M4.1) | **PASS**: 240 unit tests (api 44, core 179, mod 17; 80 of them new network tests), 0 failures, `-Werror`, doclint |
| 2026-12-09 | `./gradlew --offline runGameTest` (M4.1 regression) | **PASS**: all 25 required tests |
| — | `scripts/server-integration-test.sh` after M4.1 | **NOT RUN** (no `nextech-mod` change apart from the printed API version) |
| 2026-12-09 | `./gradlew --offline clean build` (M4.2) | **PASS**: 263 unit tests (api 47, core 199, mod 17; 103 of them network tests), 0 failures, `-Werror`, doclint |
| 2026-12-09 | `./gradlew --offline runGameTest` (M4.2 regression) | **PASS**: all 25 required tests |
| — | `scripts/server-integration-test.sh` after M4.2 | **NOT RUN** (no `nextech-mod` change) |
| 2026-12-09 | `./gradlew --offline clean build` (M4.3) | **PASS**: 278 unit tests (api 48, core 213, mod 17; 118 of them network tests), 0 failures, `-Werror`, doclint |
| 2026-12-09 | `./gradlew --offline runGameTest` (M4.3 regression) | **PASS**: all 25 required tests |
| — | `scripts/server-integration-test.sh` after M4.3 | **NOT RUN** (no `nextech-mod` change) |
| 2026-12-09 | `./gradlew --offline clean build` (M4.4) | **PASS**: 309 unit tests (api 53, core 239, mod 17; 149 of them network tests), 0 failures, `-Werror`, doclint |
| 2026-12-09 | `./gradlew --offline runGameTest` (M4.4 regression) | **PASS**: all 25 required tests |
| — | `scripts/server-integration-test.sh` after M4.4 | **NOT RUN** (no `nextech-mod` change) |
| 2026-12-09 | `./gradlew --offline clean build` (M4.5) | **PASS**: 368 unit tests (api 53, core 289, mod 26; 208 of them network tests), 0 failures, `-Werror`, doclint; also ran the 28 required GameTests |
| 2026-12-09 | `./gradlew --offline runGameTest` (M4.5) | **PASS**: all 28 required tests (27 NexTech + vanilla `always_pass`) |
| 2026-12-09 | `./gradlew --offline :nextech-mod:runGameTest` with the `NETWORK` phase registration removed (mutation) | **FAIL as intended**: 3 of 28 required tests failed (the three network GameTests) |
| — | `scripts/server-integration-test.sh` after M4.5 | **NOT RUN** (not requested; a real chunk unload of network devices needs M5 blocks) |
| 2026-12-09 | `./gradlew --offline clean build` (M4.6) | **PASS**: 382 unit tests (api 53, core 303, mod 26; 222 of them network tests), 0 failures, `-Werror`, doclint; also ran the 28 required GameTests |
| 2026-12-09 | `./gradlew --offline runGameTest` (M4.6) | first run **FAIL**: 1 of 28 (`dormant_devices_keep_their_address_and_come_back_with_it` timed out; the test unloaded only the router's chunk, while the host can lie in the next chunk). Fixed (both chunks), then **PASS** 3 runs in a row: all 28 required tests |
| 2026-12-09 | `./gradlew --offline :nextech-mod:runGameTest` with the `NETWORK` phase registration removed (mutation) | **FAIL as intended**: 3 of 28 required tests failed |
| 2026-12-09 | `scripts/server-integration-test.sh` (M4.6) | first run 66/67: the new "network world started" check looked for the wrong log line. Fixed, then **PASS: 67/67** (65 M1/M3 checks + 2 network-world checks). No network gameplay is covered: there are no network blocks before M5 |
| 2026-12-09 | `./gradlew --offline :nextech-core:networkBenchmark` (2 final runs) and `:nextech-mod:networkSaveBenchmark` | recorded in §7.4 |
| — | `networkBenchmark` (before M4.6) | **NOT RUN** before M4.6; informal single-run timings are in docs/NETWORK_SYSTEM.md §5, §6 and §7. It was run in M4.6 (row above, §7.4) |
| 2026-12-09 | `./gradlew --offline clean build` (M5.1) | **PASS**: 427 unit tests (api 53, core 341, mod 33; 267 of them network tests), 0 failures, `-Werror`, doclint |
| 2026-12-09 | `./gradlew --offline :nextech-mod:runGameTest` (M5.1) | **PASS**: all 30 required tests (29 NexTech + vanilla `always_pass`), 3 runs; the persisted GameTest world was migrated from network schema 1 to 2 on the first run |
| 2026-12-09 | `./gradlew --offline :nextech-core:test` with the reconfiguration rollback removed (mutation) | **FAIL as intended**: `aFailureAtAnyStepLeavesEverythingAsBefore` and `aFailedReconfigurationCancelsTheReservationAndChangesNothing` |
| 2026-12-09 | `./gradlew --offline :nextech-mod:runGameTest` with the offline handler cleanup removed from `NetworkWorld` (mutation) | **FAIL as intended**: 1 of 30 (`dormant_devices_keep_their_address_and_come_back_with_it`: *handlers are removed when the device goes offline*) |
| 2026-12-09 | `NEXTECH_GRADLE_FLAGS=--offline scripts/server-integration-test.sh` (M5.1) | **PASS: 75/75** (67 earlier checks + 8 network admission checks); no errors or exceptions in sessions 1, 2, 4, 5 |
| 2026-12-09 | `./gradlew --offline :nextech-core:networkBenchmark -Pquick` (M5.1, one run) | no regression at 1 000 devices against §7.4: LAN world load 2.89 ms (2.9), campus clean restore 1.51 ms (1.58), lifecycle batch of 100 hosts 105 µs (102), idle NETWORK phase 0.02 µs (0.02). Admission itself is not benchmarked (M5.1 has no workload for it) |
| 2026-12-09 | `./gradlew --offline clean build` (M5.1 review fixes) | **PASS**: 439 unit tests (api 53, core 351, mod 35; 279 of them network tests), 0 failures, `-Werror`, doclint |
| 2026-12-09 | `./gradlew --offline :nextech-mod:runGameTest` (M5.1 review fixes) | first run **FAIL**: 1 of 32 (`a_changed_declaration_reconfigures_through_the_lifecycle`: 9 stored settings instead of 1 more). Cause: the test router's declaration switches were global, and the new re-check sweep applied them to every live test router in the world. Fixed (switches per block position), then **PASS** 4 runs in a row: all 32 required tests (31 NexTech + vanilla `always_pass`) |
| 2026-12-09 | mutation checks (M5.1 review fixes), each run on the affected suite and reverted | **FAIL as intended** for every one: no allocator cursor restore, an `Error` rethrown before the rollback, the change counter not restored (all three caught by the failure-injection tests); no sweep (4 sweep tests); the sweep removing handlers; storing settings outside the engine transaction; an unbounded sweep visit count (`theBudgetIsClamped`); dirty marking on any counter change (`theFileIsMarkedDirtyOnlyWhenItsContentWouldChange`) |
| 2026-12-09 | `NEXTECH_GRADLE_FLAGS=--offline scripts/server-integration-test.sh` (M5.1 review fixes) | **PASS: 75/75**; no errors or exceptions in sessions 1, 2, 4, 5. Ticks no longer mark the network file dirty, so session 2 ("network world restored both network devices after the restart") also confirms that the save on server stop writes the configuration |
| 2026-12-09 | `./gradlew --offline :nextech-core:networkBenchmark -Pquick` (M5.1 review fixes, one run) | no regression at 1 000 devices against §7.4: LAN world load 2.94 ms (2.9), campus clean restore 1.53 ms (1.58), lifecycle batch of 100 hosts 92 µs (102), campus snapshot 178 µs (176, now paid once per save for dirty marking), idle NETWORK phase 0.02 µs. Admission and the sweep are not benchmarked |
| 2026-12-10 | `./gradlew --offline clean build` (M5.2, includes `runGameTest`) | first run **FAIL** in GameTests: 2 of 37 energy tests (`rebinding_and_cloning_never_duplicate_nodes_or_energy`, `separate_grids_stay_independent`) saw the stale node of the concurrently running silent-cable test in the global `verify()`. Pre-existing race exposed by the new tests' timing; that test moved to its own batch. Then **PASS**: 518 unit tests (api 53, core 425, mod 40), 0 failures, `-Werror`, doclint; 37/37 required GameTests |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runGameTest` ×3 after the fix (M5.2) | **PASS** 3 of 3: all 37 required tests (36 NexTech + vanilla `always_pass`) |
| 2026-12-10 | `NEXTECH_GRADLE_FLAGS=--offline scripts/server-integration-test.sh` (M5.2) | **PASS: 80/80**; no errors or exceptions in sessions 1, 2, 4, 5 |
| 2026-12-10 | `./gradlew --offline :nextech-core:installerBenchmark` (M5.2) | recorded in §7.5 |
| 2026-12-10 | GC reachability test (supplementary, M5.2) | callback and table collected after 1 `System.gc()` attempt in every run observed |
| 2026-12-10 | `./gradlew --offline clean build :nextech-api:javadoc :nextech-core:javadoc` (M5.3.1) | **FAIL** in `:nextech-api:javadoc` only: `NetworkEvent.java:183` links `NetworkDeviceInfo#address()`, which does not exist. Pre-existing since M4.5 (`5b000d2`); `nextech-api` is unchanged in M5.3.1 and the earlier `clean build` rows did not run api javadoc. Not fixed (out of scope) |
| 2026-12-10 | `./gradlew --offline clean build :nextech-core:javadoc` (M5.3.1, includes `runGameTest`) | **PASS**: 705 unit tests (api 53, core 612, mod 40; 187 new cable tests), 0 failures, `-Werror`, doclint; 37/37 required GameTests; core javadoc builds |
| 2026-12-10 | `./gradlew --offline :nextech-core:cableBenchmark` (M5.3.1) | recorded in §7.6; acceptance met (0.819 ms ≤ 2 ms) |
| 2026-12-10 | Cable mutation checks (M5.3.1) | **FAIL as intended**: 2 of 2 mutations detected (§3) |
| — | `scripts/server-integration-test.sh` after M5.3.1 | **NOT RUN** (no `nextech-mod` change) |
| — | Multiplayer check (§6, two clients) | **NOT RUN** |
| 2026-12-10 | `./gradlew --offline clean build :nextech-core:javadoc` (deadline build: cables, network blocks, wireless) | **PASS**: api 53, core 556 (anchor-log tests removed with the log), mod 40; 42 required GameTests |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runGameTest` (after the two-router and owner tests) | **PASS**: all 44 required tests |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runClientGameTest` | **PASS**: network built, ping answered by 3 terminals, redstone signal, save/reload with identical addresses; screenshots in `docs/screenshots/` |
| 2026-12-10 | `scripts/server-integration-test.sh` (deadline build) | **PASS**: 80 passed, 0 failed |
| 2026-12-10 | `./gradlew --offline clean build :nextech-core:javadoc` (after analyzer and terminal-target fix) | **PASS**: api 53, core 556, mod 40; 44 required GameTests |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runClientGameTest` (with real key input: cable use/sneak-use, analyzer) | **PASS** |
| 2026-12-10 | `scripts/server-integration-test.sh` (same build) | **PASS**: 80 passed, 0 failed |
| 2026-12-10 | `NEXTECH_GRADLE_FLAGS=--offline scripts/multiplayer-test.sh` (two real clients, dedicated server, restart) | **PASS**: 35/35 checks (§6.0) |
| 2026-12-10 | `./gradlew --offline clean build :nextech-core:javadoc` (release candidate) | **PASS**: api 53, core 556, mod 40 tests; 44/44 required GameTests |
| 2026-12-10 | Release jar in a clean Fabric server (official launcher, Loader 0.20.1, only Fabric API 0.134.1 + `nextech-0.1.0-alpha.1.jar`), three sessions | **PASS**: nested api/core load; router, terminals, cable placed; router DeviceId, cable link and terminal address 192.168.6.2 unchanged across two restarts; reset-index warning shown |
| 2026-12-10 | Release jar in a clean production client (`prodClient`: fresh game dir, only Fabric API + release jar) joining that server | **PASS**: client starts (NexTech API ready, 12 device types), joins over the network, NexTech blocks and items render; no NexTech errors in either log |
| 2026-12-10 | Release metadata (MIT license, author): `./gradlew --offline clean build`, two clean builds, content diff, clean Fabric server | **PASS**: 44/44 GameTests; both builds give sha256 `2fc997be…40d53`; only `fabric.mod.json` differs from the validated `b268a81e…` jar (authors, license); the jar loads in the clean server and the saved world keeps address 192.168.6.2 |
