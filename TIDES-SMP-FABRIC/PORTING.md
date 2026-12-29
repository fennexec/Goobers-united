# What changed in the Minecraft 1.21.9 Fabric port

This folder is [`TIDES-SMP`](../TIDES-SMP) (Fabric, Minecraft 26.4, Java 25), ported to **Minecraft 1.21.9** and
**Java 21** from commit `4417cb0`. The abilities, Frames, recipes, commands, config file, item IDs and saved field
names are the same. Only the differences are listed here.

## What a player or server owner notices

| | Original (26.4) | This port (1.21.9) |
|---|---|---|
| **Java** | 25 | 21 |
| **Fabric API** | 0.169.4+26.4 | 0.134.1+1.21.9 |
| **GeckoLib** (bundled) | 5.6-alpha-1 | 5.3-alpha-3, with its version check changed |
| **Elixirs** | A right click does nothing (from reading the code; not tried in game) | Hold right click to drink; leaves a glass bottle |
| **Vanilla game rules** | `spawn_mobs`, `advance_time`, ... | `doMobSpawning`, `doDaylightCycle`, ... |

- **Elixirs are the one deliberate gameplay change.** The README always said they are drunk and leave a bottle,
  but the item had nothing that made it drinkable.
- `/gamerule tides:lifesteal` and `/gamerule tides:charge_speed` keep their names.
- **Worlds do not carry over.** Minecraft cannot open a 26.4 world in 1.21.9.

## What works differently inside

- **Saved data.** Minecraft 26.4 creates the folder `data/tides/` when it saves; 1.21.9 does not, so allies,
  contracts, hearts and the Mythic record would have been lost on every restart. `DimensionDataStorageMixin`
  creates the folder first. It is the only mixin that stops the game if it cannot be applied.
- **Sword guard (Arbiter).** 1.21.9 sets up item components before tags exist, so swords are recognised by how they
  are made (`Arbiter.madeAsSword`) instead of by the `swords` tag. Who may guard still goes by the tag.
- **Effect models.** Fabric API for 1.21.9 has no world rendering events. `LevelRendererMixin` draws the models.
- **Camera shake** hooks `Camera.setup`, because 1.21.9 has no `Camera.update`.
- **Abilities menu.** Rewritten for the 1.21.9 screen methods; it now draws the item tooltips itself.
- **GeckoLib** has no 1.21.9 release. `libs/` holds the 1.21.10 build with one line of its `fabric.mod.json`
  changed. See [tools/geckolib/README.md](tools/geckolib/README.md).
- **Everything else** is the older name or form of the same thing: `Identifier` is `ResourceLocation`,
  `GuiGraphicsExtractor` is `GuiGraphics`, game rules, commands, networking and so on.

## Build, tests and tools

- Uses `net.fabricmc.fabric-loom-remap` with Mojang's mappings, because 1.21.9 is still obfuscated.
- New game test `elixirsAreDrunkWithARightClick`, and a new item tooltip screenshot in the client game test.
- The test window is placed with GLFW instead of SDL.
- `tools/multiplayer`: the driver referred to Totem classes that no longer exist and did not compile. Repaired.
- Pack formats: resource pack 69, data pack 88.

## What was tested

- 71 unit tests, 117 server game tests and the client game test pass, and its screenshots were looked at.
- The tests also passed once with every mixin made strict, so all of them really apply.
- The release jar ran on a dedicated server and a client outside the development environment.
- Two players' allies, contract, hearts, abilities and Frame were still there after a server restart.

**Not tested:** singleplayer, Windows and macOS, other mods, and long play sessions.
