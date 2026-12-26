# NexTech — Device API

This document is the contract for addon developers and for NexTech's own engines.
It covers `nextech-api` (pure Java) and the Fabric-facing extension points in `nextech-mod`.
**New here? Start with [ADDON_GUIDE.md](ADDON_GUIDE.md)** and the example addon in `examples/moodlamp`.

## 1. Modules and what to depend on

| Artifact | Contents | Minecraft classes? | Stability |
|---|---|---|---|
| `dev.nextech:nextech-api` | ids, device and capability contracts, events, registries, plugin entrypoint | **no** | public, semantic versioning (§7) |
| `dev.nextech:nextech-core` | implementations (registry logic, event bus, migrations, config) | no | **internal**: addons must not depend on it |
| `dev.nextech:nextech` (mod) | Fabric integration; `dev.nextech.mod.device.DeviceHostBlockEntity`/`DeviceHostBlock` base classes for addon blocks | yes | the base classes and `dev.nextech.mod.api` (§8.5, §8.6) are public; everything else internal |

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
"depends": { "nextech": ">=1.0.0" }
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
in `buildCapabilities(CapabilityContainer.Builder builder)`. The builder rejects keys the type did not declare.

## 4. Identity rules (normative)

1. A host block entity stores **only** its `DeviceId` (plus a small client render cache).
   Identity, type, location, owner and status are kept by the world-level registry.
   For ownership checks it also stores a placement claim; it is evidence for the registry, never the owner itself.
2. **Location is authoritative.** A host at location L claiming id X is bound to X only if
   X's record is at L, or X's record is ORPHANED, or X has no record at all (repair).
3. **Copies.** If X's record is at another location and is ACTIVE or DORMANT, the host is a
   copy (`/clone`, structure blocks, external tools) and gets a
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
10. **Placing an item always creates a new device.** An id or placement claim copied into the item (creative
    pick-block with NBT) is dropped; the new device belongs to the player who placed it.
11. **Identity is not ownership.** `DeviceInfo.owner()` is present only when the owner is known. It is empty for a
    device placed without a player (commands, fake players), and after a repair, copy or reclaim that could not prove
    the owner; only an operator assigns one then. Treat empty as "operators only", never as "anyone". Which of the
    two it is stays internal (docs/DATA_SYSTEM.md §7.4).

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

Every build compares the API with `api/nextech.txt` (ADDON_GUIDE.md §8).

- `ApiVersion.MAJOR.MINOR` (currently 1.2: 0.2 added the `dev.nextech.api.network` value types in M4.1; 0.3 added the
  `NetworkDevice` interface and the `NexTechCapabilities.NETWORK_DEVICE` key in M5.1; 0.4 added `MessageReceiver`,
  `NetworkSender`, `NetworkEndpoint`, the read-only `NetworkService`, the `MESSAGE_RECEIVER` and `NETWORK_SENDER` keys
  and `NexTechServices.network()` in M5.2; 0.5 added `Machine`, `RedstoneMode` and the `MACHINE` key in M13;
  0.6 adds, in M14, device features, §8.3, laptop apps, §8.4, item charging, §8.5, and energy cables, §8.6; `buildCapabilities` now takes the public `CapabilityContainer.Builder`, so a device written for 0.5 needs that one change;
  1.0, with NexTech 1.0.0, is 0.6 unchanged, now stable;
  1.1, with NexTech 1.2.0, adds `StoredFluid`, §8.7;
  1.2, with NexTech 1.3.0, adds the machine kit, `dev.nextech.mod.api.machine`, §8.8). MINOR only adds, MAJOR may break: an addon for 1.0 runs with every later 1.x.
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
| `nextech:machine` | `Machine` | on/off, redstone mode and a status line; the laptop's apps, automations and server controls then work with the device (M13, POWER_SYSTEM.md §14.1) |
| `nextech:features` | `DeviceFeatures` | what the type declares with `DeviceType.Builder.feature`: states, levels, commands and events, offered everywhere (M14, §8.3) |
| `nextech:network_device` | `NetworkDevice` | declares the device's network role and interfaces; a live host exposing it is admitted to the network (M5.1, NETWORK_SYSTEM.md §17.7) |
| `nextech:message_receiver` | `MessageReceiver` | the device's message handlers by channel; installed by NexTech while the device is admitted and online (M5.2, §8.2) |
| `nextech:network_sender` | `NetworkSender` | the device sends messages through the `NetworkEndpoint` NexTech gives it (M5.2, §8.2) |

Data and control capabilities are added with their engines.

### 8.1 Network devices (M5.1)
- **Declare and expose:** add `NexTechCapabilities.NETWORK_DEVICE` to the `DeviceType` and expose a
  `NetworkDevice` in `buildCapabilities`. Nothing else is needed: the device is registered with the
  network, and comes online, in a later `NETWORK` phase while its host is live.
- **Contract:** `role()` and `interfaces()` are called on the server thread, must be cheap and free
  of side effects, and must not load chunks. The position of an interface in the list is its
  permanent index. Store no network configuration in the device: the network keeps it, by `DeviceId`.
- **Fail closed:** a declaration that throws, returns null or is invalid keeps the device offline and
  leaves its stored configuration unchanged (reported in the log).
- **Changing the declaration** (for example after an update) is checked each time the host is
  bound and, without a new binding, by a bounded re-check of every network device (at least every
  ⌈n / 16⌉ ticks): compatible configuration is kept (same index, kind and LAN group) and the rest is
  kept in the network file's quarantine (NETWORK_SYSTEM.md §17.7.2). A declaration that starts
  failing takes the device offline until it works again.
- **Handlers:** a device's message handlers are removed whenever it goes offline or its host is
  bound again, and installed again from its `MessageReceiver` (§8.2).

### 8.2 Receiving and sending messages (M5.2)
- **Declare** `NETWORK_DEVICE` plus `MESSAGE_RECEIVER` and/or `NETWORK_SENDER` in the `DeviceType`
  (registration refuses a receiver or sender without `NETWORK_DEVICE`), and expose them in
  `buildCapabilities`. Routers cannot receive or send.
- **Receiving:** return your handlers from `MessageReceiver.handlers()` (≤ 64 channels, no nulls,
  same handlers for the life of the capability object). NexTech calls it once per installation and
  registers the handlers itself; there is no manual `listen`. An invalid declaration installs nothing,
  keeps the device online and is reported (`handlers:` line, log); it is tried again on the next
  binding or reconfiguration. A throwing one is retried after 20 to 1 200 ticks.
- **Sending:** NexTech calls `NetworkSender.attached(endpoint)` once per installation. Store the
  endpoint privately and use `endpoint.send(...)`; it always sends as your own device. It is not
  usable during `attached`, and stops working when the binding ends (unload, removal, rebind,
  reconfiguration, server stop); the next installation brings a new one. Check `isValid()` or the
  send result (`SOURCE_UNAVAILABLE` while unusable or briefly suspended; `IllegalStateException`
  after the server stopped or off the server thread).
- **One sender object per host:** return a new `NetworkSender` from every `buildCapabilities` call. A
  sender object exposed by two live devices gives neither of them handlers or an endpoint until only
  one remains.
- **Callbacks** passed to `send` run at most once, on the server thread in the network phase, and
  never after the installation that sent the message ended. An exception is recorded as a `CALLBACK`
  fault, as in M4.
- **Reading the network:** `NexTechServices.network()` gives the read-only `NetworkService`
  (`device`, `isOnline`, `networkOf`, `route`, `messageLimits`) while a server runs; server thread
  only; get it per use.
- **Do not rely on overriding `capabilities()`:** it stays public and overridable, but the network
  reads receivers and senders from the binding NexTech made in `bind` (built by `buildCapabilities`).
- Contract details: NETWORK_SYSTEM.md §17.8.

### 8.3 Features: be part of the laptop, automations and servers (M14)
Say what your device tells and does **once**, in its type. NexTech then shows it in the Devices app, offers it as an
automation's trigger, condition and action, and lets server owners expose it. You write no screens and no messages.

```java
DeviceType DOOR = DeviceType.builder(NamespacedId.of("example", "smart_door"))
    .feature(Feature.setting("lock", "open", "closed"))   // read and set
    .feature(Feature.state("door", "open", "shut"))       // read only
    .feature(Feature.level("battery"))                    // 0 to 100 %
    .feature(Feature.command("ring", "short", "long"))    // do, nothing to read
    .feature(Feature.event("pressed"))                    // happens: NexTechApi.get().announce(id, "pressed")
    .build();
```
In `buildCapabilities`, add a `DeviceFeatures` for `NexTechCapabilities.FEATURES` with the methods your features need:
`state`, `level`, `set`.

| Feature | Trigger | Condition | Action and server control |
|---|---|---|---|
| `setting` | becomes a value, or any change | is a value | set a value |
| `state` | becomes a value, or any change | is a value | no |
| `level` | falls or rises to a percentage | at least, below | no |
| `command` | no | no | do it |
| `event` | when announced | no | no |

- **Limits:** 8 features per type; ids up to 20 and values up to 12 characters of `[a-z0-9_]`; 2 to 8 values for a state,
  at most 4 for something that can be set. Players see ids with spaces for underscores. **Ids are saved: never rename one.**
- **Changes are noticed by reading:** a watched state or level is read once a tick while the device is loaded, so keep it
  cheap. A change that comes and goes within a tick is missed: use an event. The first reading after loading starts nothing.
- **`set`** is called only for a player, automation or server that may change the device, with a declared value. Return
  `FeatureResult.done(text)` or `refused(reason)`; players read the text. Save and update your block yourself.
- **No loops:** a state an automation sets starts no other automation, if it shows the new value within 3 ticks.
- **Faults stay yours:** a method that throws is logged once and counts as unknown or not possible.
- **When your mod is taken out,** automations and exposed controls stay saved but do nothing. Minecraft itself removes the
  blocks of a missing mod from chunks it loads, so such a device has to be placed and chosen again.

### 8.4 Laptop apps (M14)
An app is one class on the server. You describe a page; NexTech draws the window, icon, launcher entry and taskbar, on
the laptop and on its lid, and brings back button presses. No client code and no packets.

```java
public final class DoorsApp implements LaptopApp {
    public NamespacedId id() { return NamespacedId.of("example", "doors"); }
    public String title() { return "Doors"; }                  // at most 12 characters, about 8 show on the desktop
    public String icon() { return "example:app/doors"; }       // assets/example/textures/gui/sprites/app/doors.png, 16 x 16; or an item id
    public String notifications() { return "doors left open"; } // only if it notifies

    public AppPage page(AppContext c) {
        AppPage.Builder page = AppPage.builder("Doors");
        for (DeviceInfo d : c.devices()) {
            if (d.typeId().equals(DOOR.id())) {
                page.value("Door", d.location().x() + " " + d.location().z(), Tone.TEXT,
                    new Button("Open", "open:" + d.id(), c.mayChange(d.id())));
            }
        }
        return page.build();
    }

    public void press(AppContext c, String action, Map<String, String> fields) { /* do it, then */ c.message("Opened", true); }
}
```
Register it in your plugin: `r.laptopApp(new DoorsApp());`

A page may have one picture on its right (API 1.2), such as a map: `page.picture(new AppPage.Picture(width, pixels))`, up to 64 x 64 pixels, each `0xRRGGBB` or `Picture.CLEAR`.
The page is built about once a second while its window is in front, so keep the pixels while nothing changes. An example is `SurveyApp` in `nextech-oil`.

- **One object for everyone.** Keep nothing about a player or laptop in its fields. `c.state()` remembers a text per window until it
  closes. What must last goes in your own saved data under `c.laptop()`, an id that stays when the laptop is carried.
- **Pages** are built again about once a second while in front, and after each press: be quick, load no chunks. Limits: 96 lines,
  8 texts and 4 buttons per line, 4 fields, 4 buttons under them. Too many buttons or fields is an error, so you notice.
- **Presses are safe:** NexTech builds the page again and passes a press on only if the button is there and enabled. So show a
  button disabled when `c.mayChange(device)` says no. Field texts are cut to their length, but written by a player: check them.
- **Notifications:** `NexTechApi.get().notifyLaptop(laptop, appId, title, text, important)`, once a second per app and laptop, only
  while it is on. Players can turn each app's pop-ups off in Settings.
- **Limits:** 20 apps of all addons together. A page that throws shows "This app failed"; the log has it once.
- **Never change an app's id:** open windows and settings are saved with it. Without your mod they are skipped.

### 8.5 Chargeable items and the creative tab (M14)
These need Minecraft's classes, so they are in the mod, in `dev.nextech.mod.api`. Use them in your `ModInitializer`.

```java
ItemCharging.register(DRILL, 50_000, ENERGY);   // an item, its capacity in FE, your DataComponentType<Long> with its energy
ItemGroupEvents.modifyEntriesEvent(NexTechTab.KEY).register(entries -> entries.accept(DRILL));
```
The Charging Pad then takes the item, by hand or hopper, and fills it. An item that keeps its energy elsewhere registers an
`ItemCharger` with `read` and `charge`. Show the charge on the item yourself (`isBarVisible`, a tooltip).

### 8.6 Energy cables (M14)
A hidden energy cable with your own capacity and colour. Register the kind in your plugin and an item with the same id in your
`ModInitializer`:

```java
public static final EnergyCableType GOLD = new EnergyCableType(
        NamespacedId.of("mymod", "gold_cable"), "Gold", 1024, 0xFFD700);   // name, FE per tick, colour when shown

registrar.energyCable(GOLD);                                                // in register(NexTechRegistrar)

Registry.register(BuiltInRegistries.ITEM, KEY, new HiddenCableItem(GOLD, new Item.Properties().setId(KEY)));
```
That is all: the item lays single cables, the cable tool whole routes, and it joins copper, reinforced cable and every device. A line
carries what its weakest cable does (copper 256, reinforced 4,096 FE/t). The item needs its own model, name and recipe.
- **The id is permanent.** Worlds store it from the first cable on. Capacity, name and colour may change.
- **Five kinds per world**, of all addons together. A sixth has no room and its item says so, so register few.
- If your mod is removed, the cables stay in the world and carry nothing until it is back.
- There are no network cables of other mods.

### 8.7 Fluids (API 1.1)
A fluid for pipes, tanks, machines and buckets, never poured into the world. In your `ModInitializer`:

```java
public static final StoredFluid DIESEL = StoredFluid.register(ResourceLocation.fromNamespaceAndPath("mymod", "diesel"),
        new StoredFluid.Settings(0xC9A227).viscosity(2500));   // colour; thicker than water (1,000): slower in pipes
```
This registers the fluid, `mymod:diesel_bucket` and how it looks. You add the names `fluid.mymod.diesel` and `item.mymod.diesel_bucket`, an item model for the
bucket, and the bucket to a creative tab. For a bucket that looks like water's and lava's, let `assets/mymod/items/diesel_bucket.json` be:

```json
{ "model": { "type": "minecraft:model", "model": "nextech:item/fluid_bucket",
    "tints": [ { "type": "minecraft:constant", "value": 16777215 }, { "type": "minecraft:constant", "value": 13214247 } ] } }
```
The second value is the fluid's colour as a decimal number. `temperature`, `light` and `texture` are optional.
- **The id is permanent.** Worlds store it.
- **Making and using it:** recipes for the melter, mixer and bottler are JSON (FLUID_SYSTEM.md §7). A machine of your own registers a Fabric
  `Storage<FluidVariant>` with `FluidStorage.SIDED`. Pipes and pumps then fill it, and pumps empty it. Nothing of NexTech is needed for that.
- **A fluid that flows in the world** is an ordinary Minecraft `FlowingFluid`. Pumps, pipes and tanks take it too.
- An addon that uses this needs NexTech 1.2.0 or later: say so in your `fabric.mod.json`.

### 8.8 Machines (API 1.2)
`MachineKit.register` makes a whole machine: block, item, block entity, screen, laptop entry, pipes, hoppers, redstone. You write what it does in a subclass of
`MachineKitBlockEntity`, and how it is built and looks in a data file. See [MACHINE_KIT.md](MACHINE_KIT.md). It needs NexTech 1.3.0 or later.
Methods marked `@ApiStatus.Internal` and the types in `dev.nextech.mod.content` that some signatures name are not for addons.

## 9. Energy devices (M2)

A device takes part in the energy system by exposing one or more of the four energy capabilities
in `buildCapabilities` and declaring them in its `DeviceType`. Contracts (full rules in
docs/POWER_SYSTEM.md):

- **Units:** FE and FE/t, as `long`. One engine step is one game tick.
- **Battery banks are internal:** only `nextech:battery` cells join. An addon's `EnergyStorage` is always a device of
  its own, and a battery's own `ENERGY_STORAGE` capability is that one cell, also in a bank.
- **Called on the server thread**, once per tick each, in this order: `offer` / `request` / limits
  are read, then exactly one result callback (`onProduced`, `onReceived`, `charge` or `discharge`).
- **Never trusted blindly:** negative values, values above the endpoint's own maximum or above
  `EnergyUnits.MAX_RATE`, and exceptions are corrected and reported as faults. A throwing endpoint
  counts as 0 for that tick.
- **Storages** report network-side limits and must accept any amount up to the limit they
  reported in the same tick. `SimpleEnergyStorage` (internal) is the reference implementation, and its state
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
- **An addon** shows its energy in the block state from its own ticker and saves what it stores in its block entity (`examples/moodlamp`,
  ADDON_GUIDE.md §4). The rest of this section is **internal**, for NexTech's own devices.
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
  by UUID. NexTech's own storages never keep energy in block-entity NBT.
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

**Implemented in M5:** the `NetworkDevice` capability and admission (M5.1); message receivers, sender
endpoints and the read-only `NexTechServices.network()` (M5.2, §8.2). **Not implemented yet:** cable
blocks, wireless coverage, network blocks, commands and permissions (M5.3–M5.6). The notes below are
the original M4 design summary; where they differ, §8.1–§8.2 and NETWORK_SYSTEM.md §17 apply.

Design: docs/NETWORK_SYSTEM.md (approved). In short, for device authors:
- **Expose the `nextech:network_device` capability** (`NetworkDevice`), and declare it in the
  `DeviceType`. It gives:
  - the role: `ENDPOINT`, `BRIDGE` or `ROUTER`;
  - the interfaces: `WIRED`, `WIRELESS_CLIENT` or `WIRELESS_AP`, each with a LAN group;
  - handlers and sending come from the separate `MessageReceiver` and `NetworkSender` capabilities (§8.2).

  There are no class checks: any mod's device works the same way.
- **Identity is the device's `DeviceId`.** IP addresses may change. A copied device gets a new id, so
  it is a new network device with default configuration (§4).
- **Lifecycle (implemented in M4.5):** the network world follows this device's ACTIVE/DORMANT state
  (online/offline). Its network configuration is deleted with the device (`Removed`). Offline devices
  keep their configuration and their address reservation. Message handlers are not saved: NexTech
  installs them again from `MessageReceiver` when the device's host loads (§8.2). Messages pending at shutdown are never delivered.
- **Messaging:** receive through `MessageReceiver`, send through your own `NetworkEndpoint` (§8.2);
  `NexTechServices.network()` is read-only. Handlers run on the server thread in the `NETWORK` tick phase and must not block.
