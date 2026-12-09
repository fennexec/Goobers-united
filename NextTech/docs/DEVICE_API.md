# NexTech — Device API

This document is the contract for addon developers and for NexTech's own engines.
It covers `nextech-api` (pure Java) and the Fabric-facing extension points in `nextech-mod`.

## 1. Modules and what to depend on

| Artifact | Contents | Minecraft classes? | Stability |
|---|---|---|---|
| `dev.nextech:nextech-api` | ids, device and capability contracts, events, registries, plugin entrypoint | **no** | public, semantic versioning (§7) |
| `dev.nextech:nextech-core` | implementations (registry logic, event bus, migrations, config) | no | **internal**: addons must not depend on it |
| `dev.nextech:nextech` (mod) | Fabric integration; `dev.nextech.mod.device.DeviceHostBlockEntity`/`DeviceHostBlock` base classes for addon blocks | yes | base classes are public; everything else internal |

Dependency direction: `nextech-mod → nextech-core → nextech-api`. The mod jar bundles both
libraries (jar-in-jar), so players install a single file.

## 2. Concepts

| Concept | Type | Notes |
|---|---|---|
| Device identity | `DeviceId` (UUID) | permanent; copies get new ids (§4) |
| Location | `DeviceLocation` (dimension id and block xyz) | dimension-aware |
| Device type | `DeviceType` | id and **declared** capability keys |
| Capability | `CapabilityKey<T>` | `T` must be an interface. Equality is by id |
| Live capabilities | `CapabilityContainer` | built by the host when the device becomes ACTIVE |
| Registry view | `DeviceInfo` | id, type, location, owner, status, timestamps |
| Lookup | `DeviceDirectory` | `find`, `findAt`, `capability(id, key)`, `all()` |
| Events | `DeviceLifecycleEvent` (sealed) | `Registered`, `Activated`, `Deactivated`, `Orphaned`, `Relocated`, `Removed` |

## 3. Registering content (plugin entrypoint)

`fabric.mod.json` of your addon:
```json
"entrypoints": { "nextech": [ "com.example.addon.ExamplePlugin" ] },
"depends": { "nextech": ">=0.1.0" }
```
```java
public final class ExamplePlugin implements NexTechPlugin {
    public static final CapabilityKey<HeatSource> HEAT =
        CapabilityKey.of(NamespacedId.of("example", "heat_source"), HeatSource.class);
    public static final DeviceType FURNACE = DeviceType.builder(NamespacedId.of("example", "furnace"))
        .capability(HEAT).capability(NexTechCapabilities.DIAGNOSTICS).build();

    @Override public void register(NexTechRegistrar r) {
        r.capability(HEAT);          // capability keys first
        r.deviceType(FURNACE);       // every declared capability must already be registered
    }
}
```
NexTech calls its own built-in plugin first, then all others, and **freezes** the registries
before any world loads. Registering later throws `IllegalStateException`.

The block side uses the base classes in `nextech-mod`: extend `DeviceHostBlock` and
`DeviceHostBlockEntity`, return your `DeviceType` from `deviceType()`, and add capabilities
in `buildCapabilities(builder)`. The builder rejects keys the type did not declare.

## 4. Identity rules (normative)

1. A host block entity stores **only** its `DeviceId` (plus a small client render cache).
   Identity, type, location, owner and status are kept by the world-level registry.
2. **Location is authoritative.** A host at location L claiming id X is bound to X only if
   X's record is at L, or X's record is ORPHANED, or X has no record at all (repair).
3. **Copies.** If X's record is at another location and is ACTIVE or DORMANT, the host is a
   copy (`/clone`, structure blocks, creative pick-block with NBT, external tools) and gets a
   **new id**. `Registered(cause = DUPLICATE_REASSIGNED, claimedId = X)` is posted.
   - *When both copies are not loaded at the same time:* the decision does not need the
     original's chunk. The registry already knows the original's location, so a copy
     anywhere else is reassigned at once and the original keeps its id when it loads later.
     Unloaded chunks are never loaded to check.
   - *External "move" tools:* a block moved by a tool without a NexTech integration looks like a
     copy at first, so it gets a new id. If the old location later loads and the host is gone,
     the old record becomes ORPHANED. Devices moved through NexTech itself call
     `relocate`, which keeps the id, across dimensions too.
4. **One device per location.** A host at L with a different id than the record at L means the
   previous host is gone, so that record is ORPHANED (`REPLACED`).
5. **Chunk unload** marks records DORMANT. It never deletes them.
6. **Chunk load validation:** once a chunk with records loads, records in it whose host is
   missing become ORPHANED (`HOST_MISSING`). This only runs for chunks the game loaded anyway.
7. **Removal:** breaking or replacing the block deletes the record (`Removed`). A copy can never
   delete the original, because removal checks that the location matches.
8. **Orphans** are kept until an admin purges them (`/nextech device purge-orphans`), or a host
   claims the id again (at the same location: reactivated; elsewhere: reclaimed and relocated).
9. **Liveness sweep:** a small number of ACTIVE devices is checked each tick. If a host vanished
   without a removal callback (for example a tool that skips block side effects), the record
   becomes ORPHANED (`HOST_LOST`).

## 5. Lifecycle

```
                 place / first load
   (no record) ─────────────────────▶ ACTIVE ◀──────────┐
                                        │  ▲            │ host claims id
                           chunk unload │  │ chunk load │ (same loc or reclaim)
                                        ▼  │            │
                                      DORMANT       ORPHANED
                                        │               ▲
          host proven missing / replaced└───────────────┘
   ACTIVE/DORMANT/ORPHANED ── block broken / purge ──▶ (record deleted, Removed event)
```
"Chunk unload" and "chunk load" here mean the chunk leaving and entering FULL status (Fabric's
`CHUNK_LEVEL_TYPE_CHANGE`), as well as the chunk being dropped from or read into memory
(`CHUNK_UNLOAD` / `CHUNK_LOAD`). A chunk can become inaccessible and accessible again without ever
leaving memory, and Fabric then fires neither `CHUNK_UNLOAD` nor `CHUNK_LOAD`.

Host-side processing is **deferred to the end of the server tick**: block entities only queue
themselves when they enter a level or load data. This is needed because `/clone` and
structure placement apply block-entity data *after* the block is placed. Removal is handled
immediately.

## 6. Threading and timing

- All registry operations and events run on the **server thread**.
- `DeviceDirectory.capability()` returns a value only for ACTIVE devices. Do not cache
  capability objects across ticks. Cache the `DeviceId` and look up again.
- Events are posted synchronously in the order the changes happened. Do not do heavy work in a listener.

## 7. Compatibility policy

- `ApiVersion.MAJOR.MINOR` (currently 0.2: 0.2 added the `dev.nextech.api.network` value types in M4.1). While MAJOR is 0, breaking changes are possible
  between minor versions and are listed in the changelog. From 1.0 on: MINOR only adds,
  MAJOR may break.
- Sealed event hierarchies may gain new subtypes in a MINOR release. Switch statements over
  them must have a default branch.
- Persisted ids (`NamespacedId` of types and capabilities) are permanent. Renaming one needs a
  data migration (docs/DATA_SYSTEM.md).
- Records of device types whose mod was removed stay in the registry under their original type
  id. They are never deleted for being unknown.

## 8. Built-in capabilities

| Key | Interface | Purpose |
|---|---|---|
| `nextech:diagnostics` | `DeviceDiagnostics` | key/value lines for debug tools and `/nextech device info` |
| `nextech:energy_producer` | `EnergyProducer` | puts FE into a network (M2) |
| `nextech:energy_consumer` | `EnergyConsumer` | takes FE from a network, with priority and all-or-nothing option (M2) |
| `nextech:energy_storage` | `EnergyStorage` | buffers FE. Limits are network-side (M2) |
| `nextech:energy_connector` | `EnergyConnector` | carries FE. Capacity, optional loss, compatibility channel (M2) |

Network, data and control capabilities are added with their engines (M4+).

## 9. Energy devices (M2)

A device takes part in the energy system by exposing one or more of the four energy capabilities
in `buildCapabilities` and declaring them in its `DeviceType`. Contracts (full rules in
docs/POWER_SYSTEM.md):

- **Units:** FE and FE/t, as `long`. One engine step is one game tick.
- **Called on the server thread**, once per tick each, in this order: `offer` / `request` / limits
  are read, then exactly one result callback (`onProduced`, `onReceived`, `charge` or `discharge`).
- **Never trusted blindly:** negative values, values above the endpoint's own maximum or above
  `EnergyUnits.MAX_RATE`, and exceptions are corrected and reported as faults. A throwing endpoint
  counts as 0 for that tick.
- **Storages** report network-side limits and must accept any amount up to the limit they
  reported in the same tick. `SimpleEnergyStorage` is the reference implementation, and its state
  persists through `EnergyStorageState.spec(deviceType)` in the device state store.
- **Connectors** must report a positive capacity (or `EnergyUnits.UNLIMITED`) and a loss in
  `[0, 1 000 000]` ppm. After changing either, the owner calls `EnergyGrid.refresh(node)`.
- **Interoperability** with other energy APIs goes through an `EnergyTransferService`, never by
  treating FE as another unit.

Compatibility: the four interfaces and `EnergyUnits` follow the policy of §7. New methods get
default implementations within a minor version.

### 9.1 Joining the grid in the world (M3)
- **Exposing a capability is enough.** When the device is ACTIVE and its host is loaded,
  `EnergyWorld` adds it to the grid in the next TOPOLOGY phase. It connects to energy blocks on
  all six faces and leaves the grid when it stops being live (POWER_SYSTEM.md §13).
- Optional interfaces on the `DeviceHostBlockEntity` (package `dev.nextech.mod.energy`):
  - `EnergyNodeHost.energyFace(Direction)`: restricts faces;
  - `EnergySwitchHost`: makes a connector a switch (the host owns the state);
  - `EnergyBreakerHost`: makes a connector a breaker (settings plus the state spec; the trip state
    is owned by the energy world);
  - `EnergyMirrorHost`: shows energy state in the block state for clients.
- **Changes:** when a face or switch answer changes, call `EnergyWorld.markDirty(id)`. Switch
  states are also compared every tick.
- **Storages** must take their `SimpleEnergyStorage` from `EnergyWorld.storage(id, spec, factory)`
  while building capabilities. The same object then survives rebinding, and the charge is persisted
  by UUID. Never keep energy in block-entity NBT.
- Rebuilding capabilities (a new bind) rebuilds the device's node. Keep capability objects stateless,
  or back them with state owned elsewhere (as storages are).

## 10. Network devices (M4 engine implemented, M5 world)

**Implemented (M4.1–M4.6, API 0.2; M4.6 changed no API):**
- the value types and views in `dev.nextech.api.network`: `Ipv4Address`, `Ipv4Subnet`,
  `InterfaceSpec`, `InterfaceRef`, `WirelessNetworkConfig`, `NetworkDeviceInfo`, `NetworkInfo`, ...;
- the engine in `nextech-core`: addressing, interfaces, cables, wireless associations, network
  membership, routing between networks (`route`, M4.3), and messages with handlers, delivery
  results and access rules (`send`, `listen`, `tick`, `setAccessList`, `addAccessPolicy`, M4.4);
- persistence of the configuration in `nextech_network.dat`, the online/offline lifecycle driven by
  M1 lifecycle events, and `NetworkEvent`s (M4.5).

**Observing the network (M4.5).** Subscribe with only `nextech-api`:
```java
NexTechApi.get().events().subscribe(NetworkEvent.AddressChanged.class,
        e -> LOG.info("{} is now {}", e.device(), e.address()));
```
Events are posted on the server thread in the `NETWORK` tick phase, once per tick, only for real
changes, in a fixed order. A throwing listener is logged and skipped. Loading a world posts nothing.
Full contract: docs/NETWORK_SYSTEM.md §9.0.4.

**Performance notes for device authors (M4.6 measurements, NETWORK_SYSTEM.md §10):** a message
inside a LAN costs about 0.1 µs to deliver, and an idle network costs nothing per tick. Routes
between subnets are cached per (source subnet, destination subnet) pair. Traffic to a limited set
of destinations, such as a server or a controller, stays cheap. A device that sends to a random
destination in a very large router network every tick pays a full route search each time (tens of
µs at 1 000 routers). Keep access lists short when possible: every rule is checked at send time and
again at delivery.

**Global access policies (M4.5).** Register them in your plugin; NexTech installs them into every
server's network engine at start, in id order:
```java
@Override public void register(NexTechRegistrar r) {
    r.accessPolicy(NamespacedId.of("example", "no_guests"), view -> !view.channel().path().startsWith("guest"));
}
```
At most 64 policies; ids must be unique. A throwing policy denies (fail-closed).

The network API is provisional: it is not released, and M4.2 changed the shape of
`NetworkDeviceInfo` without another version bump.

**Not implemented yet:** the `NetworkDevice` capability and `NexTechServices.network()` (M5); any
in-world behaviour. Devices cannot use the network in game yet.

Design: docs/NETWORK_SYSTEM.md (approved). In short, for device authors:
- **Expose the `nextech:network_device` capability** (`NetworkDevice`), and declare it in the
  `DeviceType`. It gives:
  - the role: `ENDPOINT`, `BRIDGE` or `ROUTER`;
  - the interfaces: `WIRED`, `WIRELESS_CLIENT` or `WIRELESS_AP`, each with a LAN group;
  - optionally, a default message handler.

  There are no class checks: any mod's device works the same way.
- **Identity is the device's `DeviceId`.** IP addresses may change. A copied device gets a new id, so
  it is a new network device with default configuration (§4).
- **Lifecycle (implemented in M4.5):** the network world follows this device's ACTIVE/DORMANT state
  (online/offline). Its network configuration is deleted with the device (`Removed`). Offline devices
  keep their configuration and their address reservation. Message handlers are not saved: register
  them again when the device's host loads. Messages pending at shutdown are never delivered.
- **Messaging:** `NexTechServices.network()` → `NetworkService.send(...)` / `listen(...)`.
  Handlers run on the server thread in the `NETWORK` tick phase and must not block.
