# Playing TIDES locally

Run these from the project folder, each in its own terminal. They work from fish too.

```sh
scripts/dev-server.sh        # 1. server; wait for "Done"
scripts/dev-client.sh alice  # 2. first player, joins automatically
scripts/dev-client.sh bob    # 3. optional second player
```

The first server start asks you to accept the Minecraft EULA. Add `--menu` after the player name
to start a client at the title screen instead of joining.

Type `stop` in the server terminal to shut down cleanly. `op Alice` gives Alice operator commands.

Without the scripts: `./gradlew runServer`, `./gradlew runClient`, `./gradlew runClient2`, and add
`-Pconnect=localhost:25565` to a client to join on startup. `runServer` needs `eula=true` in
`run/server/eula.txt`.

After changing code, restart the server and clients; Gradle rebuilds on launch.

## In game

**Abilities:** craft a **Glyph** and right-click it to learn its ability for good (the first of each kind
goes straight into its slot). `G` or `/abilities` opens the abilities menu: click a learned ability to
choose it, click it again to take it out. One passive, one skill (`R`), one ultimate (`V`), from any
patrons. `R` / `V` (or `/abilities skill|ultimate`) use them; the slots bottom right show cooldowns and
the gauge. Abilities stay through death. Fighting seals the menu (30 s on the dev server).
Shortcut for testing: `/tides class @s <patron>` learns and chooses a patron's three.

**Recipes** (the recipe book shows them): the 23 Glyphs, the sixteen Frames, the two elixirs and Ash of
Mending.

In the abilities menu, hover an ability to read what it does. Creative mode skips cooldowns.

**Test course** (operators): `/tides course` builds twelve signed stations east of where you stand
(Resonance, each patron, a two-player duel, wounds, Lifesteal, Frames). `/tides kit`
adds test items to your inventory, `/tides reset` clears timers, wounds and Resonance, `/tides wounds <0-3>` and `/tides resonance <n|fill>` set them (add a player at the end). Rebuilding replaces the course and its dummies.

**Test kit** (operators): `/function test:kit` (clears your inventory), `test:setup`, `test:dummies`.
The datapack is `tools/testkit/`; copy it to `<world>/datapacks/testkit` in a new world.

**Resonance:** fighting fills the Art gauge (it shows in the ultimate's slot); when it is full your next
ability is charged (stronger), and using a skill makes the following ultimate *Primed*.
**Wounds:** dying to a player wounds you (slower abilities). Using an **Ash of Mending** heals one.
**Lifesteal** is `/gamerule tides:lifesteal true|false`.

**Hearts:** PvP kills move a heart. `/hearts`; rules in [docs/LIFESTEAL.md](docs/LIFESTEAL.md).

**Settings** are in `run/server/config/tides.json`; delete it to get the short development values
back. Release defaults apply where no file exists.

**Allies:** `/ally request|accept|deny|remove <player>` and `/ally list`.

**Contracts:** everything can be done with `/contract`; anyone can read any contract.

```
/contract create <title>
/contract invite|uninvite|witness <id> <player>
/contract term|consequences|condition <id> <text>     /contract removeterm <id> <number>
/contract duration <id> <30m|12h|7d>
/contract view <id>                                    /contract list [all]
/contract accept <id> <revision>                       (revision is shown by view)
/contract decline|withdraw <id>
/contract change addterm|removeterm|consequences|condition|duration <id> <value>
/contract conclude <id> fulfilled|broken|expired
/contract agree <id> <revision>                        /contract reject <id>
```
An active contract changes only when every participant agrees.

Players can be named while offline once they have joined the world.

## Visual effects

`/tidesfx play tides:<patron>/<moment> <target>` (operators) previews one. See
[docs/VISUAL_ASSETS.md](docs/VISUAL_ASSETS.md).

## Tests

```sh
./gradlew build              # unit tests and the server game tests
./gradlew runClientGameTest  # a client and a dedicated server: the abilities menu, the HUD and every patron's
                             # skill and ultimate with their particles; saves screenshots
```

The window opens on the second monitor (`-Dtides.monitor=secondary`, the default; `primary` or a 1-based
number also work); pass it to the game with `JAVA_TOOL_OPTIONS=-Dtides.monitor=primary ./gradlew runClientGameTest`.
With the default the test stops if the window is on the primary monitor, so use `primary` if you have only one.
Screenshots are in `build/run/clientGameTest/screenshots/`.
```

Two real clients driven by scripts: [tools/multiplayer/](tools/multiplayer/README.md).

## Data

| Folder | Contents |
|---|---|
| `run/server/` | dev server, its world and `server.properties` |
| `run/client/` | Alice's settings, logs and singleplayer worlds |
| `run/client2/` | Bob's |
| `build/run/` | automated test worlds |

World data is in `run/server/world/data/tides/` (`allies.dat`, `contracts.dat`, `mythics.dat`,
`lifesteal.dat`); abilities, Frames and cooldowns are stored with each player. Delete a folder to start it fresh.

`run/` is ignored by Git. **Never put a production world there.** The dev server runs in offline
mode (anyone can use any name), so it listens on `127.0.0.1` only; do not copy its
`server.properties` to a real server.

## Config: times and lengths

`config/tides.json` is written on first start and read when a server starts. Under `"classes"` every
cooldown and effect length of the abilities is a number in **seconds** (fractions work), for example
`windburst` (Windburst cooldown), `galeSeconds`, `parryWindow`, `bannerSeconds`, `callSeconds`,
`marchSeconds`; `unbreakableShield` keeps axes from disabling the Iron Stance's shield. Under `"resonance"` are the Art gauge's numbers, under `"wounds"` the wound rules, and the
`tides:charge_speed` and `tides:lifesteal` game rules scale charging and Lifesteal. Delete a line to get its
default back. `build.gradle` writes short timers for the dev server (only if the file does not exist yet).

## Ability display keys (client only)

`Y` moves the charge counts (Arbiter parry charges, Hermit residue) between above the crosshair (default,
small) and over the passive slot. `U` hides the whole ability display. `I` shows only the charges. All three
are rebindable under Controls, and the choice is saved in `config/tides-client.json`.

## Commands

Players: `/abilities` (the menu), `/abilities info|frames|cooldowns`, `/abilities skill|ultimate` (same as R / V;
also `utility` / `active`). Operators may add a player to `info|frames|cooldowns`.

Operators, `/tides ...` (a trailing `[targets]` defaults to yourself):
`class <targets> <patron>`, `learn|forget <targets> <ability>|all`, `equip <targets> <ability>`,
`frame <targets> give <effect>|clear`, `cooldown`, `resonance <n>|fill`,
`wounds <0-3>`, `reset`, `kit`, `course`, `config reload|get <path>|set <path> <value>` (set saves the file and
applies at once; paths tab-complete). `/tidesfx play` previews a visual effect.
Code: `command/Cmd` (shared helpers), `PlayerCommands`, `AdminCommands`.
