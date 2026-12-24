# Malady — design

A survival overhaul for Minecraft 1.21.9 (Fabric), in the spirit of Sons of the Forest, Project Zomboid and Casualties Unknown.
Approved 2026-12-24. Required: Fabric API and NexTech (>= 1.0.0). Works in single-player and multiplayer.

## Core idea

There is no health bar. A player's condition comes from the body's needs and its injuries. **Food and water never heal**; they give the
body what it needs to recover slowly, and rest speeds that up. An untreated wound gets worse however well one eats.
Punishing but fair: every danger announces itself, and every injury can be treated without electricity.

## What replaces vanilla

| Vanilla | Malady |
|---|---|
| Hearts, regeneration | blood, pain, consciousness, injuries on six body parts |
| Hunger, saturation | hydration, nutrition, diet |
| Endless sprinting | stamina |
| Sleep to skip the night | fatigue; bed quality and safety matter |
| Experience | gone; enchanting costs lapis, amethyst, diamonds and time, anvils cost lapis; Mending is no longer found or traded |
| Healing potions, golden apples | limited effects such as pain relief |
| Death at zero | collapse first: another player can help, or with luck one wakes up weakened |

## Needs

- **Hydration:** drinks, or straight from a water source: the player bends down and sips from the hand. Untreated water is a risk.
- **Nutrition and diet:** foods give energy plus **protein, vitamins and carbohydrates**. A balanced diet is recommended, not required: a
  reserve that stays low brings a mild debuff (protein: slower healing, less strength; vitamins: infections; carbohydrates: stamina).
  Eating the same food over and over gives less and less.
- **Stamina** falls with sprinting, fighting and mining; tiredness, injuries and hunger lower its limit.
- **Fatigue** rises while awake; only sleep lowers it, resting slows it.

## Injuries

Parts: head, torso, two arms, two legs. The cause decides the injury.

| Injury | From | Treatment |
|---|---|---|
| Scratch, laceration | blades, claws, falling through leaves | clean, bandage; deep ones need stitches |
| Deep wound | arrows, tridents, explosions | remove what is stuck, stop the bleeding, stitch |
| Bite | zombies, wolves, spiders | clean at once: high risk of infection |
| Broken bone | falls, heavy blows | splint, then time and rest |
| Burn | fire, lava, hot blocks | cool, dress |
| Frostbite | cold | warm slowly |

A broken leg makes one limp, a hurt arm slows mining and hitting, a head injury blurs sight. Dressings get dirty and need changing.

## Climate

- Air temperature from biome, height, time of day, weather, shelter and heat sources. **Deserts are scorching by day and freezing at night.**
- **Wind** chills in the open. **Rain** makes one wet slowly, water at once; wet clothes cool.
- Clothing insulates. Core temperature reacts slowly; far from 37 °C it is dangerous.
- Shown in **Celsius or Fahrenheit**, a client option. The mod always computes and saves in Celsius.

## Look and animation

No permanent bars: small icons only when something is wrong, their background turning from grey to red the worse it is, sight and sound cues, and a body screen to examine and treat oneself or others.
Animations, made in Blockbench, in first and third person: drinking from the hand, bandaging, stitching, splinting, limping, collapsing.

## Devices (NexTech)

Water purifier, medical fridge, patient monitor, sterilizer, and a "Health" laptop app. Survival never requires them.

## Milestones

1. **Foundation:** saved and synced body, vanilla bars, hunger and experience gone
2. **Needs:** hydration, nutrition, diet, stamina, fatigue, sleep, status icons; the drinking animation
3. **Injuries:** body parts, bleeding, pain, broken bones, collapse, death
4. **Treatment:** medical items, body screen, treating others, infection; the treatment animations
5. **Climate:** temperature, wind, wetness, clothing
6. **Devices:** NexTech machines and the laptop app
7. **Balance and API:** config, and a stable API for Pathogenesis, the later mod about researching diseases

## Interim, until later milestones

- Wounds can only heal by themselves: dressings, splints and stitches come with milestone 4. Broken bones take very long until then.
- Nothing gets infected yet, so a bite is only a wound (milestone 4). Frostbite comes with the climate (milestone 5).
- Low vitamins only show an icon: they matter once wounds can become infected (milestone 4).

## Needs in numbers (milestone 2)

A Minecraft day has 20 minutes. The constants are at the top of `Needs`; needs stand still in creative mode and in peaceful.

| | From full to empty | Faster by | When empty |
|---|---|---|---|
| Hydration | 25 minutes | sprinting doubles it, food poisoning | 5 % vitality every 8 seconds |
| Nutrition | 50 minutes | sprinting doubles it, food poisoning | 5 % vitality every 16 seconds |
| Protein, vitamins, carbohydrates | 100 minutes | | weaker hits and mining; an icon; slower breath |
| Stamina | 20 seconds of sprinting | hits, mining, jumping | no sprinting until 15 % are back |
| Fatigue (rises) | 40 minutes awake, half as fast at rest | | half the stamina, slower, eyes fall shut |

- **Water:** a sip from the hand gives 8 % with a 4 % risk of food poisoning; a vanilla water bottle 30 % with 15 %; a **Bottle of Clean Water**
  (boil a water bottle in a furnace, smoker or on a campfire) 35 % without risk. Sea water makes one thirstier.
- **Food:** `data/malady/malady/nutrition/*.json`; data packs and mods can add files. The same food among the last eight meals gives 10 % less each
  time, down to 30 %. Eating far too much makes sick.
- **Sleep:** a night under a roof removes all fatigue, under the open sky a good half. The tired (40 %) can nap by day in real time.

## Injuries in numbers (milestone 3)

The constants are in `InjuryType` and at the top of `Trauma`; `Wounds` decides which damage leaves which wound.

- Minecraft's health stays full until death. **Vitality** (what a body can still bear) and **blood** replace it.
- **Damage** costs 3.5 % vitality a point if it leaves a wound (more above 8 points), otherwise 5 %: drowning, poison, thirst. Armor helps
  as in vanilla. A single blow worth 150 % kills at once.
- **Bleeding** clots by itself: the worst laceration costs about 21 % blood, the worst deep wound 33 %. Below 45 % one collapses, at 30 % one dies.
- **Broken bones:** possible from a fall of six blocks, certain from ten. No running; at severity 60 it takes over an hour to mend, less at rest.
- **Pain** and hurt limbs lower stamina, speed, jumping, mining and hitting. A hurt head blurs sight now and then.
- **Recovery** needs more than 25 % water and food: vitality in 10 minutes, blood in 20, twice as fast asleep. A night counts for 10 minutes of sleep.
- **Collapse:** 40 seconds unconscious. In 65 % of cases monsters lose interest. Being hurt after the first 3 seconds kills. Without enough blood
  the chance to wake is 35 %. Whoever wakes is frail for 3 minutes: collapsing again is death. Another player wakes one by holding use with an
  empty hand, which also slows the bleeding.
- **Healing potions, golden apples, regeneration** dull pain and give a little vitality and blood, but close no wound. Totems work.

## For developers

- `Body` is immutable and holds one value per `BodyStat`. Change it only with `Bodies.update`: each change is sent to clients.
- Stat ids are saved in worlds: never rename one. A new stat needs no migration; it starts at its initial value.
- `/malady body get|set|reset <player>` and `/malady injure <player> <type> <part> <severity>` for operators.
- `./gradlew build` runs the server tests, `./gradlew runClientGameTest` takes pictures in the real game.
- `MALADY_SCENE=needs ./gradlew runClientGameTest` takes only that part; the other is `injuries`. `./gradlew runGameTest runClientGameTest --configuration-cache` runs both at once.
- Animations: change `art/player.bbmodel` in Blockbench, use "Export Animations to Java", then `python3 tools/import_animations.py <file>`.
- Nutrition data and icons: change `tools/assets.py` and run it.
