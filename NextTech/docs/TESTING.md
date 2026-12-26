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
| Dedicated-server end-to-end | `scripts/server-integration-test.sh` | real server process, driven via its console, 7 sessions | yes |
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

### Laptop (2026-12-10)

| Test | What it checks |
|---|---|
| `LaptopStateTest` (unit, 3) | the laptop's device state (on, hostname, key, charge, inbox) survives a save and reload of the device state store; new laptops are off and empty; the inbox keeps the newest 20 messages |
| `laptop_charges_from_cables_runs_on_battery_and_shuts_down_when_empty` (GameTest) | an empty laptop with no power does not start; with a generator and cable it charges at exactly 64 FE/t while off, starts, then draws exactly 8 + 64 FE/t; on and charge are in the device state within a second; without the generator it keeps running on its battery, and with 24 FE left it switches itself off, shows the closed lid, says why, stores "off" and cannot start again |
| `laptops_message_through_a_router_and_pulse_terminals` (GameTest) | two laptops and a terminal on three router faces: each laptop lists the others; a message arrives in the receiver's inbox and the sender logs the receipt; both devices answer a ping; a switched-off laptop is neither listed nor sent to (the sender is told); a laptop's redstone pulse lights a terminal on channel 0 |
| Client GameTest, `laptops` | three laptops render (closed, open on cable power, open on battery); a real right-click opens the screen; real clicks on Network → Ping all and Messages, typing and Send deliver the message to the other laptop (checked on the server). Screenshots `nextech-laptop*` |
| Two-client run, laptop phase | see §6.0: B switches L2 on, both clients see the lid open, A sends from L1's screen, B finds the message in L2's screen, before and after the server restart |

Both laptop GameTests run in their own environment (`isolated_laptop`): in the default batch they
changed the batch layout and had messages in flight while `configuration_is_saved_through_the_world_save_file`
checks that the message queue is empty. Batch order is not fixed (vanilla groups batches in a
`HashMap`), and access points from earlier batches stay in the world, so
`only_the_owner_secures_an_access_point_and_akeyed_terminal_joins_it` now checks association with
its own access point instead of "no association at all".

### Generator fuel and powered networking (2026-12-10)

| Test | What it checks |
|---|---|
| `GeneratorStateTest` (unit, 4) | fuel survives a save and reload of the device state store; generators without state (0.1.0-alpha.1) start empty; fuel is clamped to the store; one coal is 1000 ticks of full output |
| `generator_burns_fuel_only_for_what_the_grid_takes` | no fuel: lamp dark, generator inactive. A survival player's bamboo: one per use, exactly 4,000 FE; the lamp lights; exactly 32 FE/t is burned (the lamp's use, not the 128 FE/t output); the fuel runs out and the lamp goes dark. A hopper above feeds two coal in; a lava bucket adds 1,600,000 FE and gives the bucket back; the fuel is in the device state within a second; a full store refuses another bucket |
| `router_and_switch_stop_without_power_and_resume_with_the_same_addresses` | terminal – router – switch – terminal, each infrastructure block on its own generator. Switch generator removed: the switch goes offline, forwards nothing, shows no power, describes `offline: no power`, the router side keeps working; generator back: forwarding returns. Router generator removed: offline, no route, **no addresses handed out**, its configuration and face settings kept, still offline 40 ticks later; generator back: both terminals return with **the same addresses** |
| `an_unpowered_access_point_drops_its_clients_and_takes_them_back_with_power` | a wireless terminal on a powered access point is reachable from a cabled one; without power the access point goes offline, the link drops, the terminal is unreachable and is not taken back during two join rounds; the wireless network settings are kept; with power the terminal is back on the same access point and reachable |
| `laptops_message_through_a_router_and_pulse_terminals` (extended) | router power cut: the laptop stays on, its status reads `cable: router has no power`, nothing is reachable, the inbox is kept; power back: it reaches the terminal again over `cable` |
| Client GameTest, `powerCut` | the access point and router generators are removed: both blocks show dark lights (screenshot `nextech-network-unpowered`), the laptop's screen reads `wireless "SaveTest": AP has no power` with `unassigned (needs a powered router)` (screenshot `nextech-laptop-no-power`); with generators back the laptop is on its network again |
| Two-client run | infrastructure on fuelled generators; the laptops' router loses its generator: A's and B's clients both show it dark, `/nextech net status` says `offline: no power`; power back, it lights and L1 gets its address back |

Existing tests that are not about power give routers, switches and access points a full generator
(`TestPower`), and every generator in the energy tests, the client and multiplayer runs and the
integration script is fuelled (GameTest helper, `/nextech energy fuel`). The power GameTests run in
their own environment (`isolated_power`).

A defect found by these tests: the laptop had its own `hasPower()` (battery or cable energy), which
overrode the new network gate of the same name, so an uncharged laptop went offline. The laptop's
method is now `hasEnergy()`, and the gate is `final`.

### Solar panel and powered terminals (2026-12-10)

| Test | What it checks |
|---|---|
| `solar_panel_powers_a_lamp_at_noon_but_not_under_a_roof` (env `solar_noon`: time 6000, clear) | full sun: daylight ≥ 14, output = 32 × daylight / 15, the lamp (32 FE/t) lights from the panel alone, the panel shows active; stone right above it: output 0, lamp out, panel inactive; roof gone: power back |
| `rain_lowers_solar_output` (env `solar_rain`) | once the rain has faded in, output is above 0 and below 32 FE/t, too little for the lamp |
| `solar_panel_gives_nothing_at_night` (env `solar_night`: time 18000) | daylight 0, output 0, lamp dark, panel inactive |
| `solar_power_alone_runs_a_small_network_with_a_laptop` (`solar_noon`) | terminal, router, terminal on copper cables from one solar panel: the router shows power, all are addressed and reach each other, and a laptop on the router lists both terminals |
| `a_solar_only_network_is_dark_at_night` (`solar_night`) | a router on solar panels only, no battery: no power, offline |
| `an_unpowered_terminal_leaves_the_network_and_comes_back_with_its_settings` | channel 3 set on two terminals; one loses its generator: offline, unreachable, dark screen, `offline: no power`, a pulse does not reach it, its channel is kept; power back: same address and the channel-3 signal works again; the sender loses power: it sends nothing |
| Client GameTest, `solar` | four panels, a cable and a battery: at noon they produce and show the glint (screenshot `nextech-solar-noon`); at midnight they are inactive |

Two defects found: (1) a terminal that started or came back unpowered had its message handlers
removed by the offline path and never got them back ("no handler" on ping); `NetworkWorld.powerChanged`
now queues a reinstallation for endpoints (told by the host, so only the installer reads receivers,
as `BindingTokenArchitectureTest` requires) when their power returns. (2) The access
point power test could fail when, during the outage, its key-less terminal joined an open access point
left over from an earlier batch (correct behaviour, as batches are not cleared); the test now secures its
access point and gives the terminal the key.

Every terminal in the GameTests, the client and the multiplayer run now has a fuelled generator.

### Laptop applications (2026-12-10)

| Test | What it checks |
|---|---|
| `AppViewTest` (unit, 3) | a view (lines, buttons, field, form button, feedback) survives the wire; too many lines and too long text are cut on write and a forged count is refused on read; typed text loses control and colour characters |
| `power_monitor_shows_the_grids_own_figures` | an owned laptop, fuelled generator, battery, router on the generator and an unpowered terminal: generation and use ≥ the router's 8 FE/t (the grid's own last-tick figures), capacity exactly one battery, exactly one unpowered device, which is named with "no power: offline (needs 1 FE/t)"; nothing listed as unloaded |
| `network_config_changes_routers_and_access_points_for_their_owner_only` | owner and stranger sessions on one laptop: both devices listed as reachable; a forged device id cannot be opened; the owner sets the north face to transit, to a typed subnet (a malformed one and an unknown face are refused and change nothing), and back to automatic, each checked in the engine; the stranger sees the router read only and is refused; access point: rename (key kept), set key (name kept), range 100 (5000 refused), the stranger cannot remove the key, the owner can; with the router's generator gone, a change is refused and the list shows NO POWER |
| Client GameTest, `apps` | a real right-click opens the laptop; clicking **Power** shows the Power Monitor with the generators and router (screenshot `nextech-app-power`); **Config** → **Open** shows a router page read only for this (non-operator) player with greyed change buttons (screenshot `nextech-app-config`); **Status** leaves the app |
| Two-client run, apps phase | A (operator) on L1: Power lists generators and router; Config → Open → Transit sets the down face to transit (A's view, from the engine); B on L2 sees the router read only with greyed buttons, and a **forged** change packet sent from B's client is refused by the server, the router keeping A's setting; A's own app page is unaffected, and A sets the face back to automatic |

### Device Manager (2026-12-10)

| Test | What it checks |
|---|---|
| `device_manager_configures_terminals_and_laptops_for_their_owner_only` | registered as "Devices"; the inventory lists the owner's terminal, laptops and generator, counts the cable, and leaves out another player's terminal; a forged id and the other player's terminal cannot be opened; terminal page: channel 7 (field) and 8 (button) set and **persisted** (store written and read back), channels 16, -1, "seven" and "" refused without change; key "copper" set and persisted and never shown, keys "", "   " and 65 characters refused; a stranger sees "Read only" and is refused (channel, clear key), an operator (level 2) may; key cleared; a hostname on a terminal, a channel on a generator and an unknown action are refused; laptop hostname set and persisted, "   " refused, 40 characters cut to 24 as on the Status tab, the stranger refused; each session keeps its own selection; a renamed Paper still sets the key; a selection whose laptop was removed is refused and dropped |
| `an_unloaded_device_is_shown_as_unloaded_and_cannot_be_changed` | after the chunk-unload hook the terminal is DORMANT: its row says "unloaded" (not NO POWER, not offline), its page says its chunk is not loaded, a channel change is refused and the store keeps channel 0, and looking at it does not reactivate it; reloaded, it is ACTIVE again |
| Client GameTest, `deviceManager` | the player's own laptop and terminal: **Devices** lists both (screenshot `nextech-app-devices`); **Open** on the terminal, typing 12 into the channel field and **Set channel** sets channel 12 on the server's terminal (screenshot `nextech-app-devices-terminal`) |
| Two-client run, Device Manager phase | A (operator) on L1 opens T1, types 5 and sets it (A's view and `/nextech net status` agree); B on L2 at the same time: a forged id refused, T1 read only showing channel 5, a forged channel change and an unsupported setting refused; T1 still 5, A's page still its own; A sets it back to 0 |

Solar GameTests: two rare failures (about 1 in 16 runs) were seen while this was added: the noon tests
without power, and once output at night on the first reading. The tests relied only on the batch's
time and weather environment (rain and thunder fade over seconds, and the weather cycle runs between
batches); each solar test now sets the time, weather and rain/thunder levels itself before it places
anything, and failure messages print what the panel sees (daylight, sky light, darkening, rain, time).
8 consecutive runs passed after the change.

### Redstone Automation (2026-12-10)

| Test | What it checks |
|---|---|
| `AutomationSavedDataTest` (unit, 3) | an automation survives a save and reload; a duplicate id, channel 99, a 1-tick interval and an empty entry are kept aside (4 quarantined), not loaded, and stay in the file; the limits reject a too-long interval and a 201-tick pulse |
| `the_app_manages_automations_for_their_owner_only` | registered as "Automate" and renders; another player's terminal and a forged terminal id cannot be chosen; no save without a target; channel 16/x, interval 19/240001 and pulse 0/201 refused with nothing stored; created as typed (target, channel 3, repeat 40, pulse 20, next = now + 40) and listed; edited; one-shot "+0", "-5", "0", "+2400001", "soon" refused, "+100" accepted; a stranger neither sees it nor may edit, turn off or delete it; forged and malformed automation ids and unknown actions refused; off and on (an operator, who sees other players' automations); separate sessions; deleted |
| `automations_pulse_terminals_on_game_time` | sender, router, receiver on channel 3: a one-shot made in the app (+20, pulse 30) with the **laptop then removed** lights the receiver once, 20–24 ticks later, on for its 30 ticks and off after, DONE with one run, and never again; repeat every 40: 3 runs and 3 pulses in 130 ticks, next at +160; two one-shots on the same channel and tick (pulses 10 and 60): one pulse, off again; a never-existing target and a **replaced** terminal (new id at the same place) are skipped ("target missing", missed) and nothing pulses |
| `an_unloaded_target_is_skipped_and_not_loaded` | a one-shot whose terminal's chunk unloaded is skipped ("target unloaded", missed), not deferred, and the terminal stays DORMANT |
| `a_terminal_found_lit_goes_off` | a terminal placed lit with no end scheduled (as after old data) goes off by itself |
| Client GameTest, `automation` | on the player's laptop: **Automate** → **New** → **Use** (the player's terminal) → channel 7 typed → **Save**: the server has exactly one automation `7/REPEAT/200/10` (screenshots `nextech-app-automation-edit`, `nextech-app-automation`; eight tabs fit at GUI scale 2); **Del** removes it |
| Two-client run, automation phase | A (operator) makes T1 send on channel 0 every 100 ticks through the real UI and closes the laptop; B's client sees T2 pulse twice; B does not see A's automation, and B's forged "off" for it is refused while it keeps running; after A's disconnect and the server restart B sees T2 pulse again; A finds it with its runs and deletes it |

Defects found while adding it, fixed before the commit: (1) the app's tab was first labelled "Auto", the same
text as the router page's face buttons, so a click meant for a face could open the app (the two-client run
caught it); the tab is "Automate". (2) With several terminals on a site, the edit page's three fields pushed
the terminal list below the fold; navigation and mode now share one line and the chosen terminal is listed
first. (3) The two chunk-unload GameTests (Device Manager, automation) fire the unload hook for a whole
chunk, which other tests of their batch could share (a Device Manager test once failed this way); they now
run in their own environments (`chunk_isolated_devices`, `chunk_isolated_automation`).

### Event automation triggers (2026-12-10)

| Test | What it checks |
|---|---|
| `AutomationSavedDataTest` (+2) | a battery trigger survives a save and reload; a schema-1 entry (no trigger) reads unchanged and the file is written as schema 2; an event automation without a trigger and one with a 100 % threshold are kept aside |
| `a_received_signal_triggers_once_and_automation_signals_trigger_nothing` | a redstone pulse into terminal A (channel 3) reaches source S (channel 3): two automations on S/3 each run once and the output terminal (channel 5) pulses once; an automation on S/7 (another channel) and one with the sender A as source (sending is not receiving) never run; one on the output terminal (it received an automation's signal) never runs; one echoing on S's own channel runs once (no loop); one message id reported twice queues one event per automation; 300 events at once: the queue holds at most 256 (the rest dropped and counted), drains in a few ticks, and the automation ran at most once per 20 ticks; disabled automations do not run; a replacement terminal at S's place (new id) does not run it |
| `battery_thresholds_fire_on_crossings_only` | a lone battery set by the test: at 50 % falling-25 and rising-75 are armed; 25,001 FE of 100,000 does not fire, exactly 25,000 does (once) and pulses the receiver on channel 4; staying below, 26 % (inside the 2-point hysteresis) and 20 % do not fire again; falling does not fire the rising trigger; 40 % re-arms and 10 % fires again; 80 % fires the rising trigger; switched off and on at 80 % it waits to re-arm; below 73 % and back up it fires |
| `a_battery_reloaded_past_its_threshold_is_not_a_crossing` (own chunk) | armed at 50 %; the chunk unloads; the store is set to 10 % and the chunk reloads: the battery is at 10 %, the automation did not run and is not armed (a fresh baseline after the gap) |
| Client GameTest, `automation` (extended) | **New** → **Use** → **Signal** → **Use** (the terminal to watch) → incoming channel 3 typed → **Save**: the server has exactly `ON_SIGNAL/in 3/out 0` with the same terminal as source and target (screenshots `nextech-app-automation-signal`, `nextech-app-automation-list`); both deleted with **Del** |
| Two-client run, automation phase (extended) | A also creates a Signal automation through the UI (T1 listens on 0, sends on 9); after the server restart it is listed with its trigger and "listening"; A deletes both |

### Direct energy actions (2026-12-10)

| Test | What it checks |
|---|---|
| `AutomationSavedDataTest` (+1), `GeneratorStateTest` (+1) | a generator action survives a save and reload; a schema-2 entry (no action) reads as a pulse; an unknown action kind is kept aside; a generator's `enabled` survives and data without it reads as enabled |
| `automations_turn_a_power_switch_on_and_off` | an open switch between a fuelled generator and a lamp: a one-shot turns it on (the lamp lights: the grid carries power) and records "switch turned on"; again: "switch already on"; off: the lamp goes dark; two one-shots (on, off) in one tick: the one with the larger id runs last and decides; app: a terminal as switch target, a forged id, another player's switch and an unknown action are refused; a switch automation made in the app is stored and listed "Power Switch …: turn off"; a replaced switch (new id) is skipped ("target missing") and stays open |
| `automations_disable_and_enable_a_generator` | a fuelled generator lights a lamp; disabled by a one-shot: no output (lamp dark, not active), the disabled state stored, no fuel burned in 20 ticks, still takes fuel; enabled again: the lamp lights and fuel burns; results recorded |
| `battery_and_signal_triggers_drive_generators_and_switches` | battery falls to 25 % → the backup generator is enabled; rises to 80 % → disabled; each once (no loop); a signal received by a terminal turns a switch off, once, and starts nothing else |
| `an_unloaded_generator_is_skipped_and_keeps_its_state_and_fuel` (own chunk) | a disabled generator's chunk unloads; an enable one-shot is skipped ("target unloaded"), the generator stays DORMANT and its stored state (disabled, fuel) untouched; after the reload it is still disabled with the same fuel |
| Client GameTest, `automation` (extended) | **New** → **Cancel** → **Pulse ▸** (now Switch) → **Use** (the player's switch) → **On** (toggled to off) → **Save**: stored `SWITCH/false/REPEAT/200` and listed with "turn off (now off)" (screenshots `nextech-app-automation-switch`, `nextech-app-automation-actions`) |

A flaky failure found while validating this: `a_received_signal_triggers_once_and_automation_signals_trigger_nothing`
checks that the global event queue is empty after its flood of events, but the battery-threshold test of the same
batch queues its crossings in the SYNC phase, after the tick's automation step, so one of them could be waiting
at the check (seen once in 14 runs: "1 left"). The battery test now runs in its own environment
(`isolated_battery_events`); the assertion is unchanged; 10 consecutive runs passed.

### Energy app (2026-12-10)

| Test | What it checks |
|---|---|
| `the_energy_app_shows_the_grid_as_the_simulation_has_it` | a fuelled generator feeding a lamp and a charging battery through cables, a disabled generator with fuel, an unfuelled generator, a solar panel with a lamp at noon, a lamp nothing supplies, a router without power, an open switch, another player's generator: production is exactly the sum of the nodes' produced figures (the fuelled generator 128 FE/t, the disabled one 0, the solar panel > 0); storage is the battery's own stored/capacity and it is charging; the other player's generator is not listed; the problems are exactly substantiated ones (disabled, out of fuel, router no power, switch open, a lamp getting 0 of 32, a grid short by 32 FE/t); not adequate; the Summary, List and a device page (distance, direction, dimension, its problem) show them; another player's device, a forged id and an unknown page are refused; enabling the generator removes the problem at the next view |
| `an_unloaded_battery_is_shown_as_unloaded_and_not_counted` (own chunk) | a battery counted while loaded; after the chunk-unload hook it is listed "unloaded (not checked)", counted in no total, never "NO POWER", and stays DORMANT |
| Client GameTest, `energyApp` | **Energy** (second tab row) shows the Summary (screenshot `nextech-app-energy`), **List** the player's devices, **Info** a device's page (screenshot `nextech-app-energy-device`) |
| Two-client run, energy phase | A opens L1's Energy Summary and List while B opens L2's Energy Summary; A's page stays its own |

Found while adding it: (1) the Energy app's navigation was first labelled "Devices", the Device Manager's tab
label, so a click could open the other app (the client test caught it): the buttons are Summary, List,
Problems; (2) a laptop wanting to charge counted as unmet demand and made a grid "short"; a laptop's need is
what it received (it runs on its own battery).

### Battery modes (2026-12-10)

| Test | What it checks |
|---|---|
| `EnergyStorageStateTest` (+1) | a charge-only state survives encode/decode, restores the mode (no discharge), and data without a mode reads as normal |
| `battery_modes_are_honoured_by_the_grid` | generator, cables, a battery and a lamp: a new battery is normal and charges; sneak-use (survival player, empty hand) makes it charge only, stored at once; without the generator the lamp gets nothing and the charge stays; a stranger's Device Manager request and an unknown mode are refused; the owner sets discharge only and the battery feeds the lamp; with a generator again it takes no surplus; off: neither; normal again: it charges |
| `a_battery_keeps_its_mode_across_an_unload` (own chunk) | charge only at 30,000 FE; unloaded: the store holds the mode; reloaded: the same mode and charge |
| Client GameTest, `batteryMode` | real input: empty hand, sneak + use on the player's battery: the server's battery is charge only (screenshot `nextech-battery-mode`) |

### Battery mode automation actions (2026-12-10)

| Test | What it checks |
|---|---|
| `AutomationSavedDataTest.batteryActionsSurviveAndBadModesNeverRun` | an automation for each of the four modes survives write/read; schema-3 data (no `battery_mode`) reads unchanged; an entry with mode `OVERCHARGE` is quarantined, never run; the file is written as schema 4 (the existing test's pinned version moved from 3 to 4 with the migration) |
| `battery_actions_set_each_mode_and_the_grid_follows` | generator, cables, battery, lamp, owner's laptop: one-shot automations set charge only (stored at once; it still takes surplus; without the generator the lamp gets nothing and the charge stays), charge only again ("battery already charge only", DONE), discharge only (the battery lights the lamp; with a generator it takes no surplus), off (no charging with surplus, no discharging to the lamp, the charge stays), normal (discharges to the lamp, then charges); the Energy list shows "[charge only]" and the Device Manager "Mode charge only" after the automation; a manual Device Manager change shows as "(now off)" in the automation list next to ": set discharge only" |
| `every_trigger_can_set_a_battery_mode` | repeating (sets, then "already" on later runs), battery threshold (falling to 25 % sets the watched battery to charge only; the mode change starts no other battery automation; rising to 80 % sets normal; each ran once), received signal (sets a battery off, once) |
| `the_editor_offers_only_batteries_the_owner_may_configure` | the picker lists only the player's battery, with "(now normal)"; a generator, a forged id and another player's battery are refused as targets; an unknown mode is refused; saved as chosen; edited in place to off; a stranger cannot edit, delete or target it; a stored automation whose owner may not configure the battery is skipped ("its owner may no longer configure the target"); a replaced battery (new id) is never set ("target missing", MISSED) |
| `a_battery_action_survives_a_save_and_a_service_restart` (own environment) | the live saved data written and read back holds the automation; the service is stopped and started from it (as at server start) and runs it |
| `an_unloaded_battery_is_skipped_not_loaded` (own chunk) | "skipped: target unloaded", MISSED, still DORMANT, stored mode unchanged; reloaded with its mode and exact charge |
| Mutation check | with the action forced to set normal, 3 of these tests fail (then restored) |
| Client GameTest, `batteryAutomation` | real clicks: Pulse ▸ Switch ▸ Gen ▸ to the battery action, the picker shows "(now charge only)", Use, Discharge, Save → stored BATTERY/OUTPUT_ONLY/REPEAT/200, listed ": set discharge only"; Edit, Off, interval 20, Save → BATTERY/DISABLED/REPEAT/20; it runs and the battery is off; the Energy list shows "[off]" (screenshots `nextech-app-automation-battery`, `nextech-app-energy-battery-off`) |
| Two-client run, battery phase | A (operator) makes a battery automation by clicks for a battery without owner; B (not an operator) is offered no battery, and B's forged target and forged Device Manager mode change are refused; after the real dedicated-server restart A's list still shows ": set charge only" with "(now charge only)", and the Energy list "[charge only]" |

### Comparator readouts (2026-12-10)

| Test | What it checks |
|---|---|
| `ComparatorSignalTest` | 0 only when empty, 1 for any charge, 8 at half, 14 just below full, 15 only when full, 0 without capacity, monotonic |
| `a_comparator_reads_a_battery_as_it_charges_and_drains` | a vanilla comparator next to a battery, powering a redstone lamp: empty 0 (lamp off), half 8 (lamp lit), full 15, drained 0 (off); then charged by a real generator through a cable, the reading rises by itself |
| `a_comparator_reads_a_generators_fuel` | no fuel 0; half `MAX_FUEL` 8 (lamp lit); full 15 |
| Mutation check | without the battery's change notification, the battery test fails (the comparator stays at 0); restored |

Found while adding it: a comparator placed in an empty GameTest structure has no block under it and pops
off; the test places stone under it.

### Energy connectivity diagnostics (2026-12-11)

| Test | What it checks |
|---|---|
| `connectivity_is_diagnosed_from_the_grids_own_topology` | rows that do not touch: a generator, 4 cables and 5 lamps (160 FE/t wanted, 128 made); an isolated 2-cable run; generator → cable → open switch → cable → lamp; generator → cable → tripped breaker (`tripBreaker`) → cable → router; another player's generator → cable → lamp; a lamp alone; an unfuelled generator → cable → lamp. The walk's network equals the grid's `networkOf` and the source is 4 cables away; the run has 2 cables and no device; the lone lamp has no links and no edge; behind the switch: cut off from that generator by that switch, which is in no network and between two; the router is cut off by the breaker and offline. Problems: "all used (not enough generation)", "cut off from Generator … by the open Power Switch …", the router "no power: offline … by the tripped Circuit Breaker …", "nothing is connected to it", "its grid's sources give nothing now". Grid page: makes/uses equal the network report, "6 devices (6 this laptop's), 4 cables", "Not getting enough"; List: the isolated run; device pages: the lamp's cause and [Grid], the breaker's two sides (one with a source, one cut off); another player's generator is "another player's generator", its position not shown; forged and foreign ids refused. After closing the switch and resetting the breaker: the lamp is on its generator's grid, the router powered, no interruption in Problems |
| `an_unloaded_neighbour_is_unknown_not_disconnected` (own chunk) | a lamp at a chunk's east edge, its cable and generator across the border; the registry's unload hook makes them dormant: the lamp has no link but the face is marked unknown at the cable's position; Problems say "no power source in the loaded part … (it reaches an unloaded area …)" and never "nothing is connected"; the cable's page says its chunk is not loaded (no "Connection"); its grid page claims no grid; nothing is loaded; reloaded, the lamp is supplied again |
| Network Analyzer (in the first test) | `NetworkAnalyzerItem.energyLine` on the lamp behind the switch: "cut off from generator at … by the open power switch at …"; on the lamp fed by the stranger's generator: "another player's generator" for the owner, its place for the stranger; on the isolated run: "isolated cable run"; on the switch: "open: it separates grid #…" |
| Mutation check | without the dormant-neighbour rule, the unloaded test fails (the lamp would read as disconnected); restored |
| Client GameTest, `energyApp` | a device page shows its "Connection" (the player's laptop stands alone: "not connected"), **Grid** opens its grid page (screenshot `nextech-app-energy-grid`) |
| Two-client run, energy phase | A opens T1's grid page (fed by its generator) on L1; B's forged grid id on L2 is refused |

### Battery banks and charged items (2026-12-13 to 2026-12-22)

What to run for a change here (only what it touches; results are in the log below and in BATTERY_BANKS.md §11):

| Area | Tests |
|---|---|
| Allocation, group walks | `StorageBankTest`, `EnergyGridTest`, `BatteryBanksTest` (unit) |
| Grouping, limits, connectors | `BatteryBankGameTests` (9), `BatteryBankAcceptanceGameTests` (6) |
| Display and comparator | `BatteryBankDisplayGameTests` (5); `NEXTECH_CLIENT_ONLY=banks` for the pictures; `validate_assets.py` |
| Automation and laptop | `BatteryBankAutomationGameTests` (9), `BankLaptopGameTests` (4), `BankLaptopClientTest` |
| Claims and recovery | `BatteryClaimsTest` (unit), `BatteryClaimGameTests` (14), `StrandGameTests` (2); `scripts/claims-crash-test.sh` |
| Ownership | `OwnershipServiceTest`, `OwnershipStoreTest`, `OwnershipReadBackTest` (unit), `OwnershipGameTests` (13); `scripts/ownership-crash-test.sh` |
| Chunk borders, old worlds | `scripts/bank-world-test.sh` (`E1`, `E5`) |
| Two players | `scripts/bank-multiplayer-test.sh` |

Every Gradle server launch and `build` clears `nextech-mod/build/run`, so a client GameTest must not run beside them
in the same folder. Server scripts share port 25565, the two multiplayer scripts port 25599.

### Redstone control (2026-12-11)

| Test | What it checks |
|---|---|
| `a_power_switch_follows_a_lever` | generator, switch, lamp, a real lever: by default the lever does nothing; sneak-use (empty hand) sets "on while powered" and, the lever being on, the switch closes at once and the lamp lights; opened by hand while powered it stays open (no input change); lever off then on: closes; off: opens, the lamp goes dark; "off while powered" applies at once (closed with the lever off), lever on: open; a new switch placed against a redstone block ignores it but records its input |
| `a_redstone_signal_disables_a_generator` | a fuelled generator lighting a lamp: by default a redstone block next to it changes nothing; "off while powered": disabled at once (stored), dark; enabled by hand while powered: it runs (last change wins); signal off, on, off: enabled, disabled, enabled; "on while powered": disabled without a signal, runs with one; a new generator placed against a signal stays enabled |
| `a_comparator_runs_a_backup_generator_when_the_battery_is_empty` | battery → comparator → generator ("off while powered"), all joined by cables to a lamp: charged, the generator rests and the battery lights the lamp; emptied, the comparator reads 0 and the generator runs, recharging the battery, the lamp staying lit |
| `the_device_manager_sets_redstone_for_its_owner_only` | a stranger's redstone change is refused; the switch page shows "Redstone ignored, input on" and "Switch off (open)"; an unknown setting is refused; the owner's "On" closes it at once (input on); "Open" from the app opens it; the generator set to "off while powered" with no input stays enabled |
| Mutation check | with the input never read (`powered` kept as it was), all four fail; restored |
| Client GameTest, `redstoneSwitch` | real input: empty hand, sneak + use on a power switch → "on while powered"; then a redstone block placed by the player against it → the server's switch is closed (screenshot `nextech-redstone-switch`) |

Found while adding it: redstone first acted by default; the client GameTest's existing network scene then
failed ("the far terminal did not light up"): a terminal emits redstone when it receives a signal, and the
generator under it was disabled by it. Builds made before would have changed behaviour, so redstone
control became opt-in (default ignore). Also, the client scene's first placement attempts missed (the ray
hit a side face, or the sneaking eye was lower): the test now places on the floor next to the switch,
standing.

### Redstone mode actions (2026-12-11)

| Test | What it checks |
|---|---|
| `redstone_actions_set_each_mode_on_a_switch_and_a_generator` | by default a redstone block next to a switch and a generator does nothing; one-shot REDSTONE automations on a switch closed by hand: "on while powered" with no input opens it at once ("redstone set to on while powered (switch off)"), a later signal closes it, its end opens it; the same mode again: "redstone already …", nothing changes; "off while powered" with the input on opens it, signal off closes it; IGNORE: signals no longer act. On a generator: "on while powered" disables it at once (stored), a signal enables it; "off while powered" with the input on disables it; IGNORE: a signal leaves it enabled; its fuel is unchanged; ids and owners unchanged; the Automate list shows "redstone: off while powered (now ignored)"; the Device Manager's own "On" still sets it and the list then shows "(now on while powered)" |
| `every_trigger_can_set_a_redstone_mode` | repeating (sets and applies, then "already" on later runs), battery threshold (falling to 25 % sets a generator to "on while powered": disabled, no signal; once), received signal (sets a switch "off while powered": closed, no input; once); a second automation listening on the receiving terminal ran 0 times through all the mode changes and exactly once for the one real signal |
| `the_editor_offers_only_switches_and_generators_the_owner_may_configure` | the picker lists the owner's switch and generator with "(now ignored)", not the battery or another player's switch; a battery, a forged id and another player's switch are refused as targets; an unknown mode (`TOGGLE`) is refused; On selected shows "Set on while powered (now ignored)"; saved and stored as REDSTONE/ON_WHEN_POWERED; edited in place to the generator and "Off"; changing the action to Battery drops the generator target; a stranger cannot target it; stored automations re-checked at run time: the stranger's is "skipped: its owner may no longer configure the target", one targeting a battery "skipped: target missing"; a replaced switch (new id) is never touched |
| `a_redstone_action_survives_a_save_and_a_service_restart` | written and read back equal; after `Automations.stop/start` it is reloaded with its action and runs ("redstone set to on while powered (generator disabled)") |
| `an_unloaded_switch_is_skipped_not_loaded` | chunk unloaded (DORMANT): "skipped: target unloaded", MISSED, not loaded, mode unchanged; after reloading it does not run later |
| `AutomationSavedDataTest.redstoneActionsSurviveAndBadModesNeverRun` | each of the three modes survives write/read and is stored by name; schema-4 battery and switch actions read unchanged and are written without `redstone_mode`; a REDSTONE entry with no `redstone_mode`, with `TOGGLE`, or with the lower-case block-state name is quarantined, never run; written as schema 5. The existing tests' pinned schema version moved from 4 to 5 with the migration |
| Mutation check | with the setter never called (result "already"), 3 of the 5 fail (the editor and unloaded tests do not depend on it); restored |
| Client GameTest, `redstoneAutomation` | real clicks on the switch the previous scene set to "on while powered" (its redstone block keeps it closed): Pulse ▸ Switch ▸ Gen ▸ Battery ▸ to the redstone action, the picker shows "(now on while powered)", Use on that switch, Off, interval 20, Save; within a second it runs: stored REDSTONE/OFF_WHEN_POWERED/REPEAT/20, the switch is "off while powered" and open against the same signal; listed "redstone: off while powered (now off while powered)" (screenshots `nextech-app-automation-redstone-edit`, `nextech-app-automation-redstone`) |
| Two-client run (B) | B gets "None near" for switches and generators; a forged generator target and an unknown mode are refused; on the generator's Device Manager page (redstone ignored) a forged "On" is refused |

Found while adding it: the first screenshots showed the list row and the edit page's "To" line cut off at
the normal GUI scale (the mode and the device's mode now did not fit): the mode moved to a line of its own
in the list and to the "Set" line in the editor, and the help text was shortened.

### Laptop alerts (2026-12-11)

| Test | What it checks |
|---|---|
| `a_signal_alert_reaches_the_laptop_and_repeats_replace_their_copy` | a door alarm: a redstone block at a terminal, its signal over a router to a second terminal, an ON_SIGNAL MESSAGE automation: the laptop's inbox gets "Someone is at the door" from "automation" ("message delivered"), its log "Alert: …"; a second signal: still one copy, with the newer time ("… (replaced its earlier copy)"); a friend's earlier message is kept |
| `schedules_and_a_battery_threshold_alert` | a one-shot (DONE, one mail), a repeating alert (three runs, one copy), a battery falling below 25 % ("Battery low", once per crossing); three mails in all |
| `the_editor_offers_only_the_owners_laptops_and_checks_the_text` | the picker lists the owner's two laptops with "(now on)"/"(now off)", not a terminal or another player's laptop; a terminal, a forged id and another player's laptop are refused; the texts "", spaces, 49 characters, `§cred` and a newline are refused and nothing is stored; "  Furnace done  " is stored trimmed; listed as `message "Furnace done" (now on)`; editing shows the text; a stranger cannot target it. At run time: a laptop that is off: "skipped: the laptop is off", missed; a terminal target: "skipped: target missing"; another player's automation: unauthorized; nothing delivered; a replaced laptop gets nothing |
| `an_alert_survives_a_save_and_a_service_restart` | written and read back equal; reloaded with its text after `Automations.stop/start`, and delivered |
| `an_unloaded_laptop_is_skipped_not_loaded` | DORMANT: "skipped: target unloaded", missed, not loaded, the stored inbox unchanged; nothing later |
| `AutomationSavedDataTest.messageActionsSurviveAndBadTextsNeverRun` | stored with `text` and without `redstone_mode`; a schema-5 redstone action reads unchanged without `text`; a MESSAGE entry with no text, "", 49 characters, `§`, a newline or padding is quarantined; written as schema 6; `problem()` refuses an empty text. The pinned schema version moved from 5 to 6 |
| Mutation check | with the one-copy rule removed, `schedules_and_a_battery_threshold_alert` fails (four mails with three "Tick" copies); restored |
| Client GameTest, `messageAutomation` | real clicks on the open laptop: Pulse ▸ … Redstone ▸ to Message, this laptop ("(now on)"), Once, text "Furnace is done" typed, "+40", Save → stored MESSAGE/Furnace is done/ONCE; it arrives in the laptop's inbox, the client receives the chat line "[<hostname>] Furnace is done", the Messages tab shows it (screenshots `nextech-app-automation-message-edit`, `nextech-laptop-alert`, `nextech-laptop-alert-chat`) |
| Two-client run (B) | B's laptop picker does not offer A's laptop; a forged target (A's laptop id) is refused |

Found while adding it: the editor's help line was cut off at the normal GUI scale; shortened.

### Switch and breaker triggers (2026-12-11)

| Test | What it checks |
|---|---|
| `a_switch_trigger_fires_on_real_transitions_by_hand_and_redstone` | three automations on one switch (any, opens, closes → laptop messages): placing and loading fire nothing; closed by hand: any + closes; opened by hand: any + opens; the setter with the state it has, a same-state block write and choosing a redstone mode with no input change fire nothing; a redstone block closes it (any + closes), its removal opens it (any + opens); one inbox copy per alert |
| `a_breaker_trigger_fires_on_trip_and_reset_only` | any / trips / resets on a breaker: a sustained overload trips it (any + trips); 60 ticks tripped fire nothing more; reset by a player (any + resets); resetting a closed breaker returns UNCHANGED and fires nothing; tripped by sneak-use (any + trips); reset through the command's path (any + resets) |
| `every_action_runs_from_both_triggers_and_own_changes_start_nothing` | the six actions (pulse over a router, switch, generator, battery, redstone mode, message) from a switch closing and again from a breaker tripping: none skipped, every effect seen; the six automations of one source run in the same tick; a seventh automation watching the switch the actions set ran 0 times through both of its action-made changes (`ownTransitions` +1 for the closing), and once when a player then used that switch |
| `a_redstone_loop_is_held_to_one_run_a_second` | a player-built loop (the switch's change makes a terminal send a 30-tick pulse that drives the same switch "on while powered"): it really loops (≥ 3 runs in 200 ticks) but never more than one run per 20 ticks; the transitions inside the gap are dropped and counted, nothing stays queued; switched off, it stops |
| `the_editor_offers_only_the_right_sources_and_checks_them_again` | the Switch trigger offers only the owner's switch, the Breaker trigger only the owner's breaker; a breaker as a switch source, a switch as a breaker source, a forged id, another player's switch and the filter `FLICKER` are refused; stored ON_SWITCH/OPEN, listed "when Power Switch … opens"; edited to ON_BREAKER/CLOSE in place ("When it resets"); a stranger cannot watch it; a stored automation whose owner may not configure the source is "skipped: its owner may no longer configure the source"; a replacement switch (new id) fires no old trigger |
| `no_event_is_invented_or_replayed_on_unload_reload_or_restart` | a closed switch and a tripped breaker are watched; unloaded (each device's chunk, the grid nodes dropped) an event reaching the automation is "skipped: source unloaded"; loaded again (new nodes in the saved states) nothing fires; an event queued before `Automations.stop/start` is not replayed; a real reset afterwards fires |
| `AutomationSavedDataTest.switchAndBreakerTriggersSurviveAndBadFiltersNeverRun` | every mode × filter survives write/read, stored by name; schema-6 battery triggers read unchanged without `change`; a transition entry without a filter, with `FLICKER`, or with mode `ON_LAMP` is quarantined; written as schema 7; `Change.matches`. The pinned schema version moved from 6 to 7 |
| Mutation checks | without the own-change mark the every-action test fails ("0 own"); without the "new node is no transition" rule the reload test fails ("reloading fired nothing: 2/0"); both restored |
| Client GameTest, `switchTrigger` | real clicks: Message to this laptop, Switch trigger, the player's switch, Closes, "Lights on" typed, Save → ON_SWITCH/CLOSE/MESSAGE stored and listed "when Power Switch -15 … closes"; then the player closes the switch by hand (real use): "message delivered", the chat line and the inbox (screenshots `nextech-app-automation-switch-trigger`, `nextech-app-automation-switch-list`, `nextech-switch-trigger-alert`) |
| Two-client run (B) | no switch or breaker offered to B; a forged breaker source (a generator) and an unknown filter are refused |

Found while adding it: (1) the reload test first passed even without the "new node" rule: its first event
had just run, so an invented reload event fell inside the one-run-per-second gap; the test now waits past
the gap. It also needed each device's own chunk unloaded (they can lie in two chunks). (2) The existing
`network_config_changes_routers_and_access_points_for_their_owner_only` failed three runs in a row with
"subnet in use" for its typed 10.77.0.0/24: the GameTest world in `nextech-mod/run/gametest` is reused
across runs and had accumulated 20,375 router subnets, so automatic allocation had reached 10.77.x. On a
fresh world (the old one moved aside, not deleted) it passes. This predates the increment; the world is
not reset by the build.

### Remote breaker control (2026-12-11)

| Test | What it checks |
|---|---|
| `the_devices_app_resets_and_trips_a_breaker_for_its_owner` | an overload trips the breaker; its page reads "Breaker TRIPPED by an overload of 512 FE/t", "[Reset]", "Trips at 512 FE/t for 20 ticks; carrying nothing now." (no "-1 FE/t"); a stranger's reset and an unknown setting are refused; the owner's Reset ("Breaker reset") closes it, a watching ON_BREAKER/CLOSE automation fires (laptop alert) and it conducts again; the closed page shows "[Trip]" and a real load; resetting again: "It was not tripped"; Trip from the app: tripped, reason MANUAL, "TRIPPED by hand" |
| `the_breaker_action_resets_and_trips_and_its_own_changes_start_nothing` | one-shots: trip ("breaker tripped", MANUAL), trip again ("breaker already tripped"), reset ("breaker reset"); an ON_BREAKER/ANY automation watching ran 0 times (`ownTransitions` +2), then once for a hand's trip; at run time a switch target is "skipped: target missing", another player's automation is unauthorized, a replaced breaker is not touched |
| `an_auto_recloser_resets_after_each_overload_within_the_limits` | ON_BREAKER/OPEN → BREAKER reset on the same overloaded breaker: it resets after each trip (≥ 3 runs), never more than one run per 20 ticks, "breaker reset"; once the overload ends it stays on and runs no more |
| `an_unloaded_breaker_is_skipped_not_loaded` | DORMANT: "skipped: target unloaded", missed, not loaded, not tripped |
| `the_editor_offers_breakers_with_reset_and_trip` | the Breaker action's picker lists only the breaker ("(now closed)"); a switch is refused; "[Reset]"/": reset", then "[Trip]"/": trip"; stored BREAKER/off; listed ": trip (now closed)" |
| `AutomationSavedDataTest.breakerActionsSurvive` | reset and trip actions survive write/read without other kinds' fields; written as schema 8 (the pinned version moved from 7 to 8) |
| Mutation check | without the action's own-change mark the action test fails ("0 own"); restored |
| Client GameTest, `breakerPage` | an owned breaker next to the laptop, tripped on the server; real clicks: Devices, the breaker's Open, page "Breaker TRIPPED by hand", Reset → closed on the server, the page "Breaker closed", "Breaker reset" (screenshots `nextech-app-devices-breaker-tripped`, `nextech-app-devices-breaker-reset`) |
| Two-client run (B) | a forged `brk:reset` on a generator's page is refused ("does not have that setting") |

Found while adding it: the first screenshot showed "carrying -1 FE/t" (the grid reports -1 when its fast
path did not measure a breaker): the page now says "carrying nothing now" when tripped and "well below that
now" when unmeasured, and the test checks for no "-1 FE/t". A first version of that check (no "-1" at all)
failed once on the test's own negative coordinates; narrowed.

### Configurable breaker protection (2026-12-11)

| Test | What it checks |
|---|---|
| `the_devices_app_configures_protection_for_its_owner_only` | 256 FE/t through a breaker nobody configured: closed; the page reads "Trips at 512 FE/t for 20 ticks (server default)", "Reset manual", a load line, "[Settings]" and no form; the Settings view has threshold 512, delay 200, attempts 3, [Done]; nine malformed or out-of-range forms (15, 1025 above the capacity, "abc", "", delay 19 and 72001, attempts 0 and 11, missing fields) and the policy `SOMETIMES` are refused and store nothing; a stranger's Settings button is off and their settings and policy are refused; a forged id and a generator page are refused; the owner sets 200 FE/t: stored, the grid has 200, back on the page; it trips by overload (256); manual: still tripped after 100 ticks; Auto plans an attempt in 40 ticks ("Next automatic attempt in 2 s (0 of 2 used)"); the overload remains: both attempts deferred, LOCKED OUT; with the load lowered it stays locked; a reset by hand clears it and keeps the settings; 128 FE/t stays closed |
| `an_automatic_reset_waits_for_the_overload_to_end_then_resets_once` | 512 FE/t, automatic after 40 ticks: the attempt is planned at trip + 40; the first attempt is deferred (512 could still cross) and fires no event; with the load lowered the next attempt closes it; one trip event and one reset event, no duplicates; it stays closed |
| `a_repeated_overload_uses_its_attempts_then_locks_out` | a battery feeds a lamp through a 16 FE/t breaker (the estimate cannot see battery output): two automatic resets (two reset events), each tripped again by the real load, then LOCKED OUT; 120 ticks later still locked, no cycle |
| `a_pending_reset_survives_unloads_and_nothing_resets_while_dormant` | the pending reset is in the saved store; unloaded (node dropped) and loaded again before its time: the same state, no early reset; dormant past its time: untouched; loaded again: the due attempt re-checks the load (now 128) and resets, counted, settings kept |
| `an_automation_reset_ends_a_lockout_and_starts_nothing` | locked out after one deferred attempt; an automation's Breaker reset ("breaker reset") clears the lockout like a hand, and its own reset starts no automation |
| `BreakerStateTest` (3 new, 1 replaced) | attempts planned, deferred, counted, locked out; the stable window; hand trips and resets; policy switches re-plan; schema 1 data reads unchanged (server default 512, manual) and is written as schema 2; a pending reset round-trips; a bad config is dropped but the trip kept; inconsistent reset states and out-of-bounds settings are rejected; the threshold applied is never above the capacity. The old `autoResetDue` test was replaced with the new transitions (the method is gone) |
| `EnergyGridTest.breakerSettingsCanBeReplacedAndTakeEffect` | a lower threshold set on a running grid trips at the new value; a non-breaker is refused |
| Existing breaker tests | `breaker_control_game_tests_*` updated for the redesigned page text ("Trips at … (server default)", "Load none (open)"); all existing energy breaker GameTests, triggers, actions and the auto-recloser pass unchanged |
| Mutation checks | estimate always 0: 3 tests fail; no lockout: 1 more fails (4 in all); restored |
| Client GameTest, `breakerPage` | after the reset: Settings, threshold 300 typed, Set; Settings, Auto, Done → stored `BreakerConfig[threshold=300, autoReset=true, delay=200, retries=3]`, the page "Trips at 300 FE/t", "Reset automatic after 10 s, 3 attempts" (screenshots `nextech-app-devices-breaker-tripped`, `-settings`, `-protection`, `-reset`) |
| Two-client run (B) | forged `brk:set` on a generator page is refused |

Found while adding it: the first page put the three fields on the breaker page itself; at the normal GUI
scale they left room for three lines, so the state, threshold and load were hidden behind "more (scroll)".
The form moved to a separate Settings view. The reused-GameTest-world subnet collision did not recur
(the world was fresh since the previous increment).

### Presence Sensor (2026-12-11)

| Test | What it checks |
|---|---|
| `players_inside_the_radius_are_detected_and_only_changes_act_on_the_output` | radius 3: a no-AI zombie and an armor stand next to it are not seen and nothing is written; a player 2 blocks away is detected, an adjacent vanilla redstone lamp lights, one output change; three automations (any, enters, leaves) on one sensor: any + enters ran; a second player: count 2, no event, still one output change; one leaves, one stays: no event; both gone: any + leaves, the lamp goes off, two output changes in all; in and out at once: the extra events fall in the one-run-per-second gap (dropped and counted), never more than one run a second |
| `the_radius_is_a_sphere_in_its_own_dimension` | `count()` at exactly the radius counts, 0.01 beyond does not, just inside does; (3, 3) away (4.24) is outside a radius of 4 (a sphere, not a box); the same point in the Nether sees nobody. Spectators are skipped in `count()`, but vanilla's mock player always reports "not a spectator", so that rule is not tested |
| `power_and_placement_set_baselines_and_never_invent_events` | placed beside a player without power: not active, no output, not counted; powered: the player already there is present, no event (baseline); power removed: output cleared, no leave event; power back: present, no event; the player walks away: one real event |
| `every_action_runs_from_a_presence_trigger_and_none_loops` | someone arrives → the seven actions (pulse over a router, switch, generator, battery, redstone mode, laptop message, breaker trip) and an eighth that opens the switch feeding the sensor: none skipped, all in one tick in id order, every effect seen; the sensor loses power: off, and its "everyone left" automation ran 0 times; nothing ran twice |
| `an_unloaded_sensor_does_nothing_and_reload_is_a_baseline` | radius 32 loads no chunk (loaded-chunk count not increased); enter fires; the radius is in the saved store; unloaded (dormant, out of the grid): off, no output; the player leaves meanwhile; an event reaching the automation while the source is dormant is "skipped: source unloaded"; a queued event is not replayed after `Automations.stop/start`; loaded again: a baseline (nobody), no leave event; radius kept |
| `the_apps_configure_and_watch_sensors_for_their_owner_only` | the page: "Power on, 2 FE/t", "Presence nobody", "Radius 8 blocks", a radius field; radius 0, 33, -1, "abc", "", 99999999999 and a missing one are refused; a stranger has no form and is refused; a forged id and a generator page are refused; enter at 6 blocks (radius 8); the page shows "someone here (1 player)" (no names); radius 5 saved: the player is outside, and that is a baseline, not a leave; the Automate Presence trigger offers only the owner's sensor, refuses a generator, another player's sensor, a forged id and the filter `FLICKER`; "When: someone arrives", [Enters-]; saved and listed "when Presence Sensor …: someone arrives"; a stranger cannot watch it |
| `AutomationSavedDataTest.presenceTriggersSurviveAndNeedAFilter`, `PresenceSensorStateTest` | ON_PRESENCE with each filter survives write/read, without a filter it is quarantined, written as schema 9 (pinned version 8 → 9); the radius round-trips, defaults to 8, 1–32 only, an out-of-bounds stored value does not decode, only the radius is stored |
| Mutation checks | first reading treated as a change: the power test and the apps test fail; the block state written at every reading: the detection test fails ("no output written while nothing changed"); restored |
| Client GameTest, `presenceSensor` | a powered sensor next to the laptop detects the player (in-world screenshot `nextech-presence-sensor`); the Devices page by real clicks ("Power on, 2 FE/t", "someone here (1 player)"), radius 6 typed and Set (`nextech-app-devices-presence-sensor`); Automate: Message to this laptop, Presence, the sensor, Enters, text typed (`nextech-app-automation-presence`), stored ON_PRESENCE/CLOSE/MESSAGE; the player walks 20 blocks away and back: the chat line "[<hostname>] Someone at the door" arrives |
| Two-client run (B) | no presence sensor offered to B; a forged presence source and a forged radius on a generator page are refused |

Found while adding it: (1) the power test failed because `powered()` overflowed (`now - Long.MIN_VALUE`)
and called a never-served sensor powered: fixed (never-served is now -1, checked). (2) The detection test
expected the vanilla redstone lamp to go off at once; it turns off a few ticks after its signal ends, so
the test waits. (3) The Devices page's radius note was cut off at the normal GUI scale; shortened. The
reused-GameTest-world subnet collision did not recur.

### Timed automation actions (2026-12-11)

| Test | What it checks |
|---|---|
| `a_delayed_action_runs_at_its_tick_and_every_action_can_wait` | a one-shot with a 40-tick delay: fired (DONE, "action waits until tick T+40", one pending with that due tick), the switch not closed one tick before, closed at exactly T+40 ("switch turned on (delayed, at tick T+40)"), nothing left waiting; the seven action types (pulse over a router, switch, generator, battery, redstone mode, message, breaker) each 20 ticks after one shared trigger: none skipped, each ran exactly 20 ticks after it fired, every effect seen |
| `every_trigger_can_delay_its_action` | a repeating trigger (20 ticks) with a 50-tick delay: several actions of one automation wait at once and none has run; deleting it cancels them and none runs; signal, battery threshold, switch, breaker and presence triggers with 30-tick delays: none of their messages is there when they fire, each arrives exactly 30 ticks after its trigger |
| `edits_cancel_waiting_actions_and_targets_are_checked_when_they_run` | five delayed automations fired; one edited to another target, one switched off, one deleted: their pending actions are removed (`cancelledPending` +3) and none runs, not even against the new target; a replaced target (new id): "skipped: target missing (delayed …)", the one-shot MISSED, the replacement untouched; another player's automation: "skipped: its owner may no longer configure the target" when it runs, MISSED |
| `due_actions_run_in_order_within_the_per_tick_budget` | 42 one-shots due on the same tick (32 fired at T with 22 ticks, 10 at T+1 with 21): 32 run on the due tick, 10 the next; the first to fire (lower numbers) run first; each checked its target (missing: skipped, MISSED) |
| `the_per_owner_limit_holds` | one owner's 16 repeating automations with an hour's delay reach 64 waiting and never more; later fires report "skipped: its owner has 64 delayed actions waiting"; deleting them cancels all |
| `AutomationLimitsTest` | the same check: 63 allowed, 64 refused for that owner, another owner allowed; 1,024 in the world refused ("too many delayed actions waiting (1024)"), 1,023 allowed. The world limit is tested here, not in a GameTest: filling the shared test world refused the other tests' delayed actions running at the same time (seen: see below) |
| `waiting_actions_survive_a_restart_and_skip_unloaded_targets` | the pending action is in the saved data; after `Automations.stop/start` it is back with the same due tick and runs then; after another restart nothing waits and nothing is replayed |
| `a_delayed_action_skips_an_unloaded_target_without_loading_it` | fired while loaded, the target's chunk unloaded: "skipped: target unloaded (delayed …)", MISSED, still dormant, not touched |
| `delayed_actions_keep_the_loop_rules_and_the_event_gap` | delayed switch, breaker and pulse actions ran; their watchers (switch, breaker, signal) ran 0 times: still the automation's own changes and signals; three hand toggles within 8 ticks of an ON_SWITCH automation with a 200-tick delay: one action waits, the others fell in the event gap |
| `the_editor_sets_and_shows_a_delay_and_refuses_bad_ones` | "Delay no delay (at once)" by default ([−] off); `delay:600` → "Delay 30 s (600 t)"; `-1`, `72001`, `abc` and empty refused, nothing changed; saved with 600; listed "every 100 t (5 s), then 30 s"; editing shows it; set back to 0 |
| `AutomationSavedDataTest.delaysAndPendingActionsSurviveAndBadOnesNeverRun` | delay bounds (−1 and 72,001 refused, 72,000 allowed); schema 9 data reads with delay 0; a pending action round-trips; due before fired, more than an hour after, an orphan, a duplicate number and garbage are quarantined (six with the over-long automation); written as schema 10; numbers not reused. Pinned schema versions moved from 9 to 10 |
| Mutation checks | delays ignored (run at once): all 8 delay GameTests that depend on waiting fail; edits not cancelling: the edit test fails ("edit, off and delete remove what waited"); restored |
| Client GameTest, `delayedAutomation` | real clicks: Message to this laptop, "+" three times (5 s), text and "40" typed (`nextech-app-automation-delay-edit`), Save → REPEAT/40/100/MESSAGE; 55 ticks later the list shows "every 40 t (2 s), then 5 s (1 waiting)" (`nextech-app-automation-delay-list`) and no alert yet; after the delay the chat line arrives; Del cancels what waited |
| Two-client run (B) | forged `delay:99999` and `delay:-5` are refused |

Found while adding it: (1) the first world-limit GameTest filled the shared queue to 1,024; other GameTest
batches run at the same time, so their delayed actions were refused ("skipped: too many delayed actions
waiting"); the world limit moved to a unit test of the same method. (2) That run crashed the test server
(a test step dereferenced a value an earlier failed step never set; fixed in the tests), and its 1,024
pending actions stayed in the reused GameTest world, so the next run failed everywhere; the world was moved
aside (kept) and a fresh one used, as for the earlier subnet collision. (3) The per-tick test shared its
batch with the limit test, whose 256 automations used the per-tick budget; it has its own environment.
(4) Two test layout errors (two devices in one unloaded chunk; one switch used by two cases); fixed in the
tests. (5) The world limit was checked before the owner's, so the owner's message never appeared when
both filled together; the owner's is now checked first.

### Conditional automation actions (2026-12-11)

| Test | What it checks |
|---|---|
| `each_condition_is_read_when_the_action_runs` | no condition: runs as before; "switch closed?" with it open: "skipped: condition not met (switch open)", MISSED, nothing done, the condition's switch untouched; "open?" true; closed: "closed?" true, "open?" false; battery at exactly 20 % (20,000 of 100,000): "at least 20 %" true, "below 20 %" false ("battery 20%"); at 19,999: below true, at least false ("battery 19%"); presence: nobody → "someone?" false, "nobody?" true; a player near → "someone?" true; the sensor without power: "skipped: condition unavailable (sensor off or not reading yet)", not "nobody" |
| `a_delayed_action_reads_its_condition_when_the_delay_ends` | two 40-tick delayed one-shots fire while the switch is closed (both wait regardless); the switch opens during the wait: "closed?" is skipped (condition not met, delayed), MISSED; "open?" runs; an edit of a third (new condition) cancels what it had waiting; a watcher of the condition's switch ran once, for the one real change, never for a reading |
| `an_unavailable_source_is_never_true` | another player's switch (closed): "condition unavailable (source not its owner's)"; a switch condition naming a battery: "(source missing)"; a forged id: "(source missing)"; a replaced switch (new id, closed, same place): "(source missing)", not substituted; nothing done in any case |
| `an_unloaded_source_is_unavailable_and_not_loaded` | the condition holds but its chunk is unloaded (target 40 blocks away, loaded): "condition unavailable (source unloaded)", not done, still dormant |
| `every_action_and_trigger_takes_a_condition` | the seven actions with a false condition: all "condition not met", nothing done (no pulse, switch, generator, battery mode, redstone mode, mail, trip); with a true one: all done; repeat, signal, battery, switch and breaker triggers with a true condition: each message arrives |
| `the_editor_sets_a_condition_from_allowed_devices_only` | default "If always (no condition)"; unknown type refused; the picker offers only the owner's two switches; another player's switch, a battery and a forged id refused as the source; a battery state for a switch condition refused; "Must be open" set; summarised on the edit page; stored SWITCH_OPEN; listed "if Power Switch … is open"; a battery condition: percentages 0, 101, "abc", "" refused, 35 % below stored; back to none; a stranger cannot read the owner's switch |
| `ConditionTest` | battery boundaries exact (20 % at least / not below; 100 %: only full; 1 %); thresholds 1–100 for batteries, 0 for others; each kind round-trips; schema 10 data has no condition and writes none; an unknown kind, 150 %, no source and garbage are quarantined (4); written as schema 11. The pinned schema version moved from 10 to 11 |
| Mutation checks | unloaded taken as true: the unloaded test fails ("switch turned on"); no condition evaluation at all: the five behaviour tests fail; restored |
| Client GameTest, `conditionalAutomation` | real clicks: Message to this laptop, Condition → Switch → the player's switch → Closed (`nextech-app-automation-condition`) → Done, text and "40" typed, Save → SWITCH_CLOSED/MESSAGE; the list shows "if Power Switch -15 … is closed" (`nextech-app-automation-condition-list`); the switch closed: the alert arrives; opened: the next run is "skipped: condition not met (switch open)" |
| Two-client run (B) | an unknown condition type refused; no switch offered to B for a condition; a forged condition source (a generator) refused |

Changed in an existing test: `an_unloaded_sensor_does_nothing_and_reload_is_a_baseline` compared the world's
total loaded-chunk count before and after; in one run concurrent GameTest batches raised it (729 → 1,540) and the
test failed. It now checks exactly its claim: none of the chunks within the sensor's 32 blocks that were unloaded
before is loaded after.

Found while adding it: the condition view's help line was cut off at the normal GUI scale; shortened.

### More condition sources (2026-12-11)

| Test | What it checks |
|---|---|
| `breaker_conditions_read_its_trip_state` | closed: "tripped?" not met ("breaker closed"), MISSED; "closed?" runs; tripped: "tripped?" runs, "closed?" not met ("breaker tripped"); reading changed nothing; a watcher of the breaker saw only the one real trip; another player's breaker: "unavailable (source not its owner's)"; a replaced breaker (new id): "unavailable (source missing)" |
| `fuel_conditions_read_stored_fuel` | exactly 25 % of `MAX_FUEL`: at least 25 % true, below false ("fuel 25%"); one FE less: at least false ("fuel 24%"); an empty generator: below 1 % true; a disabled generator: its fuel still counts; reading changed nothing; a battery named as a generator: "unavailable (source missing)" |
| `day_and_night_are_read_where_the_target_is` | a DAY and a NIGHT condition at the same tick: exactly one runs, the other is "not met (day)" or "(night)", matching `isDay` of the target's level (the world clock is not changed: other tests share it) |
| `delayed_actions_read_the_new_conditions_when_they_run` | a "breaker tripped?" and a "fuel at least 50 %?" both false when they fire, made true during a 40-tick delay: both run |
| `unloaded_breakers_and_generators_are_unavailable` | both sources dormant (only those two hosts: `DeviceManager.hostUnloaded`), the target loaded: "unavailable (source unloaded)" for each, nothing done, not loaded |
| `the_editor_offers_breakers_generators_and_time` | Breaker / Generator / Time offered; only the owner's breaker; another player's breaker and a generator refused as a breaker; a percentage for a breaker refused; a fuel state for a breaker condition refused; generator percentages 0, 101, "x" refused, 30 % below shown; Time has no device (picker and Device line absent; a device for it refused); "If it is day" summarised, stored, listed "if it is day"; a fuel condition stored FUEL_BELOW 15 and listed "if Generator … fuel below 15%"; a stranger cannot read the owner's breaker |
| `ConditionTest` (2 new, 1 updated) | fuel boundaries exact (25 %, one FE less, empty 0 %, full 100 %); day/night boundary (0 and 11,999 day; 12,000 and 23,999 night; 24,000 day again; the Nether's fixed 18,000 night, the End's 6,000 day); time conditions have no device, device conditions need one; fuel 0/101 and a breaker with a percentage refused; a time condition stores no source; a time condition with a device, fuel without a percentage and a breaker without a device are quarantined; written as schema 12. The existing every-kind round-trip test was updated for the new kinds (fuel takes a percentage, time no device); the pinned schema version moved from 11 to 12 |
| Mutation checks | breaker always read as closed: the breaker and delayed tests fail; the percentage comparison off by one (`>` for `>=`): the fuel boundary test and the existing battery boundary test fail; restored |
| Client GameTest, `fuelCondition` | a half-full generator of the player's; real clicks: Message, Condition → Generator → it → Below → "60" → Set % (`nextech-app-automation-condition-fuel`), Done, Save → FUEL_BELOW 60; the list shows "if Generator … fuel below 60%" (`nextech-app-automation-condition-fuel-list`); the alert arrives (50 % < 60 %) |
| Two-client run (B) | no generator offered to B for a fuel condition; a forged fuel condition source and a device for a time condition are refused |

Changed for test reliability: the two unloaded-source tests (here and `an_unloaded_source_is_unavailable_and_not_loaded`)
first unloaded a whole chunk and put their target 40 blocks away; in one run the target was unloaded too ("skipped: target
unloaded"), because GameTest batches share the world at the same time and another test's chunk can lie there. `DeviceManager`
now has `hostUnloaded(level, host)`, the per-host part of `chunkUnloaded` (which calls it for each host, unchanged), and the
tests make exactly their source dormant, the target inside their own structure. Note: the client GameTest's laptop is at
17 % battery by its last scene; more scenes may need it charged.

### A second condition, AND (2026-12-12)

`AndConditionGameTests` (environment `isolated_and_conditions`; sources are this test's own switches and breaker,
"unavailable" is another player's switch, nothing world-wide is asserted):

| Test | What it checks |
|---|---|
| `both_conditions_must_be_available_and_hold` | 13 one-shots, each with its exact result, the output closed only if it ran, a skipped one MISSED: no condition runs; "if" only true runs / false "condition not met (switch open)" (the old text); "and if" only true runs / false "condition not met (breaker closed)" / unavailable "condition unavailable (source not its owner's)" (untagged: one condition); both true runs; first true, second false "not met (and if: switch open)"; first false, second true "not met (if: switch open)"; both false: the first; first unavailable, second true "unavailable (if: …)"; first true, second unavailable "unavailable (and if: …)"; first false, second unavailable: the unavailable one is reported; the sources and the breaker unchanged (read only) |
| `delayed_actions_read_both_conditions_when_they_run` | two 40-tick delayed one-shots: one with both conditions false when it fires and both true when the delay ends runs ("switch turned on (delayed …"); one with both true when it fires and the second false at the end is "condition not met (and if: switch open) (delayed …", MISSED |
| `editing_or_switching_off_still_cancels_what_waits` | two waiting actions with both conditions true; editing one (its second condition removed) and switching the other off remove what waited (counted as cancelled); the edit keeps the first condition; neither action ever runs |
| `the_editor_sets_both_slots_and_checks_them_on_save` | the condition view shows "Editing If (both must hold) [If-] [And if] [Done]"; If: switch open; And if: only the owner's breaker offered, another player's breaker and a switch refused, a device for a time condition refused; switching back to If keeps it; the edit page shows "If …" and "and if …"; stored SWITCH_OPEN + BREAKER_CLOSED; listed "if …" / "and if …"; the first cleared on edit: stored with the second only, listed as one "if"; a second-slot breaker removed after it was picked: Save refused naming the "and if" condition, nothing changed; a stranger cannot use the owner's switch in the second slot |
| `ConditionTest` (2 new, 1 updated) | two conditions round-trip; `and_condition` is written only when set; both, second only, one and none survive a save; schema 12 data (one condition or none) reads unchanged with no second condition and is written as 13; a malformed `and_condition` (unknown kind, 0 %, no source, a time condition with a device, a string) quarantines its automation (5 kept aside, the valid one kept, none silently dropped); the automation refuses a bad second condition. The every-kind test's pinned schema version now follows `SCHEMA_VERSION`; `AutomationSavedDataTest`'s pin moved from 12 to 13 |
| Mutation check | the evaluator reading only the first slot: `both_conditions_must_be_available_and_hold` ("and if only, false: … got \"switch turned on\"") and the delayed test fail; restored |
| Client GameTest, `andCondition` | the laptop recharged first; a half-full generator of the player's; real clicks: Message to this laptop, Condition → Time → Day, And if → Generator → it → Below → "60" → Set % (`nextech-app-automation-condition-and`), Done (the edit page shows "If it is day" and "and if Generator …"), Save → [DAY, FUEL_BELOW 60]; the list shows both (`nextech-app-automation-condition-and-list`); by day the alert arrives; `time set midnight`: "skipped: condition not met (if: night)" |
| Two-client run (B) | the "And if" slot opens ("Editing And if"); no battery and no switch offered to B for it; an unowned battery and a generator (wrong type) forged as its source are refused |

Found while adding it: a first version showed both slots as two lines of the condition view; with a percentage field
the page then had no room for "Done", and the existing `fuelCondition` client scene failed ("no visible button \"Done\"").
The slots are now one line ("Editing If | And if (both must hold)" with [If] [And if] [Done]); the screenshots
`nextech-app-automation-condition.png` and `-fuel.png` were retaken for it.

### Laptop desktop and window manager (M8.1, 2026-12-12)

`WindowManagerTest` (`nextech-mod/src/test`, 15 tests, pure Java): opening focuses the new window and reports
`opened` then `focused`; one window per application (opening a running one focuses it); focusing raises; minimizing
passes the focus to the topmost shown window, else the desktop, and keeps the session (no `closed`); restoring
shows, raises and focuses; closing reports `closed` and passes the focus; closing an unfocused window keeps the
focus; close-all reports every window; the taskbar opens, focuses, minimizes and restores; Ctrl+Tab order (taskbar
order, wraps, restores, from the desktop the first); only the focused window `accepts` input (minimized or desktop:
none); show-desktop closes nothing; cascade slots are reused; taskbar order is opening order; windows of
applications no longer offered are closed.

`LaptopDesktopGameTests` (environment `isolated_desktop`, mock players, `LaptopActions.handleApp` as the network
receiver calls it):

| Test | What it checks |
|---|---|
| `each_window_keeps_its_own_session_until_it_closes` | `open` starts a session and makes it active; a second window runs beside the first and is active; `focus` brings back the first window's same session with its selection; `blur` keeps both and streams none; an action brings its own app's session to the front; `close` ends only that session; a second player's `open`/`close_all` never touch the first's; `open` again starts a fresh session; `close_all` ends every session; an unknown app and a switched-off laptop open nothing |
| `sessions_end_when_the_laptop_or_player_goes` | the sweep keeps valid sessions; switching the laptop off ends them through the periodic sweep (no request); walking 40 blocks away ends them; removing the laptop ends them |

Client GameTest, `desktop` scene (real clicks and keys, after the `laptops` scene): reopening the laptop shows an
empty desktop with a shortcut per application and no server session (`nextech-laptop-desktop`); **Apps** opens the
launcher (`nextech-laptop-launcher`); its Status entry opens Status (no rename for a non-owner); Network and Power
from the launcher: Power focused with its view, Status and Network still running, no Network controls visible,
the server running exactly one session (power) and streaming it (`nextech-laptop-windows`); a click on the Network
title bar behind focuses it (its Ping buttons appear, Power keeps its session without the focus;
`nextech-laptop-window-focus`); `_` minimizes Network and Power gets the focus (the server streams Power again); the
taskbar restores Network; Ctrl+Tab switches to Power; clicking the focused Power icon minimizes it, clicking it
again restores it; `×` closes it and its server session ends; Devices opened, then Esc: the server has no session
left. Every existing laptop scene now opens applications through the launcher (`launch` helper: **Apps**, then the
entry) instead of tabs, and the existing assertions on their content are unchanged.

Found while adding it: the client test input sends key events without modifier bits (it tracks held keys apart),
so Ctrl+Tab first did nothing in the test; the screen now also accepts `Minecraft.hasControlDown()`. A launcher
with 18-pixel rows put the ninth application in a second column; rows are 16 pixels.

### Laptop notifications (M8.2, 2026-12-12)

`NotificationLogTest` (9, pure Java): notifications are created unread, newest first, with app, title, severity and
time; read transitions (one, unknown id refused, all, all of one application); dismissing and clearing hide from one
player only and never hide later notifications; players' read state is separate; the log keeps the newest 16 (a
dropped id can no longer be marked); player state keeps 16 players (a dropped player sees "unread", never wrong);
reset empties it while ids keep increasing; malformed values (null, over-long, unknown severity) are tamed.
`ToastQueueTest` (4): at most 3 shown in arrival order; expired toasts make room for waiting ones; 8 waiting at most;
removing a shown toast lets the next in.

`LaptopNotificationGameTests` (environment `isolated_notifications`, real network messages through a router, mock
players):

| Test | What it checks |
|---|---|
| `messages_notify_each_player_separately` | a message arrives in the inbox and the sender still gets its receipt; exactly one unread Messages notification "Message from desk" / "hello" on the receiver, none on the sender; three snapshots and refresh requests add nothing; Alice's read is hers (Bob's unread); Bob's dismiss and an unknown id in the same tick both apply, Alice still has it; Alice's clear; the inbox untouched; a later message shows for both; an automation alert is an important "Automation alert" with a larger id; read-all for Messages; switching off empties the notifications, keeps the 3 inbox messages, and an off laptop sends none |
| `notifications_are_bounded_and_off_laptops_make_none` | an alert to an off laptop makes no notification; 40 alerts keep the newest 16, newest first |

Client GameTest, `notifications` scene (real network messages from laptop 2, real clicks): nothing toasted on
opening; with Power focused a message shows one toast and focus stays on Power, the bell is on the taskbar, one unread
(`nextech-laptop-toast`); 45 more ticks of refreshes add no notification and no second toast; an automation alert is
toasted and important (`nextech-laptop-toasts`); the bell opens the center listing it (no window controls while
open; `nextech-laptop-notification-center`); × dismisses it, the center stays open; clicking the message row opens
Messages (one window), closes the center, and the notification is read (`nextech-laptop-notification-opens-messages`);
with Power focused again, a click on a new message's toast focuses the existing Messages window (still one) and the
toast goes; a message while Messages is focused is read at once with no toast; Esc and reopening toasts nothing old
and the three notifications are still listed, read. Passed on its first run.

### Settings and preferences (M8.3, 2026-12-12)

`LaptopPrefsTest` (6, pure Java): the defaults pop up everything; the normal and important switches are separate; Do
not disturb holds back normal ones and lets important ones through only with the exception on (which matters only
during Do not disturb); important off beats the exception; a muted application never pops up, important ones
included, others unaffected, and allowing it again is the defaults; the muted set is bounded (16 ids, no empty or
over-long ids, null tolerated). `LaptopPrefsSavedDataTest` (4): a player's preferences survive a save and reload,
another player's stay the defaults; defaults are not stored (going back removes the entry); malformed data (a bad
UUID, a non-compound entry, missing flags, a non-string muted id, a wrong flag type, a newer schema) falls back to
the defaults for that part and loads; the store keeps 4,096 players and refuses a new one beyond that while existing
ones can still change.

`LaptopSettingsGameTests` (environment `isolated_settings`, mock players through `LaptopActions.handleApp`):

| Test | What it checks |
|---|---|
| `preferences_are_per_player_and_only_decide_pop_ups` | new players have the defaults and both notes pop up; Alice's Do not disturb holds back her message pop-up and lets the important alert through; Bob is unaffected; with the exception off nothing pops up for her, and both notifications are still listed, unread; Bob mutes Automate: its important alert is quiet for him, Messages still pops up, Alice did not mute it; an unknown app, value and key and a malformed action change nothing and report failure; General shows the name, the full device id and the battery; System the version, Settings among the apps and "2 of 16 kept"; switching the laptop off and on keeps both players' preferences and they still apply; both back to the defaults (entries removed) |

`LaptopNotificationGameTests` updated: automation alerts now come from Automate; read-all for Messages leaves the
alert unread; with default preferences every note pops up.

Client GameTest, `settings` scene (real clicks): the default preferences on the server; the taskbar shows the whole
hostname between the bell and the clock; Settings opens on Notify (`nextech-app-settings`); **On** on the Do not
disturb line switches it on in the server's store and on the page (`nextech-app-settings-dnd`); with Power focused a
message makes no toast but is listed unread with `toast` false; an important alert still pops up; **Off** on
"important ones still pop up": the next alert is listed quiet; Do not disturb off and Messages muted
(`nextech-app-settings-notify`): a message does not pop up and is listed unread; **General**
(`nextech-app-settings-general`) and **System** (`nextech-app-settings-system`); Esc and reopening: Messages is still
muted; both back to the defaults; a 24-character hostname is shortened with "…" and overlaps neither the bell nor the
clock (`nextech-laptop-taskbar-long-name`). Two-client run: A switches Do not disturb on in Settings on L1; B opens
Settings on L2 and still has it off; A switches it off again.

Found while adding it: (1) the app's actions are rate limited per player, so the GameTest first sent two changes in
one tick and the second was (correctly) dropped; the test waits between actions. (2) The new "Settings" taskbar and
desktop icons carry the same label as the Devices app's breaker "Settings" button, and the client test's click by
label took the icon (the panel's buttons are added after the taskbar); a real click is by position, so nothing was
wrong in play. The tests' label click now skips the desktop's own widgets (`LaptopScreen.isShellWidget`) and the
launcher button is clicked as `start`. (3) One GameTest rerun failed in an unchanged test,
`an_unloaded_sensor_does_nothing_and_reload_is_a_baseline` ("reload: a baseline (nobody)"): its sensor has a 32-block
radius, and the M8.1–M8.3 laptop GameTests left their mock players standing by their laptops (mock players outlive
their test, and later structures can be placed nearby). Those tests now send their players 5,000 blocks away at the
end, as the presence tests do; two runs in a row then passed.

### Conversations (M9.1, 2026-12-12)

`ConversationStoreTest` (`nextech-core`, 15, pure Java): every status transition checked against the allowed set
(SENDING→DELIVERED/FAILED, FAILED→SENDING, UNREAD→READ; nothing else; a sent message can never be READ); sending →
delivered only by the conversation's own device, delivered is final, a failure keeps its reason, a late receipt does
not deliver a failed message; retry keeps number, text and time, makes no second copy, only for a failed message;
incoming are unread, a repeated number is not stored twice (per sender), number 0 never counts as a repeat, mark read
per conversation; same hostname, two devices, two conversations, the name follows the device; activity order (status
changes do not reorder); the message bound evicts the oldest message of the least recent conversation, the
conversation bound the least recent conversation; a message being sent and its conversation are never evicted and
its receipt still finds it; at most 8 in flight (a retry counts); automation alerts one copy per automation and text;
loading fails interrupted sends with their reason, drops repeated numbers, duplicate conversations and impossible
messages, continues numbering and enforces the bounds (200 saved messages → 100); delete, clear, numbers never
reused; conversation ids round-trip and reject garbage; field bounds.

`LaptopStateTest` (`nextech-mod`, 7): conversations, receipts, alerts and the next number survive a save and reload,
the inbox view lists received messages only; new laptops are empty; a message sending when the server stopped loads
as failed "interrupted"; **schema 1 → 2**: a real version-1 entry's inbox becomes one LEGACY conversation (no UUID,
not replyable, nothing merged by name, an old "automation" message kept as history), names and addresses kept per
message, messages READ, other fields kept, saved as schema 2; an empty inbox makes no conversation; malformed data (a
bad conversation id, a non-compound, an unknown status, an incoming message stored as DELIVERED) is dropped per entry
and the laptop's other state is kept; loading enforces the bounds.

`LaptopConversationGameTests` (environment `isolated_conversations`, three laptops and a router, real routed messages):

| Test | What it checks |
|---|---|
| `conversations_follow_the_network_identity` | stored as sending at once, delivered when the receipt is back; filed under the sender's device, unread, its notification targets that conversation; a laptop renamed to the same hostname is a second conversation (nothing added to the first); opening a conversation reads only it and the sender still sees delivered; unknown and malformed conversation keys change nothing and show nothing; a reply reaches the device, not the impostor with the same name; a message the receiver did not store (switched off) fails with "no receipt"; no retry while unreachable; the retry is delivered, one message with the same number, received once; a forced repeat (receipt lost) is confirmed again but stored once; the conversations are in the saved device state; an unloaded laptop leaves the reachable list, a send to it is refused with nothing stored and its conversation shows unreachable |
| `automation_alerts_have_their_own_conversation` | alerts land in the Automation conversation, a repeat replaces its copy, another automation's is separate, alerts still notify from Automate, the inbox view lists them as from the automation |

Existing tests updated: `MessageActionGameTests` injects its "message from a person" through the store; the client
`laptops` scene sends through New → Chat and checks the sent message delivered; the `messageAutomation` scene opens
the Automation conversation; the two-client run: A opens New, sees L2, Chat, sends, sees it delivered; B sees the
message in the conversation keyed by L1's real device id.

Client GameTest additions: the Messages list empty (`nextech-laptop-messages-empty`), a delivered message
(`nextech-laptop-messages`), a notification opening its conversation (`nextech-laptop-notification-opens-messages`),
a message to a laptop that switches off at once fails after the receipt time with its reason and a disabled Retry
(`nextech-laptop-message-failed`), Retry after it is back delivers the same message once, the conversation list
(`nextech-laptop-conversations`), the Automation conversation (`nextech-laptop-alert`).

Found while adding it: (1) an incoming message saved as DELIVERED made the message constructor throw inside the
codec, which escaped the lenient list and reset the whole laptop state to defaults; messages are now decoded into a
raw record first and converted with a checked step (`LaptopStateTest.malformedConversationsAreDroppedAndTheLaptopKept`).
(2) One client GameTest run failed in the unchanged `delayedAutomation` scene with the client-gametest framework's
"Network synchronizer in invalid state" ("interfacing with packets at a lower level"); the next run passed every
scene unchanged.

### Contacts (M9.2, 2026-12-12)

`ContactBookTest` (`nextech-core`, 8): add and look up by device; adding again is no duplicate and keeps a renamed
label; rename trims and folds spaces, keeps the place, an unknown device refused; rename validation (empty, blank,
only control/format characters, null refused; long names cut to 24; zero-width, `§` and control characters removed;
an empty name refused on add); remove only removes (and the device can be saved again); duplicate names on two
devices; capacity: 32 saved, the 33rd refused, nothing evicted, a saved one still recognised when full, room after a
removal; loading keeps the first of each device up to the limit, reports how many it dropped, keeps the order.

`LaptopStateTest` (+4, now 11): contacts and conversations survive a save and reload together (a renamed label, two
devices with the same hostname); schema 2 data reads with no contacts and its conversations, and saves as schema 3;
malformed contacts dropped one by one (bad UUID, no name, blank name, non-compound, a repeated device) while valid
ones are kept (a long name cut, its contact kept) and the laptop's other fields too; the 32 limit enforced on load
(first ones kept, the excess logged).

`LaptopContactGameTests` (environment `isolated_contacts`, three laptops on a router, requests through
`LaptopActions.handle`):

| Test | What it checks |
|---|---|
| `contacts_are_devices_not_names` | a reachable laptop is saved under its device and named by the server's hostname (the client's text ignored); saving again: no duplicate, "already a contact"; a made-up device, the router (not a laptop) and no target are refused; a player out of reach cannot remove a contact; rename trims and folds, the laptop keeps its hostname; a blank name and a device that is not saved are refused; the laptop renaming itself keeps the label, the snapshot shows the new hostname beside it with the device tag; a conversation through the contact; removing the contact keeps the conversation and the other laptop; another laptop's contacts are its own; switched off and then unloaded: kept, unavailable, no hostname shown; the block removed: kept, gone; a replacement laptop in the same place has a new device id, is reachable, is not a contact, and the old contact stays gone; the contacts are in the saved device state |

Client GameTest, `contacts` scene (real clicks): People shows no contacts and the reachable laptop with Save
(`nextech-laptop-people`); Save stores its device under its hostname and moves it to Contacts; Edit, typed name,
Rename: the label changes on the server, the laptop keeps its hostname (`nextech-laptop-contact-edit`); the contact
list (`nextech-laptop-contacts`); Chat opens the contact's conversation; switched off it stays, unavailable
(`nextech-laptop-contact-unavailable`), and Chat still opens the history; Remove deletes the contact and keeps the
conversation. The `laptops` scene and the two-client run now reach the laptop through **People**.

Two-client run: A saves L2 on L1 (People, Save) under L2's device id; B's L2 has no contacts (nothing leaks between
laptops); a forged ADD_CONTACT for a made-up device on L2 is refused; no player name appears in L2's contact and
laptop lists; after the real server restart L1 still has the contact.

Found while adding it: the People rows drew the device tag against the next column ("[c4643b]○ unavailable");
the column moved 8 pixels and the screenshots were retaken.

### Offline delivery (M9.3, 2026-12-12)

`OfflineQueueTest` (`nextech-core`, 15): an unreachable recipient queues the message with a deadline, a reachable one
sends at once; an attempt keeps number, text, time and deadline, a second attempt is refused, a temporary failure
waits again with its reason, a receipt while waiting delivers it (one entry); only the intended laptop's receipt for
that number delivers (another laptop's, another number, a second receipt change nothing); expiry exactly at the
deadline, expired messages stay, are never retried or attempted, a late receipt still delivers; 16 waiting, the 17th
refused, nothing dropped, room after a delivery; 2,048 waiting characters; waiting messages in at most 8
conversations; waiting messages never evicted; manual retry reuses the number, queues when unreachable, a second
click does nothing; the waiting list ordered by number; the low-water mark (per conversation, failed included);
repeats recognised 63 messages later; the mark lets the receiver forget; the remembered numbers capped at 64 (highest
kept); loading queues interrupted sends, fails the newest over the bound ("queue limit on load"), never re-queues a
delivered message, continues numbering.
`ConversationStoreTest` (15) updated: the full transition table (QUEUED and EXPIRED included), a late receipt now
delivers a failed message, an interrupted send loads queued with its number, and the conversation holding it is kept
by the bounds. `MessageStatus` ordinals are part of the screen payload: the new constants are at the end.

`LaptopStateTest` (+4, now 15): queued, delivered and expired messages and the contacts survive a save; a message
being sent loads queued with the same number and deadline; schema 3 messages read without a deadline (a failed one
stays retryable) and save as schema 4; malformed queue entries (an incoming message marked queued, a deadline that
is not a number) are dropped one by one, the laptop kept; a queue over the bound on load fails the excess, kept.

`LaptopOfflineGameTests` (environment `isolated_offline`, desk, router, lab and spare, real routed messages):

| Test | What it checks |
|---|---|
| `queued_messages_reach_their_contact_exactly_once` | reachable: sent at once and delivered; lab off: a message to the contact is queued with a deadline and the sender is told; a made-up device is refused, never queued; still waiting three cycles later, nothing arrived; lab on: delivered by itself, original number, received exactly once, one outgoing entry; unloaded and reloaded: queued, then delivered once; receipts from spare for lab's message and malformed receipts change nothing; the sender's state as read back from the save (its "restart") still has the queued message, which is delivered once lab is back; a message the receiver already stored but whose receipt was lost is sent again, confirmed again and stored once; nothing left waiting |
| `removed_expired_and_full_queues` | a message whose deadline passes expires ("not delivered in time") and stays; the queue holds 16 and refuses the 17th ("queue is full"); lab removed: its queued messages fail ("the laptop no longer exists") and nothing waits; a replacement laptop in its place (new device id) receives nothing; the expired message is never sent even with spare back |

`LaptopConversationGameTests` updated: a message to a laptop that switched off waits ("waiting: no receipt") and is
delivered automatically once it is back (no manual retry).

Client GameTest: the `notifications` scene's message to a laptop that switches off now waits with its reason and
deadline and no Retry (`nextech-laptop-message-waiting`) and is delivered by itself, the same single entry, once the
laptop is back; new `offline` scene (real clicks): People, Save, the contact switched off and unavailable, Chat,
Send works for it, typed message queued with a deadline, one entry (`nextech-laptop-message-queued`); the contact
back: delivered by itself, same entry, received once (`nextech-laptop-message-delivered-later`); an expired message
shows why and has no Retry (`nextech-laptop-message-expired`); a failed one has Retry
(`nextech-laptop-message-failed`), laptop 2 checked reachable, Retry delivers it, one entry.

Two-client run: B switches L2 off (sneak-use); A, on L1, writes to the contact L2 (People, Chat): queued; a forged
MESSAGE to a made-up device is refused, nothing queued; B, 40 blocks away, sends DELETE_CHAT and REMOVE_CONTACT for
L1 (refused: out of reach); B switches L2 on: the message arrives exactly once; A sees the same single entry
delivered; after the real server restart A's message is still delivered, once, not queued again.

Found while adding it: (1) a GameTest helper read the device id when the test sequence was built, before the
laptops were bound; fixed by reading it when the step runs. (2) In the client run the `offline` scene's Retry queued
the message instead of sending it: laptop 2 runs on its own battery, which the earlier scenes had used up, so it had
switched itself off; the scene now recharges it first and checks it is reachable before Retry. (3) The queued marker
"⧗" is not in Minecraft's font (it drew as a tiny x): now "» queued". (4) Restoring the messaging methods also caught
an edit that had removed the M9.2 contact methods (restored unchanged from the last commit) and one that had moved
the laptop's battery save from every 20 to every 40 ticks (put back).
(5) The first two-client run failed 2 of 231 checks in the M9.1 `laptop-inbox` step after the restart: it looked for
A's message as the conversation's last line, which is now the queued message; B now opens the conversation and checks
its lines (the earlier message once, the queued one at most once).

### Group conversations (M9.4, 2026-12-12)

`GroupConversationTest` (`nextech-core`, 15): the id is bound to the owner and nonce and survives a rename; creation
refused without another laptop, with itself, over 8 members, with an empty name, past 3 groups; members distinct
(owner first) and bounded; one message with a delivery per recipient (sending, queued, failed for a gone laptop);
a receipt changes only its recipient's delivery (another recipient's, another number, another group, a non-member's
change nothing); each delivery retried and expired on its own, attempts per recipient; only the owner renames, adds
and removes, no-op changes refused, a removed member's waiting deliveries fail; leaving (not the owner) fails your
own waiting ones; an unknown group accepted only from its owner (a member presenting another owner's group as its
own refused); owner headers applied by revision, a removed laptop learns it and can be re-added; a member's "left"
event removes only that member; groups never evicted by the conversation bound; the queue bounds (the 16th
waiting message refused); load re-queues interrupted deliveries and drops a group whose id is not its owner's.

`LaptopStateTest` (+4, now 19): a group, its per-recipient deliveries (delivered stays delivered, queued still
waits), events and per-author seen numbers survive a save, so a repeat after a restart is recognised; an
interrupted delivery loads queued ("interrupted by a restart"), expired deliveries stay expired; schema 4 laptops
load with their conversations, queued messages and contacts and save as schema 5; a forged group (id not its
owner's), a group conversation without its group and a malformed delivery are dropped on their own, the laptop and
its other conversations kept.

`LaptopGroupGameTests` (environment `isolated_groups`, four laptops on one router, real routed messages):

| Test | What it checks |
|---|---|
| `group_messages_are_delivered_per_recipient` | creation refuses a made-up device, a router and an empty member list; repeats ignored, id bound to the owner; members learn of the group, a non-member does not; with spare off one message has two deliveries: lab's delivered, spare's queued (lab's receipt does not deliver spare's copy, the message is not delivered as a whole); forged receipts (a non-member's, another group's, malformed) change nothing; a non-member's message claiming the owner's header is refused and changes nothing; spare back: delivered from the queue, once; a lost receipt: lab's copy sent again, confirmed, stored once, spare not sent again; a member's message reaches the owner and the others, authored by its device; a member cannot remove anyone; the owner removes spare (spare and lab learn it; spare keeps its history, gets nothing new, cannot write); rename keeps the identity and reaches lab; the owner adds a fourth laptop, which learns of the group; lab leaves, the owner sees it; the owner cannot leave; the save holds the group and its deliveries |
| `a_removed_devices_deliveries_fail_and_its_replacement_gets_nothing` | a queued copy for a laptop that is then removed fails ("the laptop no longer exists"); a replacement laptop in its place (new device id) inherits nothing and is not a member |

Client GameTest, new `groups` scene (real clicks): People, New group, a name, two laptops picked
(`nextech-laptop-group-new`), Create opens the group (three members on the server, both members know it); a message
delivered to both (`nextech-laptop-group`); with laptop 3 off the next one is delivered to laptop 2 and queued for
laptop 3, Info shows each copy (`nextech-laptop-group-delivery`); laptop 3 back: its copy delivered from the queue,
once; the Group page stays on its group across refreshes; Rename (`nextech-laptop-group-members`) and Remove (laptop
2 learns it was removed); a member's message notifies "… in Night crew" and the toast opens the group; the last
member leaving shows (`nextech-laptop-group-left`).

Two-client run: A creates a group with L2 through New group; B (on L2) sees it as a member, not the owner; B's
forged GROUP_RENAME and GROUP_REMOVE (sent directly) are refused; B's group message reaches A once; with L2 off A's
group message is queued for L2 and arrives exactly once when B switches L2 on; after the real server restart both
laptops hold each group message once.

Found while adding it: (1) a core test showed that a member could present itself as the owner of a group a laptop had
not seen yet; group ids are now derived from the owner and a nonce and checked on receive and on load. (2) The first
client run failed on the Group page: the periodic refresh sent the window's selection, which was only set in the
conversation view, so the server dropped the open group and the page emptied; the group pages now keep it. (3) The
rename step's text box kept a character after the cursor (the test now presses End first). (4) The New group heading
ran past the window, the header said "1 laptops", and Send stayed active with nobody else in the group: fixed.

### Files and transfers (M10, 2026-12-12)

`FileStoreTest` (`nextech-core`, 10): create (trimmed name, normalised text, times, revision 1, size, found by id and
by name ignoring case, used and free space); identity (renaming keeps the id and the revision, an id is used once,
a freed name is reused under another id); writes all or nothing (a content change is a new revision; an oversized or
too-long edit leaves the old text; typed control characters removed); delete frees the name and the space;
duplicate names refused ignoring case, a file may change the case of its own name, free names for laptop-made files;
invalid names refused (empty, spaces, `..`, a leading dot, every separator, control characters, over 32
characters); capacity and count limits (nothing evicted, freed space usable, growing past the capacity refused);
sizes count UTF-8 bytes; records (fields bounded and checked, not edited as text); load enforces the limits (first
of a repeated id or name kept, count, capacity).
`TransferLogTest` (11): the full transition table; what a transfer records (destination, file, revision, size,
format; an id used once, the destination name checked); only the destination completes it (another laptop's or an
unknown id's confirmation changes nothing; a repeated confirmation, a late failure or cancel after completion
change nothing; one record); refusals fail with the reason and only from the destination, Retry keeps the id; a
late confirmation completes a failed transfer; a cancelled transfer never completes, is not refused or retried;
records are independent; at most 4 in flight (a retry also needs room) and 32 records, the active ones never
dropped; incoming records keyed by sender and id, recorded once, only when stored; attempts counted, a retry starts
a new try; loading fails interrupted transfers and keeps completed and cancelled ones.
`TransferWireTest` (5): text and records round-trip; the largest file with the longest names fits one message
(under 3,072 bytes, below the engine's 4,096); malformed messages (no id, bad id, unknown format, a traversal name,
oversized or control-character content, a record line without a tab, too many fields, too large, a missing part)
are refused, with a reason whenever the transfer id is readable; answers are strict and their reason bounded.

`LaptopStateTest` (+4, now 23): files (text and record), their revisions and times, and transfer records survive a
save; storage is recalculated the same; completed and cancelled transfers stay so, one being sent loads failed
("interrupted by a restart"), the incoming record is kept so a repeat is recognised; conversations, groups,
contacts and the hostname are kept; schema 5 laptops load without files and save as schema 6; malformed files (a
traversal name, oversized text, an unknown format, no id, a record with text) and transfers (an unknown state, an
incoming record that is not completed) are dropped one by one, the rest kept; the capacity is enforced on load.

`LaptopFileGameTests` (environment `isolated_files`, desk, router, lab and spare, real routed messages):

| Test | What it checks |
|---|---|
| `files_are_managed_sent_and_received` | create (trimmed), a taken name, invalid names and an oversized file refused; edit, an oversized edit refused and the old text kept; rename (same id); delete; a report record; a made-up destination, itself and a made-up file refused; sent to lab: completed, the content stored there under its own id, recorded with the authenticated sender, nothing to spare; the same name again refused ("already exists"), nothing overwritten; a repeated request with the first transfer id (even under another name) stores nothing; spare reusing that id is a different transfer, recorded as spare's whatever hostname it claims; traversal, unknown-format and garbage messages store nothing; one completed record; lab full: refused ("not enough storage"), nothing evicted; room made, Retry (same id) completes; a lost answer: Retry is confirmed, still one copy; not reachable: not sent; lab switched off before the file arrives: forged, refused and malformed answers from spare change nothing, the off laptop stores nothing, the transfer fails ("not reachable now"); a cancelled transfer stays cancelled and is not retried; Retry once lab is back stores it once; the sender switched off fails its transfer; the save holds the edited file, completed and cancelled records, lab's received file and record |
| `unloaded_removed_and_replaced_destinations` | lab unloaded before the file arrives: failed, not retried while unloaded, retried once loaded: stored once; lab removed before the file arrives: failed; a replacement laptop (new device id): the old transfer is not retried, and it has no files, no transfers, empty storage |

Client GameTest, new `files` scene (real clicks): Files opens empty (`nextech-files-empty`); New, a name, Create opens
the editor; two typed lines, Save (`nextech-files-edit`), stored on the server (`nextech-files-view`); Rename (same
id); Info (`nextech-files-info`); Report saves a record; the list with the storage bar (`nextech-files`); Send, Pick
laptop 2 (`nextech-files-send`), Send: completed, stored once there; sent again under the same name: refused with the
reason, nothing overwritten (`nextech-files-transfer-failed`); the conflict removed, Retry completes the same
transfer, stored once; a file from laptop 2 notifies and the toast opens it (`nextech-files-received`); Transfers
lists both directions (`nextech-files-transfers`), Open shows the received file; Delete asks once more and deletes.

Two-client run: A creates a file on L1 through the UI (New, editor, Save) and sends it to L2 (Send, Pick, Send):
completed; B finds it on L2 once, recorded as received, under its own id, opens it (A's text); B asking L2 for L1's
file id opens nothing (no remote file access); B's FILE_SEND to a made-up device sends nothing; B's TRANSFER_CANCEL
for A's transfer and, from 40 blocks away, FILE_DELETE, TRANSFER_CANCEL and FILE_OPEN for L1 change nothing: A still
has the file and the completed transfer.

Found while adding it: (1) the first screenshots showed the storage label under the list's buttons, sizes below 1 KB
as "0.0 KB", a refusal reason too long for its row ("refused by the other laptop: …", now "refused: …") and the
Transfers header past the window edge: fixed. (2) The interrupted-transfer reason first said "restart, unload or
switched off", but an unloaded sender keeps and resends its transfers: now "interrupted by a restart".

### Servers and the Status service (M11.1, 2026-12-12)

`ServiceWireTest` (`nextech-core`, 8): requests round-trip; malformed requests (missing parts, wrong version,
an extra or missing argument, negative, padded, too-large or non-numeric pages, unknown or upper-case
operations) are refused with a reason and keep their id when it is readable (only canonical lower-case UUIDs);
an oversized request is refused before anything else; replies round-trip and a reason is one line; malformed
replies are rejected; the largest possible report (20 summary fields of multi-byte text, 20 problems of 4-byte
characters, 500 devices) is cut to its limits, every page fits 3,072 bytes and round-trips exactly; an empty
report has only the summary page; report text is cleaned; malformed status bodies (head fields, tones, field
counts, a line kind on the wrong page, an oversized or control-character field, more devices than a page) are
rejected.
`ServiceAccessTest` (6): deny by default, the owner's laptops VIEW only; ask, approve, deny, revoke (only a
waiting laptop can be approved; asking twice records once; the owner's laptops need no request); 8 waiting
requests at most, none evicted, requests expire after 72,000 ticks, a clock going back expires nothing; 16
grants at most (the request keeps waiting); saved tables are repaired (first grant of a laptop wins, a request of
a granted laptop and repeated requests dropped, the count reported); names cleaned.
`RequestLimiterTest` (4): one request per device per 10 ticks; 8 answers per tick, a busy refusal does not count
against the device; a flood of 50 new devices per tick for 1,000 ticks never keeps more than 80 senders and
answers exactly 8 per tick; old senders are forgotten to make room.
`ServerStateTest` (`nextech-mod`, 4): a new server is unnamed, listed and closed (schema 1); name, listing,
grants and requests survive a save; malformed grants (bad, non-canonical UUID, `NONE`, unknown level, repeated
laptop) and a request without a time are dropped alone, the rest kept; names cleaned.

`ServerGameTests` (four environments, real routed messages through a powered router):

| Test | What it checks |
|---|---|
| `the_server_answers_its_owners_laptops_and_allowed_laptops_only` | the server is its own device type, owned, powered by its generator, in the energy grid, lights on; the owner's laptop reads the summary through the router (name, devices, stored energy, the presence sensor counted, the unpowered sensor as a problem) and a device page (the server itself, battery, sensor without power, laptop; the unowned router not listed); one request at a time and 10 ticks apart on the laptop; another player's laptop is refused, asks (recorded by its authenticated id with the name the server looked up), asking again records nothing; the owner's Devices app shows the request; a stranger cannot allow it; an unknown or upper-case id is refused; allowed: it reads; revoked: refused again; rename and hide; after 25 ticks the new name is served |
| `requests_from_other_devices_malformed_requests_and_floods_stay_bounded` | a device that is not a laptop is refused ("only laptops can use services"); an unknown operation is answered `bad`; a request without an id and an oversized one get no reply and count as dropped; a flood of 40 requests in one tick gets one reply, 39 dropped; a forged reply from another device does not change the laptop's outcome; two requests within 20 ticks share one report, a later one takes a new one; a page past the report is `bad` |
| `a_server_without_power_unloaded_or_broken_answers_nothing` | without its generator: offline, lights off, no answer, settings kept; power back: serving with the same name; unloaded (dormant): no answer, settings kept; loaded again: same id, same settings and grants, serving; broken: record and settings deleted, no answer |
| `a_copied_server_gets_a_fresh_identity_and_serves_nothing` | `/clone` of a named server with a grant and a request: the copy has a new id, no owner and default settings; the original keeps its id and settings; the copy answers even the original owner's laptop `unavailable` and records no request |

Client GameTest, new `serverPage` scene (real clicks): a Server owned by the player on the laptop, powered by a
generator on top (`nextech-server`); the Devices list shows it; its page shows the waiting request of another
laptop (`nextech-app-devices-server`); Allow stores the grant on the server and the page shows it
(`nextech-app-devices-server-allowed`).

Dedicated server (`scripts/server-integration-test.sh`, sessions 6 and 7): a server placed by `/setblock` with a
fuelled generator is online without a laptop, uses 12 FE/t, has no owner (serves nothing); `/nextech net server`
names and hides it; after a real restart it keeps its UUID, name and listing and is online again; removed by
`/setblock` (which bypasses the removal callback) its record is orphaned, as for every device; no errors in those
sessions.

### Services app (M11.2, 2026-12-12)

`ServiceWireTest` (+1, now 9): the `info` request has no argument; info replies round-trip, a tab cannot split a
field, malformed bodies (missing or extra fields, an unknown access, control characters, oversized or multi-line
fields) are rejected. `SavedServerTest` (`nextech-core`, 2): at most 8, one per server, add and remove; loading keeps
the first entry of a server and the limit; names cleaned.
`LaptopStateTest` (+3, now 26): saved servers survive a save beside messages, groups, contacts, files and transfers;
a schema 6 laptop loads with no saved servers and everything else as before, and saves as schema 7; malformed saved
servers (bad or missing id, a repeat) are dropped one by one and the limit holds. `StatusReportFileTest` (`nextech-mod`,
4): the largest report (14 summary fields of multi-byte text, 8 problems, 84 devices) fits one record file and is
accepted by the store; a small report lists every device; without the summary page nothing is built; default names
are valid file names.

`ServicesGameTests` (four environments, real routed messages):

| Test | What it checks |
|---|---|
| `discovery_lists_only_reachable_listed_servers_of_the_laptops_dimension` | of a visible, a hidden, an uncabled and a Nether server, only the visible one is listed; the uncabled and Nether ones are unreachable; the hidden one is found by its address, a made-up or unreachable address finds nothing; Browse shows it, a hidden or made-up id cannot be opened from a button, Find opens the hidden one; discovery is reused for 20 ticks; an unloaded server is not listed, is offline, is not loaded and no chunk is forced; listed again once loaded; gone once removed |
| `the_services_app_runs_the_access_flow_over_the_network` | the owner's laptop views (Status on, Request access off); the visitor's laptop has no access, Status refused, Save works, Request access → pending (recorded by the server); the owner denies in the Devices app → "request denied or expired"; asks again, allowed → "view (allowed)"; Status: summary with batteries, a page past the report refused, the device page; revoked → "No status: access revoked.", no cached status, still saved (no grant); a replacement laptop has no saved servers and no access |
| `replies_are_matched_to_their_server_and_request_and_old_data_is_stale` | requests to the real server and to an impostor device at once are matched to their own sender; a reply with another request id leaves the request waiting; a malformed page is not kept; a valid reply repeated is kept once; a late reply after a timeout is ignored; in the app: status shown, then "STALE" after 200 ticks while it asks again, "Updated 0s ago" after the reply; without power "STALE" and "server offline", the server page offline with Request access off |
| `reports_are_saved_to_the_laptops_own_files_within_the_rules` | saved under its name; Status and the device page received; the report form; saved as "Plant status" with server, batteries and devices; the same name in other case and an invalid name refused, files unchanged; a full disk refused, nothing evicted; the server untouched; after a restart of the laptop (memory cleared) nothing to save |

Two-client multiplayer (`scripts/multiplayer-test.sh`, new Services phase): A places a server and its own laptop by hand
on the laptops' router; B's L2 lists the server, has no access, a forged Status is refused, Request access (real click) →
pending, A's server is not in B's Devices app; A allows L2 in its own laptop's Devices app (real click); B reads the
status (`mp-b-services-status`); A revokes (real click); B sees "access revoked" and Status is refused.

Client GameTest, new `servicesApp` scene (real clicks): another player's server "Plant" on the switch's north port
is listed (`nextech-services-browse`); opened, no access (`nextech-services-server`); Request access → pending
(`nextech-services-pending`); allowed on the server; Refresh → view; Status (`nextech-services-status`); Next
(`nextech-services-devices`); Report, Save → "Plant status" in Files (`nextech-services-report-saved`); its generator
removed → STALE, server offline (`nextech-services-offline`).

### Control services (M11.3, 2026-12-12)

`ControlTest` (`nextech-core`, 7): capabilities accept only their exact values; control points are at most 16, one per
device and capability, removed points are gone; saved points are repaired (first of an id or a device-and-capability
pair, the limit); grant levels change only for granted laptops, NONE is no level, the owner's laptops get VIEW and never
CONTROL, CONTROL includes VIEW; control requests are strict (missing or extra parts, upper case, a bad UUID, an oversized
or non-lower-case value refused, the id kept to answer); control lists round-trip and the largest fits one message;
malformed lists are rejected; control limits (20 ticks per laptop, 2 per tick, bounded memory under a flood) and
repeated requests (same laptop and id answered from memory, another laptop's same id is new, the oldest forgotten).
`ServerStateTest` (+3, now 7): control points and CONTROL grants survive a save; a schema 1 server loads with no
controls and its name, listing, grants and requests, and saves as schema 2; malformed control points (bad id, unknown
capability, a repeated device and capability) are dropped alone and the limit holds.

`ControlServiceGameTests` (two environments, real routed messages):

| Test | What it checks |
|---|---|
| `only_exposed_controls_of_the_owner_run_for_control_grants_and_the_laptops_owner` | the owner's Devices app lists its switch, battery and generator to expose and exposes them; a second exposure, another player's switch, a capability the device lacks, a made-up device and a laptop are refused; a non-owner cannot expose; the owner's own laptop (automatic VIEW) is denied; the visitor allowed VIEW: Controls disabled with the "view access" line, the Controls view refused, a control denied and nothing changed; made CONTROL: the list shows the three points with their own buttons; a guest at the visitor's laptop sees the player-rule line and greyed buttons, and its click is not sent; a value of another capability and an unlisted point are not sent; the laptop's owner: pending view, "Done: switch turned on", the switch on, the list asked again shows "on", the outcome kept; over the protocol: an unsupported value, an unexposed point, a battery mode and a generator change; downgraded to VIEW: denied, nothing changed; the switch point removed: not exposed; revoked: denied |
| `invalid_targets_are_refused_and_a_repeated_request_runs_once` | a device 120 blocks away cannot be exposed, and an exposure to it is refused (out of scope); an unloaded switch is refused (not loaded) and not touched; a replaced battery (new id) is refused (gone) and the new one is untouched; a request delivered twice to the server's handler runs once (the repeat 30 ticks later, after the switch was turned off by hand, gets the same reply and turns nothing on); a second operation 11 ticks after the first is rate limited and does not run |

Client GameTest, new `controlsApp` scene (real clicks, the player as operator because the laptop has no owner): the
"Plant" server of another player with two switches and a battery exposed, one switch unloaded; VIEW page
(`nextech-services-view-only`); CONTROL page (`nextech-services-control`); the list with the unavailable switch
(`nextech-services-controls`); On: waiting (`nextech-services-control-pending`), then done and the list shows "on"
(`nextech-services-control-done`); the battery's exposure removed by the owner, Charge refused "not exposed" and the
battery untouched (`nextech-services-control-refused`).

Two-client multiplayer, new steps: A places a power switch by hand, exposes it from its laptop's Devices app (real
click on Make control); B's L2 (placed by command, no owner; B no operator) has CONTROL, its Controls view shows the
player-rule line with the On button disabled, and B's forged control is refused by the laptop; A's switch stays off
(`mp-b-services-controls-refused`); after A's revoke B sees "access revoked".

### Network services validation and hardening (M11.4, 2026-12-13)

**Audit map** (each path and where its guarantees are tested):

| Path | Server-side checks | Tests |
|---|---|---|
| Discovery and Find | laptop side only: online servers the engine tracks, same level, `route().reachable()`, discoverable (Find: also hidden); nothing loaded | `ServicesGameTests` discovery |
| `info` | M11.1 checks; only the asker's own access | `ServiceWireTest`, `ServicesGameTests` access |
| `status` pages | loaded, powered, destination, limits before decoding, decoding, owner, registered laptop sender, VIEW now | `ServerGameTests` (all four), `ServicesGameTests` requests |
| `access` and grants | as above; grants and levels changed only in the Devices app by the owner or an operator | `ServerGameTests`, `ServicesGameTests`, `ControlServiceGameTests` |
| Control points | exposed only for the owner's registered devices in scope (Devices app, checked on the server) | `ControlServiceGameTests` |
| `controls` / `control` | as status, plus CONTROL now, exposed now, value of the capability, control limits, repeat table, target revalidated, device operation on the server thread | `ControlServiceGameTests`, `ServiceHardeningGameTests`, `ControlTest` |
| Player rule | the laptop's only control send path, `LaptopServices.control(player, ...)` | `ServiceHardeningGameTests`, `ControlServiceGameTests`, client and two-client runs |
| Report export | the laptop's own `FileStore`, exact name, M10 limits | `ServicesGameTests` reports, `StatusReportFileTest` |

**Defects found and fixed**:
1. The player rule could be bypassed by another caller: `LaptopServices.control(...)` was public and checked
   no player (only the Services app's action handler did). The rule is now applied inside `control(player, ...)`,
   at the moment of sending, for every caller (`NOT_ALLOWED`, nothing sent), and `request(...)` refuses the control
   operation. App actions were already validated per message (sender, reach, laptop on, own session).
2. Unbounded per-refresh work: every Services view repeated the reachability walk (one route per online server)
   several times (a server page about four times, Browse once per saved server). The walk is now reused for 20
   ticks; the engine's online state is applied at each use, so offline and removed servers drop out at once.
3. (UI) After an operation the Controls view paired "Done: ..." with the state of the list from before it; it now
   says the states are from before the last operation and are being refreshed, with the buttons disabled.

**Established without changes**: no path replays an old control request after a restart (the engine drops pending
messages at shutdown, `NetworkPersistenceTest.pendingMessagesAreNotDeliveredAfterRestart`; the laptop never resends a
control request; nothing about requests is saved); a server state of a newer schema or one that cannot be decoded
fails closed and is kept untouched; no client class is imported by server code (`grep` of `src/main`); copied servers
inherit no exposure.

**Bounded work (reviewed)**: per server, in memory: `RequestLimiter` ≤ 80 senders, `ControlLimiter` ≤ 40 senders and
64 replies, one cached Status report (≤ 1 per 20 ticks, on demand), ≤ 8 answers and ≤ 2 control operations per tick;
nothing queued. Per laptop, in memory: ≤ 8 waiting requests (one per server), ≤ 8 outcomes, ≤ 8 last control outcomes,
≤ 32 learned access entries, status pages of ≤ 8 servers (≤ 8 pages each), control lists of ≤ 8 servers, last-sent times
pruned past 32, one discovery list (≤ 32) and one reachability list (one route per online server, ≤ once per 20 ticks).
Views ask only while open (Status and Controls ≤ once per 100 ticks, a server page's `info` ≤ once per 100 ticks). No
code path scans all devices globally except the registry pass of a Status report and of the Devices app's Expose view
(the existing `Site` pass, as the Energy app); nothing loads a chunk; unloading deletes no record.

**New tests**: `ServerStateTest` +2 (now 9): newer-schema and truncated server state give the defaults (no grant, no
control point), are written back untouched and quarantined before being overwritten; a schema 1 CONTROL grant stays
CONTROL with nothing exposed. `LaptopStateTest` +1 (now 27): every schema 1–6 laptop loads as schema 7 with its data and
no saved servers. `ServerGameTests`: the copied server now also had a CONTROL grant and an exposure; the copy has
neither.

`ServiceHardeningGameTests` (two environments):

| Test | What it checks |
|---|---|
| `the_laptops_control_path_applies_the_player_rule_whoever_calls_it` | a guest, the server's owner (not the laptop's) and no player are refused by `control(...)` with nothing sent; the generic `request(...)` cannot send a control; nothing ran; the laptop's owner controls; a refused player is refused again on the next request |
| `services_survive_power_loss_unloads_route_loss_and_laptop_restarts` | server without power: offline in the laptop's view at once, a control does not run, grants and exposures kept; power back: works; server unloaded: nothing runs, state kept, no chunk forced; loaded again: works with the same grants and exposures; target unloaded: `target_unavailable`, then usable again; the laptop switched off with a control waiting: nothing remembered, the reply dropped, at most one run; on again: works; the laptop unloaded and loaded: same id and grant; the route removed: nothing runs; restored: works; a message addressed to another device runs nothing at the server |

Two-client multiplayer, Services phase (M11.4): part 1, the player-authorization case: L2 (placed by command, no owner)
gets CONTROL; B (no operator) reads the Status through it, sees the controls greyed, and B's forged control is refused by
the laptop; A revokes and removes the exposure. Part 2, the full workflow with B's own laptop L4 (placed by B, on an
access point A adds to the laptops' router): B discovers the server, saves it, requests access; A allows VIEW; B reads
the status and saves a report into L4's Files; A gives CONTROL and exposes the switch; B turns it on
(`mp-b-services-control-done`) and A's client sees it; A makes L4 view only: B's server page shows view access, the
Controls view is refused (the server's next answer greys the controls before B can click; the server's own refusal of a
downgraded laptop's control is in `ControlServiceGameTests`); A gives CONTROL again and removes the exposure: B is
offered nothing; A revokes: B sees "access revoked", its next request is refused, the bookmark still grants nothing.

### Hardware visual system (M12.1, 2026-12-13)

| Test | What it checks |
|---|---|
| `python3 design/blockbench/validate_assets.py --regen` | every generator re-run gives byte-identical files; every blockstate/item model, parent and texture exists; no unused model or texture; `#variables` resolve; names, sizes, coordinates, rotations and `light_emission` in range; design copies equal the resources; no stale `.bbmodel` (a planted bad texture name and a broken blockstate reference were reported, 5 errors) |
| Client GameTest, `HardwareVisualClientTest` (own world) | laptops closed and open in the four facings; servers powered (fuelled generator below) and unpowered in the four facings; batteries charged to levels 0–4 (stored energy restored, the block shows the level itself); the states are asserted. Screenshots by day (`nextech-hw-overview`, `-laptops-off`, `-laptops-on`, `-laptop-hinge`, `-servers-north`, `-servers-south`, `-server-close`, `-batteries`, `-batteries-top`) and at midnight (`-night`, `-night-servers`, `-night-batteries`: LEDs, gauge and screen glow, no light on nearby blocks); each item held (`-hotbar-1..3`) and the survival inventory (`-inventory`); a laptop, server and battery broken with the attack key and placed with the use key (asserted: same block, facing the player), `-replaced` |

Screenshot review (normal GUI scale): front, back and sides of the server read differently in all four facings (front
caddies and handles, back PSU and ports, side perforations at the rear on both sides); the battery's 0–4 levels are told
apart at 3–5 blocks; the open laptop's screen, keyboard, power LED and hinge knuckles are visible; no missing textures,
z-fighting or clipping. Fixed during review: the server's front and sides were too alike (front made lighter with drive
caddies, side reduced to one seam), the hinge was hard to see (lighter metal knuckles), and command chat covered the shots.

### Laptop OS app icons (M12.2, 2026-12-13)

| Test | What it checks |
|---|---|
| `AppIconsTest` (unit, 3) | every registered server app returns its own `AppIcons` sprite id (7, no sharing, none an item id); every one of the 13 icons exists on the classpath as a 16×16 PNG; sprite ids are told apart from item ids |
| `validate_assets.py --regen` | `generate_app_icons.py` output byte-identical; `AppIcons` ids and `textures/gui/sprites/app/*.png` match one to one; every NexTech app's `icon()` is an `AppIcons` constant; no client class draws an item icon outside `DesktopEntry`'s fallback (a stray sprite was reported) |
| Client GameTest, `appIcons` | on laptop 1: every one of the 12 desktop entries has a distinct NexTech sprite (asserted); all twelve applications opened through the launcher (`nextech-icons-all-open`: desktop shortcuts, taskbar, title bars), the launcher (`nextech-icons-launcher`); notifications from Messages, Files, Automate and an unknown app are toasted (`nextech-icons-toasts`) and listed (`nextech-icons-notification-center`, the unknown app with the bell); notifications cleared afterwards. The existing desktop, launcher, window, toast and notification screenshots show the same icons |

### Typed hidden cable layers (H1, 2026-12-13)

| Test | What it checks |
|---|---|
| `CableLayerFormatTest` (core, 14) | network-only data is written exactly as v0.1.0-alpha.1 wrote it (version 1, same entries, alpha.1's CRC, frozen in the test); another layer writes version 2 and removing it writes version 1 again; two layers at one position are independent; the CRC covers the stored version; version 1 keeps its own rule for layer bits (damage without a position); since M14 another mod's cable (ids 3–7) is a cell, also when alpha.2 had set it aside as damage; reserved bits 29–31, duplicates (position, layer) and a CRC mismatch are kept; versions 1 and 2 readable, others not; the cap refuses only new cells per layer; data over the cap is read, used and written back whole; position 0 counts |
| `CableAttachmentCompatTest` (mod, 9) | the v0.1.0-alpha.1 codec, frozen (git blob 4f5dc8a): it decodes version 1 normally and version 2 without error (kept opaque), and writes the identical tag back; the new codec decodes both as written by the old one; all nine cases (v1, v2, unknown layer, reserved bits, duplicate, CRC mismatch, opaque version, over the cap, earlier damage) keep the eight keys, values and tag types through the old read and write, and lose no entry in the new one; hazards: an extra field is dropped by the old codec, `cells` as a long array is silently cut to ints, `crc` as text fails (Fabric would skip the attachment) |
| `CableChunkDataTest` (core, 9, existing) | unchanged except the "unknown version" case now uses version 3 (version 2 became readable) and the CRC helper takes the version |
| GameTest `typedCellsLiveBesideNetworkCables` | energy cells written into a chunk with a live cable (one on the same position): format version 2, the analyzer line names the layers, the link stays; removing and placing the network cell again works in the version 2 chunk and keeps the energy cell; removing the energy cells writes version 1 |
| GameTest `theStorageCapRefusesNewCellsAndKeepsExistingOnes` | a chunk holding 4,097 network cells reads whole, says it is over the cap, refuses a new cell before writing anything, allows removal; restored in the same tick |
| `scripts/cable-compat-test.sh` (36 checks) | the real v0.1.0-alpha.1 server (`git archive` of the tag) on a world written by this build: chunk A version 1, chunks B and C version 2 (energy cells beside live cables). Alpha.1 traces A, reads B as unknown, refuses a placement and a removal in B, saves B after an unrelated block change and C after a plain load and unload, never logs "Skipping invalid attachments"; the new build then reconnects B and C and shows their energy cells. The raw attachment of every chunk (all fields, values and tag types, read from the region files by `cable_compat_dump.py`) and the saved `wired` links are identical before alpha.1, after it, and after the new build again |

### Cable tool and layer selection (H2, 2026-12-13)

| Test | What it checks |
|---|---|
| `CableRayTest` (core, 5) | the look-ray walk: axis rays to the reach (a block entered exactly at the reach counts), negative directions and coordinates, unnormalised directions, a diagonal ray visits face-connected blocks with no gap or repeat and exactly the blocks a fine sampling finds, zero / NaN directions and reach |
| `CableToolSelectionTest` (core, 4) | layer names round-trip and cycle in order; the off-hand cable wins over the setting (even an unknown one); setting or default; unknown, empty, wrong-case, numeric and 10,000-character settings mean network, are kept for the message, and cycle back to network |
| `CableLayerSettingTest` (mod, 2) | the component codec keeps any text exactly (as a plain string tag); an int, compound or list reads as `invalid` instead of failing |
| GameTest `toolLaysAndRemovesBeforeTheBlocksOwnUse` | through `ServerPlayerGameMode.useItemOn`: the tool lays a cell inside a lever block (not pulled) and a chest (not opened), sneak-use removes both (lever still not pulled), supplies used and given back; nothing left is a failure ("No network cable here"), not a pass, and does not change the layer; no cable in survival is refused |
| GameTest `toolWorksBesideADevice` | use on a device lays beside the clicked face; sneak-use on the device removes it there |
| GameTest `toolDoesNothingFromTheOffhand` | tool in the off hand: the empty main hand pulls the lever as usual; off-hand uses on the lever, on stone and in air do nothing, give no feedback, use nothing |
| GameTest `offhandCableIsNeverUsedBehindTheTool` | tool in the main hand, network cable in the off hand: one cell laid (off-hand cable used as supply); off-hand uses on a block and in air fail and place nothing; a miss is a failure; with a copper cable in the off hand the tool lays a copper cell (since H4); use in air reports the layer "(by the off-hand cable)" |
| GameTest `sneakUseInAirRemovesReportsOrCycles` | through `useItem` with a real look ray: removes the network cell looked at (cable back); the immediate repeat meets nothing and does not cycle; an energy copper cell (written directly) is reported and untouched, layer unchanged; a stone block stops the ray and the cell behind it stays; a new click meeting nothing selects copper energy; that layer's cell is found and removed (since H4) |
| GameTest `offhandCableSelectsTheLayerFirst` | an off-hand network cable overrides a reinforced setting; an off-hand reinforced cable makes the network cell a wrong-layer report; with a copper cable in the off hand a miss does not cycle; with the off hand empty the setting cycles (reinforced → network) and use in air reports it |
| GameTest `layerSettingPersistsAndIsValidated` | the setting saves as text and loads back (known and unknown names), survives the network stream codec; an int value loads the item with `invalid`; a new tool stores nothing; a creative client's slot packet with a 100-character value is accepted, works as network with the warning (abbreviated), is not rewritten by use, is not rewritten by a repeat in the same tick, and is replaced with `network` by a new click |
| GameTest `networkCableItemIsUnchanged` | the network cable item: lays in the clicked block, then beside it; removes from the clicked block, then beside; the lever's own use comes first (pulled, no cell); works from the off hand; its messages are unchanged |
| Client GameTest, cable tool step (`nextech-cable-tool`) | real key presses: the tool in the main hand and 8 network cables in the off hand, use on a chest: one cell inside the chest, the chest screen not opened, exactly one cable used and none placed beside it; sneak-use removes it; with the off hand empty, one sneak-use in air selects copper energy exactly once and the client's item name shows "Cable Tool (Copper Energy)" |

### Device mounting and orientation (H3, 2026-12-13)

| Test | What it checks |
|---|---|
| `DeviceOrientationTest` (core, 6) | floor / north is the identity; every orientation is a bijection, `toLocal` inverts `toWorld`, and it is a proper rotation (cross product kept); the front is `facing`, the back its opposite; floor and wall keep up, ceiling turns it down; concrete mappings (floor east, ceiling north, ceiling west); a vertical or null facing is refused |
| `MountedModelRotationTest` (mod, 2) | every blockstate variant of the seven devices: the x / y rotation applied to the device frame equals `DeviceOrientation.toWorld` for all six faces; wall variants use `_wall` models; every mount and facing is present; terminal, breaker and power switch have no ceiling variant |
| GameTest `everyDeviceMountsByTheClickedFace` | through `ServerPlayerGameMode.useItemOn` with the block item, for all seven devices: top face → floor facing the player; side face → wall facing away from the wall regardless of the player's look; bottom face → ceiling, or for terminal / breaker / power switch refused with the message and the item kept |
| GameTest `unsupportedPlacementIsRefusedWithoutFallback` | a bottom slab gives no floor support, a top slab no ceiling support, a fence side no wall face (and no fallback onto the solid floor below); messages; items kept; a fence post holds a floor unit |
| GameTest `removingTheSupportLeavesTheDevice` | floor, wall and ceiling units stay unchanged after their support is removed with neighbour updates |
| GameTest `explicitSavedAndLegacyStates` | `BlockStateParser` accepts every supported mount and rejects ceiling for the floor-and-wall devices; a saved state without properties (chunk codec and structure reader) loads floor / north; invalid saved values load the default; laptop and server report the default orientation |
| GameTest `shapesFollowTheMount` | router floor north / east, wall north / west, ceiling, and the sensor's wall shape |
| GameTest `portsTurnWithTheOrientation` | a bound router turned in place through all 12 orientations keeps its device; every world face maps to `wiredIndex(toLocal(face))` and each device face is always the same port; floor / north is the old rule; ceiling west puts port 3 on the east; a wall terminal has its port on every face |
| GameTest `aCableReachesThePortTheMountPutsThere` | a real cable from the east to a router hung facing west traces to port 3 only; turned back to floor / north it is port 5, as before H3 |
| GameTest `structureRotationAndMirrorTurnPortsWithTheFront` | every device, mount, facing and rotation: the mount stays and every port's world face turns with the structure; every mirror puts the front where the mirror puts it; a real `StructureTemplate` with a wall router placed turned 90° comes out facing east, still against its wall |
| GameTest `energyFlowsThroughAMountedDevice` | generator → copper cable → wall-mounted circuit breaker → copper cable → lamp: the lamp lights |
| Client GameTest `MountedDeviceClientTest` (`nextech-mount-*`, 12 screenshots) | every device on floor, wall and ceiling; the router in all four facings of each mount; night; a router mounted on a wall by real key presses (state checked) |
| Client GameTest `MountedDeviceClientTest`, M12.3 hardware review (`nextech-m123-*`, 40 screenshots) | a gallery of every state of every device (router / switch / access point off and powered on fuelled generators; terminal offline, online, lit; breaker normal and tripped by `/nextech energy breaker … trip`; power switch open and closed; presence sensor off, active (radius set to 1 through the device-state store, as the Device Manager does, camera outside it) and detecting), each state logged as photographed; a front close-up and an angled view of each device; each device's mounts; router, switch and access point on the ceiling from below (two distances); the gallery and three close-ups at night; the seven items in the hotbar and the inventory |
| `validate_assets.py` `check_mounted` (M12.3) | every element of every mounted model inside the collision box declared in Java; every `_wall` model equal to its floor model moved (or tipped) onto the wall; every printed port number equal to the face's real port and drawn in the texture; every `_ceiling` model the floor model's parts (unchanged, swapped, or a front part turned about the front's centre) with floor textures or `_ceiling` copies whose numbers are turned the other way |
| `scripts/cable-compat-test.sh`, router part | a router at `face=ceiling, facing=west` keeps its device id through the real v0.1.0-alpha.1 (which sees a plain router) and comes back as `floor, north` |

### Hidden energy cables, routes, generator and panels (H4, 2026-12-23)

| Test | What it checks |
|---|---|
| `CableRouterTest` (core, 4), `CableEditorTest` runs (3) | open air for a short gap, the floor for a long one; around obstacles with few bends; no way / too far / the search limit; the same result every time, each position read once; a run links its ends only, extends an open cell, is refused whole |
| GameTest `theToolLaysACableFromDeviceToDevice` | start and end by click; too few cables lay nothing; the run goes through the floor, uses its items, feeds the lamp and not the one it passes under; a cut darkens it and gives the cable back |
| GameTest `aRouteGoesByWayOfBlocksAndBranchesFromACable` | by way of a block, on from there, into an existing cable (a branch); both ways to stop |
| GameTest `energyCablesBranchAnywhere` | a T from the middle of a line by the tool feeds both lamps; loose cables side by side linked by the tool and by the item, none used |
| GameTest `networkCablesSayThatTheyDoNotBranch` | a network cell between three ends says to use a switch (it threw after writing the cell, which stayed unlinked: found by the user 2026-12-23); loose ends linked afterwards |
| GameTest `oldCableBlocksBecomeHiddenCables` | tier, connections and saved sides kept; no block, device record or drop left |
| GameTest `aBigFieldOfOldCableBlocksConvertsCompletely` | 320 blocks (more than one tick converts): every one becomes a cell **in the grid**. Found by the server script's 4,096-cable field, where blocks that waited a tick were converted but left out of the grid until a reload; `verify` now reports that |
| GameTest `aPlacedDeviceJoinsTheCablesItTouches` | a lamp set beside a cable is fed; a switch set on a cable replaces the cell (dropped) and interrupts it |
| GameTest `theCableItemLaysSingleCells`, `theToolLaysANetworkCable` | the item never places a block; network cable by the same two clicks |
| GameTest `aLongCableSurvivesUnloadedChunks` | 80 cables over six chunks: converted, cut off when chunks really unload, none loaded for it, fed again after |
| Client scene `cable` (`CableClientTest`) | two real clicks lay a hidden run; nothing shown without a tool or cable in hand, the view with the tool, the item |
| Client scene `power` (`PowerDeviceClientTest`) | the generator's screen with real clicks (fuel, on/off, redstone), generator and joined panels by day and night; lit and dark lamps on floor, wall and ceiling; the analyzer in the hand and the inventory |

Results 2026-12-23: 264 GameTests, unit tests, client scenes `power`, `cable`, `main` and `hardware`, `cable-compat-test.sh` (42) and
`server-integration-test.sh` (96) pass. Its 64 × 64 field (4,096 cable blocks): all 4,240 nodes in the grid, longest TOPOLOGY phase
51 ms (one tick), afterwards 0.5 ms per tick on average. `bank-multiplayer-test.sh`: 40 passed.
`multiplayer-test.sh`: first 17 failures, all because laptops keep their windows since the third pass and the test expected an empty desktop;
it now closes them between phases (and runs without vsync, which stalled hidden windows): 386 passed, 0 failed.

GameTests that cut or count cable *blocks* now use hidden cables; `silentlyRemovedCable…` tests a switch instead, and the
unloaded-neighbour test of the Energy app a switch across the border.

### Carrying a laptop (L5, 2026-12-23)

| Test | What it checks |
|---|---|
| `DeviceRegistryTest` (core, 3 new) | a stowed device is nowhere, moves with its ticket only and once, keeps its owner; the block back after a crash; a reissued ticket, restart, deletion |
| GameTest `aLaptopIsCarriedWithEverythingOnIt` | a player breaks a running laptop (it used to be put back by its own shutdown), another places it: id, name, file, charge, windows, owner; a copy and an old item are blank |
| GameTest `whatDropsAndWhatDoesNot` | blank stays plain; no drop: deleted; creative; explosion; broken in the tick it was placed |
| GameTest `aLostLaptopIsRecovered` | operator recovery voids the old item; the block back from an older chunk: never two |
| GameTest `messagesWaitForACarriedLaptop` | unavailable, not gone, not listed; the waiting message arrives once at the new place |
| GameTest `aLaptopWorksInTheHand` | joins the wireless network where the player stands, out of range and back, messages both ways, not in the grid; asleep: no power used, a message waits; windows kept; placed while in use. Found that the device manager's liveness sweep cut a just picked-up laptop off the network |
| GameTest `aUseInTheHandEnds` | item gone, silent screen, death, empty battery, disconnect; blank, void item, second user refused |
| Client scene `hold` (`HandLaptopClientTest`) | pictures: carried and walking, opening and closing in first and third person, shut and open on mannequins (what others see); the screen waits for the lid |
| Client scene `carry` (`CarriedLaptopClientTest`) | mined, picked up, tooltip, opened in the hand twice, placed and opened with real input: the same window |
| `scripts/laptop-carry-test.sh` (dedicated server) | restart while carried; `kill -9` 12 s after a pickup (the chunk is saved by then: found the registry was not); chunk older than registry; registry older than chunk |

Results 2026-12-23 (carrying only, before use in the hand): 268 GameTests, unit tests, client scene `carry`, `laptop-carry-test.sh` (11) and `multiplayer-test.sh` (386) pass. (After `carry` and `laptop-carry-test.sh` ran, only one tooltip line's wording and that script's default wait changed.)

Results 2026-12-23 (with the animations and the larger battery): 270 GameTests, unit tests, client scenes `carry` and `hold`, and
`multiplayer-test.sh` (386) pass. `laptop-carry-test.sh` was not run again.

Results 2026-12-23 (with use in the hand): 270 GameTests, unit tests, client scene `carry`, `laptop-carry-test.sh` (11) and
`multiplayer-test.sh` (386) pass. Only the crash script ran with the last wording of the item's tooltip; the two-player test does
not use a laptop in the hand.

### Dedicated-server end-to-end (`scripts/server-integration-test.sh`): 92 checks (20 identity + 45 energy + 15 network + 12 server)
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

### 4.1 Updating a world (`scripts/upgrade-test.sh`)
The published old jar builds a world on a production Fabric server, the new jar opens it (no development classpath): identities,
battery charge, switch state, addresses and network cables kept, energy cable blocks converted, also in an area first loaded later,
and the same after another restart.

**0.1.0-alpha.2 (2026-12-23), from the published 0.1.0-alpha.1 jar: 21/21.** Also on the release version: `server-integration-test.sh`
96/96, `laptop-carry-test.sh` 11/11, `cable-compat-test.sh` 42/42, `bank-world-test.sh` 30/30, and a production client with only the
release jar joined a production server running the updated world. On the same code before the version number changed: 270 GameTests,
client scenes `carry` and `hold`, `multiplayer-test.sh` 386/386.

## 5. Client check (procedure)
`./gradlew :nextech-mod:runClient`, then check `run/client/logs/latest.log`: all texture
atlases are built and there are no missing-model, missing-texture or blockstate errors mentioning
`nextech`. In-game: get the block with `/give @s nextech:diagnostic_device`, place it, right-click
it. Chat shows the server snapshot and "client mirror: in sync".

### 5.1 Client GameTest (automated, opens a window)

`./gradlew --offline :nextech-mod:runClientGameTest` starts a real client (about one minute, needs
a display), creates a flat singleplayer world, builds a network with commands (terminals, router,
switch, access point, a cable inside glass), pings and sends a redstone signal, then saves, closes
and reopens the world and checks that cables, links, addresses, wireless and settings came back. It then
places three laptops, opens one with a real right-click and uses its screen with real mouse and
keyboard input (ping, send a message), and checks the message arrived.
`HardwareVisualClientTest` then shows the hardware models (§2, M12.1). `NEXTECH_CLIENT_ONLY=hardware` skips the
main scene and runs only that one (about 40 s), for model work; `mounting`, `banks`, `screens` (what laptops and
terminals show in the world, `DeviceScreenClientTest`), `moving` (lids, levers and the arm, filmed in stills,
`MovingPartsClientTest`), `power` (generator and solar panels), `big` (twin and quad generators, their starting game, slanted panels), `cable` (hidden cables), `carry` (carrying a laptop), `hold` (how it looks in the hand) and `main` select the others.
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

Since the laptop (2026-12-10) the run has a laptop phase before the restart: two laptops facing
south on either side of a generator, each cabled to its own face of a separate router. B switches
L2 on with a real right-click; A opens L1 the same way, clicks Messages, types and clicks Send; B
opens L2. After the restart B opens L2 again. Result: **47/47 checks** (both clients exit 0; no
server log line with ERROR or an exception mentioning NexTech). The 12 new ones (B's results are
also echoed in A's log):

- PASS A: both laptops get addresses from the router
- PASS B: using L2 switches it on and opens its screen in B's client
- PASS B: B's client shows L2's lid open
- PASS A: A's client shows L2 switched on (lid open) after B starts it
- PASS A: using L1 switches it on and opens its screen
- PASS A: L1 lists L2 as reachable (through the router)
- PASS A: L1's screen shows the delivery receipt from L2
- PASS B: L2's screen in B's client shows the message A typed on L1 (lab report ready), before and after the restart

Two pitfalls found while adding it: the unfocused window shows the pause menu, which takes clicks
(since the apps phase both clients start with `pauseOnLostFocus = false`; before that, screens were
closed first and Esc was never pressed), and a player standing where the other one aims takes
the use (B stands at -2.5, -3.5, not at A's ping spot).

Earlier result on 2026-12-10, 35/35 checks (both clients exit 0; no server log line with ERROR or an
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

Energy (M3). The items are in the creative tab "NexTech":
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
| 2026-12-10 | Laptop increment: `./gradlew --offline clean build :nextech-core:javadoc` | **PASS**: api 53, core 556, mod 43 tests (+3 `LaptopStateTest`) |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runGameTest` (laptop increment; 9 further runs while fixing batch crosstalk) | **PASS**: 46/46 required tests (+2 laptop GameTests) |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runClientGameTest` (laptop scene, real clicks and typing) | **PASS**; screenshots `docs/screenshots/nextech-laptop*.png` |
| 2026-12-10 | `scripts/server-integration-test.sh` (laptop increment) | **PASS**: 80 passed, 0 failed |
| 2026-12-10 | `NEXTECH_GRADLE_FLAGS=--offline scripts/multiplayer-test.sh` (laptop phase, restart) | **PASS**: 47/47 checks (§6.0) |
| 2026-12-10 | Powered networking: `./gradlew --offline clean build :nextech-core:javadoc` | **PASS**: api 53, core 556, mod 47 tests (+4 `GeneratorStateTest`) |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runGameTest` (powered networking, 3 consecutive runs plus 5 during development) | **PASS**: 49/49 required tests each (+3 power GameTests) |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runClientGameTest` (power cut scene) | **PASS**; screenshots `docs/screenshots/nextech-network-unpowered.png`, `nextech-laptop-no-power.png` |
| 2026-12-10 | `scripts/server-integration-test.sh` (fuelled generators) | **PASS**: 80 passed, 0 failed |
| 2026-12-10 | `NEXTECH_GRADLE_FLAGS=--offline scripts/multiplayer-test.sh` (fuelled infrastructure, router power cut, restart) | **PASS**: 52/52 checks |
| 2026-12-10 | Solar and powered terminals: `./gradlew --offline clean build :nextech-core:javadoc` | **PASS**: api 53, core 556, mod 47 tests |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runGameTest` (3 consecutive runs, plus 10 during development) | **PASS**: 55/55 required tests each (+6: 5 solar, 1 terminal power) |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runClientGameTest` (solar scene) | **PASS**; screenshot `docs/screenshots/nextech-solar-noon.png` |
| 2026-12-10 | `scripts/server-integration-test.sh` | **PASS**: 80 passed, 0 failed |
| 2026-12-10 | `NEXTECH_GRADLE_FLAGS=--offline scripts/multiplayer-test.sh` (all terminals powered) | **PASS**: 52/52 checks |
| 2026-12-10 | Laptop apps: `./gradlew --offline clean build :nextech-core:javadoc` | **PASS**: api 53, core 556, mod 50 tests (+3 `AppViewTest`) |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runGameTest` (3 consecutive runs) | **PASS**: 57/57 required tests each (+2 app GameTests) |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runClientGameTest` (apps through real clicks) | **PASS**; screenshots `nextech-app-power.png`, `nextech-app-config.png` |
| 2026-12-10 | `scripts/server-integration-test.sh` | **PASS**: 80 passed, 0 failed |
| 2026-12-10 | `NEXTECH_GRADLE_FLAGS=--offline scripts/multiplayer-test.sh` (apps phase) | first run 61/69: the existing laptop phase failed because A's unfocused window showed the pause menu; with `pauseOnLostFocus = false` in both clients: **PASS 69/69** |
| 2026-12-10 | Device Manager: `./gradlew --offline build`, `:nextech-mod:runGameTest` (8 consecutive runs), `:nextech-mod:runClientGameTest` | **PASS**: 59/59 GameTests each run; client Device Manager scene |
| 2026-12-10 | `NEXTECH_GRADLE_FLAGS=--offline scripts/multiplayer-test.sh` (Device Manager phase) and `scripts/server-integration-test.sh` | **PASS**: 84/84 checks; 80/80 |
| 2026-12-10 | Redstone Automation: `./gradlew --offline clean build :nextech-core:javadoc` | **PASS**: api 53, core 556, mod 53 tests (+3 `AutomationSavedDataTest`) |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runGameTest` (5 consecutive runs after the last change, 10 before it) | **PASS**: 63/63 required tests each (+4 automation GameTests) |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runClientGameTest` (automation created and deleted through the UI) | **PASS**; screenshots `nextech-app-automation-edit.png`, `nextech-app-automation.png` |
| 2026-12-10 | `scripts/server-integration-test.sh` | **PASS**: 80 passed, 0 failed (run before the tab label, edit-page layout and test-environment changes, which it does not exercise) |
| 2026-12-10 | `NEXTECH_GRADLE_FLAGS=--offline scripts/multiplayer-test.sh` (automation phase, restart) | runs 1 and 2 failed (92/104, 94/104: the "Auto" label clash, then the hidden terminal list); after the fixes **PASS 104/104** |
| 2026-12-10 | Event triggers: `./gradlew --offline clean build :nextech-core:javadoc` | **PASS**: api 53, core 556, mod 55 tests (+2 `AutomationSavedDataTest`) |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runGameTest` (4 consecutive runs on the final code) | **PASS**: 66/66 required tests each (+3 event GameTests) |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runClientGameTest` (signal automation through the UI) | **PASS**; screenshots `nextech-app-automation-signal.png`, `nextech-app-automation-list.png` |
| 2026-12-10 | `scripts/server-integration-test.sh` | **PASS**: 80 passed, 0 failed |
| 2026-12-10 | `NEXTECH_GRADLE_FLAGS=--offline scripts/multiplayer-test.sh` (signal automation across the restart) | **PASS**: 115/115 checks, first run |
| 2026-12-10 | Direct energy actions: `./gradlew --offline clean build :nextech-core:javadoc` | **PASS**: api 53, core 556, mod 57 tests (+2 unit) |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runGameTest` | **PASS**: 70/70 required tests (+4 direct-action GameTests); one run failed on the event-queue isolation issue above; after the fix 10 consecutive runs passed |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runClientGameTest` (switch automation through the UI) | **PASS**; screenshots `nextech-app-automation-switch.png`, `nextech-app-automation-actions.png` |
| 2026-12-10 | `scripts/server-integration-test.sh` | **PASS**: 80 passed, 0 failed |
| 2026-12-10 | `NEXTECH_GRADLE_FLAGS=--offline scripts/multiplayer-test.sh` | **PASS**: 115/115 checks |
| 2026-12-10 | Energy app: `./gradlew --offline clean build :nextech-core:javadoc` | **PASS**: api 53, core 556, mod 57 tests |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runGameTest` (4 runs on the final code) | **PASS**: 72/72 required tests each (+2 Energy app GameTests) |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runClientGameTest` (Energy app through real clicks) | **PASS**; screenshots `nextech-app-energy.png`, `nextech-app-energy-device.png` |
| 2026-12-10 | `scripts/server-integration-test.sh` | **PASS**: 80 passed, 0 failed |
| 2026-12-10 | `NEXTECH_GRADLE_FLAGS=--offline scripts/multiplayer-test.sh` (energy phase) | first run 120/121: the test's "automations deleted" check had been placed after the new Energy steps (a test edit error); moved back: **PASS 121/121** |
| 2026-12-10 | Battery modes: `./gradlew --offline clean build :nextech-core:javadoc` | **PASS**: api 53, core 556, mod 58 tests |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runGameTest` (3 runs) | **PASS**: 74/74 required tests each (+2 battery-mode GameTests) |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runClientGameTest` (sneak-use battery by real input) | **PASS** (13 min: the machine was heavily loaded, the server logged "Can't keep up"); screenshot `nextech-battery-mode.png` |
| 2026-12-10 | `scripts/server-integration-test.sh` | **PASS**: 80 passed, 0 failed |
| 2026-12-10 | `NEXTECH_GRADLE_FLAGS=--offline scripts/multiplayer-test.sh` | **PASS**: 121 passed, 0 failed |
| 2026-12-10 | Battery mode actions: `./gradlew --offline clean build :nextech-core:javadoc` | **PASS**: api 53, core 556, mod 59 tests |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runGameTest` (4 runs) | **PASS**: 79/79 required tests each (+5 battery-action GameTests); a mutation (always set normal) made 3 fail, then reverted |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runClientGameTest` (battery automation by real clicks) | **PASS** (2 runs); screenshots `nextech-app-automation-battery.png`, `nextech-app-energy-battery-off.png`; the first screenshot showed the battery's "(now …)" cut off by the "To" line's buttons: moved to the "Set to" line |
| 2026-12-10 | `scripts/server-integration-test.sh` | **PASS**: 80 passed, 0 failed |
| 2026-12-10 | `NEXTECH_GRADLE_FLAGS=--offline scripts/multiplayer-test.sh` (battery phase, across the real restart) | first run: 145 checks passed, 7 "failed": the extra lines of one passing check whose message included a page's multi-line text (the harness counts each line); the page text was removed from that message: **PASS 145/145** |
| 2026-12-10 | Comparator readouts: `./gradlew --offline clean build :nextech-core:javadoc` | **PASS**: api 53, core 556, mod 60 tests |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runGameTest` (3 runs after the clean build) | **PASS**: 81/81 required tests each (+2 comparator GameTests); first run failed 2 (comparators popped off without a block under them: a test layout error, fixed in the test); a mutation (no change notification) failed 1, reverted |
| 2026-12-10 | `./gradlew --offline :nextech-mod:runClientGameTest` | **PASS** |
| 2026-12-10 | `scripts/server-integration-test.sh` | **PASS**: 80 passed, 0 failed |
| 2026-12-10 | `NEXTECH_GRADLE_FLAGS=--offline scripts/multiplayer-test.sh` | **PASS**: 145 passed, 0 failed |
| 2026-12-11 | Connectivity diagnostics: `./gradlew --offline clean build :nextech-core:javadoc` | **PASS**: api 53, core 556, mod 60 tests |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runGameTest` (4 runs) | **PASS**: 83/83 required tests each (+2 diagnostics GameTests); the first run failed 1: the test compared the problems' absolute coordinates with relative ones (a test error, fixed in the test); a mutation (no dormant-neighbour rule) failed the unloaded test, reverted |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runClientGameTest` (2 runs) | **PASS**; screenshots `nextech-app-energy-device.png` (with its connection), `nextech-app-energy-grid.png` |
| 2026-12-11 | `scripts/server-integration-test.sh` | **PASS**: 80 passed, 0 failed |
| 2026-12-11 | `NEXTECH_GRADLE_FLAGS=--offline scripts/multiplayer-test.sh` (grid page, forged grid id) | **PASS**: 147 passed, 0 failed |
| 2026-12-11 | Redstone control: `./gradlew --offline clean build :nextech-core:javadoc` | **PASS**: api 53, core 556, mod 60 tests |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runGameTest` (3 runs on the final code) | **PASS**: 87/87 required tests each (+4 redstone GameTests); mutation (input never read): 4 fail, reverted |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runClientGameTest` | first run with redstone acting by default: **FAIL** in the existing network scene (a terminal's output disabled the generator under it): redstone made opt-in; three runs failed in the new scene's block placement (test aim); final code **PASS**; screenshot `nextech-redstone-switch.png` |
| 2026-12-11 | `scripts/server-integration-test.sh` | **PASS**: 80 passed, 0 failed |
| 2026-12-11 | `NEXTECH_GRADLE_FLAGS=--offline scripts/multiplayer-test.sh` | **PASS**: 147 passed, 0 failed |
| 2026-12-11 | Redstone mode actions: `./gradlew --offline clean build` | **PASS**: api 53, core 556, mod 61 tests; 92/92 GameTests in the build |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runGameTest` (2 runs besides the build's) | **PASS**: 92/92 required tests each (+5 redstone-action GameTests; the first run was before the layout fix); mutation (setter never called): 3 fail, reverted |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runClientGameTest` (2 runs) | **PASS**; the first run's screenshots showed lines cut off (layout fixed, second run); screenshots `nextech-app-automation-redstone-edit.png`, `nextech-app-automation-redstone.png` |
| 2026-12-11 | `scripts/server-integration-test.sh` | **PASS**: 80 passed, 0 failed |
| 2026-12-11 | `scripts/multiplayer-test.sh` | **PASS**: 152 passed, 0 failed |
| 2026-12-11 | Laptop alerts: `./gradlew --offline clean build` | **PASS**: api 53, core 556, mod 62 tests; 97/97 GameTests in the build |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runGameTest` (2 runs besides the build's) | **PASS**: 97/97 required tests each (+5 alert GameTests); mutation (no one-copy rule): 2 fail, reverted |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runClientGameTest` (2 runs) | **PASS**; the first run's screenshot showed the help line cut off (shortened); screenshots `nextech-app-automation-message-edit.png`, `nextech-laptop-alert.png`, `nextech-laptop-alert-chat.png` |
| 2026-12-11 | `scripts/server-integration-test.sh` | **PASS**: 80 passed, 0 failed |
| 2026-12-11 | `scripts/multiplayer-test.sh` | **PASS**: 154 passed, 0 failed |
| 2026-12-11 | Switch and breaker triggers: `./gradlew --offline :nextech-mod:runGameTest` | first runs **PASS** 103/103 (+6); mutations: 2 caught (one only after a test fix, see above); then 3 runs **FAIL** 1 (`network_config_…`, "subnet in use", the reused world's accumulated subnets); fresh GameTest world: 1 **FAIL** in the new reload test (two chunks), fixed in the test |
| 2026-12-11 | `./gradlew --offline clean build` | **PASS**: api 53, core 556, mod 63 tests; 103/103 GameTests in the build |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runGameTest` (once more) | **PASS**: 103/103 |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runClientGameTest` | **PASS**; screenshots `nextech-app-automation-switch-trigger.png`, `nextech-app-automation-switch-list.png`, `nextech-switch-trigger-alert.png` |
| 2026-12-11 | `scripts/server-integration-test.sh` | **PASS**: 80 passed, 0 failed |
| 2026-12-11 | `scripts/multiplayer-test.sh` | **PASS**: 158 passed, 0 failed |
| 2026-12-11 | Remote breaker control: `./gradlew --offline :nextech-mod:runGameTest` | **PASS** 108/108 (+5); mutation (no own-change mark): 1 fails, restored; after the -1 fix **PASS** 108/108; one later run **FAIL** 1 (the test's "-1" check matched a coordinate), fixed in the test; then 2 runs **PASS** 108/108 |
| 2026-12-11 | `./gradlew --offline clean build` (after the last change) | **PASS**: api 53, core 556, mod 64 tests; 108/108 GameTests in the build |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runClientGameTest` (2 runs) | **PASS**; the first run's screenshot showed "-1 FE/t" (fixed); screenshots `nextech-app-devices-breaker-tripped.png`, `nextech-app-devices-breaker-reset.png` |
| 2026-12-11 | `scripts/server-integration-test.sh` | **PASS**: 80 passed, 0 failed |
| 2026-12-11 | `scripts/multiplayer-test.sh` | **PASS**: 159 passed, 0 failed |
| 2026-12-11 | Breaker protection: `./gradlew --offline :nextech-mod:runGameTest` | first run 1 **FAIL** (the existing breaker page test, old page text; updated); then **PASS** 113/113 (+5); mutations: 4 fail, restored; after the Settings view **PASS** 113/113 |
| 2026-12-11 | `./gradlew --offline clean build` | **PASS**: api 53, core 557, mod 66 tests; 113/113 GameTests in the build |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runGameTest` (once more) | **PASS**: 113/113 |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runClientGameTest` | first run **FAIL** ("no visible button Reset": the form hid the page); after the Settings view **PASS**; screenshots `nextech-app-devices-breaker-settings.png`, `nextech-app-devices-breaker-protection.png` |
| 2026-12-11 | `scripts/server-integration-test.sh` | **PASS**: 80 passed, 0 failed |
| 2026-12-11 | `scripts/multiplayer-test.sh` | **PASS**: 160 passed, 0 failed |
| 2026-12-11 | Presence Sensor: `./gradlew --offline :nextech-mod:runGameTest` | first run **FAIL** 3 (the `powered()` overflow; two test errors: the lamp's delay, the mock player's spectator flag), fixed; then **PASS** 119/119 (+6); mutations: 3 fail, restored |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runClientGameTest` (final code) | **PASS**; screenshots `nextech-presence-sensor.png`, `nextech-app-devices-presence-sensor.png`, `nextech-app-automation-presence.png` (the first run showed the page's radius note cut off; shortened) |
| 2026-12-11 | `./gradlew --offline clean build` (final code) | **PASS**: api 53, core 557, mod 68 tests; 119/119 GameTests in the build |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runGameTest` (final code, once more) | **PASS**: 119/119 |
| 2026-12-11 | `scripts/server-integration-test.sh` (final code) | **PASS**: 80 passed, 0 failed |
| 2026-12-11 | `scripts/multiplayer-test.sh` (final code) | **PASS**: 163 passed, 0 failed |
| 2026-12-11 | Timed actions: `./gradlew --offline :nextech-mod:runGameTest` (development) | several **FAIL** runs while the tests were fixed (see the section: shared world limit, crash leftovers in the reused world, batch sharing, test layout); a fresh GameTest world (old ones moved aside); then **PASS** 128/128 (+9); mutations: delays ignored 8 fail, no cancel on edit 1 fails, restored |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runClientGameTest` (final code) | **PASS**; screenshots `nextech-app-automation-delay-edit.png`, `nextech-app-automation-delay-list.png` |
| 2026-12-11 | `./gradlew --offline clean build` (final code) | **PASS**: api 53, core 557, mod 70 tests; 128/128 GameTests in the build |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runGameTest` (final code, once more) | **PASS**: 128/128 |
| 2026-12-11 | `scripts/server-integration-test.sh` (final code) | **PASS**: 80 passed, 0 failed |
| 2026-12-11 | `scripts/multiplayer-test.sh` (final code) | **PASS**: 165 passed, 0 failed |
| 2026-12-11 | Conditional actions: `./gradlew --offline :nextech-mod:runGameTest` (development) | **PASS** 134/134 (+6); mutation "unloaded is true": 2 failed (the unloaded test, and the presence test's world-wide chunk count, racy with concurrent batches: made specific, see above); mutation "no evaluation": 5 fail; restored |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runClientGameTest` (final code) | **PASS**; screenshots `nextech-app-automation-condition.png`, `nextech-app-automation-condition-list.png` |
| 2026-12-11 | `./gradlew --offline clean build` (final code) | **PASS**: api 53, core 557, mod 73 tests; 134/134 GameTests in the build |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runGameTest` (final code, once more) | **PASS**: 134/134 |
| 2026-12-11 | `scripts/server-integration-test.sh` (final code) | **PASS**: 80 passed, 0 failed |
| 2026-12-11 | `scripts/multiplayer-test.sh` (final code) | **PASS**: 168 passed, 0 failed |
| 2026-12-11 | More condition sources: `./gradlew --offline :nextech-mod:runGameTest` (development) | one run **FAIL** 1 (the unloaded test's distant target unloaded by a concurrent test; fixed with `hostUnloaded`, see above); then **PASS** 140/140 (+6); mutations: breaker always closed, percentage off by one: 4 fail, restored |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runClientGameTest` (final code) | **PASS**; screenshots `nextech-app-automation-condition-fuel.png`, `nextech-app-automation-condition-fuel-list.png` |
| 2026-12-11 | `./gradlew --offline clean build` (final code) | **PASS**: api 53, core 557, mod 75 tests; 140/140 GameTests in the build |
| 2026-12-11 | `./gradlew --offline :nextech-mod:runGameTest` (final code, once more) | **PASS**: 140/140 |
| 2026-12-11 | `scripts/server-integration-test.sh` (final code) | **PASS**: 80 passed, 0 failed |
| 2026-12-11 | `scripts/multiplayer-test.sh` (final code) | **PASS**: 171 passed, 0 failed |
| 2026-12-12 | Second condition (AND): `./gradlew --offline :nextech-mod:runGameTest` (development) | **PASS** 144/144 (+4); mutation "only the first slot read": 2 failed, restored |
| 2026-12-12 | `./gradlew --offline :nextech-mod:runClientGameTest` (development) | one run **FAIL** (`fuelCondition`: no visible "Done" once the view had two slot lines; fixed, see above), then **PASS** |
| 2026-12-12 | `./gradlew --offline clean build` (final code) | **PASS**: api 53, core 557, mod 77 tests; 144/144 GameTests in the build |
| 2026-12-12 | `./gradlew --offline :nextech-mod:runGameTest` (final code, once more) | **PASS**: 144/144 |
| 2026-12-12 | `./gradlew --offline :nextech-mod:runClientGameTest` (final code) | **PASS**; screenshots `nextech-app-automation-condition-and.png`, `nextech-app-automation-condition-and-list.png` (and `-condition.png`, `-condition-fuel.png` retaken) |
| 2026-12-12 | `scripts/server-integration-test.sh` (final code) | **PASS**: 80 passed, 0 failed |
| 2026-12-12 | `scripts/multiplayer-test.sh` (final code) | **PASS**: 176 passed, 0 failed |

| 2026-12-12 | `./gradlew :nextech-mod:test --tests '*WindowManagerTest'` (M8.1) | **PASS**: 15/15 |
| 2026-12-12 | `./gradlew :nextech-mod:runClientGameTest` (M8.1) | first run **FAIL** (a wrong assertion in the new scene: a non-owner has no Rename), second **FAIL** (Ctrl+Tab: the test input sends no modifier bits; fixed in the screen), third **PASS**: every scene, 57 screenshots, copied to `docs/screenshots` |
| 2026-12-12 | `./gradlew :nextech-mod:runGameTest` (M8.1) | **PASS**: all 146 required tests (2 new `LaptopDesktopGameTests`) |
| 2026-12-12 | `./gradlew build` (M8.1) | **PASS**: 702 unit tests (api 53, core 557, mod 92), 0 failures |
| 2026-12-12 | `scripts/multiplayer-test.sh` (M8.1) | **PASS**: 183/183 (applications opened through the launcher on a dedicated server), client exits 0/0, no NexTech errors in the server log |
| 2026-12-12 | `scripts/server-integration-test.sh` (M8.1) | **PASS**: 80/80 (dedicated server loads the mod with the desktop; no client classes in the main source set) |
| 2026-12-12 | `./gradlew :nextech-mod:test` notification tests (M8.2) | **PASS**: `NotificationLogTest` 9/9, `ToastQueueTest` 4/4, `WindowManagerTest` 15/15 |
| 2026-12-12 | `./gradlew :nextech-mod:runGameTest` (M8.2) | **PASS**: all 148 required tests (2 new `LaptopNotificationGameTests`) |
| 2026-12-12 | `./gradlew :nextech-mod:runClientGameTest` (M8.2) | **PASS** on the first run: every scene including `notifications`, 61 screenshots, copied to `docs/screenshots` |
| 2026-12-12 | `./gradlew build` (M8.2) | **PASS**: 715 unit tests (api 53, core 557, mod 105), 0 failures |
| 2026-12-12 | `scripts/multiplayer-test.sh` (M8.2) | **PASS**: 183/183 (messaging, receipts and authorization unchanged), client exits 0/0, no NexTech errors in the server log |
| 2026-12-12 | `scripts/server-integration-test.sh` (M8.2) | **PASS**: 80/80 |
| 2026-12-12 | `./gradlew :nextech-mod:test` preference tests (M8.3) | **PASS**: `LaptopPrefsTest` 6/6, `LaptopPrefsSavedDataTest` 4/4 |
| 2026-12-12 | `./gradlew :nextech-mod:runClientGameTest` (M8.3) | first run **FAIL** in the existing `breakerPage` scene (the test's label click took the new "Settings" taskbar icon; see the M8.3 section), second **PASS**: every scene including `settings`, 67 screenshots |
| 2026-12-12 | `./gradlew :nextech-mod:runGameTest` (M8.3) | first runs **FAIL** in the new settings test (two actions in one tick, rate limited: test fixed), then **PASS** 149; a later run **FAIL** in `an_unloaded_sensor_does_nothing_and_reload_is_a_baseline` (leftover mock players of the laptop tests near its sensor); after sending them away, **PASS** twice in a row: all 149 required tests |
| 2026-12-12 | `./gradlew build` (M8.3) | **PASS**: 725 unit tests (api 53, core 557, mod 115), 0 failures |
| 2026-12-12 | `scripts/multiplayer-test.sh` (M8.3) | **PASS**: 189/189 (new: A's Do not disturb on, B's still off), client exits 0/0, no NexTech errors in the server log |
| 2026-12-12 | `scripts/server-integration-test.sh` (M8.3) | **PASS**: 80/80 |
| 2026-12-12 | `./gradlew :nextech-core:test --tests '*ConversationStoreTest'` (M9.1) | first run **FAIL** (2 wrong expectations in the new test: totals under both bounds); fixed, **PASS** 15/15 |
| 2026-12-12 | `./gradlew :nextech-mod:test --tests '*LaptopStateTest'` (M9.1) | first run **FAIL** 1/7: a real defect (an impossible stored message reset the laptop state; fixed); **PASS** 7/7 |
| 2026-12-12 | `./gradlew :nextech-mod:runGameTest` (M9.1) | first run **FAIL** (a wrong count in the new test), then **PASS** on the final code: all 151 required tests |
| 2026-12-12 | `./gradlew :nextech-mod:runClientGameTest` (M9.1) | one run **FAIL** in the unchanged `delayedAutomation` scene (client-gametest network synchronizer error, framework side); rerun on the same code **PASS**: every scene, 70 screenshots |
| 2026-12-12 | `./gradlew build` (M9.1) | **PASS**: 744 unit tests (api 53, core 572, mod 119), 0 failures |
| 2026-12-12 | `scripts/multiplayer-test.sh` (M9.1) | **PASS**: 196/196 (A's message delivered; B's conversation keyed by L1's device id, again after the real server restart), client exits 0/0, no NexTech errors in the server log |
| 2026-12-12 | `scripts/server-integration-test.sh` (M9.1) | **PASS**: 80/80 |
| 2026-12-12 | `./gradlew :nextech-core:test --tests '*ContactBookTest'` (M9.2) | **PASS**: 8/8 |
| 2026-12-12 | `./gradlew :nextech-mod:test --tests '*LaptopStateTest'` (M9.2) | **PASS**: 11/11 |
| 2026-12-12 | `./gradlew :nextech-mod:runGameTest` (M9.2) | **PASS** on the final code: all 152 required tests (the new contact test passed on its first run) |
| 2026-12-12 | `./gradlew :nextech-mod:runClientGameTest` (M9.2) | first run **PASS** (then a 8-pixel column fix in People), next run **FAIL** 28 s in, during world setup before any laptop scene, with the framework's "Network synchronizer in invalid state" (its in-flight packet counter went negative; see M9.1); rerun on the final code **PASS**: every scene including `contacts`, 74 screenshots |
| 2026-12-12 | `./gradlew build` (M9.2) | **PASS**: 756 unit tests (api 53, core 580, mod 123), 0 failures |
| 2026-12-12 | `scripts/multiplayer-test.sh` (M9.2) | **PASS**: 204/204 (contact saved under L2's device id; nothing leaks to L2; a forged contact refused; no player names; the contact survives the real server restart), client exits 0/0, no NexTech errors in the server log |
| 2026-12-12 | `scripts/server-integration-test.sh` (M9.2) | **PASS**: 80/80 |
| 2026-12-12 | `./gradlew :nextech-core:test` messaging (M9.3) | first run **FAIL** 1 (the old load test expected the interrupted send's conversation to be evicted; it is now protected, test updated); **PASS**: `ConversationStoreTest` 15, `OfflineQueueTest` 15, `ContactBookTest` 8 |
| 2026-12-12 | `./gradlew :nextech-mod:test --tests '*LaptopStateTest'` (M9.3) | **PASS**: 15/15 |
| 2026-12-12 | `./gradlew :nextech-mod:runGameTest` (M9.3) | **PASS** on the first run and on the final code: all 154 required tests |
| 2026-12-12 | `./gradlew :nextech-mod:runClientGameTest` (M9.3) | first run **FAIL** (laptop 2's battery was flat; scene fixed), then **PASS**, then a glyph fix and **PASS** on the final code: every scene including `offline`, 78 screenshots |
| 2026-12-12 | `./gradlew build` (M9.3) | **PASS**: 775 unit tests (api 53, core 595, mod 127), 0 failures |
| 2026-12-12 | `scripts/multiplayer-test.sh` (M9.3) | first run **FAIL** 2/231 (an M9.1 check's expectation, see above); after the test fix **PASS**: 231/231, client exits 0/0, no NexTech errors in the server log |
| 2026-12-12 | `scripts/server-integration-test.sh` (M9.3) | **PASS**: 80/80 |
| 2026-12-12 | `./gradlew :nextech-core:test` messaging (M9.4) | first runs **FAIL** (test arithmetic for the queue bounds; a hijack test exposed that a member could claim an unseen group: ids bound to the owner); **PASS**: `GroupConversationTest` 15, `OfflineQueueTest` 15, `ConversationStoreTest` 15, `ContactBookTest` 8 |
| 2026-12-12 | `./gradlew :nextech-mod:test --tests '*LaptopStateTest'` (M9.4) | **PASS**: 19/19 |
| 2026-12-12 | `./gradlew :nextech-mod:runGameTest` (M9.4) | **PASS** on the first run and on the final code: all 156 required tests |
| 2026-12-12 | `./gradlew :nextech-mod:runClientGameTest` (M9.4) | first run **FAIL** (the Group page lost its group on refresh: UI fixed); one run **FAIL** at start-up ("Network synchronizer in invalid state", the known framework fault, rerun); one **FAIL** in the rename step (test text box cursor, test fixed); then **PASS**, and **PASS** on the final code |
| 2026-12-12 | `./gradlew build` (M9.4) | **PASS**: 794 unit tests (api 53, core 610, mod 131), 0 failures |
| 2026-12-12 | `scripts/multiplayer-test.sh` (M9.4) | **PASS**: 268/268, client exits 0/0, no server errors mentioning nextech |
| 2026-12-12 | `scripts/server-integration-test.sh` (M9.4) | **PASS**: 80/80 |
| 2026-12-12 | `./gradlew :nextech-core:test --tests 'dev.nextech.core.storage.*'` (M10) | first run **FAIL** 1 (a test expected a typed control character to refuse an edit; it is removed and the edit saved: test fixed); **PASS**: `FileStoreTest` 10, `TransferLogTest` 11, `TransferWireTest` 5 |
| 2026-12-12 | `./gradlew :nextech-mod:test --tests '*LaptopStateTest'` (M10) | first run **FAIL** 1 (test arithmetic: 600-byte files hit the 24-file limit before the capacity); **PASS**: 23/23 |
| 2026-12-12 | `./gradlew :nextech-mod:runGameTest` (M10) | **PASS** on the first run and on the final code: all 158 required tests |
| 2026-12-12 | `./gradlew :nextech-mod:runClientGameTest` (M10) | **PASS** on the first run (layout fixes after reviewing the screenshots), **PASS** on the final code; 92 screenshots, 9 new |
| 2026-12-12 | `./gradlew build` (M10) | **PASS**: 824 unit tests (api 53, core 636, mod 135), 0 failures |
| 2026-12-12 | `scripts/multiplayer-test.sh` (M10) | **PASS**: 294/294, client exits 0/0, no server errors mentioning nextech |
| 2026-12-12 | `scripts/server-integration-test.sh` (M10) | **PASS**: 80/80 |
| 2026-12-12 | `./gradlew :nextech-core:test --tests 'dev.nextech.core.service.*'` (M11.1) | first run **FAIL** 1 (a test meant to use an upper-case UUID used one without letters: test fixed); **PASS**: `ServiceWireTest` 8, `ServiceAccessTest` 6, `RequestLimiterTest` 4 |
| 2026-12-12 | `./gradlew :nextech-mod:test --tests 'dev.nextech.mod.content.network.*'` (M11.1) | first run **FAIL** 1 (test expectation: only the formatting sign is removed, its letter stays, as for keys); **PASS**: 27/27 including `ServerStateTest` 4 |
| 2026-12-12 | `./gradlew :nextech-mod:runGameTest` (M11.1) | first run **FAIL** 5/162: four `NetworkGameTests` counted the test endpoint's handlers (a service-reply handler had been added to every test endpoint: made opt-in) and the copy test laid cables before the copy existed (test fixed); then **PASS** 162/162, and **PASS** 162/162 on the final code |
| 2026-12-12 | `./gradlew --offline :nextech-mod:runClientGameTest` (M11.1) | first run **FAIL** in the new `serverPage` scene (the name form hid the access lists: Rename moved to its own view, requests listed first); then **PASS**, every scene; 95 screenshots, 3 new |
| 2026-12-12 | `./gradlew build` (M11.1) | **PASS**: 846 unit tests (api 53, core 654, mod 139), 0 failures |
| 2026-12-12 | `scripts/server-integration-test.sh` (M11.1) | first run **FAIL** 1/92 (the new removal check assumed `/setblock` deletes the record; it orphans it, as for every device: check fixed); then **PASS** 92/92 |
| 2026-12-12 | `scripts/multiplayer-test.sh` (M11.1) | **PASS**: 294/294, client exits 0/0, no server errors mentioning nextech |
| 2026-12-12 | `./gradlew :nextech-core:test --tests 'dev.nextech.core.service.*'` (M11.2) | **PASS**: `ServiceWireTest` 9, `SavedServerTest` 2, `ServiceAccessTest` 6, `RequestLimiterTest` 4 |
| 2026-12-12 | `./gradlew :nextech-mod:test` (M11.2 tests) | first run **FAIL** 2 (test expectations: a laptop with sends in flight loads them interrupted, so the comparison is with a reloaded state); **PASS**: `LaptopStateTest` 26, `StatusReportFileTest` 4, `ServerStateTest` 4 |
| 2026-12-12 | `./gradlew :nextech-mod:runGameTest` (M11.2) | first run **FAIL** 1/166: a successful info reply left its body as the outcome's reason, shown as a stray line (fixed), and the test asked for access within 10 ticks of the page's own request (test fixed); then **PASS** 166/166, and **PASS** 166/166 on the final code |
| 2026-12-12 | `./gradlew --offline :nextech-mod:runClientGameTest` (M11.2) | first run **FAIL** in `settings`: the seventh app's taskbar icon left no room for the hostname (taskbar right reserve 150 → 175, the last icons give way); then **FAIL** in `servicesApp` twice (the scene used a laptop that is not on that network; then it laid the server's cable before the server was bound: scene fixed); then **PASS**, every scene, 102 screenshots, 7 new; after two text fixes (a cut line, "1 devices") see the final run below |
| 2026-12-12 | `./gradlew --offline :nextech-mod:runClientGameTest` (M11.2, final code) | **PASS**: every scene, 102 screenshots; the shortened hint and "1 device" checked on the screenshots |
| 2026-12-12 | `scripts/multiplayer-test.sh` (M11.2) | first run **FAIL** 10/317: the new phase managed A's server from L1, which has no owner (placed by command), so its Devices app does not list it; A now places its own laptop by hand; and B's forged Devices action was sent before the app was open (test fixed); then **PASS** 318/318, client exits 0/0, no server errors mentioning nextech |
| 2026-12-12 | `./gradlew build` (M11.2) | **PASS**: 856 unit tests (api 53, core 657, mod 146), 0 failures |
| 2026-12-12 | `scripts/server-integration-test.sh` (M11.2) | **PASS**: 92/92 |
| 2026-12-12 | `./gradlew :nextech-core:test --tests 'dev.nextech.core.service.*'` (M11.3) | **PASS**: `ControlTest` 7 and the earlier service tests |
| 2026-12-12 | `./gradlew :nextech-mod:test` (M11.3) | **PASS**: `ServerStateTest` 7 (3 new) and all others |
| 2026-12-12 | `./gradlew :nextech-mod:runGameTest` (M11.3) | first runs **FAIL** 1/168: the test clicked a control within 10 ticks of the view's own list request (test fixed); then the check missed that buttons sit on their own line, which showed that the "Done" line vanished once the list refreshed (fixed: the last control outcome is kept per server); then **PASS** 168/168, and **PASS** 168/168 on the final code |
| 2026-12-12 | `./gradlew --offline :nextech-mod:runClientGameTest` (M11.3) | first runs **FAIL**: the scene expected the old status view (navigation fixed), a compile error in the multiplayer test (fixed), then the player rule correctly greyed the controls for a non-operator at a laptop without owner (the scene makes the player an operator for its duration); one run **FAIL** "Network synchronizer in invalid state" (the known framework fault, rerun); screenshots showed a stale "Sent: waiting" feedback and a pending screenshot taken after the refresh (both fixed); then **PASS**, and **PASS** on the final code: 108 screenshots, 6 new |
| 2026-12-12 | `./gradlew build` (M11.3) | **PASS**: 866 unit tests (api 53, core 664, mod 149), 0 failures |
| 2026-12-12 | `scripts/multiplayer-test.sh` (M11.3) | **PASS**: 331/331, client exits 0/0, no server errors mentioning nextech |
| 2026-12-12 | `scripts/server-integration-test.sh` (M11.3) | **PASS**: 92/92 |
| 2026-12-13 | `./gradlew :nextech-mod:runGameTest` (M11.4) | first run **FAIL** 1/170: a GameTest mock player cannot be made an operator (the step was dropped; the operator path is shown with a real player in the client test); then **PASS** 170/170, and **PASS** 170/170 on the final code |
| 2026-12-13 | `./gradlew :nextech-mod:test --tests '*LaptopStateTest' --tests '*ServerStateTest'` (M11.4) | **PASS**: 27 and 9 |
| 2026-12-13 | `scripts/multiplayer-test.sh` (M11.4) | first run **FAIL** 34/386: the new access point's cable was laid before the access point existed (B's laptop joined an access point without uplink), and buttons scrolled out of the long server page could not be clicked (A now sends the button's own action); then **PASS** 386/386; after the Controls view change **PASS** 386/386 on the final code, client exits 0/0, no server errors mentioning nextech |
| 2026-12-13 | `./gradlew build` (M11.4) | **PASS**: 869 unit tests (api 53, core 664, mod 152), 0 failures |
| 2026-12-13 | `./gradlew --offline :nextech-mod:runClientGameTest` (M11.4) | **PASS** on the final code: every scene, 108 screenshots |
| 2026-12-13 | `scripts/server-integration-test.sh` (M11.4) | **PASS**: 92/92 |
| 2026-12-13 | `python3 design/blockbench/validate_assets.py --regen` (M12.1) | **PASS**: 41 models, 48 textures; regeneration byte-identical |
| 2026-12-13 | `./gradlew --offline clean build` (M12.1) | **PASS**: 869 unit tests, 0 failures |
| 2026-12-13 | `./gradlew --offline :nextech-mod:runGameTest` (M12.1) | **PASS**: all 170 required GameTests |
| 2026-12-13 | `./gradlew --offline :nextech-mod:runClientGameTest` (M12.1) | **PASS**: every scene plus `HardwareVisualClientTest`, 125 screenshots (108 + 17 `nextech-hw-*`) |
| 2026-12-13 | `scripts/server-integration-test.sh` (M12.1) | **PASS**: 92/92 |
| 2026-12-13 | `scripts/multiplayer-test.sh` (M12.1) | **PASS**: 386/386, client exits 0/0 |
| 2026-12-13 | `python3 design/blockbench/validate_assets.py --regen` (M12.2) | **PASS**: 41 models, 61 textures incl. 13 app icons; regeneration byte-identical |
| 2026-12-13 | `./gradlew --offline clean build` (M12.2) | **PASS**: 872 unit tests (+3 `AppIconsTest`), 0 failures |
| 2026-12-13 | `./gradlew --offline :nextech-mod:runGameTest` (M12.2) | **PASS**: all 170 required GameTests |
| 2026-12-13 | `./gradlew --offline :nextech-mod:runClientGameTest` (M12.2) | first full run **FAIL** in `contacts` (lab-laptop's battery ran lower because the new `appIcons` scene took time; the scene now gives the charge back); a later run hit the known "Network synchronizer in invalid state" framework error at screenshot 127; rerun **PASS**: every scene, 129 screenshots |
| 2026-12-13 | `scripts/server-integration-test.sh` (M12.2) | **PASS**: 92/92 |
| 2026-12-13 | `scripts/multiplayer-test.sh` (M12.2) | **PASS**: 386/386, client exits 0/0 |
| 2026-12-13 | `./gradlew --offline clean build` (H1) | **PASS**: 894 unit tests (+13 `CableLayerFormatTest`, +9 `CableAttachmentCompatTest`), 0 failures |
| 2026-12-13 | `./gradlew --offline :nextech-mod:runGameTest` (H1) | **PASS**: all 172 required GameTests (+2 typed-layer cable tests) |
| 2026-12-13 | `./gradlew --offline :nextech-mod:runClientGameTest` (H1) | **PASS**: every scene, 129 screenshots |
| 2026-12-13 | `scripts/server-integration-test.sh` (H1) | **PASS**: 92/92 |
| 2026-12-13 | `scripts/multiplayer-test.sh` (H1) | **PASS**: 386/386, client exits 0/0 |
| 2026-12-13 | `scripts/cable-compat-test.sh` (H1, real v0.1.0-alpha.1) | **PASS**: 36/36 (first run 36/36 before the removal check was made strict; rerun after it and after the final diagnostic change, 36/36) |
| 2026-12-13 | `python3 design/blockbench/validate_assets.py --regen` (H2) | **PASS**: 42 models, 62 textures incl. the cable tool; regeneration byte-identical |
| 2026-12-13 | `./gradlew --offline clean build` (H2) | **PASS**: 905 unit tests (+5 `CableRayTest`, +4 `CableToolSelectionTest`, +2 `CableLayerSettingTest`), 0 failures |
| 2026-12-13 | `./gradlew --offline :nextech-mod:runGameTest` (H2) | **PASS**: all 180 required GameTests (+8 `CableToolGameTests`); a first run failed 3 new tests whose "look at nothing" aim met a block above the test area, a second failed 1 whose layer change came in the same tick as a placement (the repeat guard, as designed); both were test fixes |
| 2026-12-13 | `./gradlew --offline :nextech-mod:runClientGameTest` (H2) | **PASS**: every scene, 130 screenshots (+1 `nextech-cable-tool`) |
| 2026-12-13 | `scripts/server-integration-test.sh` (H2) | **PASS**: 92/92 |
| 2026-12-13 | `scripts/multiplayer-test.sh` (H2) | **PASS**: 386/386, client exits 0/0 |
| 2026-12-13 | `scripts/cable-compat-test.sh` (H2, real v0.1.0-alpha.1) | **PASS**: 36/36 |
| 2026-12-13 | `python3 design/blockbench/validate_assets.py --regen` (H3) | **PASS**: 58 models, 64 textures incl. the mounted units and casings; regeneration byte-identical |
| 2026-12-13 | `./gradlew --offline clean build` (H3) | **PASS**: 913 unit tests (+6 `DeviceOrientationTest`, +2 `MountedModelRotationTest`), 0 failures |
| 2026-12-13 | `./gradlew --offline :nextech-mod:runGameTest` (H3) | **PASS**: all 189 required GameTests (+9 `MountingGameTests`). The first run crashed the server tick: `DeviceMounting.orientation` read the mounting of a laptop / server (a `NetworkBlock` kind without one) and hit null — a real bug, fixed in the code. A second failed `removingTheSupportLeavesTheDevice` because the floor spot was under the test player (vanilla refuses a placement into the player); test layout fixed |
| 2026-12-13 | `./gradlew --offline :nextech-mod:runClientGameTest` (H3) | **PASS**: every scene, 142 screenshots (+12 `nextech-mount-*`; existing scenes show the devices as compact units). The first mounting-only run failed its real-input step (the player looked away from the wall; test fix) |
| 2026-12-13 | `scripts/server-integration-test.sh` (H3) | **PASS**: 92/92 |
| 2026-12-13 | `scripts/cable-compat-test.sh` (H3, real v0.1.0-alpha.1) | **PASS**: 42/42 (36 + 6 mounted-router checks) |
| 2026-12-13 | `scripts/multiplayer-test.sh` (H3) | **PASS**: 386/386, client exits 0/0 |
| 2026-12-13 | `python3 design/blockbench/validate_assets.py --regen` (M12.3 first pass) | **PASS**: 58 models, 84 textures incl. app icons; regeneration byte-identical; the new mounted checks rejected five planted defects (an element outside the box, two edited wall models, a stale design copy, a damaged port number) |
| 2026-12-13 | `./gradlew --offline build` (M12.3 first pass) | **PASS**: 913 unit tests (incl. `MountedModelRotationTest` 2/2), 0 failures; all 189 required GameTests |
| 2026-12-13 | `./gradlew --offline :nextech-mod:runClientGameTest` (M12.3 first pass) | **PASS**: every scene, 174 screenshots (+32 `nextech-m123-*`); first-pass review set in `docs/screenshots/m12.3-pass1/`. The first gallery run showed the lit terminal and the tripped breaker in their default states (the game ends the pulse and restores the breaker's stored state): the scene now trips the breaker by command and sets the pulse after binding |
| 2026-12-13 | `python3 design/blockbench/validate_assets.py --regen` (M12.3 second pass) | **PASS**: 71 models, 97 textures incl. app icons; regeneration byte-identical |
| 2026-12-13 | `./gradlew --offline build` (M12.3 second pass) | **PASS**: 913 unit tests (incl. `MountedModelRotationTest` 2/2), 0 failures; all 189 required GameTests |
| 2026-12-13 | `./gradlew --offline :nextech-mod:runClientGameTest` (M12.3 second pass) | **PASS**: every scene, 182 screenshots (40 `nextech-m123-*`); review set in `docs/screenshots/m12.3-pass2/`. One earlier mounting-only run of the iteration stopped on the framework's intermittent "Network synchronizer in invalid state" and passed when rerun |
| 2026-12-13 | `scripts/server-integration-test.sh` (M12.3 second pass) | **PASS**: 92 passed, 0 failed |
| 2026-12-13 | `scripts/multiplayer-test.sh` (M12.3 second pass) | **PASS**: 386 passed, 0 failed; client exits A=0 B=0 |
| 2026-12-13 | `scripts/cable-compat-test.sh` against the real v0.1.0-alpha.1 (M12.3 second pass) | **PASS**: 42 passed, 0 failed |
| 2026-12-22 | `python3 design/blockbench/validate_assets.py --regen` (battery banks phase 7) | **PASS**: 80 models, 98 textures; regeneration byte-identical; 640 battery states |
| 2026-12-22 | `./gradlew --offline build` (battery banks phase 7) | **PASS**: 1,021 unit tests, 252 required GameTests, 0 failures |
| 2026-12-22 | `./gradlew --offline :nextech-mod:runClientGameTest` (battery banks phase 7) | **PASS**: every scene, 204 screenshots. Two earlier runs failed because server scripts ran beside it: every Gradle server launch clears `build/run`, so run it alone or in a copy of the project |
| 2026-12-22 | `scripts/server-integration-test.sh` (battery banks phase 7) | **PASS**: 96 passed, 0 failed (large grid now expects 4,240 nodes: its 64 touching batteries are one bank) |
| 2026-12-22 | `scripts/bank-world-test.sh` (battery banks phase 7) | **PASS**: 30 passed, 0 failed. Before the chunk-border fix (BATTERY_BANKS §11, phase 7) E1 failed 5 of 5 |
| 2026-12-22 | `scripts/cable-compat-test.sh` (battery banks phase 7) | **PASS**: 42 passed, 0 failed |
| 2026-12-22 | `scripts/ownership-crash-test.sh` (battery banks phase 7) | **PASS**: 27 passed, 0 failed |
| 2026-12-22 | `scripts/claims-crash-test.sh` (battery banks phase 7) | **PASS**: 245 passed, 0 failed |
| 2026-12-22 | `scripts/multiplayer-test.sh` (battery banks phase 7) | **PASS**: 386 passed, 0 failed |
| 2026-12-22 | `scripts/bank-multiplayer-test.sh` (battery banks phase 7) | **PASS**: 40 passed, 0 failed |
| 2026-12-22 | `python3 design/blockbench/validate_assets.py --regen` (battery banks phase 7, connected look) | **PASS**: 67 models, 107 textures; regeneration byte-identical |
| 2026-12-22 | `./gradlew --offline build` (battery banks phase 7, connected look) | **PASS**: 1,021 unit tests, 253 required GameTests, 0 failures |
| 2026-12-22 | `./gradlew --offline :nextech-mod:runClientGameTest` (in a copy of the project) (battery banks phase 7, connected look) | **PASS**: every scene, 208 screenshots |
| 2026-12-22 | `scripts/bank-world-test.sh` (battery banks phase 7, connected look) | **PASS**: 30 passed, 0 failed |
| 2026-12-22 | `scripts/server-integration-test.sh` (battery banks phase 7, connected look) | **PASS**: 96 passed, 0 failed |
| 2026-12-22 | `scripts/cable-compat-test.sh` (battery banks phase 7, connected look) | **PASS**: 42 passed, 0 failed |
| 2026-12-22 | `scripts/ownership-crash-test.sh` (battery banks phase 7, connected look) | **PASS**: 27 passed, 0 failed |
| 2026-12-22 | `scripts/claims-crash-test.sh` (battery banks phase 7, connected look) | **PASS**: 245 passed, 0 failed |
| 2026-12-22 | `scripts/multiplayer-test.sh` (battery banks phase 7, connected look) | **PASS**: 386 passed, 0 failed |
| 2026-12-22 | `scripts/bank-multiplayer-test.sh` (battery banks phase 7, connected look) | **PASS**: 40 passed, 0 failed |
| 2026-12-23 | `NEXTECH_CLIENT_ONLY=main` client scene (M12.3 third pass, 61bc864) | **PASS**; an earlier run failed on a click dropped after an alert, fixed in the same commit |
| 2026-12-23 | client scenes `moving`, `screens`, `mounting`, `hardware`, `main` (M12.3 animations) | **PASS** |
| 2026-12-23 | `./gradlew --offline :nextech-mod:runGameTest` (M12.3 animations) | **PASS**: 254/254; an earlier run failed once in `partlyLoadedBankWorksOverItsLoadedCellsWithoutLoadingChunks` (3 chunk loads counted server-wide), passed unchanged on the rerun |
| 2026-12-23 | `SwingTest`, `MountedModelRotationTest`, `validate_assets.py --regen` (M12.3 animations) | **PASS**: 74 models, 111 textures |
| 2026-12-23 | unit tests + all GameTests (M13 machines, before the last fixes) | **FAIL**: `ConditionTest` (old schema number), the redstone picker's old text, and `the_pad_charges_laptops` (in creative the pad left a copy of the laptop in the hand); fixed |
| 2026-12-23 | core and mod unit tests; GameTests `machine*` (7), `redstone_action*` (5), `carried_laptop*` (6); `scripts/server-integration-test.sh` (after the fixes) | **PASS**: unit tests, 18 GameTests, 96 server checks |
| 2026-12-23 | client scene `NEXTECH_CLIENT_ONLY=machines` (before the pad fix) | **PASS**, pictures looked at |
| 2026-12-23 | core and mod unit tests; GameTests `laptop_file*` (3), `laptop_desktop*` (3), `laptop_conversation*` (2), `laptop_offline*` (2) (windows, waiting files) | **PASS** |
| 2026-12-23 | client scenes `windows` (new: real mouse) and `screens` (windows, waiting files) | **PASS**, pictures looked at |
| 2026-12-23 | client scene `main` (every laptop app, 113 pictures, 12 min; windows, waiting files) | **PASS** (a first run was stopped by a 560 s limit of the calling script), pictures looked at |
| 2026-12-23 | API, core and mod unit tests; GameTests `feature*` (2, new), `*action*` (41), `*condition*` (18), `machine*` (7), `transition*` (6), `service*` (6), `automation*` (4), `server*` (4), `event_automation*` (3), `device_manager*` (2), `control_service*` (2) (M14 step 1, device features) | **PASS** |
| 2026-12-23 | client scene `features` (new: a test device of another mod in Devices and Automate) | **PASS**, pictures looked at |
| 2026-12-23 | API, core and mod unit tests; GameTests `addon_app*` (2, new), `machine*` (7), `carried*` (6), `message_action*` (5), `laptop_desktop*` (3), `laptop_app*` (2), `feature*` (2), `laptop_settings*` (1) (M14 step 2, laptop apps and item charging) | **PASS** |
| 2026-12-23 | client scenes `features` (with 20 apps of other mods) and `main` (113 pictures) | **PASS**, pictures looked at |
| 2026-12-23 | `server-integration-test.sh` | 95 of 96 **PASS**; the one failure expected API 0.5 in the log, which now says 0.6. Expectation corrected and checked against that log, script not run again |
| 2026-12-23 | API, core and mod unit tests; GameTests `*cable*` (34, of which `addon_cable*` 3 new), `*energy*` (33) (M14 step 3, energy cables of other mods) | **PASS** |
| 2026-12-23 | client scenes `features` (a test addon's cable beside copper) and `cable` | **PASS**, pictures looked at |
| 2026-12-23 | `scripts/addon-cable-test.sh` (new: the cable over server restarts, its mod removed and back, its table lost and damaged) | **PASS**: 12/12 |
| 2026-12-23 | `scripts/upgrade-test.sh`, from the published 0.1.0-alpha.2 jar (the script now fuels the old world's generators, which alpha.2 needs) | **PASS**: 21/21 |
| 2026-12-23 | `cable-compat-test.sh` (alpha.1), `server-integration-test.sh`, `multiplayer-test.sh` | **PASS**: 42/42, 96/96, 386/386 |
| 2026-12-23 | API, core and mod unit tests; GameTests `*energy*` (33), `machine*` (7), `addon*` (5), `network_block*` (4), `server*` (4), `feature*` (2) (M14 step 4, public capability builder) | **PASS** |
| 2026-12-23 | `examples/moodlamp` as a project of its own against the published NexTech: `build` with its 2 GameTests, `runClientGameTest`; the release jars of both on a production server (the lamp lights) | **PASS**, pictures looked at |
| 2026-12-23 | `scripts/addon-check.sh` (new: API against `api/nextech.txt`, example addon against the present NexTech). Also with breaks made on purpose: a removed method, a new abstract method and a cable item that does nothing are each reported | **PASS** |
| 2026-12-23 | **Full run for 0.1.0-beta:** unit tests, 285 GameTests, API and core javadoc, `validate_assets.py`, `addon-check.sh` | **PASS** on the second run. The first found a GameTest that expected API 0.5, a broken javadoc link and an asset rule that did not know addon apps; all three corrected, none in the mod's behaviour |
| 2026-12-23 | all 13 client scenes (336 pictures); `main` needed a second run ("Network synchronizer in invalid state") | **PASS**, all looked at as overview sheets |
| 2026-12-23 | `server-integration-test.sh` 96, `laptop-carry-test.sh` 11, `addon-cable-test.sh` 12, `cable-compat-test.sh` 42, `bank-world-test.sh` 30, `ownership-crash-test.sh` 27, `claims-crash-test.sh` 245, `multiplayer-test.sh` 386, `bank-multiplayer-test.sh` 40 | **PASS**, all checks |
| 2026-12-23 | `upgrade-test.sh` to the 0.1.0-beta jar, from the published 0.1.0-alpha.1 and 0.1.0-alpha.2 jars | **PASS**: 21/21 each |
| 2026-12-23 | **1.0.0:** unit tests (with crashes at every write of the cable index and its second copy), 288 GameTests, `addon-check.sh --pictures`, javadoc, `validate_assets.py` | **PASS**. New: `HostileRequestGameTests`, 4,800 invented app actions and every laptop request by a stranger: no exception, no foreign device changed; requests from afar and floods ignored |
| 2026-12-23 | 1.0.0: `server-integration-test.sh` 96, `cable-compat-test.sh` 42, `addon-cable-test.sh` 12, `multiplayer-test.sh` 386, scenes `windows`, `hold` and `main` (113 pictures) | **PASS**; `main` stopped twice with "Network synchronizer in invalid state" (the test tool) and passed the third time, with nothing else running |
| 2026-12-23 | 1.0.0: `upgrade-test.sh` to the release jar from the published 0.1.0-alpha.2 and 0.1.0-beta jars; then the cable index of that world overwritten with garbage | **PASS**: 21/21 each, after the first run found an error in the log (loot table of the diagnostic device, which releases no longer have). The index came back from its second copy (4 chunks), the damaged file was kept, a cable could be placed |
| 2026-12-23 | 1.0.0: `large-base-test.sh`: 4,096 cables, 1,664 devices, 64 laptops on one network | **PASS**: whole tick 1.4 to 3.0 ms on average over six runs (longest 15 ms), empty world 0.4 to 0.7 ms; slowest laptop view 4.4 ms (Power Monitor). Before the corrections the Energy app took 344 ms. Not run for 1.0.0, unchanged since 0.1.0-beta: battery and ownership crash tests, bank tests, the other scenes |
| 2026-12-25 | **1.1.0:** unit tests, 297 GameTests (new: `BigGeneratorGameTests`, slanted panels, a cable in the stairs), `validate_assets.py --regen`, scenes `power` and `big` | **PASS**. The scripts below ran later |
| 2026-12-25 | 1.1.0, release jar: `upgrade-test.sh` from the published 1.0.0 jar, `multiplayer-test.sh`, `server-integration-test.sh` | **PASS**: 21/21, 386/386, 96/96. The server script first failed 2 checks: its 64 generators in a row became twin generators. They now face opposite ways and stay single. Not run for 1.1.0: the crash, carry, cable and bank scripts |
| 2026-12-25 | **1.2.0:** 1,070 unit tests (new: `PipeGridTest`), 311 GameTests (new: `FluidGameTests`), API check, `validate_assets.py --regen`, scenes `fluids` (`NEXTECH_CLIENT_ONLY=fluids`, pictures in `docs/screenshots/fluids`) and `cable` | **PASS**. In the first full run, beside a running client, `anUnloadedSensorDoesNothingAndReloadIsABaseline` timed out and the `fluids` scene stopped with "Network synchronizer in invalid state"; neither came back in the later runs |
| 2026-12-25 | 1.2.0: `addon-check.sh`, `server-integration-test.sh`, `multiplayer-test.sh` (no fluid checks in the last two) | **PASS**: 96/96, 386/386. Not run for 1.2.0: `upgrade-test.sh`, the crash, carry, cable and bank scripts |
| 2026-12-25 | 1.2.0 after the second round (metal pipe, small pump, ports, animations, magma cream): unit tests, 313 GameTests, API check, `validate_assets.py --regen`, `addon-check.sh`, `server-integration-test.sh`, scene `fluids` | **PASS**. `multiplayer-test.sh` last ran before this round |
| 2026-12-25 | 1.2.0, tanks feed pipes and machines: unit tests, 315 GameTests, API check, `addon-check.sh`, scene `fluids` | **PASS** |
| 2026-12-25 | 1.2.0: `upgrade-test.sh` from the released 1.1.0 jar on a clean production server | **PASS**: 21/21 |
| 2026-12-25 | 1.2.0, new `factory-load-test.sh` (Core Ultra 7 255H, 4 GB heap, 40 simulated players with a laptop app open, no mobs, reinforced cable; packets are made but not sent). One factory: 40 magma cream lines, 560 solar panels, 4,096 cables | **PASS**, 20 ticks a second throughout. Mean / 95 % tick: 10 factories 11.4 / 19.9 ms, 20: 19.6 / 31.8, 30: 23.6 / 32.0, 40: 31.5 / 39.7 (38,500 magma cream a minute, 674 MB in use, 94 kB/s per player). 60 factories, before the last changes: 48.6 / 58.6, the limit. Only about half of the laptops switched on had reached their network |
| 2026-12-25 | 1.2.0: power grid with touching devices (4 factories, 20 players): POWER phase before and after | 11.9 ms to 0.8 ms; with copper cable near its limits 11.4 to 6.2 ms. Same amounts as a full calculation in 3,600 random ticks (`ticksBesideAnEarlierFlowGiveTheSameAsNewOnes`) |
| 2026-12-25 | 1.2.0 with these changes: unit tests, 315 GameTests, API check, `addon-check.sh`, `server-integration-test.sh`, `large-base-test.sh`, `multiplayer-test.sh`, scene `fluids` | **PASS**: 96/96, 3/3, 386/386 |
| 2026-12-25 | 1.3.0, machine kit and diesel generator: 1,071 unit tests, 325 GameTests (new: `MachineKitGameTests`), API check, `validate_assets.py --regen`, `addon-check.sh`, `server-integration-test.sh`, `large-base-test.sh`, `multiplayer-test.sh`, `upgrade-test.sh` from 1.2.0, scenes `machinekit` (pictures in `docs/screenshots/machine_kit`) and `fluids` | **PASS**: 96/96, 3/3, 386/386, 21/21. Nobody has listened to the sounds |
| 2026-12-25 | Failures on the way to that result, all in the tests or the test tool | The cable cap test misread energy cells left in its chunk and could then break a battery test beside it; the off-hand cable test needed a cable another test had uninstalled (also fails on 1.2.0); the first `multiplayer-test.sh` had 385/386, because a check of a foreign file id did not wait for the answer. All three corrected. `anUnloadedSensorDoesNothingAndReloadIsABaseline` failed once, cause unknown, its message now says more. Scene `machinekit` stopped once with "Network synchronizer in invalid state", right after another run |
| 2026-12-26 | 1.3.0, one Machine Frame for all machines and the build guide: unit tests, 326 GameTests, API check, `validate_assets.py --regen`, `addon-check.sh`, `server-integration-test.sh`, `large-base-test.sh`, `multiplayer-test.sh`, `upgrade-test.sh` from 1.2.0, scene `machinekit` (opens the guide with the key and goes through all its steps) | **PASS**: 96/96, 3/3, 386/386, 21/21. Turning, zooming and winding the guide with the mouse, and switching between machines (there is only one yet), were not tried |
| 2026-12-26 | 1.3.0, build menu, building ideas, smooth parts: unit tests, 329 GameTests (new: `BuildIdeaGameTests`), API check, `validate_assets.py --regen`, `addon-check.sh`, `server-integration-test.sh`, `large-base-test.sh`, `multiplayer-test.sh`, `upgrade-test.sh` from 1.2.0, scenes `machinekit` (now also the menu, the mouse in the guide and "Show me where") and `fluids` | **PASS**: 96/96, 3/3, 386/386, 21/21. 100 running generators: a picture 0.60 to 0.88 ms without, 1.20 to 1.26 ms with them, three runs (processor only). Not measured: the graphics card, weak computers. Not tried: an `.obj` file from Blender or Blockbench |
| 2026-12-26 | 1.3.0, panels, fastening parts by hand, players seen at work: unit tests, 338 GameTests with the server's own (new: `AssemblyGameTests`), API check, `validate_assets.py --regen`, `addon-check.sh`, `server-integration-test.sh`, `large-base-test.sh`, `multiplayer-test.sh` (now also: B sees A at work), `upgrade-test.sh` from 1.2.0, scenes `machinekit` (plays every game with the mouse; `NEXTECH_KIT_PART` runs one part of it) and `fluids` | **PASS**: 96/96, 3/3, 390/390, 21/21. 100 running generators: a picture 0.97 ms without, 1.27 ms with them (processor only, one run, without panels). Scene `machinekit` stopped twice with "Network synchronizer in invalid state", passed when run again. Not tried: left-handed players, armour, sounds heard by a person |
| 2026-12-26 | 1.3.0, `factory-load-test.sh` with a power hall in every factory (32 diesel generators on one fuel line, 64 machines whose demand changes every second), 20 players, 4 GB heap. Old (`c9639fb`) and new code side by side on the same computer, so both are slower than alone | Reinforced cable, 20 factories, 640 generators, mean tick in three pairs of runs: 23.0 to 21.9, 37.4 to 26.7, 27.0 to 24.2 ms; always 20 ticks a second. Copper cable near its limit, 10 factories: 65.6 to 31.4 ms, 15.2 to 20 ticks a second; while players build 70.3 to 34.6 ms |
| 2026-12-26 | The same, new code alone | 20 factories: mean 19.5 and 21.8 ms, 95 % 28.1 and 31.4 ms (old code alone, once: 20.3 and 28.6). 40 factories, all 1,280 generators running: 33.7 and 44.9 ms, 20 ticks a second, 677 MB in use |
| 2026-12-26 | Not better: autosave | With 20 factories the longest tick with a save in it stays at 0.4 to 0.7 s, old and new. NexTech's part of the work got smaller; much of the rest is Minecraft writing each player's files. Several `save-all` within seconds also log `failed verification` for `nextech_device_state` (old code too): the file is read while it is being written; the last good copy is kept |
| 2026-12-26 | 1.3.0 with these changes: unit tests, 338 GameTests, API check, `addon-check.sh`, `large-base-test.sh`, `upgrade-test.sh` from 1.2.0, `server-integration-test.sh`, `multiplayer-test.sh`, scenes `machinekit` and `fluids` | **PASS**: 3/3, 21/21, 96/96, 390/390. The first `multiplayer-test.sh` was stopped at its start because the computer ran out of memory |
| 2026-12-26 | NexTech: Oil 0.1.0 (stage 3 of docs/OIL_DESIGN.md) with NexTech 1.3.0: unit tests of both, 337 GameTests of NexTech, 10 of the oil mod (both with the server's own), API check, `addon-check.sh`, `validate_assets.py --regen`, `upgrade-test.sh` from 1.2.0, `server-integration-test.sh`, `multiplayer-test.sh`, scenes `machinekit` (guide, looks), `:nextech-oil:runClientGameTest` (pictures looked at) | **PASS**: 21/21, 96/96, 390/390 |
| 2026-12-26 | The two jars on a real server, seed 2024, normal world: six seeps that the map names | One was there. Four were under water, where none is made on purpose. At the sixth place the topmost block was neither oil nor water; why was not looked into |
| 2026-12-26 | Not tested: | the oil mod with two players, many pumpjacks at once (comes with the load test, stage 5), and building the pumpjack by hand with the fastening games |
| 2026-12-26 | Square look of the diesel generator and the pumpjack: unit tests, 10 GameTests of the oil mod, API check, `validate_assets.py --regen`, pictures of `:nextech-oil:runClientGameTest` and of the scenes `looks` and `guide` looked at | **PASS**. Only models changed, so the server tests were not run again |
| 2026-12-26 | Refinery (`nextech-oil`) with NexTech 1.3.0: unit tests, 337 GameTests of NexTech, 12 of the oil mod with the server's own (new: products add up to the droplet, each at its connection; flare and full diesel tank), API check, `validate_assets.py --regen`, the three parts of `:nextech-oil:runClientGameTest` | **PASS** |
| 2026-12-26 | Not tested: | the refinery with two players, built by hand with the games, or many at once; the bottler making lumps of bitumen (only that the recipe is there); walking on asphalt |
| 2026-12-26 | 1.3.0, machines built piece by piece from materials, building sites for eight older blocks, pumpjack and refinery in pieces: unit tests, 340 GameTests of NexTech, 12 of the oil mod with the server's own, API check, `validate_assets.py --regen`, `addon-check.sh`, `large-base-test.sh`, `upgrade-test.sh` from 1.2.0, `server-integration-test.sh`, `multiplayer-test.sh`, scenes `machinekit` (`guide`, `build`, `finish`, `sites`, `looks`), `:nextech-oil:runClientGameTest` | **PASS**: 21/21, 96/96, 392/392. The generator, a solar panel and a battery were built with real key presses |
| 2026-12-26 | Failures on the way to that result | Real ones, fixed: a click shorter than a tick was no hammer blow; a bolt on a far top edge could not be reached. The two-player test once ran the computer out of memory: it needs about 8.5 GB free, better start it with `systemd-run --user --scope -p MemoryMax=10G` |
| 2026-12-26 | Not tested: | pumpjack, refinery and the other six older blocks built by hand with the keys (only by the server's tests); two players at one piece with real clients; the scenes `crowd` and `fluids` and the factory load test with this version |
| 2026-12-26 | 1.3.0, the workbench with its upgrades and optional pieces: unit tests, 346 GameTests with the server's own (new: `WorkbenchGameTests`), 12 of the oil mod, API check, `validate_assets.py --regen`, `addon-check.sh`, `large-base-test.sh`, `upgrade-test.sh` from 1.2.0, `server-integration-test.sh`, `multiplayer-test.sh`, scenes `machinekit` (`bench`, `guide`, `build`, `finish`, `sites`, `looks`) | **PASS**: 3/3, 21/21, 96/96, 392/392. The bench was built, the Press mounted and pistons made with real key presses and clicks |
| 2026-12-26 | Not tested: | the workbench with two real clients; the other four upgrades mounted by hand; "Repeat", "Max" and "Stop" clicked on the screen (Repeat and Stop only by the server's tests); real hoppers at the bench; many benches at once |
| 2026-12-26 | Failure on the way to that result | A fault of the test, fixed: `anUnloadedSensorDoesNothingAndReloadIsABaseline` failed once in a run of all GameTests, because players left by other tests stood 20 blocks from a sensor set to 32. It now sends them away first; then 3 runs of all 346 without a failure |
