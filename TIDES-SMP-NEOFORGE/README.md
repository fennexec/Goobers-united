<div align="center">

# 🌊 TIDES SMP

### Eight patrons, twenty-three abilities, one Art gauge. Choose any three and make them yours.

![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1-62B47A?style=for-the-badge)
![NeoForge](https://img.shields.io/badge/NeoForge-21.1-DBD0B4?style=for-the-badge)
![Java](https://img.shields.io/badge/Java-21-E76F00?style=for-the-badge)
![Licence](https://img.shields.io/badge/licence-CC0-2ea44f?style=for-the-badge)

<img src="docs/images/abilities-menu.png" alt="The abilities menu" width="560">

*The abilities menu: every ability (a column for each patron), the three chosen, and the Frame slots.*

</div>

---

## Contents

1. [What it is](#what-it-is)
2. [The eight patrons](#the-eight-patrons)
3. [How a fight works](#how-a-fight-works)
4. [Frames](#frames)
5. [Elixirs](#elixirs)
6. [Learning abilities](#learning-abilities)
7. [The wider SMP](#the-wider-smp)
8. [Controls](#controls)
9. [Commands](#commands)
10. [Configuration](#configuration)
11. [Compatibility](#compatibility)
12. [Install and run](#install-and-run)
12. [Build and test](#build-and-test)
13. [Project layout](#project-layout)
14. [Status](#status)
15. [Credits](#credits)

---

## What it is

**Tides SMP** is a NeoForge mod for Minecraft **1.21.1** that turns a survival multiplayer server into an
ability-based power game. It is inspired by the *Nightfarers* of *Elden Ring: Nightreign*: the same kinds of
effects, with original names, and it still plays and looks like Minecraft. (This is the NeoForge port; the
Fabric version for 26.4, with Totem classes, is kept separately.)

Every ability is learned from its **Glyph**, a crafted item, and stays learned. A player chooses three, from any
patrons they like:

| | Slot | Key | What it is |
|---|---|---|---|
| 🟦 | **Passive** | always on | Such as a sword parry, a shield no axe can disable, or a faster bow draw. |
| 🟨 | **Skill** | `R` | A short-cooldown tool. |
| 🟥 | **Ultimate** | `V` | A powerful move that runs on the **Art gauge**. |

Design goals: **PvP and PvE both viable**, readable at a glance, **server-authoritative** and safe in
multiplayer, and **everything tunable** from one JSON file.

> Tides SMP is an independent fan project. It is not affiliated with FromSoftware or Bandai Namco, and it
> contains none of their assets.

---

## The eight patrons

Each patron's tradition offers a passive, a skill and an ultimate (the Arbiter has no skill: its parry lives in
its passive). Any ability works on its own and with any others: a Bulwark passive, a Drifter skill and a Wraith
ultimate is a fine set.

| Patron | Style | Passive | Skill (`R`) | Ultimate (`V`) |
|---|---|---|---|---|
| **Arbiter** | Counter / parry | **Keen Guard**: hold a sword to halve damage; raise it just before a blow to *parry* it completely and bank a charge (up to 5). Your next hit spends them all as knockback; at full charges you strike with a golden arc | none (the parry is its skill) | **Primal Aspect**: +50% damage, and every blow cleaves, for 20 s |
| **Bulwark** | Defence / protection | **Iron Stance**: a blocked blow gives Resistance for 4 s; axes cannot disable your shield | **Windburst**: throw a gale where you aim; it stays put, drags and damages enemies for 3 s | **Sanctuary Dive**: tap `V` to smash for massive damage, or hold through the landing to make a no-damage sphere that follows you |
| **Drifter** | Mobility / grapple | **Second Wind**: cheat death once in 10 minutes | **Grapple Claw**: drag any creature to you; bosses drag *you* to them; no fall damage until you land | **Siege Spike**: an explosive stake where you aim |
| **Mirage** | Evasion / stealth | **Twin Step**: faster, and a creature's blow is slipped entirely (two charges) | **Echo**: replay all the damage you dealt in the last 5 s, through armour | **Vanishing Act**: you and allies nearby vanish: invisible, hidden from other players, and mobs lose you |
| **Marauder** | Brawler / resolve | **Thick Skin**: more health and knockback resistance | **Counterpunch**: wind up (you cannot be moved or killed and take half damage), then a huge punch that stuns | **Grave Banner**: a sphere that follows you, +15% damage for allies, damage over time to enemies |
| **Farsight** | Ranged / marking | **Keen Eye**: arrows hit harder and bows and crossbows charge faster | **Mark Dash**: dash through enemies and mark them (+10% damage taken) | **Piercing Shot**: a 5 block wide beam, its edges marked in particles |
| **Hermit** | Spells / brand | **Residue**: light on your feet | **Cocktail**: gathers residue (max 3) from enemies hurt near you; the bolt's effect depends on it: 1 burns, 2 chills and slows, 3 shocks, weakens and chains lightning | **Threaded Pages**: threaded enemies share damage, allies heal, damage is reflected |
| **Wraith** | Summons / return | **Necromancy**: slain creatures sometimes rise for you | **Call the Fallen**: summon your pool of up to 5 captured creatures, with their gear; press again to recall. With it chosen, press `C` to *capture* a hostile creature so that it joins the pool on death | **Immortal March**: you and allies cannot die for a while |

Numbers (cooldowns, durations, radii) are all in [the config](#configuration).

---

## How a fight works

- **Art gauge (Resonance).** It fills passively and from fighting: hits, being hit, kills. When it is full the
  next ability is *charged* (stronger) and spends the gauge. It charges faster when you are low on health.
  Game rules `tidesChargeSpeed` (percent) and `tidesLifesteal` change the pace and the heart rule.
- **Cooldowns** are per ability and shown on the HUD. Creative mode skips them.
- **Wounds.** Dying to another player wounds you: slower cooldowns and slower gauge. Using an **Ash of
  Mending** closes one.
- **No downed state.** You die when your health reaches zero.
- **Zones are spheres.** Sanctuary and the Grave Banner are measured in 3D around the caster, so height matters.
- **The HUD** shows an icon slot for each ability with its cooldown. Charge counts (parry charges, residue) are
  small pips above the crosshair, or over the slot.

---

## Frames

Frames are crafted items that sit in the three Frame slots of the abilities menu. **Each Frame carries one
effect and works only while you have an ability of the patron it was made for chosen** (the tooltip says which). Every recipe is shapeless: *a diamond, an
amethyst shard and two items that suit the class*.

| Class | Frame | Effect (default numbers) |
|---|---|---|
| Arbiter | **Gilded Shoot** | Sword hits heal 1 HP |
| Arbiter | **Hungering Blade** | Sword hits +25% damage, each hit costs 1 HP |
| Bulwark | **Bastion Peg** | Skill cooldowns at 70% |
| Bulwark | **Thornward Brooch** | Reflect 30% of the damage your shield blocks |
| Drifter | **Tide Tear** | Art gauge charges 40% faster |
| Drifter | **Rending Fang** | Melee hits wither the target |
| Mirage | **Dewdrop Coin** | Slow health regeneration |
| Mirage | **Veiled Medal** | +15% damage |
| Hermit | **Hollow Bone** | +3 hearts of maximum health |
| Hermit | **Wilted Vial** | Hits poison the target |
| Marauder | **Ashen Claw** | Kills heal 4 HP |
| Marauder | **Frayed Cord** | After taking a hit, +25% damage for 5 s |
| Farsight | **Adder Quiver** | Arrows poison the target |
| Farsight | **Fletcher's Edge** | Arrows +15% damage |
| Wraith | **Faded Portrait** | Kills add 25 to the Art gauge |
| Wraith | **Mourner's Brush** | +8% damage per servant out |

More Frames, including effects that change the abilities themselves, are planned.

---

## Elixirs

| Elixir | Recipe | Effect |
|---|---|---|
| **Resonance in a Bottle** | glass bottle, amethyst shard, glowstone dust, redstone | Cooldowns at 70% for 5 minutes |
| **Attuned Soul** | glass bottle, soul sand, ender pearl, amethyst shard | Art gauge charges 50% faster for 5 minutes |

Both leave an empty bottle. Percentages and durations are in the config.

---

## Learning abilities

1. **Craft a Glyph** (the recipe book shows them): a book for a passive, a golden apple for a skill or a nether
   star for an ultimate in the middle, with two of the patron's own materials around it.
2. **Use it** (right-click): you learn that ability for good and the Glyph is used up. The first ability of each
   kind goes straight into its slot.
3. **Choose** in the abilities menu (`G`): click any learned ability to put it in its slot, and click it again
   to take it out. One passive, one skill, one ultimate, from any patrons. Fighting seals the menu for a while.
4. **Abilities stay** through death. The Frames drop, unless the world keeps inventories.

---

## The wider SMP

| System | What it does | Docs |
|---|---|---|
| **Lifesteal** | PvP kills move a heart, with limits against farming (pair cooldowns, daily caps, same-address block, new-player protection, combat-log penalty). `/hearts` | [docs/LIFESTEAL.md](docs/LIFESTEAL.md) |
| **Allies** | Allies cannot hurt each other with class abilities and share buffs. `/ally request\|accept\|deny\|remove <player>`, `/ally list` | |
| **Contracts** | Player-made written agreements, readable by anyone. `/contract ...` | |
| **Wounds** | The price of dying to a player; see above | |

---

## Controls

All keys are rebindable in *Options → Controls → Tides*.

| Key | Action |
|---|---|
| `G` | Open the abilities menu |
| `R` | Skill |
| `V` | Ultimate |
| `C` | With Call the Fallen chosen: capture the creature you look at |
| `Y` | HUD: charge pips above the crosshair / over the slot |
| `U` | HUD: hide |
| `I` | HUD: charges only |

HUD choices are saved in `config/tides-client.json`.

---

## Commands

### Players: `/abilities`

| Command | Does |
|---|---|
| `/abilities` | Open the abilities menu |
| `/abilities info` | Your chosen abilities, how many you know, gauge, wounds and Frames |
| `/abilities frames` | Worn Frames and what they do (red = no ability of its patron chosen) |
| `/abilities cooldowns` | What is on cooldown and for how long |
| `/abilities skill` / `/abilities ultimate` | Same as `R` / `V` |

### Operators: `/tides`

A trailing `[targets]` (a player or selector) defaults to yourself.

| Command | Does |
|---|---|
| `/tides class <targets> <patron>` | Learn and choose a patron's three abilities |
| `/tides learn <targets> <ability>` / `all` | Learn one ability, or every one |
| `/tides forget <targets> <ability>` / `all` | Forget one ability, or every one |
| `/tides equip <targets> <ability>` | Learn an ability if needed and put it in its slot |
| `/tides frame <targets> give <effect>` / `clear` | Give a Frame into a free slot, or take them out |
| `/tides cooldown [targets]` | Clear cooldowns |
| `/tides resonance <n\|fill> [targets]` | Set the Art gauge |
| `/tides wounds <0-3> [targets]` | Set wounds |
| `/tides reset [targets]` | Clear timers, wounds, gauge and effects; heal |
| `/tides kit [targets]` | Test items, Frames and elixirs |
| `/tides course` | Build the signed test course |
| `/tides config reload` | Reload `config/tides.json` |
| `/tides config get <path>` | Read one setting |
| `/tides config set <path> <value>` | Change a setting, save and apply it at once |

Patron names, ability IDs (such as `tides:bulwark/windburst`), Frame names and config paths tab-complete. `/tidesfx play <effect> <target>` previews a visual effect.

---

## Configuration

Server settings live in `config/tides.json`, written on first start and read on server start (or by
`/tides config reload`). Missing values use the defaults, and a broken file is left alone and replaced by the
defaults in memory. The sections:

| Section | Holds |
|---|---|
| `classes` | Every cooldown, duration and radius of the abilities, the elixirs and the Wraith's pool |
| `frames` | The numbers behind each Frame |
| `resonance` | Gauge size, passive and hit gains, comeback bonus, drain |
| `wounds` | How many wounds, how much they slow things |
| `combat` | How long fights seal the abilities menu |
| `lifesteal` | Hearts, caps, cooldowns and anti-farm rules |

Example: `/tides config set classes.spirit 30` makes Call the Fallen a 30 second cooldown, saved immediately.

---

## Compatibility

- **Namespaced:** every item, block, recipe, attachment, game rule and tag is under `tides:`.
- **Gentle mixins:** no `@Overwrite` or `@Redirect`. The mixins only add small injections (damage, targeting,
  bow draw speed, slot rules, visibility), and all are set to *not crash* if another mod changes the method they
  hook; the feature is skipped and a warning is logged instead.
- **NeoForge events** are used wherever one exists (damage, death, ticks, commands, attachments), through a small
  Fabric-style layer in `platform/` that keeps the code close to the Fabric version.
- **GeckoLib** is bundled; if you also install it, NeoForge uses the newer copy.
- **Commands:** `/abilities`, `/tides`, `/hearts`, `/ally` and `/contract` are plain top-level names. If another mod
  registers the same name, Brigadier merges the two trees, so check for clashing subcommands.
- **Ender chests, bundles and shulker boxes** refuse Mythic items; a mod that adds its own storage may need to
  respect the `tides:mythics` item tag.
- **Not tested** with other mods. Only GeckoLib has been run alongside it.

---

## Install and run

**Requirements:**

| Dependency | Version | You install it? |
|---|---|---|
| [Minecraft: Java Edition](https://www.minecraft.net/en-us/store/minecraft-java-bedrock-edition) | 1.21.1 | yes |
| [Java](https://adoptium.net/) | 21 or newer | yes (the launcher usually brings it) |
| [NeoForge](https://neoforged.net/) ([source](https://github.com/neoforged/NeoForge)) | 21.1.268 or newer (the 21.1 line) | yes |
| [GeckoLib](https://modrinth.com/mod/geckolib) ([source](https://github.com/bernie-g/geckolib)) | bundled version | no, it is bundled in the jar; if you also install it, NeoForge uses the newer copy |

This is the NeoForge build; the Fabric build for Minecraft 26.4 is in `TIDES-SMP` in the same repository.

- **Jar:** download `tides-smp-neoforge-1.21.1-0.1.0-alpha.1.jar` from the [release page](https://github.com/fennexec/Goobers-united/releases/tag/tides-v0.1.0-alpha.1-glyphs) ([all releases](https://github.com/fennexec/Goobers-united/releases)), or build it with `./gradlew build` (see below).
- **Players:** put the mod jar in `mods/` of a NeoForge 1.21.1 profile.
- **Server:** put the same jar in a NeoForge 1.21.1 server's `mods/` folder. Everyone who joins needs the mod.
- **Textures:** the item, HUD and menu art are normal resource-pack files under
  `src/main/resources/assets/tides/textures/`, so a resource pack can replace any of them.

---

## Build

You need **JDK 21** (Gradle downloads one if it is missing).

```sh
./gradlew build              # compile, unit tests and the server game tests
./gradlew runServer          # a development server (accept the EULA in run/server/eula.txt)
./gradlew runClient          # a development client
./gradlew runTestServer      # the screenshot tour: a fresh flat server on 127.0.0.1:25566
./gradlew runTestClient      # ... and the scripted client that joins it (see DEVELOPMENT.md)
```

The jar is written to `build/libs/`. In game, an operator can run `/tides course` for a walkable course of
signed test stations and `/tides kit` for every test item.

---

## Project layout

```
TIDES-SMP/
├── src/main/java/dev/grimm/tides/
│   ├── ability/        the ability registry, each player's loadout, Glyphs
│   ├── patron/         patrons and their abilities, Art gauge, wounds, elixirs
│   ├── frame/          crafted Frames and their effects
│   ├── command/        /abilities and /tides
│   ├── config/         tides.json
│   ├── equipment/      the abilities menu and the Frame slots
│   ├── lifesteal/ ally/ contract/
│   ├── vfx/            data-driven effects
│   ├── client/         HUD, keys, screens, effect rendering
│   ├── platform/       the Fabric-style layer over NeoForge
│   └── mixin/          damage, targeting, bow speed, guards, visibility
├── src/gametest/       the game tests and test-only content (mod "tides_test")
├── src/devtools/       development-only client helpers (mod "tides_devtools", never in the jar)
├── src/main/resources/ textures, lang, models, recipes, effect definitions
└── docs/               Lifesteal rules
```

---

## Status

Working and covered by automated tests: all twenty-three abilities, learning and choosing them, the Art gauge,
wounds, Lifesteal, Frames, elixirs, commands and the config. The abilities menu, HUD and effects have been
checked in a real client. **Not yet done:** Frame effects that change the abilities themselves, and
final art for the effects (rings and particles stand in for hand-made models). The Frames and the newest
commands have automated tests only and have not been played through by hand.

## Credits

Created by **Grimm**. Inspired by *Elden Ring: Nightreign* (FromSoftware). Built on NeoForge and GeckoLib.
Released under **CC0**: see [LICENSE](LICENSE).
