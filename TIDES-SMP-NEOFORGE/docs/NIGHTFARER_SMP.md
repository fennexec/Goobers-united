# NIGHTFARER SMP: the concept (working title "The Long Night")

Replaces `docs/NIGHTREIGN.md` (that file was the first sketch). Owner decisions 2026-12-18: rebuild around
the Elden Ring Nightreign **Nightfarers**; all mythology content (four patrons, Heart of Ladon) goes to
**legacy**, disabled by config, not deleted. Must look good, be fun, and work in both PvP and PvE.

Naming and art are FromSoftware/Bandai property. Fine for a private server; rename before any public
release (the Nightfarer *roles* stay, the names change).

---

## 1. What research says makes a scripted SMP good

Sources: plugin listings and wikis for Bliss, Infuse, Glitch, Unstable, Ranked SMP, Lifesteal, PowerSMP.
Primary design write-ups barely exist; the lessons below are my synthesis, marked where inferred.

| Pattern seen | Example | Lesson for us |
|---|---|---|
| Random power at start, shown with a reveal | Bliss (random gem at start), PowerSMP (animated roll) | Identity from the first minute; we already do this. Reroll is a rare item. |
| Kill/death moves a resource | Infuse (kill = gain effect, death = lose one), Bliss (kill +1 energy, death −1), Lifesteal (hearts) | Fights must matter and *cost*, but a loss must never delete your fun. Dials, not hard rules. |
| Two active slots, key-activated | Infuse spark L/R, Bliss gem abilities | Active use beats passive stats. Players love pressing a button. |
| Tiers/upgrades through items | Bliss Upgrader/Polisher | Progression you can see and craft toward. |
| Admin dials everywhere | Bliss (phases, disable a gem, PvP protection), Lifesteal configs | Everything configurable, shipped loose. We already hold this rule. |
| Rank/king hierarchy | Ranked SMP (rank 1-20, kill to steal rank, buffs at top) | A visible leaderboard creates targets and stories. Inferred: needs anti-farming cooldowns. |
| Chaos / events | Glitch (events, disabling others' powers), Unstable (death-ban stakes, scrambled names) | Events give the server a heartbeat; permanent-death stakes are for scheduled seasons, not default. |
| Compat and performance | reviews praising "doesn't impact performance", requests for coexistence | Keep per-tick work light; one tick loop per system. |
| Long-term renewal | guide: SMPs die without land/economy/events/renewal | Need a repeating reason to log in: the Night. |

Cross-cutting rules I'm adopting:
1. **A power must be fun alone and better with friends** (not required to be in a group).
2. **Every power has a counter** that a player can learn and a spectator can see.
3. **Readable**: a bystander must know what just happened from the effect and sound (our one-model-per-moment rule).
4. **Losing is not deleting**: wounds slow you, they never remove your class. Stakes come from the Night, not permadeath.
5. **A reason to log in this week**: a repeating server event, not just individual grind.

## 2. What Nightreign is (the parts that matter to us)

Verified from the wiki (eldenring.wiki.gg) unless marked *(approx.)*:
- **Eight Nightfarers** at launch (Wylder, Guardian, Ironeye, Duchess, Raider, Revenant, Recluse, Executor); two more in a DLC (Scholar, Undertaker). Each has a **Passive**, a **Character Skill** (cooldown bar, no FP cost) and an **Ultimate Art**.
- **Ultimate Art gauge**: charges passively while in combat and faster as you deal damage or kill. A sound plays when full. (This is our Resonance.)
- **Expedition**: three in-game days. Days 1 and 2 are 15 minutes of free exploration/looting that end in a night boss; day 3 is the **Nightlord** fight.
- **Night's Tide**: a ring of rain appears at 4:30, shrinks over 3 minutes, shrinks faster at 11:00 and funnels everyone to the boss arena (a glowing tree). Standing in it hurts, then kills in seconds. It is the clock *and* the herding mechanic.
- **Relics**: three slots per character by colour (red/blue/yellow/green, grey = any); each relic carries up to three conditional effects, rolled randomly, earned from runs and bosses.
- Roles interlock: Guardian tanks and revives, Duchess hides and repeats damage, Recluse heals through branded enemies, Ironeye marks weak spots, Raider buffs with a tombstone, Revenant keeps allies alive, Wylder pulls, Executor parries.

## 3. The concept in one paragraph

Everyone is a **Nightfarer**, rolled at first join with a reveal. You live a normal survival life by day. On a
repeating schedule **the Night rises**: a shrinking ring of rain closes on the world's **Night Tree**, a boss
appears, and every Nightfarer is pulled toward it, to fight it together and, as the ring tightens, each
other. Surviving and winning yields **Relics** and **Murk** (currency); dying costs **wounds**, never
your class. PvP outside the Night is everyday survival-SMP risk (hearts gamerule, Art gauge theft); inside
the Night it is the finale.

## 4. Core systems (reusing what exists)

| New | Replaces / reuses |
|---|---|
| **Nightfarer vessel** (item, rolled on first join, Rune of Fate rerolls) | Totem. Same pop-up reveal and equip logic. |
| **Art gauge**: fills in combat, faster by damage/kills, full = Ultimate ready, charged skill when full at skill time | Resonance. Same meter, new name. |
| **Skill** on a cooldown bar, always available | Utility + active timers. |
| **Vessel level I-IV** (upgrade items): I Passive+Skill, II Ultimate, III stronger skill + passive, IV **Awakened** = a really powerful ultimate (owner: Avatar must feel mighty) | Totem stages and Avatar. |
| **Relics** (3 slots, rolled effects, dropped by the Night) | Frames. Heart of Ladon moves to legacy. |
| **Wounds** | Kept as is. |
| **Downed state** (optional gamerule `tides:downed`): at lethal damage you collapse for 20 s; party can revive you; a finishing hit (or timeout) kills | New. Gives Guardian/Revenant their purpose and PvP drama. |
| **Parties** of up to three | Allies system. Support abilities are bonuses; every class still works solo. |
| **The Night** event (schedule or admin-started) | New: ring, tree, night boss, Nightlord. |
| **Crown** (rank 1): the most Night clears + PvP points holds a visible crest and a bounty | Inspired by Ranked SMP; cooldowns against farming. |
| Lifesteal, config for everything | Kept. |

## 5. The classes (Minecraft versions)

All numbers are config values. Stage columns: Passive (always) / Skill (cooldown) / Ultimate (gauge) /
Awakened (stage IV ultimate).

| Class | Passive | Skill | Ultimate | Awakened |
|---|---|---|---|---|
| **Executor** (your Parry) | Perfect Guard: a block right as a hit lands is a parry, no damage | **Cursed Sword**: raise it like a shield; deflected hits are *absorbed and stored*; release or time-out and your next strikes are boosted by what you stored | **Aspect of the Crucible: Beast**: 20 s of swipes and slams, wider hits | Longer, hits stagger, heals per hit |
| **Guardian** | Steel Guard: a dodge-block gives short heavy resistance but slow | **Whirlwind**: gust that lifts enemies and deflects arrows/fireballs; hold to widen | **Wings of Salvation**: leap and slam; revives downed allies at the point; hold to keep an immunity aura | Aura lasts longer, slam stuns |
| **Wylder** | Sixth Sense: cheats death once per long timer | **Claw Shot**: hook; light targets are pulled to you, blocks and heavy targets pull you | **Onslaught Stake**: hold to charge an explosive stake; more charge = more damage, no recoil | Pins what it hits |
| **Duchess** | Magnificent Poise: two dashes in a row, cheap | **Restage**: replays 50% of the damage you dealt in the last 3 s | **Finale**: you and your party vanish for 10 s | First strike from stealth is a crit |
| **Raider** | Fighter's Resolve: cannot be killed outright while winding the skill; leaves you at 1 HP | **Retaliate**: wind-up punch, uninterruptible, big stagger, damage reduced while winding | **Totem Stela**: a tombstone rises; hurts enemies near it, +15% damage for allies, climbable | Bigger, longer, steady heal |
| **Ironeye** | Eagle Eye: more drops; bonus vs. marked targets | **Marking**: a dash that cuts and marks; marked targets take 10% more and show to everyone | **Single Shot**: a pierce-everything arrow, aimable when charged | Pierces shields and armor fully |
| **Recluse** | Elemental Defense: damaged enemies drop residue you gather to refill mana | **Magic Cocktail**: three residues combine into a large spell of the mixed element | **Soulblood Song**: brands enemies; hits on them heal you and allies | Bigger radius, lasts longer |
| **Revenant** | Necromancy: a chance for the slain to rise briefly as your allies | **Summon Spirit**: one family spirit fights for you, decoys, one at a time | **Immortal March**: allies survive lethal damage at 1 HP for 15 s, downed allies rise | Longer, heals on survival |

Note on your Parry idea: in the game that is the Executor's Cursed Sword (deflect charges your strikes);
Wylder is the grappler. I mapped your "absorb then boosted next attack" onto the Executor.

**PvP counters** (every ultimate has a counter): Executor loses to ranged and area; Guardian is slow and
vulnerable to grapples (Claw Shot); Wylder's stake is telegraphed and can be dodged; Duchess is revealed by
area damage; Raider is kited; Ironeye is closed on; Recluse is burst and has the lowest health; Revenant's
spirits die to area; Executor's absorb is cancelled by Wylder's pull.

**PvE roles**: Guardian tank/revive, Executor mitigation, Raider/Ironeye/Wylder damage, Duchess burst, Recluse
sustain, Revenant safety net. Solo any class works.

## 6. The Night (server event)

- **Trigger**: every N real minutes or on `/night start`. Config. Announced two minutes ahead.
- **Ring**: blue flame ring centred on the world's **Night Tree**, shrinks like Nightreign's (slow then fast), damage grows the longer you stand in it (heals when you leave). Players take 2% max health per second at first, rising.
- **Night boss**: spawns at the tree when the ring closes. First boss: **a three-headed beast** (a custom mob with 3 phases), later others.
- **Rewards**: Relics (random), Murk, a trophy. Participation counts even in defeat.
- **PvP flavour**: during the Night, killing a player grants a gauge bonus; no hearts are lost in it by default.
- **Cooldown**: a Night can be missed; it never blocks base life.

## 7. Looks

- Every Nightfarer has a **vessel** model (replaceable asset), a colour, a silhouette sigil on the HUD, and one
  model + animation + sound per skill, per ultimate, and per Awakened form (the existing GeckoLib VFX path).
- The Night has its own sky tint, ring particles and a sound sting.
- Art stays placeholder-replaceable; the owner makes final Blockbench art.

## 8. Build order (each step tested in game)

1. **Legacy switch**: `legacyPatrons` config flag, off by default; old content kept, unregistered.
2. **Core**: vessel, class roll and reveal, Art gauge, Skill/Ultimate slots, vessel levels, HUD, menu.
3. **First four classes** with VFX/sound and a test course: Executor, Guardian, Wylder, Duchess.
4. **Downed state** and parties.
5. **Next three**: Raider, Ironeye, Recluse.
6. **Relics** and the **Night event**, ring and first boss.
7. **Revenant**, Crown, remaining polish.
8. Simulation and two-client playtests after each step; HANDOFF.md and docs kept current.

## 9. Decisions (2026-12-18, after the concept review)
- **No downed state.** Inspired by, yet clearly still Minecraft. (Section 4's downed row is dropped; the Guardian-style revive is instead an ally heal and shield.)
- **No Night event for now**; it is parked, along with Relics and the Crown.
- **Rebrand**: same effects, new names. Arbiter (Executor), Bulwark (Guardian), Drifter (Wylder), Mirage (Duchess); the rest to be named when built. Abilities: Keen Guard / Parry / Primal Aspect; Iron Stance / Windburst / Sanctuary Dive; Second Wind / Grapple Claw / Siege Spike; Twin Step / Echo / Vanishing Act.
- **Ability display** is an icon-slot HUD (passive, skill, ultimate: icon, key, cooldown sweep, Art gauge fill). I could not find how Infuse SMP's own HUD looks; send a screenshot and I will match it.
- Heart of Ladon goes to legacy (`legacy/README.md`).

## 10. Open questions (still open)
1. Downed state on by default? (Recommended on for parties, off for pure solo SMPs; it is a gamerule.)
2. Night cadence: weekly real-time event, or tied to Minecraft days? (Recommended: real-time interval, configurable.)
3. Keep hearts/Lifesteal during the Night?
4. Are the first four classes right (Executor, Guardian, Wylder, Duchess)?
5. Rename before any public release?
