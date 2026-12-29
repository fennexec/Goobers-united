# Handoff: where the project stands

Last updated 2026-12-18. Read this and [AGENTS.md](AGENTS.md) first. Keep it current: it describes
**now**; history goes in `logs/dev_journal.md`.

## This copy: the Minecraft 1.21.9 port
Ported from the Minecraft 26.4 / Java 25 source to Minecraft 1.21.9 / Java 21 with the same IDs, commands,
config and saved field names. What differs: [PORTING.md](PORTING.md).
A 26.4 world cannot be opened in 1.21.9; Minecraft does not downgrade worlds.

## What this is
Tides SMP, a Nightfarer-inspired class SMP, forked from Mythos SMP (`../mythos-smp`, frozen, has the old
mythology patrons). Mod id `tides`, package `dev.grimm.tides`, commands still `/totem ...`.
Concept and owner decisions: `docs/NIGHTFARER_SMP.md` (no downed state, no Night event for now,
rebranded names, Infuse-like ability display). Method: `docs/DESIGN_METHOD.md`.

## Working (build and server GameTests pass)
- Eight classes. First four: **Arbiter** (Keen Guard with its built-in Parry, no skill key, Primal Aspect), **Bulwark** (the Sanctuary and the Marauder banner are spheres that follow the player; the gale is thrown to where you aim and stays: Iron Stance,
  Windburst, Sanctuary Dive), **Drifter** (Second Wind, Grapple Claw, Siege Spike), **Mirage** (Twin Step,
  Echo, Vanishing Act). Then **Marauder** (Thick Skin, Counterpunch, Grave Banner), **Farsight** (Keen Eye: arrow damage and quicker draw by stage, Mark Dash,
  Piercing Shot), **Hermit** (Residue, Cocktail, Threaded Pages: the Scholar's Communion merged in), **Wraith** (Necromancy, Call the Fallen = the pool of up to five creatures captured with the C key (mark one, kill it) returns for 2 min; `autoRecordKills` in the config also adds every kill, Immortal March).
  Skill on `R` from stage I; ultimate on `V` from stage II, needs a full Art gauge
  (`Resonance`), no cooldown. Stage IV (Soul) = Awakened ultimate.
- Art gauge charges by itself (`resonance.passivePerSecond`, default 1) and from hits; `/gamerule tides:charge_speed <percent>` scales both (100 normal, 0 off).
- Icon-slot HUD (bottom right), random class on first join with reveal, Rune of Fate reroll, shrine and
  Domains, Wounds and Ash of Mending, `tides:lifesteal` game rule, allies, contracts, combat lock.
- Test course: `/totem course`, `/totem kit`, `/totem reset`, `/totem resonance <n>`, `/totem wounds`.
- Duel simulation across the four classes: `build/run/gameTest/combat-sim.csv`.

## Not done
- **Art owed**: all class moments share one placeholder ring plus particles and vanilla sounds. The
  "each moment has its own model, animation, sound" rule is suspended in
  `VfxAssetsTest.patronMomentsShareNoArtOrSound` until real art exists (the owner makes it).
- New four are unit-tested for skill and ultimate only: Necromancy (random rise of the slain), Keen Eye
  (arrow bonus), Thick Skin and the Hermit residue gain over time are not. Farsight loot bonus (Ironeye's
  extra drops) was left out. The grave banner is particles and damage, not a climbable tombstone. Relics (replacing Frames; no Frame items exist now).
- Menu stage names still use the old wording.
- No balance pass with movement; the duel simulator has none.
- Infuse SMP's HUD could not be found online; ask the owner for a screenshot.
- Hand-test of the four classes has not happened.
- One GameTest (`drifterGrapplesCheatsDeathAndSpikes`) failed once and passed in later runs: possibly flaky.

## Backups
Local git only. After committing: `git push local-backup main` once a bare repo exists at
`/mnt/mythos-ai/workspace/tides-smp.git`. Nothing is off this machine.
