<div align="center">

# 🌊 TIDES SMP

### Eight classes. One Art gauge. A survival server where every player is a Nightfarer.

![Minecraft](https://img.shields.io/badge/Minecraft-26.4-62B47A?style=for-the-badge)
![Fabric](https://img.shields.io/badge/Fabric-0.20.1-DBD0B4?style=for-the-badge)
![Java](https://img.shields.io/badge/Java-25-E76F00?style=for-the-badge)
![Licence](https://img.shields.io/badge/licence-CC0-2ea44f?style=for-the-badge)

<img src="docs/images/equipment-screen.png" alt="The Totem equipment screen" width="560">

*The equipment screen: Totem in the centre, Frames around it, upgrades on the left.*

</div>

---

## Contents

1. [What it is](#what-it-is)
2. [The eight classes](#the-eight-classes)
3. [How a fight works](#how-a-fight-works)
4. [Frames](#frames)
5. [Elixirs](#elixirs)
6. [Totem progression](#totem-progression)
7. [The wider SMP](#the-wider-smp)
8. [Controls](#controls)
9. [Commands](#commands)
10. [Configuration](#configuration)
11. [Install and run](#install-and-run)
12. [Build and test](#build-and-test)
13. [Project layout](#project-layout)
14. [Status](#status)
15. [Credits](#credits)

---

## What it is

**Tides SMP** is a Fabric mod for Minecraft **26.4** that turns a survival multiplayer server into a class
based power game. It is inspired by the *Nightfarers* of *Elden Ring: Nightreign*: the same kinds of effects,
with original names, and it still plays and looks like Minecraft.

Every player carries a **Totem** of one class. A class has:

| | Slot | Key | What it is |
|---|---|---|---|
| 🟦 | **Passive** | always on | The class's identity, such as a sword parry or faster bow draw. |
| 🟨 | **Skill** | `R` | A short-cooldown tool. |
| 🟥 | **Ultimate** | `V` | A powerful move that runs on the **Art gauge**. Two of them (the Avatar and Awakened forms) are meant to dominate a fight. |

Design goals: **PvP and PvE both viable**, readable at a glance, **server-authoritative** and safe in
multiplayer, and **everything tunable** from one JSON file.

> Tides SMP is an independent fan project. It is not affiliated with FromSoftware or Bandai Namco, and it
> contains none of their assets.

---

## The eight classes

| Class | Style | Passive | Skill (`R`) | Ultimate (`V`) |
|---|---|---|---|---|
| **Arbiter** | Counter / parry | **Keen Guard**: hold a sword to halve damage; raise it just before a blow to *parry* it completely and bank a charge (up to 5). Your next hit spends them all as knockback; at full charges you strike with a golden arc | none (the parry is the skill) | **Primal Aspect** |
| **Bulwark** | Defence / protection | **Iron Stance** | **Windburst**: throw a gale where you aim; it stays put, drags and damages enemies for 3 s | **Sanctuary Dive**: tap `V` to smash for massive damage, or hold through the landing to make a no-damage sphere that follows you |
| **Drifter** | Mobility / grapple | **Second Wind**: cheat death once | **Grapple Claw**: drag any creature to you; bosses drag *you* to them; no fall damage until you land | **Siege Spike** |
| **Mirage** | Evasion / stealth | Evasive footwork | **Twin Step**, **Echo** (replay the last 5 s of damage you took, in full, through armour) and **Vanishing Act** (invisible, hidden from other players, mobs lose you) | **Vanishing Act** window |
| **Marauder** | Brawler / resolve | Resolve | **Counterpunch** wind-up | **Grave Banner**: a sphere that follows you, +15% damage for allies, damage over time to enemies |
| **Farsight** | Ranged / marking | **Keen Eye**: arrows hit harder and bows and crossbows charge faster as your stage rises | **Mark Dash** | **Piercing Shot**: a 5 block wide beam, its edges marked in particles |
| **Hermit** | Spells / brand | **Residue**: pips (max 3) | **Cocktail**: a bolt whose effect depends on your residue: 1 burns, 2 chills and slows, 3 shocks, weakens and chains lightning | **Threaded Pages**: threaded enemies share damage, allies heal, damage is reflected |
| **Wraith** | Summons / return | **Necromancy**: slain creatures sometimes rise for you | **Call the Fallen**: summon your pool of up to 5 captured creatures, with their gear; press again to recall. Press `C` to *capture* a hostile creature so that it joins the pool on death | **Immortal March**: you and allies cannot die for a while |

Numbers (cooldowns, durations, radii) are all in [the config](#configuration).

---

## How a fight works

- **Art gauge (Resonance).** It fills passively and from fighting: hits, being hit, kills. When it is full the
  next ability is *charged* (stronger) and spends the gauge. It charges faster when you are low on health.
  Game rules `tides:charge_speed` (percent) and `tides:lifesteal` change the pace and the heart rule.
- **Cooldowns** are per ability and shown on the HUD. Creative mode skips them.
- **Wounds.** Dying to another player wounds you: slower cooldowns and slower gauge. Cure a wound with **Ash of
  Mending** at the Totem Shrine that holds your Totem.
- **No downed state.** You die when your health reaches zero.
- **Zones are spheres.** Sanctuary and the Grave Banner are measured in 3D around the caster, so height matters.
- **The HUD** shows an icon slot for each ability with its cooldown. Charge counts (parry charges, residue) are
  small pips above the crosshair, or over the slot.

---

## Frames

Frames are crafted items that sit in three slots around your Totem. **Each Frame carries one effect and works
only for the class it was made for** (the tooltip says which). Every recipe is shapeless: *a diamond, an
amethyst shard and two items that suit the class*.

| Class | Frame | Effect (default numbers) |
|---|---|---|
| Arbiter | **Gilded Shoot** | Sword hits heal 1 HP |
| Arbiter | **Hungering Blade** | Sword hits +25% damage, each hit costs 1 HP |
| Bulwark | **Bastion Peg** | Skill cooldowns at 70% |
| Bulwark | **Thornward Brooch** | Reflect 30% of damage taken |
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

## Totem progression

1. **You join** and receive a random Totem, already equipped. A **Rune of Fate** rerolls it.
2. **Seed of Life** unlocks the Skill (Stage II). **Demon Heart** unlocks the Ultimate (Stage III).
3. **Soul of the End** with an Ultimate Totem takes you to the Avatar form (Stage IV).
4. The Totem stays with you when you die. Fighting locks the equipment screen for a while.
5. **Totem Shrine** (craft and place, three blocks tall): leave your Totem in it to charge a **Domain**. Within 64
   blocks of the shrine, that Totem is stronger.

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
| `G` | Open the Totem screen |
| `R` | Skill |
| `V` | Ultimate |
| `C` | Wraith: capture the creature you look at |
| `Y` | HUD: charge pips above the crosshair / over the slot |
| `U` | HUD: hide |
| `I` | HUD: charges only |

HUD choices are saved in `config/tides-client.json`.

---

## Commands

### Players: `/totem`

| Command | Does |
|---|---|
| `/totem` | Open the equipment screen |
| `/totem info` | Your class, stage, gauge, wounds and Frames |
| `/totem frames` | Worn Frames and what they do (red = not for your class) |
| `/totem cooldowns` | What is on cooldown and for how long |
| `/totem skill` / `/totem ultimate` | Same as `R` / `V` |

### Operators: `/tides`

A trailing `[targets]` (a player or selector) defaults to yourself.

| Command | Does |
|---|---|
| `/tides class <targets> <class> [1-3]` | Equip a class at a stage |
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

Class names, Frame names and config paths tab-complete. `/tidesfx play <effect> <target>` previews a visual effect.

---

## Configuration

Server settings live in `config/tides.json`, written on first start and read on server start (or by
`/tides config reload`). Missing values use the defaults, and a broken file is left alone and replaced by the
defaults in memory. The sections:

| Section | Holds |
|---|---|
| `classes` | Every cooldown, duration and radius for the eight classes, the elixirs and the Wraith's pool |
| `frames` | The numbers behind each Frame |
| `resonance` | Gauge size, passive and hit gains, comeback bonus, drain |
| `wounds` | How many wounds, how much they slow things |
| `combat` | How long fights lock the equipment screen |
| `lifesteal` | Hearts, caps, cooldowns and anti-farm rules |
| `domain` | Shrine charge time and range |

Example: `/tides config set classes.spirit 30` makes Call the Fallen a 30 second cooldown, saved immediately.

---

## Install and run

**Requirements:** Minecraft **26.4**, [Fabric Loader](https://fabricmc.net/use/) 0.20.1 or newer, and
[Fabric API](https://modrinth.com/mod/fabric-api) 0.169.4+26.4. GeckoLib is bundled in the jar.

- **Players:** put the mod jar in `mods/`.
- **Server:** put the same jar and Fabric API in the server's `mods/` folder. Everyone who joins needs the mod.
- **Textures:** the item, HUD and menu art are normal resource-pack files under
  `src/main/resources/assets/tides/textures/`, so a resource pack can replace any of them.

---

## Build

You need **JDK 25**.

```sh
./gradlew build              # compile, unit tests and the server game tests
./gradlew runServer          # a development server (accept the EULA in run/server/eula.txt)
./gradlew runClient          # a development client
./gradlew runClientGameTest  # client tests with screenshots
```

The jar is written to `build/libs/`. In game, an operator can run `/tides course` for a walkable course of
signed test stations and `/tides kit` for every test item.

---

## Project layout

```
TIDES-SMP/
├── src/main/java/dev/grimm/tides/
│   ├── patron/         classes and abilities, Art gauge, wounds, elixirs
│   ├── frame/          crafted Frames and their effects
│   ├── command/        /totem and /tides
│   ├── config/         tides.json
│   ├── equipment/      the Totem and Frame slots
│   ├── domain/ block/  the Totem Shrine and Domains
│   ├── lifesteal/ ally/ contract/
│   ├── vfx/            data-driven effects
│   └── mixin/          damage, targeting, bow speed, visibility
├── src/client/         HUD, keys, screens, rendering
├── src/gametest/       server and client game tests
├── src/main/resources/ textures, lang, models, recipes, effect definitions
└── docs/               Lifesteal rules
```

---

## Status

Working and covered by automated tests: all eight classes, the Art gauge, wounds, Domains, Lifesteal, Frames,
elixirs, commands and the config. **Not yet done:** Frame effects that change the abilities themselves, and
final art for the effects (rings and particles stand in for hand-made models). The Frames and the newest
commands have automated tests only and have not been played through by hand.

## Credits

Created by **Grimm**. Inspired by *Elden Ring: Nightreign* (FromSoftware). Built on Fabric, Fabric API and GeckoLib.
Released under **CC0**: see [LICENSE](LICENSE).
