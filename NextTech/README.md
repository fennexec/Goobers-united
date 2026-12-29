# NexTech

An extensible technology framework mod for **Minecraft Java Edition 1.21.9** (Fabric):
devices with persistent identities, a graph-based FE energy system, simulated computer networks,
persistent data and automation. It is built so that other mods can add devices, capabilities
and services without modifying NexTech.

> **Version 1.3.0.** The core is complete, and its addon API is stable. Back up your worlds before every update. What is new:
> [CHANGELOG.md](CHANGELOG.md). What is planned: [ROADMAP.md](ROADMAP.md).
> **Want to build a mod on it?** [docs/ADDON_GUIDE.md](docs/ADDON_GUIDE.md).
>
> **Updating:** back up the world, then replace the file, on the server and every client.
>
> **Updating from 0.1.0-alpha.1:** back up the world first. Old energy cable blocks become hidden cables, which cannot be
> undone; generators start without fuel; routers, switches, access points and terminals need power now.

![The laptop's desktop with the Power Monitor](docs/screenshots/nextech-laptop-windows.png)
![Players using a laptop in the hand](docs/screenshots/l5-carry/hold-1-others-open.png)
![A battery bank of eight batteries](docs/screenshots/battery-banks/nextech-bank-big.png)

## Installing

NexTech 1.3.0 was tested only on Minecraft 1.21.9 with Fabric Loader 0.20.1 and Fabric API
0.134.1+1.21.9, with Java 21 (client and dedicated server).

1. Install [Fabric Loader](https://fabricmc.net/use/) for Minecraft 1.21.9, on the client and,
   for multiplayer, on the server.
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) for 1.21.9 and
   `nextech-1.3.0.jar` into the `mods` folder. NexTech is needed on both sides in
   multiplayer.
3. Start the game. NexTech blocks and items are in the NexTech creative tab, and all are craftable.

## Your first ten minutes

Everything is craftable and in the NexTech creative tab.

1. **Power:** place a **Generator**, use it and put coal in. Or a **Solar Panel** under open sky.
2. **Cables:** take the **Cable Tool**, use it on the generator, then on another device. The cable finds its way and hides inside the blocks.
   You see cables only while you hold the tool or a cable. Sneak-use switches the kind of cable.
3. **Machines:** the **Electric Furnace** smelts twice as fast, the **Crusher** doubles raw ore. **Batteries** placed next to each other become one
   big battery.
4. **Fluids:** a **Pump** placed on water or lava fills **Pipes** and **Tanks**. Use a full block on a pipe to hide it inside.
5. **Diesel Generator:** put up a box of **Machine Frames** and use one with an empty hand to choose what to build. Then build it piece by piece out of
   plates, bolts, wire and other materials. The older machines can be built like this too, in a single frame.
6. **Network:** connect a **Router** and a **Wireless Access Point** with a network cable and give both power.
7. **Laptop:** place it and use it, or use it in your hand. Near an access point it goes online by itself. Its apps show your power and
   devices, switch them, run automations, and send messages and files to other laptops. A **Charging Pad** fills its battery.

All blocks, apps and settings in detail: **[docs/PLAYING.md](docs/PLAYING.md)**.

## Known limitations

- Only the laptop has a screen to use; a terminal shows its last lines on its screen and reports in full through chat.
- Laptop notifications are not saved and only messages and automation alerts notify; Settings
  has no options beyond notifications yet.
- One laptop window per application. Drag its title to move it, an edge or the lower corners to resize it; □ or a
  double-click on the title maximizes it. A small window cuts off what does not fit. They stay open until the laptop is shut down; its lid shows them as they were left, not live.
- Power sources: the fuel generator, the Diesel Generator and the solar panel. Solar has no night storage of its own (use batteries).
- Worlds from 0.1.0-alpha.1: generators start without fuel, and routers, switches, access points
  and terminals stay offline until they are powered. Energy cable blocks become hidden cables for good.
- Batteries placed before battery banks without a known owner (by commands) stay single until an operator
  assigns an owner (`/nextech device ownership`).
- A crash between breaking and placing a charged battery can leave its charge only in the server's data; an
  operator can give it back (`/nextech energy claims`, `strand`). It is never doubled.
- A laptop's or generator's charge/fuel may lose up to one second of change on a crash.
- Files are text and laptop reports only (no folders, no binary files), 16 KB per laptop; up to 8
  files wait for contacts that are away, on the sending laptop, which must be on to send them;
- Groups hold at most 8 laptops (3 groups per laptop), with no invitations or ownership transfer; queued messages wait at most one hour of server time; a laptop shows the last 12 events of its activity log, and only
  while it is loaded (the log is not saved).
- Terminals get addresses only from a router; a network without one has no addresses.
- Wireless reaches terminals and laptops, in the same dimension, within the access point's range
  (64 blocks; 8–256 with `/nextech net wifi <pos> range`).
- A terminal's ping or redstone signal reaches the nearest 64 online terminals (signals: only those
  on its channel).
- NexTech never keeps chunks loaded. Network blocks in unloaded chunks are offline until a player
  (or a vanilla force-load) loads them again; addresses survive unloads and restarts.
- The list of chunks with cables (`data/nextech_cable_chunks.idx` in each dimension) has a second copy that takes over by itself. Only if
  both are damaged can no new cables be added there until an operator runs `/nextech cable reset-index confirm` (run it without
  `confirm` first: it explains the risk).
- Tested multiplayer: one dedicated server with two clients on the same machine. Survival-mode
  crafting is covered by recipes and GameTests, not by the two-client run.
- Only tested on Minecraft 1.21.9; other versions are not supported.

## Requirements

| | Version |
|---|---|
| Minecraft | 1.21.9 |
| Fabric Loader | ≥ 0.20.1 |
| Fabric API | ≥ 0.134.1+1.21.9 |
| Java | 21 |

## Building

```bash
./gradlew build                         # compile all modules, run unit tests, build jars
./gradlew :nextech-mod:runGameTest      # in-world integration tests on a headless server
./gradlew :nextech-core:networkBenchmark   # network engine benchmark (also energyBenchmark)
scripts/server-integration-test.sh      # dedicated-server restart/unload/corruption test
./gradlew :nextech-mod:runClient        # development client
./gradlew :nextech-mod:runServer        # development dedicated server (type commands into the console)
./gradlew :nextech-core:energyBenchmark # energy engine benchmark (100 / 1,000 / 10,000 nodes)
```
**NexTech: Oil** is a second mod in this repository, built on this one: [nextech-oil/README.md](nextech-oil/README.md).

The release jar is `nextech-mod/build/libs/nextech-<version>.jar`. It bundles the API and core
libraries. See [docs/TESTING.md](docs/TESTING.md) for what each test covers.

The first build downloads Minecraft through Loom. That needs access to Mojang's servers
(`*.mojang.com`, `*.minecraft.net`) as well as `maven.fabricmc.net`.

## Repository layout

```
nextech-api/    public, loader-independent contracts (pure Java)
nextech-core/   domain logic: device registry, events, migrations, config (pure Java)
nextech-mod/    the Fabric mod: integration, persistence, content, client
design/         asset generators and Blockbench sources (docs/ASSET_PIPELINE.md)
docs/           system documentation
scripts/        test automation
```
Dependency direction: `nextech-mod → nextech-core → nextech-api`.

## Documentation

- [ARCHITECTURE.md](ARCHITECTURE.md): overall design, modules, tick pipeline, risks
- [ROADMAP.md](ROADMAP.md): milestones and status
- [docs/PLAYING.md](docs/PLAYING.md): the player's guide
- [docs/ADDON_GUIDE.md](docs/ADDON_GUIDE.md): make your own addon, with the example in [examples/moodlamp](examples/moodlamp)
- [docs/DEVICE_API.md](docs/DEVICE_API.md): device and capability API, identity rules, compatibility policy
- [docs/DATA_SYSTEM.md](docs/DATA_SYSTEM.md): persistence, versioning, migration, recovery
- [docs/FLUID_SYSTEM.md](docs/FLUID_SYSTEM.md): pipes, pumps, tanks, fluid machines and their recipes
- [docs/WORKBENCH.md](docs/WORKBENCH.md): the workbench, its upgrades and recipes
- [docs/MACHINE_KIT.md](docs/MACHINE_KIT.md): machines built piece by piece, for players and addon makers
- [docs/OIL_DESIGN.md](docs/OIL_DESIGN.md): the design of the coming oil mod
- [docs/POWER_SYSTEM.md](docs/POWER_SYSTEM.md): FE energy system (model, allocation policy, performance)
- [docs/BATTERY_BANKS.md](docs/BATTERY_BANKS.md): battery banks, charged items, ownership and recovery
- [docs/NETWORK_SYSTEM.md](docs/NETWORK_SYSTEM.md): simulated network design
- [docs/COMPUTER_SYSTEM.md](docs/COMPUTER_SYSTEM.md): computer and desktop architecture
- [docs/ASSET_PIPELINE.md](docs/ASSET_PIPELINE.md): asset generators, validation and conventions
- [docs/VISUAL_STYLE.md](docs/VISUAL_STYLE.md): hardware visual language (palette, materials, lights)
- [docs/TESTING.md](docs/TESTING.md): test strategy, procedures and latest results

## Admin commands (permission level 2)

```
/nextech version | device stats | device list [page] | device info <uuid>
/nextech device at <pos> | device orphans | device purge-orphans | data quarantine
/nextech device ownership list [unknown|conflicts|quarantined] [page] | show <device>
/nextech device ownership resolve <device> owner <player>|unowned [confirm]
/nextech device ownership resolve-area <from> <to> owner <player>|unowned [confirm]
/nextech energy node <pos>     (a battery also shows its bank)
/nextech energy claims list [issued|redeemed|quarantined] | show <claim> | give <claim> <player>
/nextech energy strand list [orphaned|dormant] [page] | reclaim <device> [--uncertain] [--confirm]
/nextech chunk <pos>     (read-only: is the chunk loaded, its ticket level, which tickets and players keep it)
/nextech cable info|place|remove <pos> | cable stats | cable reset-index [confirm]
/nextech net status <pos>
/nextech net wifi <pos> open <name> | secured <name> <key> | range <8-256>
/nextech net terminal <pos> key <key>|clear
/nextech net router <pos> <face> auto|transit
```

## Configuration

`config/nextech.json` is created on first start. Every key is documented inside the file.
Invalid values fall back to defaults with a warning, unknown keys are kept, and a file that
can't be parsed is renamed rather than overwritten.

## Reporting bugs and contributing

Report bugs and suggestions as issues on
[github.com/fennexec/Goobers-united](https://github.com/fennexec/Goobers-united/issues). Please
include the NexTech, Minecraft, Fabric Loader and Fabric API versions, the steps to reproduce, and
`logs/latest.log`. Pull requests are welcome. Run `./gradlew build` (unit tests and GameTests)
before you open one, and see [ARCHITECTURE.md](ARCHITECTURE.md) and [docs/](docs/) for the design.
Contributions are accepted under the MIT license.

## License

NexTech's code, models and textures are released under the [MIT License](LICENSE),
Copyright (c) 2026 fennexec.

The MIT license covers only NexTech itself. Minecraft is Mojang's proprietary software, and
NexTech is not affiliated with or endorsed by Mojang or Microsoft. Fabric Loader and Fabric API
are separate projects under their own licenses (Apache-2.0); they are not bundled in the release
jar. The screenshots in `docs/screenshots/` show Minecraft's own textures and interface,
which belong to Mojang and are not covered by the MIT license.

NexTech takes gameplay inspiration from MrCrayfish's Device Mod, but it contains no code or
assets from it. All code, models and textures are original.
