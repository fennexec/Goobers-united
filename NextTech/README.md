# NexTech

An extensible technology framework mod for **Minecraft Java Edition 1.21.9** (Fabric):
devices with persistent identities, a graph-based FE energy system, simulated computer networks,
persistent data and automation. It is built so that other mods can add devices, capabilities
and services without modifying NexTech.

> **Status: 0.1.0-alpha.1, the first public alpha (2026-12-10).** Expect bugs, and back up your
> worlds. Milestones M0–M4 are complete
> and accepted; M5.1 and M5.2 are accepted. Under the deadline plan, M5.3–M5.5 were built as
> one playable increment: hidden network cables, routers, switches, wireless access points and
> terminals (see "Playing" below and [docs/NETWORK_SYSTEM.md §17.10](docs/NETWORK_SYSTEM.md)).
> The energy system (generator, battery, cables, lamp, switch, breaker) has worked since M3.
> Configuration GUIs do not exist yet: settings are commands. See [ROADMAP.md](ROADMAP.md).

![A small NexTech network: terminals, a switch, a router with an access point, and hidden cables shown as particles](docs/screenshots/nextech-network-overview.png)

## Installing

NexTech 0.1.0-alpha.1 was tested only on Minecraft 1.21.9 with Fabric Loader 0.20.1 and Fabric API
0.134.1+1.21.9, with Java 21 (client and dedicated server).

1. Install [Fabric Loader](https://fabricmc.net/use/) for Minecraft 1.21.9, on the client and,
   for multiplayer, on the server.
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) for 1.21.9 and
   `nextech-0.1.0-alpha.1.jar` into the `mods` folder. NexTech is needed on both sides in
   multiplayer.
3. Start the game. NexTech blocks and items are in the Redstone creative tab, and all are craftable.

## Playing: a first network

All blocks are craftable and in the Redstone creative tab.

1. **Network Cable** (16 from 6 copper ingots, 2 redstone and a gold nugget). Use it on a block to
   lay a cable *inside* that block (the block is not changed); use it on a network device or a
   block that already holds cable to lay it next to it. Sneak-use takes a cable out again. Cables
   are hidden: hold a cable to see them as cyan particles. A cable run links at most two
   directions per block (no branches: use a switch), at most 256 blocks long, and never loops.
2. **Router**: hands out addresses. Each of its six faces is its own subnet; it routes between them
   and to routers it is cabled to.
3. **Network Switch**: six ports joined together, for branching a run.
4. **Wireless Access Point**: cable it to the network; terminals without a cable within 64 blocks
   (same dimension) join it automatically. Its open network is named after it.
   The owner (or an operator) can rename the network with a renamed **Name Tag**, or secure it
   with a renamed **Paper** (the paper's name is the key).
5. **Terminal**: use it to see its address and ping every other terminal (replies with their
   round-trip time appear in chat). Sneak-use changes its redstone channel (0–15). A redstone
   pulse into a terminal makes every reachable terminal on the same channel light up and give a
   redstone pulse: a redstone link over the network. To join a secured network, use a Paper
   renamed to the key on the terminal.

6. **Network Analyzer**: use it on any block to see the cable inside it and, on a device, its
   status and where each port's cable leads.

Devices only connect through cable: two network blocks that merely touch are not connected.

Example: terminal — cable — router — cable — switch — cables — two terminals, plus an access point
cabled to the router for a terminal across the room.

## Known limitations (0.1.0-alpha.1)

- No GUIs: terminals report through chat, the analyzer and redstone only.
- Terminals get addresses only from a router; a network without one has no addresses.
- Wireless reaches terminals only, in the same dimension, within the access point's range
  (64 blocks; 8–256 with `/nextech net wifi <pos> range`).
- A terminal's ping or redstone signal reaches the nearest 64 online terminals (signals: only those
  on its channel).
- NexTech never keeps chunks loaded. Network blocks in unloaded chunks are offline until a player
  (or a vanilla force-load) loads them again; addresses survive unloads and restarts.
- The cable chunk index (`data/nextech_cable_chunks.idx` in each dimension) has a single copy. If it
  is damaged, new cables cannot be added there until an operator runs
  `/nextech cable reset-index confirm` (run it without `confirm` first: it explains the risk; the
  old file is kept as a `.bak-<time>` copy). Back up the world before a reset.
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
The release jar is `nextech-mod/build/libs/nextech-<version>.jar`. It bundles the API and core
libraries. See [docs/TESTING.md](docs/TESTING.md) for what each test covers.

The first build downloads Minecraft through Loom. That needs access to Mojang's servers
(`*.mojang.com`, `*.minecraft.net`) as well as `maven.fabricmc.net`.

## Repository layout

```
nextech-api/    public, loader-independent contracts (pure Java)
nextech-core/   domain logic: device registry, events, migrations, config (pure Java)
nextech-mod/    the Fabric mod: integration, persistence, content, client
design/         Blockbench sources (docs/ASSET_PIPELINE.md)
docs/           system documentation
scripts/        test automation
```
Dependency direction: `nextech-mod → nextech-core → nextech-api`.

## Documentation

- [ARCHITECTURE.md](ARCHITECTURE.md): overall design, modules, tick pipeline, risks
- [ROADMAP.md](ROADMAP.md): milestones and status
- [docs/DEVICE_API.md](docs/DEVICE_API.md): device and capability API, identity rules, compatibility policy
- [docs/DATA_SYSTEM.md](docs/DATA_SYSTEM.md): persistence, versioning, migration, recovery
- [docs/POWER_SYSTEM.md](docs/POWER_SYSTEM.md): FE energy system (model, allocation policy, performance)
- [docs/NETWORK_SYSTEM.md](docs/NETWORK_SYSTEM.md): simulated network design
- [docs/COMPUTER_SYSTEM.md](docs/COMPUTER_SYSTEM.md): computer and desktop architecture
- [docs/ASSET_PIPELINE.md](docs/ASSET_PIPELINE.md): Blockbench and asset conventions
- [docs/TESTING.md](docs/TESTING.md): test strategy, procedures and latest results

## Admin commands (permission level 2)

```
/nextech version | device stats | device list [page] | device info <uuid>
/nextech device at <pos> | device orphans | device purge-orphans | data quarantine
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
