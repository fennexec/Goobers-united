# Organs — design draft

Asked for and approved 2026-12-26. Steps 1 to 4 are built (2026-12-26). Fish, birds, squids and other small animals have no anatomy yet. Step 5 is still to come. Models: the hit zones of Sniper Elite and theHunter: Call of the Wild.

## Core idea

What a bullet, an arrow or a blade does depends on **what lies on its way through the body**. Players and mobs share one anatomy, but not one simulation:
players get wounds to find and to treat, mobs get a light version that is made for hunting.

Malady's rules stay: every danger announces itself, and everything survivable can be treated without electricity.

Malady owns the anatomy and knows no guns. A weapon mod asks: this line, through this body, what does it hit, in which order and how deep? Malady uses the same for arrows and tridents.

## Zones

| Zone | A hit on a player | A hit on an animal |
|---|---|---|
| Brain | death | drops at once |
| Heart | death within seconds | a short run, then dead |
| Lung (2) | short of breath, stamina gone, slowly worse; may collapse | runs, dies soon; frothy, bright blood |
| Liver | heavy bleeding inside | dies after a while; dark blood |
| Stomach, guts | little at first, then a severe infection | runs far, dies late; some of the meat is spoiled |
| Kidney (2) | bleeding inside, strong pain | as the liver |
| Spine | the legs give way until it has healed | falls and cannot run |
| Large artery (neck, arms, thighs) | very fast bleeding: seconds count | strong trail, dies soon |
| Bones (skull, ribs, limbs) | break, turn a bullet or slow it, splinters | limps |
| Muscle only | today's wounds | may recover |

Nothing is permanent: a spine heals too, with a brace and rest.

## Players: finding it, then treating it

**Bleeding inside** is the new danger. It costs blood like any other, but no dressing stops it. It shows: pale sight at the edges, cold hands, a fast pulse, a hard belly,
coughing blood. The body screen names only what is known: "hurt inside" at first, the organ after an examination.

| Step | New work by hand | For |
|---|---|---|
| Examine | feel the pulse; listen at the right places with a stethoscope; press the belly | says which organ it is |
| Tourniquet | wind it tight, but not too tight; it must come off in time | arteries of arms and legs |
| Pack | press gauze in and hold the pressure steady | deep bleeding, neck |
| Seal the chest | stick it on while breathing out | a hole in the lung |
| Relieve the chest | find the gap between the ribs | a collapsed lung |
| Open | one steady cut along a line | before any surgery |
| Clamp | find the source under the welling blood and close it | liver, kidney, arteries |
| Sew an organ | the stitches, on something that moves with breath and pulse | lung, stomach, guts |

Washing out, removing bullets and splinters, and closing the skin use the minigames that exist.

- **First aid** works anywhere and buys time; alone one can do it on oneself, except behind one's own back.
- **Surgery** is for torso and neck. It needs a patient who lies still and something against the pain. Dirt, bad light and shaking hands make it worse.
- **Without a surgeon** nobody is lost for certain: packed and at rest, a moderate injury heals slowly by itself, with a risk.
- As now, everything can be done in a hurry for half the effect.

## Mobs and hunting

- **Anatomy is data:** boxes for organs and bones, fixed to the parts of the body, one file per shape (human, four-legged, bird, fish ...) with sizes per animal. Other mods' mobs can get one;
  without one they take plain damage as today.
- **Undead and odd ones:** zombies fall only to brain and spine and hardly bleed; skeletons are only bone; slimes, golems and the like have no organs.
- **A hurt animal** flees, slows down, limps, lies down and dies of blood loss, with drops of blood to follow. Their colour tells what was hit.
- **At the carcass** one can look at the way of the shot: skeleton and organs, the line, distance and what killed it. A clean kill gives all meat and a whole hide.

## Cheap enough for 20 players

- An anatomy is looked at only when something hits. Unhurt mobs cost nothing.
- Hurt mobs keep a few numbers and are looked at once a second. Blood on the ground exists only on the client and is limited.
- Minigames run on the healer's own computer, as all others do.
- A body is told to its own player at once, but to others only once a second and only if there is something to see (`Bodies.tick`).
- That a cave is no closed room is remembered for a second, for all players in it (`Room.around`). Devices still look for themselves, so that they notice a closed door at once.
- The server does not know the exact pose of an animated model, only place, turn of body and head, and stance. Organs follow those, so legs in mid-stride are approximate.

## How step 1 works

- `data/<namespace>/malady/anatomy/*.json` hold boxes for parts and organs in the pixels of Minecraft's models; `tools/anatomy.py` writes them. Synchronised, so the client can draw them.
- `Anatomy.passage(entity, from, way)` puts them into the stance the entity has (turned, looking, crouching, lying, small as a baby) and cuts the line with each. A line that passes within 2.5 pixels
  grazes: the server does not know how far a leg is swung.
- `/anatomy` (operators, on the client) shows parts and organs through the skin.
- Arrows and tridents hit the part they strike, no longer one by chance. What they do to organs comes with steps 2 and 3.

## How step 2 works

- `Health.struck(...)` tells Malady what went through a creature; Malady does it itself for arrows and tridents, and Bellum for bullets. It returns the damage that is left to do: animals take half,
  and never more than 35 % of their health from one hit, as their wounds do the rest. A brain hit kills at once. Animals as small as a chicken take the plain damage.
- **Bleeding,** in % of the blood each second: heart 30, artery 8, each lung 4, liver 1.8, each kidney 1.4, stomach and guts 0.6 each, muscle 0.5. Only muscle stops by itself, after about 40 seconds.
- **Slower:** a broken leg takes 35 % of the speed, blood loss up to 65 %. With a broken spine or less than 25 % of its blood, an animal lies down. A broken leg mends within three minutes.
- **Flight:** 15 seconds, or until it falls if something inside is hit; away from the shooter. Others of its kind within 14 blocks start as well.
- **Trail:** bright red from arteries, pink with bubbles from the lung, nearly black from liver and kidneys, brown from the guts. It stays for about 6 minutes, less in rain, at most 700 spots, and only
  for those who had the animal loaded: it is gone after joining again.
- **Carcass:** a wild, grown animal that a player has shot lies there for 5 minutes. Looking at it shows bones, organs, the way of each shot, the distance and how far it ran.
- **What is seen inside:** the hide fades to glass. Organs and bones are models of small cubes in `assets/malady/organs/*.json`, stretched into the boxes of the anatomy; `tools/organs.py` sculpts them,
  and resource packs can replace them. What was hit keeps its colours and shows the wound channel, the rest is greyish.
- **Dressing** takes 3 seconds with a hunting knife. A sword works too, but halves hides, wool and feathers. Stomach and guts spoil half of the meat, each further hole 12 %; more than two holes halve the hide.
  A clean kill, one shot that hit neither, gives the best of three rolls of Minecraft's loot.
- Villagers, illagers and piglins bleed and limp too, but drop their loot as before. Undead, spiders, creepers and endermen (tag `malady:bloodless`) only have weak places. Pets are left out of flight and carcass.
- **Pets** (tame ones, horses too) bleed as much, but lose only a fifth of that blood, so that there is time. Looking at one tells what it needs: a chest seal for the lungs, gauze for each other organ,
  a bandage or rag for muscle, a splint for bones and the spine. Used on it, the item opens the same game as for players; sneaking does it in a hurry for half the effect. Treated, it always lives:
  how well it was done decides how much still seeps out. A splint heals eight times as fast. Another shot opens the wound again.
- The game rule `maladyHunting` turns all of this off.

## How step 3 works

- `Health.hurtInside(player, passage, force)` gives the injuries of the organs on a way. Malady uses it for strong arrows and tridents, Bellum for bullets. Bones hold an arrow, but it may pass between two ribs.
- An organ's injury is an ordinary `InjuryType` with `Properties.of(organ)`. No bandage reaches it. All but arteries and the spine are **hidden**: "hurt inside", until examined. A collapsed lung or a bad
  infection is found by itself, as nobody could overlook it.

| Injury | Blood at the worst, % a minute | Else | First aid |
|---|---|---|---|
| Artery | 40, seen outside | collapse within one to three minutes | tourniquet until it has clotted, up to about three minutes, then gauze; on neck and torso gauze at once |
| Lung | 5 | takes breath; air gathers beside it, and past 50 % costs vitality | seal, and a needle against the air |
| Heart, if the rule spares it | 22 | | gauze |
| Liver, kidney | 16, 15 | the kidney hurts most | gauze |
| Stomach, guts | 4 | infection from inside | gauze, antibiotics |
| Spine | none | only crawling, until it is better than 25 | a splint as a brace |

- Pressed or tied off, blood clots four times as fast. A tourniquet that stays longer than eight minutes lets the limb die slowly.
- Small ones heal without help; those of 65 % kill without, and are survived with first aid in a hurry. `InsideGameTests` holds that down.
- **Pulse:** the heart in the body screen, for oneself and others, with nothing in the hands. The fingers look for the artery at the wrist and count; what they feel is the patient's real heartbeat (`Vitals`).
  It tells the rate and one thing more: blood lost inside, thin, hot, cold, fast, calm, or a hurt heart that stumbles. In a hurry the rate is rough and nobody can tell that the blood is lost inside.
  There is none below a tourniquet; the other wrist is taken if that one is free.
- The game rule `maladyOrgans` turns it off for players.

## How step 4 works

- For organs of torso and neck, once they are known; not for the spine, and not for arms and legs. Another player has to do it. The patient is unconscious, asleep, or lies down (the key for crawling) and turns on the back;
  who is awake needs 45 % pain relief before the cut, that is two painkillers. Getting up again: the same key, or by itself 30 seconds after the last stitch.

| Step | Takes | Game | Else |
|---|---|---|---|
| Open | scalpel | one cut along a line, without haste | bleeds a little; germs get in |
| Clamp: liver, kidney, artery | clamp | wipe the blood away, find where it comes from, click exactly there before it is covered again | up to three places |
| Rinse, if one likes | clean water | as for wounds | fewer germs while it is open |
| Sew | suture kit | the stitches, on an organ that moves with breath and heart | stops the bleeding, the leak of guts and the air of a lung |
| Close | suture kit | stitches | leaves a stitched cut in the skin, which heals like any other |

- Sewn, an organ heals 3 to 6 times as fast; packed only 1.3 to 2 times. While the body is open nothing heals, it hurts, and the infection rises. It may be packed for the time being.
- Sterile instruments and a surgical mask keep germs out; rain brings more in. In the dark (light below 9) the surgeon sees little. In a hurry it works as well, for half the effect.
- `OperationStory` (`MALADY_PARTS=story ./gradlew runTwoPlayers`, three minutes) plays all of it with two real games: shot, helped up, first aid as advised, an operation that is broken off by the surgeon, the patient,
  a zombie and a lost connection, at night too, healing, the other way round, and death on the table. After each chapter the server and both games have to know the same.
- Whoever stops halfway can go on later: how far it is belongs to the injury (`Care.surgery`).

## Times

Minutes for a bad injury (65 %), standing still, with ordinary work (70 %), first aid after 30 seconds and the operation from the fourth minute on. `OrganTimesGameTests` measures them, writes all of them to the log and
holds the limits down. With the two holes of a bullet one falls earlier, as in the second column.

| Injury | Nobody helps: falls after | Shot | First aid: healed after | Operated |
|---|---|---|---|---|
| Artery, leg | 2:30 | 1:40 | 12 | - |
| Artery, torso | 2:30 | 1:40 | 10 | 7 |
| Heart | 4:30 | 3 | 20 | 10 |
| Liver | 7 | 4:20 | 18 | 9:30 |
| Kidney | 8 | 4:50 | 18 | 9:30 |
| Lung | 10 | 10 | 15 | 8:30 |
| Guts | 20, of the infection | 20 | 18 | 9:20 |
| Stomach | 26, of the infection | 25 | 18 | 9:20 |
| Spine | does not kill; 27 to heal | 25, of the infected holes | 6 | - |

The cut in the skin takes about four minutes to heal after an operation, so that small injuries (30 %) are better left to first aid.

## Fitting in

- The six body parts and all saved ids stay; worlds keep working. An organ belongs to a body part, its injury is a new kind of injury there.
- Game rules: organs on or off, for players and for mobs separately; how deadly brain and heart are.
- New for the stable API: asking for the way through a body, and adding an anatomy.

## Order of work

1. **Anatomy:** organs and bones of the player and the first animals, the way through them, a see-through view for testing. Bellum's bullets use it: exits, bones, fragments, armor.
2. **Hunting:** hurt animals, blood trails, the look at the carcass, meat and hides; then all other mobs of Minecraft.
3. **Hurt inside:** what organs do to players, how it shows, examining, first aid.
4. **Surgery:** opening, clamping, sewing organs, with animations for both players.
5. **Balance** and the test with two players.

1 and 2 are playable without 3 and 4. Bellum's milestone 2 becomes part of 1 and 3.
