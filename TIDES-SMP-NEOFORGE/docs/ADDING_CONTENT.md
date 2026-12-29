# Adding content

Add content only once its design is confirmed. `src/gametest/java/dev/grimm/tides/gametest/ExpansionContent.java`
adds a patron with three abilities and their Glyphs, a Frame and a Frame slot from outside the mod, and is
tested, so it is a working example of most of what follows.

**Never rename a registered ID** (patron, ability, Glyph, Frame): saves refer to them. A removed ability is
simply forgotten by everyone who knew it.

## A patron
In `content/TidesContent.java`:
```java
public static final Patron NAME = patron("name", "Theme");
```
Add `patron.tides.name` and `patron.tides.name.epithet` to `assets/tides/lang/en_us.json`. The epithet shows
under the menu's title when the patron gives the menu its look.

## Abilities
Each patron's abilities are a `patron/Kit` (passive, skill, ultimate; any may be `null`), registered in the
`TidesContent` static block:
```java
registerKit(ITEMS, NAME, Name.KIT, GLYPHS);
```
That registers each ability in `ability/AbilityRegistry` with its patron and slot, and a Glyph item for it,
`<patron>_<ability>_glyph`. Another module passes its own item register and map. Register while mods are
constructed, so that client and server agree.

For each ability add:
- its name, `ability.<ns>.<patron>.<ability>`, and what it does, `ability.<ns>.<patron>.<ability>.desc`
  (the menu and the Glyph's tooltip show it);
- the Glyph's name, `item.<ns>.<patron>_<ability>_glyph`;
- an icon, `textures/gui/sprites/hud/ability/<patron>_<passive|skill|ultimate>.png` (32×32), for the HUD and
  the menu; without one the Glyph's item model stands in;
- the Glyph's model and texture. For the built-in ones, `tools/art/glyphs.py` draws each icon on a rune disc
  in the colour of its kind;
- a recipe in `data/<ns>/recipe/` with the Glyph as its result.

The menu's table gets a column for the patron by itself, and the HUD, commands and tab completion know the
abilities without changes.

### Writing an ability
Implement `patron/Ability.java` (the helpers in `patron/abilities/Powers` cover the usual kinds).

- `tick` is called every server tick for a chosen passive; undo lasting effects in `onLost`, which also runs
  when it is taken out of its slot.
- `activate` is for skills and ultimates. Return `false` if nothing happened, so that no cooldown starts.
  `cooldownTicks` gives the cooldown; an ultimate (`usesGauge`) needs a full Art gauge and empties it.
- `AbilityContext` gives the player and whether the use was *charged* (full gauge) or *primed* (an ultimate
  soon after a skill).
- Anything an ability does outside its own key (a damage hook, a key of its own) must ask
  `Powers.has(player, ABILITY)`: it belongs to that ability, not to a patron. Every ability must work on its
  own, whatever the other two slots hold.
- **Always choose targets through `ability/Targeting`**, which keeps allies out of harmful effects and in
  helpful ones.

Learning, choosing, the combat seal, cooldown saving and key binds are handled by `ability/LoadoutService`
and `AbilityService`.

## A Frame
Crafted Frames are the values of `frame/FrameEffect`, each with the path of its patron: a Frame works only
while an ability of that patron is chosen. Unique Frames are their own `mythic/FrameItem` subclasses,
registered through the `item(...)` helper; they are Mythics, fit any Frame slot and stay out of the creative
tab. A crafting recipe whose result is a `FrameItem` can be used once per world; anything else that hands one
out must take it from `MythicLedger.claim`.

## A Frame slot
```java
FrameSlots.register(TidesSMP.id("name"));
```
Register during mod initialisation. Saved contents are keyed by slot ID, so adding slots keeps existing ones.
Three are registered; the menu puts them in a row.

## Another Mythic
Add the item to `data/tides/tags/item/mythics.json`. The storage restrictions apply automatically.

## Menu theme
`assets/<ns>/patron_themes/<patron>.json` names two colours, a 204×136 backdrop and a 96×96 seal (drawn white;
the menu tints it). The menu takes the theme of the patron of the chosen ultimate (else the skill's, else the
passive's); a patron without a theme gets the common one. All menu art is in
`textures/gui/container/equipment/` and can be overwritten freely; keep the sizes.

## Visual effects
Add `assets/tides/vfx/<patron>/<moment>.json` and call `Vfx.play` from the ability. Learning an ability plays
`<patron>/ascend` and choosing one plays `<patron>/equip`. See [VISUAL_ASSETS.md](VISUAL_ASSETS.md).

## Checks
`./gradlew build` runs unit tests and server GameTests. For the client, the screenshot tour
(`runTestServer` and `runTestClient`, see DEVELOPMENT.md) drives a real client against a dedicated server.
