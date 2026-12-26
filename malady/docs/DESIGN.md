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

Other mods add wounds of their own, and things that are stuck in them ([ADDON_GUIDE.md](ADDON_GUIDE.md)).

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

Water purifier, sterilizer, medical fridge, patient monitor, room heater, air conditioner, central air with ducts and vents, and a "Health" laptop app. Survival never requires them.
Also slots for things to wear besides armor, open to other mods, with a smart watch and a surgical mask.

## Milestones

1. **Foundation:** saved and synced body, vanilla bars, hunger and experience gone
2. **Needs:** hydration, nutrition, diet, stamina, fatigue, sleep, status icons; the drinking animation
3. **Injuries:** body parts, bleeding, pain, broken bones, collapse, death
4. **Treatment:** medical items, body screen, treating others, infection; the treatment animations
5. **Climate:** temperature, wind, wetness, clothing
6. **Devices:** NexTech machines and the laptop app
7. **Balance and API:** config, and a stable API for Pathogenesis, the later mod about researching diseases
8. **Wood and fire:** felling trees, splitting logs, campfires laid by hand, fireplaces with chimneys
9. **Moving:** vaulting, climbing, hanging on edges, sliding, crawling, and how jogging and sprinting look

## Needs in numbers (milestone 2)

A Minecraft day has 20 minutes. The constants are at the top of `Needs`; needs stand still in creative mode and in peaceful.

| | From full to empty | Faster by | When empty |
|---|---|---|---|
| Hydration | 25 minutes | sprinting doubles it, food poisoning | 5 % vitality every 8 seconds |
| Nutrition | 50 minutes | sprinting doubles it, food poisoning | 5 % vitality every 16 seconds |
| Protein, vitamins, carbohydrates | 100 minutes | | weaker hits and mining; an icon; slower breath |
| Stamina | 20 seconds of sprinting, a minute of jogging | hits, mining, jumping | no sprinting until 15 % are back |
| Fatigue (rises) | 40 minutes awake, half as fast at rest | | half the stamina, slower, eyes fall shut |

- **Water:** a sip from the hand gives 8 % with a 4 % risk of food poisoning; a vanilla water bottle 30 % with 15 %; a **Bottle of Clean Water**
  (boil a water bottle in a furnace, smoker or on a campfire) 35 % without risk. Sea water makes one thirstier.
- **Cleaning and carrying water without electricity** (`dev.malady.water`):
  - **A bucket over a campfire:** use a bucket on a campfire and it hangs over the fire on a stick (sneaking pours it out, as ever). 3 drinks boil in 40 seconds; out of the
    fire they cool down again. An empty hand drinks from it, bottles, waterskins and canteens fill at it, sneaking with an empty hand takes it down. Water that has not boiled and
    is less than a full bucket is lost then. A comparator reads it once the water is clean.
  - **Waterskin** (leather, string): 3 drinks, no metal needed. It cannot be boiled, but filtered. **Canteen** (copper, leather): 6 drinks, and boils on a campfire in 45 seconds. Both are filled at
    any water; one that holds clean water only while sneaking, so that it is not spoiled by mistake.
  - **Water Filter** (charcoal, sand, gravel, a rag): cleans 12 drinks without fire, crafted with a water bottle or right-clicked onto a vessel in the inventory.
  - In the inventory a right click pours bottles, buckets and vessels into a vessel, and from it into glass bottles. Dirty water never gets into clean water.
  - One drink is as much as a bottle: 35 % clean, 30 % with 15 % risk otherwise.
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

## Treatment in numbers (milestone 4)

**H** examines one's own body, or that of the player one looks at (3.5 blocks). Constants: `Treatment`, `Injury`, `Care`, `Dressing`.

**By hand** (click): the wound is seen from near, on the patient's own skin, and the player does the work with the mouse. How well it goes, 0 to 1,
decides how much it helps; pain, a hurt arm and tiredness make the hands shake. **In a hurry** (Shift+click): 2 to 8 seconds, longer with a hurt
hand, and always half as good. Walking away or being attacked ends either, and nothing is used up.

| Treatment | What to do | What spoils it |
|---|---|---|
| Stitch | click the marks one after another | clicks beside them |
| Bandage, rag | wind the roll up and down until the wound is covered | haste, crooked or needless strips |
| Rinse, disinfect, salve | wipe over all of it before the bottle is empty | what is left out |
| Tweezers, by hand | draw the shaft out along its own line | pulling fast or sideways |
| Bullets, splinters | grip each exactly and lift it out, one after another | poking, pulling fast or sideways |
| Warm (frostbite) | hold the hands to it and move slowly over all of it | rubbing |
| Splint | turn the bone straight, hold still, tie at both marks | jerks, taking long, loose straps |
| Remove dressing | draw it off slowly | tearing: the wound bleeds again |

**Splinters:** whoever takes out one of several badly (below 0.6, so always in a hurry) or without tweezers overlooks another one. Nobody knows of it: the wound can be
closed, but heals at half the speed, never below severity 10, and gets infected however clean it is. Once it is infected or stays that small, the body
screen says that something was left inside; without its dressing it can be taken out then, which opens the wound again.

**Another player** (H while looking at them, up to 3.5 blocks away): the healer steps up, turns to the wound and has both hands at it, standing before
an arm, a head or a torso and kneeling at a leg or at someone who lies. A hurt arm is held out to the healer. The main hand works, and the other one
holds still; only one's own main arm is treated with the other hand. The close-up is seen from where the healer stands: the limb lies as it does
there, and hands and tools come from their own side. The patient may walk away too, which ends it.

**Seen on the body**: every wound, by kind and size, with its dirt, blood and infection; an arrow that is stuck; stitches, salve, splints and dressings.
Treating by hand is seen by everyone as it happens: the hand follows the mouse, stitches come one by one, a bandage winds on, an arrow comes out. The
one who treats sees it too, from outside, beside the close-up; dragging with the right button turns that view. Armor covers wounds.

The numbers below are for good work. Dressings and splints are seen on the player, by everyone and in first person: clean, stained from 35 % dirt,
dirty from 70 %.

| Item | Made from | Does |
|---|---|---|
| Rag | wool, or three string | lets 40 % of the blood through; dirty after about ten minutes. Used ones are washed with clean water |
| Bandage | rag, paper, string | lets 20 % through, stays clean longer |
| Bottle of Clean Water | boiled water | rinses: some germs less |
| Disinfectant | clean water, sugar, wheat | most germs gone; stings |
| Tweezers | three iron nuggets | take out arrows; by hand it works too, but bleeds more |
| Suture Kit | two string, iron nugget | nine tenths less bleeding, heals twice as fast |
| Splint | sticks, rag | bones mend five times as fast, less pain; arms and legs only |
| Burn Salve | honeycomb, small flower | burns heal 2.5 times as fast |
| Painkillers | two poppies, sugar, paper | 8 pills; each 30 % less pain, wearing off in one and a half minutes |
| Antibiotics | brown mushroom, bread, honey | 8 capsules; each two minutes against every infection, also a spreading one |

- **Infection:** germs get into open wounds: scratches never fester, lacerations slowly, bites within minutes. Cleaning and a clean dressing keep
  them out, a dirty dressing is worse than none. Each level of vitamin deficiency makes it 40 % faster. An infected wound heals more slowly.
- From 50 % an infection spreads by itself: disinfect it or take antibiotics. From 85 % it poisons the blood: collapse, then death.
- Stitching a dirty wound sews the germs in.

## Climate in numbers (milestone 5)

The constants are at the top of `Weather` (a place) and `Climate` (a body). Everything is measured once a second for each player.

| Place, at sea level | Hottest (2:30 pm) | Coldest (2:30 am) |
|---|---|---|
| Desert, badlands | 44 °C | -4 °C |
| Savanna | 33 | 13 |
| Jungle | 25 | 17 |
| Plains | 24 | 10 |
| Taiga | 7 | -6 |
| Snowy plains | 0 | -14 |
| Nether 42, soul sand valley 30, End -6 | | |

- **Other biomes**, from mods too, follow from Minecraft's own biome temperature. Above height 80 it gets 0.08 °C colder a block. Rain takes 5 °C, thunder 3 more.
- **Closed rooms** (`Room`): once a second the air is followed from where a player stands. If it ends at walls everywhere, within 2000 blocks, it is a
  room: no wind, two thirds of the day's heat and the night's cold stay out, and 3 °C more. Full block faces hold the air: walls, slabs, stairs, glass,
  panes and closed doors and trapdoors. Open doors, fences, bars, leaves and holes let it out. Block tags `malady:airtight` and `malady:drafty`.
- **Warm rooms:** every fire, lava or running furnace in a room, also in its walls, warms all of it: a campfire by 10 °C at 75 blocks of air, less in a larger
  one. Ice cools it, down to 5 °C. Heaters and air conditioners work on the same `Room.at(level, pos)`, see milestone 6.
- **Shelter that is not closed** slows the wind and keeps out up to a third of heat and cold. Deep under ground it is the same all year.
- **Fire:** a campfire or fire gives up to 18 °C, lava 30, a running furnace or magma 9, up to six blocks away and not through walls. Ice cools by 4. Block tags `malady:extreme_heat`, `strong_heat`, `weak_heat`, `cooling`.
- **Wind** rises and falls between 0 and about 7 m/s, in rain and storms up to 20, and more on mountains. It chills the more the colder it is, and dries.
- **Sun:** up to 6 °C, half with something on the head.
- **Wet:** 100 seconds of rain or a few in water soak one's clothes. They dry in five minutes on a mild day, in one or two at a fire.
- **What a body bears:** 14 to 30 °C in its usual clothes. Warm clothes lower both, the upper end by a third as much. Soaked, clothes lose 70 % of
  their warmth and it feels 9 °C colder; in the heat being wet helps by 11 °C.
- **Core temperature** drifts by 0.3 °C for each degree too cold and 0.2 °C for each too hot, most of it within ten minutes, and recovers within a few.

| Clothes | Warmth, whole set | Keeps off rain |
|---|---|---|
| Wool (wool, some string, leather for the boots) | 21 °C | no |
| Leather | 15 | 85 % |
| Metal | 4 | a third |
| Netherite | 8 | 40 % |

`data/malady/malady/clothing/*.json`; data packs and mods can add files.

| Core | |
|---|---|
| below 36 °C | shivering hands, slower, less stamina, hungrier |
| below 32 | costs vitality, below 30 twice as fast |
| above 38 | slower, less stamina, thirstier |
| above 40.7 | costs vitality, above 41.7 twice as fast |

- Without clothes a snowy night leads to hypothermia in two and a half minutes, a desert at noon to 39 °C in seven. Heat makes thirsty before it shows.
- Someone who has collapsed is not hurt further by cold or heat. A night's sleep never kills, but a cold bed leaves one cold.
- **Fever:** an infection from 25 % on raises the temperature, up to 40.4 °C. Fire Resistance takes away three quarters of the heat.
- **Frostbite** hits face, arms and legs that feel colder than -6 °C, once the body itself is cold, and in powder snow. Treatment: warm it slowly with bare hands.
- **Seen and heard:** breath in the cold, drifting sand and snow, wind, chattering teeth, dripping clothes, frost or a glow at the edges of the view.
- The body screen (H) shows the temperature of the body and the air, what it feels like and, with a small house, whether one is in a closed room or only sheltered; a click on it changes between °C and °F
  (saved in `config/malady-client.json`).

## Devices in numbers (milestone 6)

They take energy from NexTech's grid (a generator gives 128 FE/t). Using one with an empty hand does what it is for, **sneaking and using it switches it on
or off**. The laptop's Devices app has the same switch and a redstone setting, automations can watch and set the features below, comparators read them.

| Device | FE/t | Does | Features for automations |
|---|---|---|---|
| Water Purifier | 32 | makes a bottle of clean water in 10 seconds. Two tanks of 4 bottles; filled with bottles or a bucket (3), or by itself from a water source beside or under it. Glass bottles, waterskins and canteens fill at it, an empty hand drinks 35 % | levels `clean`, `raw` |
| Sterilizer | 48 | 4 kinds of things, 8 of each, in 20 seconds: dirty rags become clean, and rags, bandages, tweezers, scalpels, clamps and suture kits **sterile**. Starts 2 seconds after it was filled; taking things out early spoils it. Hoppers fill it, and take out from below | state `cycle`, level `progress`, event `finished` |
| Medical Fridge | 12 | 18 places. Blood does not age in it, cold packs get cold in half a minute | state `inside`, level `stock` |
| Patient Monitor | 8 | shows pulse, oxygen, temperature, blood and vitality of a player within 16 blocks **who wears a charged smart watch**: whoever has collapsed, else sleeps, else is nearest. Beeps with the heart, sounds an alarm; use it to mute | state `patient`, levels `blood`, `vitality`, setting `sound`, event `alarm` |
| Room Heater | up to 64 | holds 17, 20 or 23 °C in a closed room | setting `target`, states `air`, `room` |
| Air Conditioner | 8 | hangs on a wall and cools a closed room to 18, 21 or 24 °C, **with cold from a central air unit** through a duct behind it | the same, and state `supply` |
| Central Air Unit | up to 128 | heats and cools all rooms its ducts reach to 18, 21 or 24 °C | settings `target`, `mode` (auto, heat, cool), state `work` |

- **Warming a room takes time.** A device gives at most 3000 °C times blocks of air: 29 °C in a cabin of 75 blocks, 9 °C in a hall of 300, 3 °C in one of 1000;
  several add up. Two thirds of it are there after two minutes, and it goes as slowly when it is switched off, but within seconds once a door is open. The thermostat takes only the
  energy it needs. In the open a heater warms only who stands beside it, as a furnace does.
- **Ducts** join by themselves, to each other, to vents and to every side of a central unit but its front. Straight through a wall they fill the hole, and no air gets past
  one anywhere, so rooms stay closed. A **vent** sits on the end or the side of a duct and is opened and closed by hand. Every room is measured by itself and gets what it needs, so one can
  be heated while another is cooled. On `auto` a unit cools only what is more than 2 °C over the target. A vent gives as much as a room heater, a unit as much as three; what is missing is missing
  everywhere alike. Units on the same ducts share the work, and the first that is switched on decides. At most 1024 ducts; what is not loaded does not count.
- **Hidden ducts:** sneaking, a duct goes into the full block it is used on; or a full block is placed over a duct. From outside the block looks as ever. Who holds a duct, a vent, an air
  conditioner or a central unit sees all hidden ducts within 24 blocks through the walls. When the block is broken, the duct is there as a block again. They are saved with the chunk
  (`malady:hidden_ducts`), not in glass, slabs or blocks with contents, at most 4096 in a chunk.
- **An air conditioner** has a thermostat of its own, but makes no cold: it takes it from the central unit's power like a vent. Without a duct, with a unit that is off or that only heats, it stands
  still and its display says why. Vents in the same room do not warm it above what its air conditioner is set to.
- **Sterile** things are used first. They clean the wound like rinsing does, besides what they do anyway. Tools lose it with the first use.
- **Blood bags:** an empty one (paper, honeycomb, iron nugget) takes 20 % blood from whom one looks at, or from oneself, if they have at least 80 %; a full one gives it back
  to anyone. It is fresh for 10 minutes outside a fridge. Spoiled blood gives half and costs 30 % vitality.
- **Cold packs** (leather, kelp, clean water) stay cold for 5 minutes. Used, they take 0.8 °C off a fever or heatstroke and dull pain by 15 %, and have to be chilled again.
- **Health app:** one's own body (its vital signs only with a charged smart watch) with what each wound needs, the patients at one's monitors, the rooms with their thermostats, and the supplies. Laptops are told when a patient
  gets critical and when a fridge with fresh blood has no energy.

## Things to wear (milestone 6)

Slots beside the inventory, in survival and creative, for what is worn besides armor: head, eyes, face, neck and both wrists. Two more, under and over all clothes, appear as soon as a mod adds
something for them. Things are put on with the mouse, with shift and click, or by using them from the hand; on someone unconscious or asleep by using them on that player. Everyone sees them.
They are saved with the player and fall on death like the rest.

- **Smart watch** (left or right wrist): shows the time and the pulse on the arm, and sends the vital signs to patient monitors and the Health app. Without one, neither knows anything.
  **J** opens it, with pages for the time, needs (hydration, food, rest, stamina), nutrition (protein, vitamins, carbohydrates), vital signs, injuries and climate; arrow keys, A and D, the wheel,
  1 to 6 or clicks turn them. Its battery (96,000 FE) lasts two hours of wearing, six days of the game; at 10 % it beeps, empty it is dark and measures nothing. NexTech's Charging Pad fills it in
  about 20 seconds.
- **Surgical mask** (face): whoever wears it does not breathe into the wounds they treat: 6 % less infection with each treatment of an open wound.
- **Wool scarf** (neck; wool, string): 3 °C warmer, which counts for the face, so frostbite there gets rare.
- **Sunglasses** (eyes; iron nuggets, tinted glass): a quarter less heat from the open sun, and no **glare**. Without them the sky pales when one looks towards the sun, and bright sand
  and snow dazzle a little all day. Hats halve the sun's heat, in the slot for hats as well as in the one for helmets.

### For other mods

Everything is in `dev.malady.wear`, and `dev.malady.client.wear` for the looks. `TestClothes` in the game tests is a complete example.

- An item becomes wearable with the component `malady:wearable`: `new Item.Properties().component(Wearable.COMPONENT, Wearable.in(WearSlots.HEAD))`. It says which slots, and the layer: `under_clothes`,
  `over_clothes` or `over_armor`.
- How it looks: either a texture in the layout of a skin (`.texture(id)`, in `textures/entity/wear/`), which is drawn around the parts of the body that belong to the slot; or a `WearRenderer`,
  for which `ItemOnBody` draws the model of the item itself.
- `Wearing.measured` tells whether something that works measures a player: things with the component `malady:charge` (FE) work only while there is some.
- `Wearing.get`, `all`, `find` and `wears` read on both sides, `Wearing.set` changes on the server, `Wearing.CHANGED` tells.
- New slots are registered in `WearSlots.REGISTRY`, with an icon in `textures/gui/sprites/wear/` and a name `malady.wear.slot.<namespace>.<path>`.
- What it does can be said with data alone: the item tags `malady:measures_vitals`, `malady:covers_breath` and `malady:shades_eyes`, and warmth and dryness in `malady/clothing` as for armor.

## Balance and API (milestone 7)

**Game rules**, so every world has its own: in "Edit Game Rules" while a world is made, or with `/gamerule`. All in %, 100 is usual, up to 1000.

| Rule | Changes |
|---|---|
| `maladyThirst`, `maladyHunger`, `maladyTiredness` | how fast the needs grow; hunger also uses up the reserves of the diet |
| `maladyExhaustion` | stamina that running, fighting and mining cost |
| `maladyDamage`, `maladyBleeding` | what blows do, and how much fresh wounds bleed |
| `maladyInfection` | how fast wounds get infected; 0 never |
| `maladyHealing` | how fast bodies heal |
| `maladyClimate` | what cold and heat do; 0 nothing |
| `maladyCollapse` (yes/no) | whether a body collapses before it dies |
| `maladyOrgans` (yes/no) | whether what goes through a player hurts the organs on its way |
| `maladyHunting` (yes/no) | whether creatures bleed, flee and die by what was hit, and dead animals are dressed by hand |
| `maladyDeadlyOrgans` (yes/no) | whether a hit in the brain or the heart kills a player at once ([ORGANS.md](ORGANS.md)) |
| `maladyDifficulty` (yes/no) | on Easy thirst, hunger, tiredness, infection, cold and heat are a quarter weaker, on Hard a quarter stronger |

`config/malady.json` holds the same names: what they are in **new** worlds, for servers and modpacks. Worlds that exist keep theirs.

**How long it takes** on Normal, for a player who rests, eats and drinks (`BalanceGameTests` measures it, and the build fails if it drifts too far):

| Wound | Untreated | With a rag | Treated |
|---|---|---|---|
| Laceration 20 / 40 / 70 | 7 min / 15, infected / deadly | 4 / 8 / 18 | 2 / 4 / 6 |
| Deep wound 20 / 40 / 70 | 11, infected / deadly / deadly | 6 / 13 / deadly | 3 / 5 / 9 |
| Bite 20 / 40 / 70 | deadly after 11 minutes | 5 / 9 / deadly | 2 / 4 / 7 |
| Burn 20 / 40 / 70 | 7 / 16, infected / deadly | 4 / 9 / 20 | 2 / 3 / 6 |
| Broken bone 20 / 40 / 70 | 17 / 33 / 58 | the same | 3 / 6 / 11 |

**For other mods**, above all Pathogenesis: [ADDON_GUIDE.md](ADDON_GUIDE.md).

## Wood and fire (milestone 8)

Nothing here but the trowel is crafted: it is made where it stands, with the hands. Each step is a `Work`: it takes its time, everyone sees it, and it counts only when
the hands get there; walking away or changing the item stops it.

- **Felling:** an axe chops at logs that carry leaves which have grown there. Every blow cuts a real hole into the trunk where it hits, 3 to 8 blows by the axe (iron 6), more for
  trunks of four. Then everything above the cut falls away from the player as one piece, hurts who stands there (3 to 16 with the distance from the stump; a helmet helps),
  and its logs and what leaves drop lie along where it fell. The stump stays. Walls and beams of logs, and hedges, break as ever; so does a single log of a tree while sneaking.
- **Splitting:** a log that stands alone on the ground, hit from above twice, falls into four split logs of its wood. One is fuel for half an item in a furnace.
- **Campfire:** kneel down and lay four split logs, one by one; a hand takes them off again. Flint and steel (three strikes) or a fire charge light it, or a stick, drilled for 5 seconds
  (works 60 % of the time, 15 % in the rain, and is used up). Four burn for 12 minutes; wood can be added meanwhile.
  Everything that works over Minecraft's campfire works over it: food, hanging buckets, warmth. Minecraft's own campfires are gone, also those with soul fire: no recipes, not in
  the creative inventory, fishermen sell four split logs instead, and any that is placed, generated or in an older world becomes one of ours with four split logs.
- **Burning:** all pieces burn at the same rate, and those laid together are gone together: brown first, then black patches that grow, with glowing cracks as long as there is fire. They get thinner, and over the second half the flames sink.
  Every second piece leaves charcoal, which an empty hand takes out of the ash when the fire is out. What is hardly singed can still be taken as wood.
- **Fireplace:** a trowel used on the side of a block of stone, bricks, concrete and the like (tag `malady:fireplace_materials`) opens a fireplace there that keeps its look.
  Up to three beside each other become one, with one pile of wood and one fire over the whole width. It takes four split logs per block and burns 16 minutes when it is full,
  half as long again behind closed doors.
- **Chimney:** the trowel makes one from each block above a fireplace, up to the open sky; one is enough for a wide fireplace, and all of them smoke. It can be behind the fireplace as well, so that
  there is room above it: use the trowel on the blocks behind, or on the front of the fireplace again and again, which goes up block by block. Without a way out the fire goes out after 12 seconds.
- **Ornaments**, put on by hand: glass, clear or dyed, panes or blocks, are two sliding doors (the one that is grabbed, left or right, slides over to the other, always within the block), iron bars a screen (both over the whole width, one item per block), a wooden slab a
  mantel, a copper, iron or gold ingot the metal at the sides. The doors are bare sheets of glass: metal is only at their outer sides, black or that of the ingot. Another ornament of the same kind
  replaces what is there. Sneaking with an empty hand takes off what one points at: the mantel at the top, the metal at the sides, doors or screen in the middle (out of open doors the wood comes
  first). The trowel does the same, and then turns fireplace and chimney back into the block they were.
- Chimneys beside each other share one rim around all of them.

## Herbs (after milestone 9)

`herbs/`. Medicine for the first days, before there is honey, sugar or paper: plants that grow wild, ground by hand. Every remedy is a weaker one of what is crafted later.

| Herb | Grows in | Remedy | Does | Later |
|---|---|---|---|---|
| Feverfew | plains, forests, swamps | Feverfew Paste, eaten | 18 % less pain, 0.3 °C cooler if too warm | Painkillers: 30 % |
| Thyme | taiga, windswept hills, meadows, birch forests | Thyme Paste, eaten | a minute against every infection | Antibiotics: two minutes |
| Yarrow | plains, meadows, savanna | Yarrow Poultice, on open wounds | up to half the bleeding, some germs less | Disinfectant, Suture Kit |
| Calendula | savanna, jungle, sunflower plains, forests | Calendula Salve, on burns | heals about twice as fast | Burn Salve: 2.7 times |

- The plants are flowers as Minecraft's are: for pots, bees, compost and burn salve. Bone meal on one gives another. They only grow in newly generated land. Where is in the biome
  tags `malady:grows/<herb>`, how many in `worldgen/placed_feature`.
- **Mortar and Pestle** (stone or cobblestone, a stick) stands where it is put, on the ground or on a table. Put in three of the same herb, one by one, then grind with an empty hand: the pestle pounds four
  times and then goes around the bowl, 4 seconds in all. An empty hand takes out two remedies in a leaf. Work that was disturbed goes on where it was; sneaking takes herbs out again.
- The pestle really moves in the world (`MortarRenderer`, `Pestle`), and the hands follow it, one's own and those of others (`MortarWork`). The view goes to the bowl meanwhile.

## Moving (milestone 9)

`agility/`. The jump key does it, walking ahead on the ground; if there is nothing to go over, it is a jump as ever.

- **Paces** (`Pace`, `Keys`): ahead alone is a walk (4.3 blocks a second), with Shift a jog (5.6, Minecraft's sprint), with Ctrl a sprint (7.0), each only as long
  as the key is held. A sprint empties stamina in 20 seconds, a jog in about a minute. Sneaking is on C for that, and saving a creative hotbar on V instead
  of C; saved options are only changed where two of these would share a key. While flying, swimming, riding or on a ladder Shift still sneaks. A sprint
  is a second modifier of the walking speed on top of Minecraft's, so that everybody knows of it.
- **Vaulting**: while jogging or sprinting, over whatever is 0.6 to 1.5 blocks high (blocks, fences, walls) and up to about two blocks deep, with one hand on
  it. The hand stays on it, sliding along, until the feet are down on the other side; then the run goes on. Out of a sprint it is about a third faster than
  out of a jog, begins a little further away, and keeps the speed. Costs 5 stamina.
- **Jumping out of a sprint** takes 35 stamina at once, so two or three jumps and one is out of breath. Jumping out of a jog, a walk or while standing costs next to
  nothing, as before. Vaulting, climbing and being thrown by a blow are no jumps (`Agility.jumped`).
- **Doors** (`Doors`): opening or closing one by hand puts the empty hand on its handle, or the other hand if the main one holds something. One has to be within a block of the leaf, open or closed. Every door swings on its hinges
  for a third of a second (`DoorSwings`), whoever opens it; this is only seen, one can pass at once as ever. Meanwhile it is left out of the picture of its chunk.
- **Barging**: running into a closed door, in a jog or a sprint, bursts it open with a shoulder, and the run goes on. Both leaves of a double door if one hits both. Not iron
  doors, which no hand opens either. Costs 4 stamina, and may bruise that arm: 12 % in a jog, 30 % in a sprint, and worse then. It is the arm that holds nothing,
  or the better one if that is badly hurt. The client opens the door at once and leads one past the open leaf; the server checks it and closes it again if it was not allowed.
- **Climbing**: onto ledges 1.3 to 2.5 blocks high, so two blocks, or a block with a fence on it, if there is room to stand up there. Costs 12
  stamina. Not with an arm that is broken or as badly hurt (impairment 0.6), and neither of them with broken legs.
- **Hanging**: in the air, Enter (pressed or held) takes hold of an edge that is 1.35 to 2.15 blocks above the feet; so a wall of three blocks is caught
  with a jump. W pulls up if there is room to stand (9 stamina), S lets go, A and D go along the edge as far as it goes (not around corners), and the jump
  key jumps off and turns around by 180° (5 stamina). Keys that were down while catching have to be let go first. Hanging takes 0.12 stamina a tick, about
  40 seconds with all of it; without any left, or with a broken arm, one falls. It breaks a fall, unless one falls faster than 0.9 blocks a tick. The
  hands do nothing else meanwhile. `Hang` finds the edge: something solid under both hands, 0.15 blocks of room above it, and room for the body. Tops of
  fences and walls are no such edge.
- **Sliding**: the sneak key while sprinting (about 5 blocks) or jogging (about 2.5 blocks). One is as low as when crawling, so it goes through gaps one block high; without room to stand behind them one crawls on. Further on ice. The
  view steers a little, jumping jumps out of it, S stops it, and it never goes over an edge. The key can be pressed shortly before landing. Costs 3
  stamina, and is not possible with broken legs. A client slides at once and tells the server, which lowers the player there as well.
- **Walking, jogging and sprinting** are animations of their own in third person (`Running`, `AgilityPose.run`, with the numbers of each pace in `Gait`): a calm
  walk that sinks into every step, also backwards; a jog that bounces; or bent ahead with long steps and pumping arms. The faster the pace, the quicker the
  steps. The weight comes down on each foot, but nothing sways to the sides. Limping and sneaking keep Minecraft's steps.
  Jumps have poses as well: a knee drawn up while standing, a leap while running, and a dip when landing. In first person both hands swing with the same steps, straight
  ahead in a jog and to the middle in a sprint (`HandSwing`, not without view bobbing). An empty hand hangs down out of sight unless it runs or
  hits something; what is held stays in view. Limping, sneaking and everything else goes before it.
- The **hotbar** goes down out of sight 3 seconds after the last change of slot or items or use of one (`QuietHotbar`), and comes back with the next.
- **Crawling**: Z goes down on the floor and gets up again, the jump key gets up as well. One stays down as long as there is no room to stand, and
  water, riding or flying ends it.
- `Move` finds the way by looking for room, not for certain blocks, so it works with blocks of other mods. The whole way is checked with the size of a
  standing player before it begins. As with all movement in Minecraft, the player's own computer moves them; the server checks who is able to, takes the
  stamina, and tells everybody else.
- Own animations for all of it (`AgilityPose`, `FirstPersonAgility`): hands are put where the edge really is. Crawling is not the swimming animation,
  also where Minecraft itself makes one crawl; swimming in water stays as it is. The view leans a little, unless view bobbing is off.

## For developers

- Wood and fire: `hearth`. The doors of a fireplace are drawn by `DoorRenderer`, because they slide; everything else of it is in the chunk. Trees fall by `TreeFall`, which is the same on the server and all clients, so that only its beginning is sent. The blocks are drawn from their block entities by
  `client/hearth/Drawings`; items, tags and data come from `tools/hearth.py`,
  also the moving pictures of the fire: one for each width. The block at the left end of a fireplace keeps the wood and draws the fire of all.
- `FirstPersonWork` is one's own hands at work, in moments between which they move; `WorkClient` the same for how others see it.
- `Body` is immutable and holds one value per `BodyStat`. Change it only with `Bodies.update`: each change is sent to clients.
- Stat ids are saved in worlds: never rename one. A new stat needs no migration; it starts at its initial value.
- `/malady body get|set|reset <player>` `/malady injure <player> <type> <part> <severity> [<foreign body> <count>]` and
  `/malady infect <player> <0-100>` for operators.
- `BodyRates` works out once a second how fast everything goes in a body: `BodyRates.of(player, Rate.THIRST)`.
- `./gradlew build` also compares the API for other mods with `api/malady.txt`; `./gradlew apiDump` writes that file anew after a change that is meant.
- `./gradlew build` runs the server tests, `./gradlew runClientGameTest` takes pictures in the real game.
- `MALADY_SCENE=needs ./gradlew runClientGameTest` takes only that part; the others are `injuries`, `items`, `treatment`, `shards`, `climate`, `wear`, `watch`, `ducts`, `rules` and `devices`. `./gradlew runGameTest runClientGameTest --configuration-cache` runs both at once.
- Animations: change `art/player.bbmodel` in Blockbench, use "Export Animations to Java", then `python3 tools/import_animations.py <file>`.
- `./gradlew runTwoPlayers` starts two real games, a healer and a patient on a local server, and treats every part from several sides, with either hand; pictures
  in `build/run/twoPlayers`. `MALADY_ONLY=leg,lying` takes only those scenes, `MALADY_PARTS=doors` only that part (together, work, moves, doors).
- Stances and small movements come from Blockbench. At another player's wound `Reaching` aims the arms on top of that; `Wound` poses the patient's model
  to find where the wound is. Minigames draw on a `Canvas`, which mirrors them for the left hand.
- `TreatWork` carries the hand and the progress from the healer's client, ten times a second at most, and the server passes it on; it never changes a wound.
  `WoundLook` turns injuries and running treatments into textures (`textures/entity/wound`, four pixels to one of a skin, made by `tools/assets.py`).
- Items are 3D models made by `tools/item_models.py`. Moving parts (caps, the strip of a bandage, tweezers, the water level) are several models, chosen by the
  item model property `malady:frame`. `Holding` describes how each item is held, played with now and then, and swallowed: once for one's own arms, the arms
  others see, and the item itself. Bandages and splints take both hands if the other one is free.
- Minigames: one class each in `client/minigame`, without knowledge of the screen. `Minigame.aim()` is what a steady hand does; the pictures play them with it.
- The client tells how well a treatment went, and the server believes it, within 0 to 1 and not before a second has passed.
- `Surroundings` is what the weather is like for a player, known to all clients that see them; it is not saved.
- Nutrition and clothing data, icons, dressings, items and recipes: change `tools/assets.py` and run it.
- Devices: one block entity each in `device`, all on `DeviceBlockEntity` (energy, switch, redstone, saving). Their types, with the features, are in `MaladyPlugin`, the `nextech`
  entrypoint; ids and feature values are saved in worlds, never rename one. Only NexTech's public API is used.
- Blocks are made by `tools/device_models.py`: every part is a model, put together by the blockstate. Doors, things inside and screens are drawn by `client/device`.
- Something else that warms or cools a room implements `AirSource` in its block entity.
- `Vitals` works out what instruments read from a body. `Kept` holds until when blood is fresh and packs are cold, as a game time, so that nothing has to tick.
