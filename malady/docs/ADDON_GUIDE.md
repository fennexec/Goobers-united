# Building a mod on Malady

For mods that add illnesses, medicine, food, clothes or weapons: Pathogenesis is the first. Complete examples are in the game tests: `TestIllness`, a flu
in fifty lines, `TestClothes`, and `TestFirearms` with bullets and shrapnel.

## Set up

1. In the malady folder: `./gradlew publishToMavenLocal`.
2. In your mod's `build.gradle`: `repositories { mavenLocal { content { includeGroup 'dev.malady'; includeGroup 'dev.nextech' } } }` and
   `modImplementation "dev.malady:malady:<version>"`.
3. In its `fabric.mod.json`: `"depends": { "malady": ">=<version>" }`.

## What you may use

Only this is stable. It is written down in `api/malady.txt`, and Malady's own build fails when it changes. Anything else may change at any time.

| Use | For |
|---|---|
| `dev.malady.api.Health` | reading and changing bodies and wounds |
| `dev.malady.api.HealthEvents` | being asked which wounds a damage leaves; being told: injured, treated, consumed, drank from water, collapsed, woke, slept; and changing how a body works |
| `dev.malady.api.Rate`, `Rates` | what can be changed there |
| `dev.malady.api.Ailment` | an icon of your own at the edge of the screen and on the body screen |
| `body.Body`, `BodyStat` | the values of a body |
| `injury.Injury`, `Injuries`, `InjuryType`, `BodyPart`, `Care`, `Dressing`, `treatment.Treatment` | wounds and what was done for them |
| `injury.ForeignBody`, `Lodged` | things that are stuck in wounds |
| `climate.Surroundings`, `climate.Clothing`, `food.Nutrition` | the weather around a player, and data about items |
| `anatomy.Anatomy`, `Passage`, `Organ` | what lies on a straight way through a body: parts, organs and bones, of players and of mobs |
| `client.api.Hands` | on the client: whether an arm of a player is busy with something of Malady's, how they run, and keeping an arm that holds something from crawling; for mods with holding animations of their own |
| `wear.Wearable`, `Wearing`, `WearSlot`, `WearSlots`; on the client `client.wear.WearRenderer`, `ItemOnBody` | things to wear, see docs/DESIGN.md |

Enums may get new values: give every `switch` a `default`. `InjuryType` is no enum, as mods add to it: compare with `==`.

## An illness

- **What it is** is yours: keep it in an attachment of your own (`AttachmentRegistry`), saved, and synced if the client has to know it.
- **What it does** goes into `HealthEvents.RATES`, asked once a second for every player whose body changes at all:
  ```java
  HealthEvents.RATES.register((player, rates) -> {
  	float flu = player.getAttachedOrElse(FLU, 0f);
  	if (flu > 0) {
  		rates.fever(1.5f * flu);          // °C, together at most 4
  		rates.ache(10 * flu);             // painkillers help
  		rates.multiply(Rate.THIRST, 2);
  	}
  });
  ```
  The factors of all mods, the game rules and the difficulty multiply. Nothing has to be undone: a second later all is asked again.
- **What it costs** goes through `Health.change(player, body -> body.add(BodyStat.VITALITY, -0.2f))`. At 0 the player collapses, and next time dies.
  For a death message of your own, hurt the player with your own damage type.
- **How one catches it:** from water (`DRANK_FROM_WATER`, sips straight from it), from food (`CONSUMED`), from bites (`INJURED`, type `BITE`), or from others:
  look for players near by, and leave out those for whom `Wearing.wears(player, Wearing.COVERS_BREATH)` is true, on either side.
- **How it is cured:** `CONSUMED` tells about every pill too, one at a time; Malady's antibiotics are `BodyStat.ANTIBIOTICS` in the blood.
- **How it is seen:** `Ailment.register(id, Ailment.Side.NEED, player -> level)`, level 0 to 3, with a sprite `textures/gui/sprites/condition/<path>.png`
  and the translations `malady.condition.<namespace>.<path>.1` to `.3`.
- Ask `Health.active(player)` before an illness goes on: in creative and peaceful it should stand still.

## A weapon and its wounds

Register all of this in your `ModInitializer`, on both sides. Ids are saved in worlds: never rename one.

- **A kind of wound:**
  ```java
  static final InjuryType GUNSHOT = InjuryType.register(id("gunshot"), new InjuryType.Properties()
  		.bleeding(20, 2.5f).pain(45).impairment(0.6f).healing(1.4f).germs(6)     // all for the worst case, severity 100
  		.closedBy(InjuryType.Closing.STITCHES)                                   // or BURN_SALVE, WARMTH, SPLINT (a broken bone), NONE
  		.look(InjuryType.Look.HOLE)                                              // from near, while it is treated by hand
  		.looksLike(InjuryType.DEEP_WOUND));                                      // on the body; leave it out to bring your own textures
  ```
  For comparison: the worst deep wound bleeds 20 and hurts 40. Rinsing, disinfecting and bandaging work on every wound with germs. Its name is
  `malady.injury.<namespace>.<path>`. For textures of your own see `InjuryType.register`; `wound(...)` in `tools/assets.py` paints Malady's.
- **Something stuck in it:** `ForeignBody.register(id("shrapnel"), ForeignBody.Shape.SHARD, 5, 0x9AA0A8)`: a `SHARD`, a `SLUG` such as a bullet, or a
  `SHAFT` such as an arrow, with the pain of each and its colour. Its name is `malady.foreign_body.<namespace>.<path>`.
  `Injury.fresh(...).lodged(SHRAPNEL, 3)` puts three in, 12 at most. Nothing can be closed or bandaged before all are out, one at a time.
- **Which wounds your damage leaves:** make a damage type of your own and answer `HealthEvents.WOUNDS`; return null for all that is not yours.
  ```java
  HealthEvents.WOUNDS.register((player, source, damage) -> source.is(SHOT)
  		? List.of(Injury.fresh(GUNSHOT, BodyPart.at(player, source.getSourcePosition()), damage * 7).lodged(BULLET, 1)) : null);
  ```
  `BodyPart.at` tells what a hit at some place in the world hits, `BodyPart.hit` chooses by chance. Severity 5 to 100. A bullet that goes through leaves two
  wounds with nothing in them. Each point of damage costs 3.5 % vitality besides.
- **What it goes through:** `Anatomy.passage(entity, from, way)` gives the body parts, organs and bones on a line, in order and with their depth, in the
  stance the entity has now; null if nothing is known about such a body, empty if the line misses it. How far your weapon gets is up to you:
  `passage.until(blocks)` cuts it off there. `Health.deadly(player, passage)` says whether it kills a player at once.
- **Organs:** in your `HealthEvents.WOUNDS`, add `Health.hurtInside(player, passage.until(end), force)` to your own wounds. It gives torn arteries, hurt lungs and so on for what lies on the way; `force` is the
  severity of a hit right through the middle. The spine is among them, other bones are yours to break. Your own injuries of organs: `new InjuryType.Properties().of(organ)`.
- **Mobs:** right before you hurt one, call `damage = Health.struck(mob, shooter, passage, from, way, damage)` and do the damage it returns. The mob then bleeds, flees
  and dies by what was hit, and its carcass shows the shot. Arrows and tridents of any mod do this by themselves.
- **To try it:** `/malady injure <player> <type> <part> <severity> [<foreign body> <count>]`.

When a mod is taken out of a world, its wounds disappear and all others stay.

## With data alone

| What | Where |
|---|---|
| what food gives | `data/<namespace>/malady/nutrition/*.json` |
| where organs are, for mobs of your own (`tools/anatomy.py` writes Malady's) | `data/<namespace>/malady/anatomy/*.json` |
| what keeps warm and dry | `data/<namespace>/malady/clothing/*.json` |
| covers the breath, shades the eyes, measures vital signs | item tags `malady:covers_breath`, `malady:shades_eyes`, `malady:measures_vitals` |
| what dresses animals well; which mobs do not bleed | item tag `malady:knives`; entity tag `malady:bloodless` |
| who bites, who hits bluntly | entity tags `malady:bites`, `malady:blunt` |
