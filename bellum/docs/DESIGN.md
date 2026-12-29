# Bellum — design

Firearms for Minecraft 1.21.9 (Fabric), in the spirit of Timeless and Classics, but deeper in how guns are made and in what bullets do.
**Approved 2026-12-25.** Required: Fabric API, NexTech (>= 1.0.0), Malady (>= 0.1.0). Single-player and multiplayer.

Decided by the user: production by hand first, then by machine; one pistol finished to a high standard before any other gun; realistic
handling; invented names with real calibres.

## Core idea

A gun is a machine made of parts, not an item with a damage number. How well the parts were made, how clean they are and who holds it
decide where the bullet goes. What the bullet does follows from its energy and its way through the body.

## The first gun

**Corvus** (working name): a semi-automatic 9 mm pistol with a steel frame and a 12-round magazine. Own design, own model with moving
slide, hammer, trigger and magazine.

## Handling

| Action | Default key | What happens |
|---|---|---|
| Fire | left click | only if a round is in the chamber and the safety is off |
| Aim | right click | through the real sights; no crosshair while a gun is held |
| Reload | R | swaps the magazine for the fullest one carried; the old one is kept. Without a loaded one, or sneaking, it is only taken out |
| Rack the slide | hold R | chambers a round, throws out the one that was in there; with a jam, R clears it, held or not |
| Check | N | tilts the gun and looks at magazine and chamber: roughly how full, never an exact number |
| Safety | Y | |

- **Magazines are items.** Rounds are pressed in one by one, by using the magazine with cartridges in the inventory.
- **The chamber counts:** after the last shot the slide stays open; reloading with a round in the chamber gives 12 + 1.
- **No ammunition counter.** Sound and slide tell that it is empty.
- **The body aims** (Malady, `Grip`): sway grows with exhaustion, pain, a wounded arm, a hurt lung and lost blood, up to five times. Without blood everything swims slowly as well. The arm with the gun counts twice.
  If the other arm has lost more than half of its use, as when it is broken, it hangs down and one shoots with one hand; a splint gives it back. Hurt hands take up to two and a half times as long for everything,
  and even a badly hurt one still has to bring the magazine. Painkillers help as far as it is the pain. Jogging and sprinting lower the gun. Leaning on nothing, crouching and holding still help.
- Every action has a first-person animation with visible arms and a third-person one that others see.

## Ballistics

Computed on the server; the client shows its own shot at once and never decides what was hit.

- **Flight:** real speed with drag and gravity, one block being one metre. 9 mm: 8 g, 360 m/s, about 520 J at the muzzle. That is 18 blocks a
  tick, so the way is traced in pieces and nothing is skipped. Distant shots take time and drop.
- **Spread** comes from the barrel's quality and wear, not from a random cone for hip fire: from the hip one misses because the gun moves.
- **Materials:** what a block costs in energy is its real thickness along the bullet's way times its material (block tags, so data packs can add
  to it). Doors, panes, fences and leaves are shot through, more slowly on the other side; a full block of stone is not. Glass breaks (game rule).
- **Ricochets** off stone and metal at flat angles, with less energy.
- **Sound:** a crack for whoever the bullet passes, and the report later and duller with distance. Mobs near by hear shots.
- **Lag:** others are seen a little late, by up to four ticks even without any delay of the net. The shooter's game says where it saw those near the aim, and the server hits them there. It accepts only places where a player really was in the last half second, and for mobs up to two blocks beside them.

## Wounds (through Malady's API)

The bullet's line is traced through boxes for head, torso, arms and legs that follow the player's pose, so one bullet can go through an arm
into the chest.

| What happens | Result in Malady |
|---|---|
| Bullet stops in the body | a gunshot wound with the bullet in it: tweezers, then stitches |
| Goes through | two wounds, the exit larger, nothing in them |
| Hits bone in a limb | a fracture besides, and sometimes bone splinters |
| Fragments, ricochets, splinters off blocks | shallow wounds with shards |
| Stopped by armor | a bruise, at worst a broken rib's pain and lost breath |

- Severity follows the energy left **in** the body, so a bullet that goes through at close range can do less than one that stops.
- Hollow points open up: worse wounds, poor against armor. Full metal jacket goes through more.
- **Minecraft's armor** stops bullets by material and by the part it covers: leather nothing, iron a pistol bullet at a distance, netherite nearly
  always. Ballistic vests come later, as something to wear through Malady.
- **Mobs** have no Malady body. They take normal damage from the energy left in them, times how bad the worst organ on the way is. Mobs without an anatomy (slimes and the like) are hit in their box.
- Head and heart shots are usually deadly; others mostly bring a collapse first, so that friends can save someone.

## Dirt, wear and jams

- Each gun carries dirt and the wear of barrel, slide and springs. Rain, mud and swimming add dirt.
- Jams follow from dirt, wear, bad magazines and bad cartridges: failure to feed, a case stuck in the slide, a dud. Each looks
  different and is cleared by the matching movement. A clean, well-made gun practically never jams.
- Numbers (`Dirt`): 250 shots fill a clean gun with dirt; one shot in some thousands jams when clean, one in 140 at half, one in 14 when filthy.
  Whether a shot jams follows from the `luck` in the gun's state, so that the shooter's game shows it at once and always agrees with the server.
- **Cleaning** is done by hand at the bench: take apart, brush, oil, put together.
  Built 2026-12-26: whoever steps up to an empty bench with a gun in the hand can take it apart (12 steps, 10 without a magazine).
  Of the dirt goes as large a part as the brushing and oiling is good. The gun waits on the bench if one leaves, and drops if it is broken.

## Production

### By hand
Work happens in the world, as with Malady's hearth, not in a crafting grid.

1. **Steel** from iron and charcoal in a covered crucible.
2. **The gunsmith's bench,** two blocks wide, with a vice. The part lies visibly in it.
3. **Each part has its own work:** saw and file the frame and slide, drill and rifle the barrel, wind the springs. Short minigames; steady
   hands give better parts. Malady's tiredness and hurt arms make it harder.
4. **Assembly:** the parts are laid on the bench and put together one after another.
5. **Cartridges** one at a time in a hand press: case, primer, powder, bullet. Spent cases are picked up and used again.

Quality (rough, sound, fine, precise) belongs to each part and decides spread, wear and jams. Parts can be replaced one by one.

**As built (2026-12-26):** `bench/Act` lists the 17 steps, from drilling the barrel to pushing in the magazine, each with one of four things the mouse does: go round, push and pull, tap, carry. The bench wants 8 iron ingots, 6 iron nuggets and 2 planks before it begins; they lie on it until they are used, come back if it is broken, and unfinished work waits. Work that is too fast, crooked or beside the pin is worse. There are two qualities so far, not one for each part: the **barrel** (spread from 0.02 to half a degree) and the **fit** (0.6 to 4 times as many jams as a sound gun). Hurt arms tremble and limit what can be reached. Small parts (trigger, hammer, pins, magazine) have no work of their own yet, and iron stands in for steel.

`client/bench/Layout` knows where everything is in each step, `Work` turns the mouse into work, `BenchRenderer` draws it. Others are only sent how far a step is; tools, hands, sounds and filings follow from that on their side.

### By machine (NexTech power)
| Machine | Does |
|---|---|
| Lathe | barrels, bullets |
| Milling machine | frames, slides |
| Stamping press | cases, magazines |
| Loading machine | cartridges in quantity |

They give even, precise parts, take power through NexTech's cables and show up in the laptop's Devices app and in automations. Handmade
parts stay useful, as only patient handwork reaches the best barrels. NexTech's fluids (cutting oil) may follow once they are released.

Recipes are game recipes, not instructions: they name materials of the game and leave out real chemistry and dimensions.

### Cheap enough for 20 at once
- A workplace costs nothing while nobody works at it: no ticking block entity. The minigame runs on the worker's own computer.
- The server gets the start and the result of a step, checks place, materials and a plausible time, and never simulates the game.
- Others see an animation computed from one synced start time and step, not from messages every tick, and only from near by.
- Models are loaded once and shared; parts in a vice are the same meshes as those in the gun.

## Milestones

1. **Shooting** (built 2026-12-25, except leaning on walls): the Corvus with model, animations and sounds; magazines and chamber; ballistics, materials, impacts. Items from the creative tab.
2. **Wounds:** ways through the body, exits, bones, fragments, armor, both kinds of bullet (built 2026-12-26 with steps 1 and 2 of Malady's organs: bullets tell Malady what they went through, and it decides how animals die); aiming with a hurt body (built 2026-12-26); two players shooting at each other (tested 2026-12-26, `./gradlew runTwoPlayers`).
3. **Dirt, wear, jams,** cleaning and taking apart. Dirt, jams and cleaning built 2026-12-26; still to do: wear of the parts.
4. **Handmade:** steel, bench, parts, assembly, hand press. Bench, parts and assembly built 2026-12-26; still to do: steel, hand press.
5. **Machines** on NexTech power.
6. **Balance,** game rules, guide, release. Then the next guns: shotgun, rifle, revolver.

## Technical notes

- Bellum depends on the core mods, never the other way round. What they lack is added to them in general terms, pushed there, and names no Bellum.
- Bullets are no entities but lines computed on the server; clients get start, way and hits for the tracer, sound and marks.
- Damage type of its own that bypasses Minecraft's armor formula and hit cooldown; Bellum computes armor itself, then `HealthEvents.WOUNDS` answers
  with the wounds it worked out.
- A gun is a data component (parts, dirt, chamber, magazine); a gun type is data, so that later guns need little code.
- **From Malady:** its running poses move the same arms. `dev.malady.client.api.Hands` tells which arms Malady needs and how a player runs; Bellum's poses come after Malady's.
- **Organs** come from Malady (`Anatomy.passage`, its `docs/ORGANS.md`). `Track` follows one bullet through one body: armor, flesh by the block, bones that cost energy, break and turn it aside,
  and where it stops. `BulletWounds` makes wounds of it: entry and larger exit, bullet or fragments inside, bone splinters, broken bones, bruises behind armor, one cut for a graze.
  A 9 mm full metal jacket leaves about 350 of its 520 joules in a chest, a hollow point all. A player hit in heart or brain dies (`maladyDeadlyOrgans`).
- **Armor** counts by the piece that covers the part (`Armor`): diamond holds a 9 mm, iron takes about 380 joules, leather nearly nothing; what is through once has to get out through it again.
- **Making things:** `python3 tools/corvus.py [preview folder]`, `tools/bench.py [preview folder]`, `tools/animations.py`, `tools/sounds.py`. Animations are Bedrock files. The geometry is a Bedrock `poly_mesh` with rounded edges; whether Blockbench opens it has not been tried.
- **Tests:** `./gradlew runGameTest` (server), `BELLUM_SCENE=hip,reload,rack,check,others,walls,prone,walk,impacts,water,fresh,icons,items ./gradlew runClientGameTest` (pictures; any of these).
- **Effects:** none of Minecraft's particles. `client/effect/Particles` (at most 500: smoke, dust, sparks, drops, shards), `Chips` (at most 220 pieces with the block's texture), at most 120 cases and 200 marks; all only on the client, and fewer with Minecraft's particle setting.
- **Three versions of a gun:** full before one's own eyes (5444 sides), `_far` within 6 blocks (2508), `_low` beyond (1000).
- **Lying down:** still, both hands hold the gun and it is steadier; crawling along, one hand holds it, and it can be fired but shakes and kicks more.
- **Sounds:** handling is cut from CC0 recordings (`tools/recordings/CREDITS.md`); shots, hits and cases are made by `tools/sounds.py`.
- **A new gun** is empty, without a magazine, and its slide stands open.
