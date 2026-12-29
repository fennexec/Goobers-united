# Nightreign relics: research notes (character-specific, normal and Deep of Night)

Research only, 2026-12-18. Nothing here is built. Sources: Eldenpedia (eldenring.wiki.gg, the relic effects
page is still a stub for the character section), FromSoft Wiki (the Deep relic effect list, "work in progress"),
Game Rant (all Remembrance relics), PC Gamer (relics and relic rites). Names and numbers are as the sources
give them; gaps are listed at the end.

Mapping used in this project: Wylder = Drifter, Guardian = Bulwark, Duchess = Mirage, Recluse = Hermit,
Ironeye = Farsight, Raider = Marauder, Revenant = Wraith, Executor = Arbiter.

## How relics work

- A relic is an item with up to **three effects** (Delicate 1, Polished 2, Grand 3), rolled at random, in one
  of four colours (red, blue, yellow, green). Each Nightfarer's **vessel** has slots of set colours (and grey
  wildcard slots); a relic goes in a slot of its colour. Three relics are worn in normal play.
- They are earned at the end of **every expedition**, win or lose, and bought with Murk (Small Jar Bazaar,
  Scenic Flatstones). Better runs give more and better relics.
- A relic cannot carry two effects of the same **stacking category**, nor two character-exclusive effects.
  If worn relics clash (for example two that change the starting weapon's skill), the left-most wins.
- **Character-exclusive effects** are marked with the class name (for example `[Wylder]`). They are the rarest
  and most powerful. They can roll on random relics once you have beaten four Nightlords and then be bought
  at the Bazaar, and each Nightfarer also has **unique relics** with fixed effects from their Remembrance
  quests.
- **Deep of Night** is the hard mode. It adds **Depth (Deep) Relics** that sit in extra slots and work only
  in Deep of Night. They roll 1 to 3 effects and each effect comes with a **demerit** (a downside). Up to nine
  effects can be worn in normal play and eighteen with Deep relics.

## Normal character-specific effects (random relics)

| Nightfarer | Effect |
|---|---|
| Wylder | Art activation spreads fire in an area; +1 additional Character Skill use; follow-up attacks possible when using the Character Skill (greatsword only) |
| Guardian | Reflect a portion of the damage received when the ability is activated; creates a whirlwind when charging halberd attacks |
| Ironeye | Extends the duration of the weak point; Art charge activation adds a poison effect |
| Raider | An aura around the Totem Stela grants increased poise; damage taken while using the Character Skill improves attack power and stamina |
| Recluse | Collecting any affinity residue activates Terra Magica; suffer blood loss and gain attack power on Art activation |
| Executor | Roaring restores HP while the Art is active; the Cursed Sword boosts attack but attacking drains HP |
| Duchess | Dagger chain attack reprises the event upon nearby enemies; improved Character Skill attack power; become difficult to spot and silence footsteps after landing a critical from behind; defeating enemies while the Art is active raises attack power |
| Revenant | Trigger a ghostflame explosion on Ultimate Art activation; power up when fighting alongside family (spirits) |

Shared (not class-locked) effects that touch the class kit: Character Skill Cooldown Reduction +1/+2/+3,
Ultimate Art Gauge +1/+2/+3, "Defeating enemies fills more of the Art gauge", "Art gauge charged from
successful guarding", critical hits fill the gauge.

## Unique relics (Remembrance quests), every Nightfarer has at least two

| Nightfarer | Relic | Effects |
|---|---|---|
| Wylder | Slate Whetstone | Follow-up attacks on Character Skill (greatsword); Physical Attack Up |
| | Silver Tear | Art gauge greatly filled when the ability is activated; Ultimate Art Gauge +3; Arcane +3 |
| | Wylder's Earring | Art activation spreads fire; +1 Character Skill use; stamina recovers with each hit |
| Guardian | Stone Stake | Longer Whirlwind; Character Skill Cooldown Reduction +3 |
| | Third Volume | Whirlwind when charging halberd attacks; HP restored on halberd hits +3 |
| | Witch's Brooch | Slowly heals nearby allies while the Art is active; reflects part of damage received on ability; Vigor +3 |
| Ironeye | Cracked Sealing Wax | Longer weak point; critical hits earn runes |
| | Edge of Order | Boosts thrusting counterattacks after the Art; starting weapon deals Holy; improved bow damage |
| Raider | Torn Braided Cord | Damage taken during the skill raises attack and stamina; Strength +3 |
| | Black Claw Necklace | Killing near the Totem Stela restores HP; kills fill more of the gauge; Poise +3 |
| Recluse | Vestige of Night | Collecting residue activates Terra Magica; Magic Attack Up +2 |
| | Bone-Like Stone | Art raises Max HP; blood loss for attack power on Art; Intelligence +3 |
| Executor | Blessed Flowers | HP restored when the Cursed Sword is unlocked during the skill; Dexterity +3 |
| | Golden Sprout | Roaring restores HP during the Art; HP from successful guarding; slow heal for self and allies at low HP |
| Duchess | Golden Dew | Improved Character Skill attack; added-affinity attacks hit harder |
| | Crown Medal | Dagger chain reprises the event on nearby enemies; improved dagger damage |
| | Blessed Iron Coin | Kills during the Art raise attack; continuous HP recovery; Vigor +3 |
| Revenant | Small Makeup Brush | Power up while fighting with the family; more runes for self and allies |
| | Old Portrait | Ghostflame explosion on the Ultimate; spend own HP to fully heal nearby allies on Art; kills fill more of the gauge |

(Defeating a Nightlord for the first time also gives a unique relic, not class-specific: for example the
Night of the Fathom / Wise / Champion relics raise max HP, FP or stamina.)

## Deep of Night: character-specific Depth relic effects

All of these carry a demerit when they appear on a Depth relic. Two kinds exist:

**Class abilities**
- [Wylder] Character Skill inflicts Blood Loss
- [Guardian] Character Skill boosts the damage negation of nearby allies
- [Ironeye] Character Skill inflicts heavy poison damage on poisoned enemies
- [Duchess] Use the Character Skill for brief invulnerability
- [Raider] Hitting with the Character Skill reduces the enemy's attack power
- [Recluse] Collecting affinity residue negates that affinity (damage)
- [Executor] Slowly restore HP on ability activation
- [Revenant] Increased max FP on ability activation

**Stat trade-offs** (an improvement paired with a reduction, one or two stats each, such as
"[Duchess] Improved Vigor and Strength, Reduced Mind", "[Raider] Improved Mind and Intelligence, Reduced
Vigor and Endurance", "[Recluse] Improved Vigor, Endurance and Dexterity, Reduced Intelligence and Faith")
exist for every Nightfarer; there are two or three per class.

**General Depth demerits** that can come with any effect: continuous HP loss; lower attack when below max HP;
all resistances down; more damage taken after evading; repeated evasions lower damage negation; near death
reduces max HP; using a flask lowers damage negation; reduced flask healing; reduced FP consumption benefit;
reduced rune acquisition; **Ultimate Art charging impaired**; taking damage causes a status buildup (blood
loss, frost, poison, rot, sleep, madness or death); poison or rot builds up when below max HP; and reduced
stat pairs (for example Vigor and Arcane).

**General Depth effects** that touch the class systems: "Art gauge charged from successful guarding +1",
"Art gauge fills moderately upon critical hit +1", "Defeating enemies fills more of the Art gauge +1",
"Improved guard counters", "HP restoration on thrusting counterattack", attack power up against
poisoned, frostbitten or rotting enemies, and "attack power up when madness or sleep is nearby".

## What this suggests for Tides (proposals only, nothing decided)

- Relics map well onto the existing slots (the three Frame slots are reserved and empty). Each relic could
  carry 1 to 3 effects from three pools: general (stats, cooldown reduction, gauge charging), class-exclusive
  (the tables above, rebranded), and Depth (stronger with a demerit).
- Cheapest first step: reuse the existing systems. "Character Skill Cooldown Reduction" and "Ultimate Art
  Gauge" are one number each in the cooldown and gauge code (the elixirs already do the same two things
  for a limited time).
- The class-exclusive list already lines up with our kits: Mirage "brief invulnerability on skill" is
  almost Twin Step; Bulwark "reflect on ability" and "allies take less damage" fit Windburst and Sanctuary;
  Wraith "power up with spirits" and "ghostflame on ultimate" fit the pool of fallen; Hermit "negate an
  affinity" fits the residue; Arbiter "heal on guarding" fits the parry.
- Depth-style relics suit a later "hard mode" or event: strong effects with a visible demerit, only active
  in that mode.

## Gaps and cautions

- The wiki's character section is a stub, so the "normal" per-class list above comes from PC Gamer and Game
  Rant, which show only a sample; there may be more class effects. I did not see exact numbers for most.
- The Deep relic list is marked work in progress; the exact demerit paired with each effect varies per relic
  and is not listed.
- Scholar and Undertaker (the DLC Nightfarers) are not covered.
- `wiki.gg` blocks scripted downloads; I used the normal page fetcher, not a workaround.
