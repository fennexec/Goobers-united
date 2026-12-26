# Making an addon for NexTech

Start here if you want to build a mod on NexTech. You need nothing else from this repository but the example in
`examples/moodlamp`. The exact rules of each part are in [DEVICE_API.md](DEVICE_API.md).

An addon is an ordinary Fabric mod (Minecraft 1.21.9, Java 21). It can add devices that use the energy grid, show up in the
laptop's Devices app and work in automations and server controls; laptop apps; chargeable items; hidden energy cables; and
network devices.

## 1. Set up

1. Make NexTech available to other projects on this computer. In the NexTech folder:
   ```
   ./gradlew publishToMavenLocal
   ```
   This puts NexTech and its source into the local Maven folder (`~/.m2`). When NexTech changes, run it again and then delete
   `.gradle/loom-cache/remapped_mods` in your addon: otherwise the addon goes on with the old one if the version is the same.
2. Copy the example to where your mod shall live and check that it builds:
   ```
   cp -r examples/moodlamp ~/my-addon && cd ~/my-addon && ./gradlew build
   ```
   `build` also runs its server tests. `nextech_version` in `gradle.properties` must be the `mod_version` of NexTech's `gradle.properties`.
3. Rename it: `rootProject.name`, `archivesName` and the test mod's id in the Gradle files, the package, `MoodLamp.ID`, the folders
   `assets/moodlamp` and `data/moodlamp`, both `fabric.mod.json`. Search for `moodlamp` until nothing is left.

| Command | What it does |
|---|---|
| `./gradlew build` | compiles, runs the server tests, puts the mod into `build/libs` |
| `./gradlew runGameTest` | only the server tests, in a real server world |
| `./gradlew runClientGameTest` | starts the game, takes pictures: `build/run/clientGameTest/screenshots` |
| `./gradlew runClient` | the game with NexTech and your addon, to play |

Players need Fabric API, NexTech and your jar in `mods`, on the server and on every client.

## 2. What you may use

| Use | Where |
|---|---|
| everything in `dev.nextech.api` | plain Java, no Minecraft classes |
| `dev.nextech.mod.api` | `HiddenCableItem`, `ItemCharging`, `ItemCharger`, `NexTechTab`, `StoredFluid` |
| `dev.nextech.mod.api.machine` | the machine kit ([MACHINE_KIT.md](MACHINE_KIT.md)) |
| `dev.nextech.mod.device.DeviceHostBlock` and `DeviceHostBlockEntity` | the base of every device |

**Nothing else.** You will see other `dev.nextech.mod` classes. They are internal and change without notice, `dev.nextech.core` too. If you
need something from there, NexTech is missing something: ask for it instead of using it.

## 3. The example, file by file

| File | Shows |
|---|---|
| `fabric.mod.json` | the two entrypoints: `main` for Fabric, `nextech` for NexTech; the dependency on NexTech |
| `MoodLampPlugin` | what NexTech is told: device type with features, cable kind, laptop app |
| `MoodLamp` | blocks and items, the item that lays the cable, the chargeable item, NexTech's creative tab |
| `LampBlock` | a device's block; what players set is in the block state, so it is saved and seen by everyone |
| `LampBlockEntity` | the device: takes 16 FE/t, answers for its features, announces an event, notifies laptops |
| `LampsApp` | a laptop app with buttons |
| `EnergyCellItem` | an item with an energy bar |
| `MoodLampGameTests`, `MoodLampPictures` | tests: power over the cable, features, charging; pictures of blocks and app |

## 4. How to add ...

**A device.** Declare a `DeviceType` and register it in your plugin. Extend `DeviceHostBlock` and `DeviceHostBlockEntity`, return the
type from `deviceType()` and add what it declares in `buildCapabilities`. Identity, owner and saving the id are done for you.

**Energy.** Declare one of these and add it in `buildCapabilities`. The device then joins the grid on all six sides (§9):

| Capability | Interface | For |
|---|---|---|
| `ENERGY_CONSUMER` | `EnergyConsumer` | takes: say in `request()` what you want, `onReceived` says what you got |
| `ENERGY_PRODUCER` | `EnergyProducer` | gives: `offer()`, then `onProduced` |
| `ENERGY_STORAGE` | `EnergyStorage` | holds: `charge` and `discharge` |

They are called every tick on the server: be quick, load no chunks. What you store, save in your block entity
(`saveAdditional`, `loadAdditional`, both with `super`) and call `setChanged()` when it changes.

**On the laptop, in automations and server controls.** Declare features (§8.3) and answer for them with `DeviceFeatures`. No screens needed.

**A machine** with power, tanks, slots and a screen, of one block or many, built from parts: `MachineKit.register` ([MACHINE_KIT.md](MACHINE_KIT.md)). Start here for most machines.

**A device of your own** that can be switched on and off and follows redstone like NexTech's own: the `MACHINE` capability (`Machine`).

**A laptop app:** implement `LaptopApp`, register it (§8.4).

**A cable:** `EnergyCableType` and `HiddenCableItem` with the same id (§8.6).

**A chargeable item:** `ItemCharging.register` (§8.5).

**A fluid** such as diesel: `StoredFluid.register` (§8.7). Its recipes are data files ([FLUID_SYSTEM.md §7](FLUID_SYSTEM.md)).

**A device in the computer network:** `NETWORK_DEVICE`, and `MESSAGE_RECEIVER` or `NETWORK_SENDER` to talk (§8.1, §8.2). The example has none.

**A look at other devices:** `NexTechApi.get().devices()`; lifecycle and network events: `NexTechApi.get().events()`.

## 5. Rules that save you trouble

- **Ids are for ever:** device types, features and their values, apps, cables. Worlds are saved with them. Change names shown to players
  in the language file instead.
- **Register in time:** in `register(...)` of your plugin and in `onInitialize`. Later is an error.
- **Server side:** everything NexTech calls runs on the server thread. Show things to players through the block state, a page or a message.
- **Never load a chunk** from a tick, a page or a feature. A device in an unloaded chunk has no capabilities: expect an empty
  `Optional`.
- **Ask before changing** a device for a player: `AppContext.mayChange`. For features NexTech asks for you.
- **Limits:** 8 features per device type; all addons together 20 laptop apps and 5 kinds of cable per world.
- **An error in your code** is logged and counts as "unknown" or "failed". Look into the log when something does nothing.
- **The API is stable since 1.0:** an addon built for 1.0 works with every 1.x. Something that breaks addons needs a 2.0.

## 6. For testing in the game

| Command (operators) | |
|---|---|
| `/nextech device at <pos>` | is it a device, whose, active? |
| `/nextech energy node <pos>` | what it asks for and gets |
| `/nextech energy fuel <pos> 1000000` | fills a generator |
| `/nextech cable info <pos>` | cables there, and the kinds in this world |

Blocks set by command have no owner, so laptop apps do not list them: place them by hand, or as `place` in `MoodLampPictures` does.

## 7. Before you call it done

- [ ] `./gradlew build` passes, with a test for each device
- [ ] looked at in the game: placed, powered, on the laptop
- [ ] world saved and opened again: everything as before
- [ ] every block and item has a name, model, recipe; every block a loot table and a tool tag
- [ ] only the classes of §2 used: `grep -rhn "import dev.nextech" src/main | sort -u`

## 8. For work on NexTech itself: do not break addons

- `api/nextech.txt` lists everything of §2. `./gradlew apiCheck`, part of `build`, fails when the code differs and says whether the
  change breaks addons or only adds something.
- **If the change is meant:** raise `ApiVersion` (a new MINOR for each release that adds to the API; a new MAJOR if addons break), describe it in DEVICE_API.md §7 and the
  changelog, run `./gradlew apiDump` and commit the file with the change.
- `scripts/addon-check.sh` also builds the example against the present NexTech and runs its tests, in half a minute. Run it after changes to
  devices, energy, cables, features, laptop apps or charging. It does not touch `~/.m2`.
- A new method in an interface addons implement needs a default. Something no addon should use gets `@ApiStatus.Internal`.
