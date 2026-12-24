# Building a mod on Malady

For mods that add illnesses, medicine, food or clothes: Pathogenesis is the first. A complete example is `TestIllness` in the game tests, a flu
in fifty lines; `TestClothes` does the same for clothes.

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
| `dev.malady.api.HealthEvents` | being told: injured, treated, consumed, drank from water, collapsed, woke, slept; and changing how a body works |
| `dev.malady.api.Rate`, `Rates` | what can be changed there |
| `dev.malady.api.Ailment` | an icon of your own at the edge of the screen and on the body screen |
| `body.Body`, `BodyStat` | the values of a body |
| `injury.Injury`, `Injuries`, `InjuryType`, `BodyPart`, `Care`, `Dressing`, `treatment.Treatment` | wounds and what was done for them |
| `climate.Surroundings`, `climate.Clothing`, `food.Nutrition` | the weather around a player, and data about items |
| `wear.Wearable`, `Wearing`, `WearSlot`, `WearSlots`; on the client `client.wear.WearRenderer`, `ItemOnBody` | things to wear, see docs/DESIGN.md |

Enums may get new values: give every `switch` a `default`.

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

## With data alone

| What | Where |
|---|---|
| what food gives | `data/<namespace>/malady/nutrition/*.json` |
| what keeps warm and dry | `data/<namespace>/malady/clothing/*.json` |
| covers the breath, shades the eyes, measures vital signs | item tags `malady:covers_breath`, `malady:shades_eyes`, `malady:measures_vitals` |
| who bites, who hits bluntly | entity tags `malady:bites`, `malady:blunt` |
