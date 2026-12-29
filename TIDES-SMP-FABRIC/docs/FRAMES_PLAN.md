# Plan: Nightreign relic effects as Frames

Plan only, nothing built. Builds on `docs/RELICS_RESEARCH.md`. Class mapping: Wylder = Drifter, Guardian =
Bulwark, Duchess = Mirage, Recluse = Hermit, Ironeye = Farsight, Raider = Marauder, Revenant = Wraith,
Executor = Arbiter.

## Rule applied: no debuffs

Left out entirely:
1. **Demerits** (the downside half of every Deep of Night effect): HP loss, lowered stats, "damage taken
   causes a status buildup", "Ultimate Art charging impaired", and so on.
2. **Effects that inflict a status on enemies** (Wylder blood loss, Ironeye poison, Raider "reduce enemy
   attack", Ironeye "heavy poison"). Say so if you want those back; most would be easy.
3. **Self-cost effects** (Executor "attacking drains HP", Recluse "suffer blood loss", Revenant "spend own HP").

Also left out because the game has nothing to attach them to: tears, aromatics, perfume arts, "dormant power",
weapon-skill swaps, FP (we have no FP), runes (could become XP), flask counts, sorcery/incantation categories,
"affinity" attacks, greases, throwing pots and stance-breaking.

## What a Frame is today (in the code)

- A Frame is a physical item (`FrameItem`) in a slot beside the Totem slot (menu). Each is globally unique per
  world (`MythicLedger`). Only one slot exists (`frame_1`); the Heart of Ladon was the only Frame and now
  lives in the legacy project.
- Frames are stored in the player's equipment (`TidesEquipment.frames`), survive death with the Totem, and
  cannot be put in ender chests. Nothing yet reads a Frame's effect; the Ladon heart did it by hand.

## What to build first (infrastructure)

1. **An effect registry.** `FrameEffect` (id, kind, how it plugs in) with these plug-ins, all of which
   already exist in the code:
   - attributes (`Ability.Bonus`, the same one passives use);
   - cooldown modifier (`AbilityService.COOLDOWN_MODIFIER`);
   - Art gauge factor and flat gain (`Resonance`);
   - damage dealt and taken (`ClassHooks.modify`, one place for every class);
   - events (`AFTER_DAMAGE`, `AFTER_DEATH`, and each class's own hooks, for example parry or banner).
2. **A Frame carries 1 to 3 effects** in an item component, like a relic. Two kinds: *Mythic* (fixed effects,
   unique per world, the Remembrance-style ones) and *Common* (rolled effects, not unique, crafted or dropped).
3. **More slots.** Three, as in Nightreign. Slot count is a registration call, so this is cheap; the menu
   layout needs a pass.
4. **Class-gated effects work only for that class** (shown dimmed in the tooltip, as Nightreign does).
5. A tooltip that lists each effect and its numbers, and config values for every number (as with the classes).

## Effects that can be Frames

Difficulty: **Easy** = one existing hook, a few lines each. **Medium** = a small new hook or state.

### General (any class)

| Effect | Becomes | Difficulty |
|---|---|---|
| Character Skill Cooldown Reduction +1/+2/+3 | skill cooldowns ×0.9 / 0.8 / 0.7 | Easy (cooldown modifier) |
| Ultimate Art Gauge +1/+2/+3 | gauge charges 10 / 20 / 30% faster | Easy (gauge factor) |
| Defeating enemies fills more of the gauge +1 | extra gauge per kill | Easy |
| Art gauge charged from successful guarding +1 | gauge on a parry or blocked hit | Easy (Arbiter, Bulwark hooks) |
| Art gauge fills upon critical hit +1 | gauge on a vanilla critical | Medium (crit test) |
| Vigor +1/+2/+3 | max health | Easy (attribute) |
| Strength +1/+2/+3 | melee damage | Easy |
| Dexterity +1/+2/+3 | attack speed | Easy |
| Endurance +1/+2/+3 | hunger drains slower / more saturation | Easy |
| Poise +1/+2/+3 | knockback resistance | Easy |
| Physical Attack Up +1..+4 | melee and arrow damage % | Easy |
| Fire / Lightning / Magic / Holy Attack Up +1..+4 | % bonus to the class abilities of that element (Cocktail fire/frost/shock, Siege Spike, Piercing, banner) | Medium (tag each ability's element) |
| Physical / Magic / Fire / Lightning Damage Negation +1/+2 | % less damage of that kind (our damage tags already distinguish fire, lightning, magic, projectile, melee) | Easy |
| Poison / Rot (Wither) / Frost / Sleep(Slowness) Resistance +1/+2 | shorter or no such effects (same pattern as the old Ladon ward) | Easy |
| Attack power up facing poisoned / frostbitten / withering enemies +1/+2 | % damage vs an enemy that has that effect | Easy |
| HP restoration on (weapon class) attacks +1..+3 | heal per hit with swords, axes, bows, tridents or maces | Easy (item tags) |
| Stamina recovers with each hit | a little saturation per hit | Easy |
| Critical hits earn runes | XP orbs on a critical | Medium (crit test) |
| Continuous HP recovery | slow regeneration | Easy |
| Improved flask HP restoration | potions and golden apples heal more | Medium (healing source) |
| Slowly restore HP for self and allies when low | regeneration for the wearer and nearby allies below 30% | Easy |
| Improved guard counters | the next hit after a parry or block does more | Easy (Arbiter charge hook) |

### Class-exclusive (marked by class, only work for it)

| Class | Effects that can be Frames (rebranded) | Difficulty |
|---|---|---|
| **Drifter** | Siege Spike leaves a fire field (area burns); +1 Grapple Claw use before the cooldown; skill use fills the gauge a lot; stamina back per hit; after a grapple the next hit is stronger (the "follow-up") | Easy, Medium, Easy, Easy, Medium |
| **Bulwark** | Windburst reflects a share of damage taken while the gale stands; longer gale; Windburst gives nearby allies damage negation; Sanctuary heals allies faster; skill cooldown -3 (the Stone Stake) | Medium, Easy, Easy, Easy, Easy |
| **Mirage** | Echo grants brief invulnerability; Echo hits stronger; Echo also strikes nearby enemies (the "chain reprise"); kills during Vanishing Act raise damage; a backstab critical hides you for a moment and silences footsteps; continuous HP recovery | Easy, Easy, Medium, Medium, Medium, Easy |
| **Hermit** | Gathering residue empowers the next Cocktail (Terra Magica); Threaded Pages raises max health for its duration; Cocktail damage up; residue gives you resistance to its element | Medium, Easy, Easy, Medium |
| **Marauder** | Damage taken during Counterpunch's wind-up raises the punch (and attack for a while); kills near the Grave Banner restore health; kills fill more of the gauge; allies in the banner gain poise | Medium, Easy, Easy, Easy |
| **Farsight** | Longer Mark; the next melee hit after Piercing Shot is stronger; arrows deal holy-style bonus damage; bow damage up; critical hits give XP | Easy, Easy, Easy, Easy, Medium |
| **Arbiter** | Primal Aspect heals on every hit at any stage; each parry heals; slowly heal self and allies when low; Dexterity +3 | Easy, Easy, Easy, Easy |
| **Wraith** | Ultimate (Immortal March) releases a burst around you; more damage for each summoned servant out; kills fill more of the gauge; XP bonus for you and allies | Easy, Easy, Easy, Medium |

### Unique ("Remembrance") Frames as Mythics

Nineteen fixed relics to adapt, two or three per class, each bundling 2 to 3 of the effects above (for
example the Stone Stake: longer gale + cooldown -3). Recommended name style: rename every relic, keep the
effect set. Unique per world means only one of each can exist, so these suit rare rewards.

## What I would build, in order

1. **Phase 1: infrastructure.** Effect registry, multi-effect Frame item, 3 slots, tooltip, config, a
   `/totem frame` test command (operators), tests per hook. No content yet.
2. **Phase 2: 12 general effects** (all Easy): cooldown reduction, gauge speed, gauge per kill, gauge from
   guarding, the attribute ones (Vigor, Strength, Dexterity, Poise), physical attack up, damage negation,
   continuous recovery, HP per hit. This alone gives a full build system.
3. **Phase 3: Easy class-exclusive effects** for all eight classes (about 25).
4. **Phase 4: the Medium ones** (crit detection, element tags, backstab, empowered Cocktail), and the
   nineteen Mythics.
5. **Phase 5: acquisition.** Not designed yet.

## Open questions for you

1. **Unique or random?** Nightreign relics are random and plentiful. Current Frames are one-per-world. Suggest:
   Common (random, not unique) for general effects, Mythic (unique) for the Remembrance sets.
2. **How many slots?** Suggest 3.
3. **How do they drop?** Ideas: bosses (Dragon, Wither), a crafting recipe, a chance from the shrine, or
   rewards for the (parked) Night event. Needs your call.
4. **Include the excluded effects** (enemy-status ones and self-cost ones)? Currently left out.
5. **Do you want Deep-of-Night-style hard mode relics later?** Without demerits there would be no point to a
   separate tier, so I left that out.

## Decisions (owner, 2026-12-18) and status

- Frames are **crafted**, **for one class**, and each carries **exactly one effect**. Medium recipes (a diamond,
  an amethyst shard and two class-flavoured items, shapeless). Remembrance-style, renamed. Enemy-status and
  self-cost effects are allowed. **3 slots.**
- **Built (slice 1):** 16 Frames, two per class, in `frame/` (`FrameEffect`, `EffectFrameItem`, `Frames`), all numbers
  in the `frames` config section, all in `/totem kit`. Gilded Shoot, Hungering Blade (Arbiter); Bastion Peg,
  Thornward Brooch (Bulwark); Tide Tear, Rending Fang (Drifter); Dewdrop Coin, Veiled Medal (Mirage); Hollow Bone,
  Wilted Vial (Hermit); Ashen Claw, Frayed Cord (Marauder); Adder Quiver, Fletcher's Edge (Farsight); Faded
  Portrait, Mourner's Brush (Wraith).
- Tested: class gating, cooldown cut, extra hearts. Not tested: the other effects' numbers, by hand in game.
- Not built yet: class-hook effects (Echo invulnerability, longer Mark, longer gale, parry heal, and so on), the
  nineteen multi-effect Mythics (now one effect each), and the textures are generated placeholders.
