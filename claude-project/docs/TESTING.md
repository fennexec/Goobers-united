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

### Pure Java (`nextech-core`, `nextech-api`): 342 tests (84 from M0/M1, 59 energy, 199 network)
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

### Minecraft types (`nextech-mod/src/test`): 26 tests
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
- `NexTechServicesImplTest` (1, M4.5): access policies through the registrar, in id order,
  duplicates rejected, the map read-only, nothing accepted after the freeze, at most 64.

### GameTests (`runGameTest`): 27 NexTech tests (9 identity + 15 energy + 3 network, +1 vanilla `always_pass`)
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
| `network_follows_the_device_lifecycle_and_posts_events` | (M4.5) a bound diagnostic device registered through `NetworkWorld.register` comes online in the `NETWORK` phase; `DeviceRegistered` and `AvailabilityChanged` arrive on the NexTech bus; breaking the block (M1 `Removed`) unregisters it and posts `DeviceUnregistered` |
| `dormant_devices_keep_their_address_and_come_back_with_it` | (M4.5, isolated batch) a router and a cabled host; NexTech's real chunk-unload handler makes both offline while the host keeps its address and cable; the reload brings both back with the same address |
| `configuration_is_saved_through_the_world_save_file` | (M4.5) a configuration change marks `nextech_network.dat` dirty; what the server would write restores cleanly into a fresh engine with an equal snapshot, offline devices and no stored messages |

**Energy GameTests (M3, `EnergyGameTests`)** use the real blocks, device manager and tick pipeline.
Expected values are worked out by hand from the content values (generator 128 FE/t, lamp 32 FE/t,
battery 512 FE/t, copper 256 FE/t, reinforced 4 096 FE/t, breaker trip ≥ 512 FE/t for 20 ticks).
Every test ends with `EnergyWorld.verify()` (no duplicate or stale nodes, symmetric links, one
storage per UUID). Tests run concurrently, so assertions only look at the test's own positions.
Tests that fire the chunk handlers run in their own test environments (`chunk_isolated_*`), each
of which is its own batch. The M1 chunk test was moved to such an environment too.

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

### Dedicated-server end-to-end (`scripts/server-integration-test.sh`): 65 checks (20 identity + 45 energy)
A flat throw-away world in `nextech-mod/run/integration`, 5 server sessions:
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

### Network (M4.1 addressing + M4.2 connections + M4.3 routing + M4.4 messages + M4.5 persistence, lifecycle, events): 208 tests, IMPLEMENTED
199 pure Java (149 from M4.1–M4.4, 50 from M4.5) and 9 Minecraft-type (above).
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
- `NetworkLifecycleTest` (11), driven by the real M1 `DeviceRegistry` events: unload and reload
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

Still planned (docs/NETWORK_SYSTEM.md §12): the full determinism digest and the `networkBenchmark` for
100 / 1 000 / 10 000 devices (M4.6).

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

## 5. Client check (procedure)
`./gradlew :nextech-mod:runClient`, then check `run/client/logs/latest.log`: all texture
atlases are built and there are no missing-model, missing-texture or blockstate errors mentioning
`nextech`. In-game: get the block with `/give @s nextech:diagnostic_device`, place it, right-click
it. Chat shows the server snapshot and "client mirror: in sync".

## 6. Multiplayer check (procedure, two clients)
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
| — | `networkBenchmark` | **NOT RUN**: planned for M4.6. Informal single-run timings are in docs/NETWORK_SYSTEM.md §5, §6 and §7 |
| — | Multiplayer check (§6, two clients) | **NOT RUN** |
