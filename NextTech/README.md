# NexTech

An extensible technology framework mod for **Minecraft Java Edition 1.21.9** (Fabric):
devices with persistent identities, a graph-based FE energy system, simulated computer networks,
persistent data and automation. It is built so that other mods can add devices, capabilities
and services without modifying NexTech.

> **Status: pre-alpha (milestones M0–M3 complete and accepted; M4 complete, accepted and formally
> closed; M5 design approved, implementation not started).** The build, the device identity
> system, persistence, the test infrastructure and the FE energy engine work, and energy is
> connected to the world (M3). The network engine is implemented and benchmarked to 10 000 devices
> and 1 000 routers (M4.1 device identities and IPv4 addressing, M4.2 connections and network
> membership, M4.3 routing between networks, M4.4 messages and access control, M4.5 persistence,
> lifecycle and events, M4.6 benchmarks and stress tests). It is **not in the game yet**: there are no network
> blocks, and devices cannot use the network in game until M5. See [ROADMAP.md](ROADMAP.md).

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
```

## Configuration

`config/nextech.json` is created on first start. Every key is documented inside the file.
Invalid values fall back to defaults with a warning, unknown keys are kept, and a file that
can't be parsed is renamed rather than overwritten.

## License

**No license has been chosen yet.** All rights are reserved until the project owner picks
one (see [LICENSE](LICENSE)). `fabric.mod.json` declares `LicenseRef-All-Rights-Reserved`
until then. This needs a decision before any public release.

NexTech takes gameplay inspiration from MrCrayfish's Device Mod, but it contains no code or
assets from it. All code, models and textures are original.
