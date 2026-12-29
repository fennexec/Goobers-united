# Visual assets: from Blockbench to the game

Everything you see is in files under `src/main/resources/assets/tides/`. Replacing art needs no
Java. Gameplay is decided by the server; it only names an effect, and each client draws it.

The models and textures in the repository are temporary placeholders, meant to be overwritten.

## Tools

- [Blockbench](https://www.blockbench.net/) with the plugin **GeckoLib Models & Animations**
  (File → Plugins → Available → search "GeckoLib").
- The mod uses GeckoLib 5.3-alpha-3 on Minecraft 1.21.9 (see `tools/geckolib/README.md`). It is bundled into the TIDES jar, so
  players install nothing extra. It is an alpha: if a model misbehaves, suspect it too.

## Which Blockbench project type

| What you are making | Project type | Goes to |
|---|---|---|
| Anything in an effect (heads, creatures, bolts, circles) | **GeckoLib Animated Model** | below |
| An item's model (Frames, elixirs) | **Java Block/Item** | `models/item/` |

## Effect models

1. File → New → **GeckoLib Animated Model**; model type **Entity**; mod ID `tides`.
2. Model it. **The front faces north (−Z).** Sixteen pixels are one block. The model's origin
   (0, 0, 0) is the point that the effect moves around, so centre it there; put flat ground art at
   y = 0 and grow a bolt upwards from y = 0.
3. Put every cube in a group (bone). Only groups can be animated. Set each pivot at its joint.
4. Paint the texture. For glowing parts, copy the texture, keep only the glowing pixels on a
   transparent background and save it as `<texture name>_glowmask.png` beside it.
5. Animate in the Animate tab. One second is 20 ticks.
6. Export:

| Menu | Save as |
|---|---|
| File → Export → **Export GeckoLib Model** | `geo/vfx/<patron>/<name>.geo.json` |
| File → Export → **Export GeckoLib Animations** | `animations/vfx/<patron>/<name>.animation.json` |
| Right-click the texture → **Save As** | `textures/entity/vfx/<patron>/<name>.png` |

Keep your `.bbmodel` project files somewhere safe (for example an `art/` folder); the exports are
not a good source to edit from. To start from a placeholder, open its `.geo.json` in Blockbench,
use File → Convert Project → GeckoLib Animated Model, then import its animation file.

*The export menus and folders above are taken from GeckoLib's documentation. The placeholders were
written by script and load in the game, but nothing here has been opened in or exported from
Blockbench itself yet.*

## Names

- Lower case, digits and `_` only. Spaces and capitals will not load.
- Folders: `vfx/<patron>/` for each patron (`arbiter`, `bulwark`, …) and `vfx/common/`.
- An asset ID drops the folder prefix and extension: `geo/vfx/common/disc.geo.json` is
  `tides:vfx/common/disc`. A texture ID keeps everything: `tides:textures/entity/vfx/common/ring.png`.
  (This port uses GeckoLib 4, which keeps models in `geo/` and animations in `animations/`.)

## Replacing a placeholder

Overwrite the three files with the same names. Keep the animation name the effect asks for
(usually the model's own name), or change it in the effect file.

## Seeing changes quickly

Put your work in a resource pack instead of rebuilding:

```
run/client/resourcepacks/myart/
  pack.mcmeta          {"pack":{"description":"my art","min_format":104,"max_format":104}}
  assets/tides/...    same layout as above; only the files you change
```

Enable it in Options → Resource Packs, then press **F3+T** after each save. Preview with (as an
operator):

```
/tidesfx play tides:fenrir/world_eater @e[type=zombie,limit=1,sort=nearest]
/tidesfx play tides:fenrir/avatar @s
```

When you are happy, copy the files into `src/main/resources/assets/tides/` and run
`./gradlew test`, which reports effect files that name a missing model, texture, animation or sound.
In game, a missing model shows as a magenta-and-black block and is logged.

## Effect files: `vfx/<name>.json`

An effect is a timeline of models ("actors") and moments ("cues"). Times are ticks. Make a new
file and it can be played at once.

```json
{
  "duration": 40,
  "actors": [{
    "model": "tides:vfx/bulwark/spectral_head",
    "texture": "tides:textures/entity/vfx/bulwark/spectral_head.png",
    "animations": "tides:vfx/bulwark/spectral_head", "animation": "strike",
    "start": 0, "duration": 32, "anchor": "target", "face": "anchor",
    "scale": 1.4, "tint": "#FF9A80", "alpha": 0.85, "glow": true, "fullbright": true,
    "fade_in": 4, "fade_out": 6,
    "path": [
      {"time": 0,  "offset": [-3, 0.6, -1.5]},
      {"time": 22, "offset": [-0.6, 0.1, -0.3], "ease": "in", "scale": 1.15}
    ],
    "trail": {"particle": "tides:wisp", "interval": 2, "color": "#E0583C"}
  }],
  "cues": [
    {"time": 22, "anchor": "target",
     "sound": {"id": "tides:vfx.bulwark.impact", "volume": 1, "pitch": 1},
     "particles": {"particle": "tides:glint", "color": "#8FB4D4", "count": 16, "spread": 0.3,
                   "speed": 0.16, "shape": "scatter"}}
  ]
}
```

| Field | Meaning |
|---|---|
| `anchor` | `source` (the caster), `target`, `source_feet`, `target_feet` |
| `offset` | [right, up, forward] in blocks; forward is from source to target |
| `path[].anchor` | overrides the anchor for one point, e.g. to fly from caster to target |
| `path[].time` | ticks after the actor's `start`; must increase |
| `ease` | `linear`, `in`, `out`, `in_out`, for the movement towards that point |
| `path[].scale` | size multiplier at that point |
| `face` | `anchor` (look at it), `forward`, `travel` (look where it is going) |
| `spin` | degrees per tick around the vertical axis |
| `actors[].path` | each actor is separate: add, remove or retime them freely |
| `particles.color` | `#RRGGBB`, for the mod's own particles (below); they are drawn in greys and tinted with it |
| `cue.shake` | 0 to 4: a short tremor of the camera, strongest nearby (1 is a heavy blow) |
| `particles.shape` | `scatter`, `ring` (shockwave), `inward` (charging), `rise` (column) |
| `every`, `until` | repeat a cue, for channelling |

Limits: 60 s per effect, 32 actors, 64 particles per cue.

Animations may also carry **sound** keyframes (effect name = a sound ID) and **particle**
keyframes (effect name = a particle ID, spawned at the model's centre; locators are ignored). These
two handlers have not been tried with a real keyframe.

## Sounds and particles

- `sounds.json`: each `vfx.<patron>.<moment>` entry points at a vanilla sound. Put your `.ogg` in
  `sounds/vfx/...` and replace the entry's `sounds` with `["tides:vfx/bulwark/bite"]`.
- Particle textures: `textures/particle/<name>_<frame>.png`, listed in `particles/<name>.json` (several
  textures make an animated particle). Any simple vanilla particle also works in an effect file. The mod's
  six, `tides:glint`, `mote`, `wisp`, `rune`, `shard` and `veil`, are 8×8 greys that take a `color`;
  `tools/art/particles.py` draws them. A brand-new particle *type* needs a line in
  `content/TidesParticles.java` and a behaviour in `client/vfx/VfxClient.java`.

## Which effect plays when

Each patron moment is `vfx/<patron>/<moment>.json`:

| Moment | When |
|---|---|
| `equip` | An ability of this patron is chosen in the menu |
| `ascend` | An ability of this patron is learned from its Glyph |
| `utility` | Its skill is used |
| `active` | Its ultimate is used |
| others | Moments of one ability: `arbiter/parry` and `strike`, `bulwark/slam` and `sanctuary`, `drifter/wind`, `mirage/dodge` and `strike` |

Passives are always on and have no effect of their own. Sounds are `vfx.<patron>.<moment>` in
`sounds.json` (`_2` for a second sound in the same moment).

The files in `vfx/common/` are not tied to a patron: a charged ability (`charged`), mending a wound
(`mending`), alliances (`alliance`) and contracts (`witness`). `common/equip` and `ascend` serve a newly
added patron that has no art yet.

## Lasting visuals

Nothing surrounds a player just for having abilities chosen (owner's rule). No ability leaves a lasting
effect on others yet.

## For ability code

```java
Vfx.play(TidesSMP.id("bulwark/active"), context.player(), target);
```

The effect only shows; apply damage and other results in the ability itself. If you retime the art,
tell whoever wrote the ability: the two are deliberately independent.

## Item models

Make them in Blockbench as **Java Block/Item**, File → Export → Export Block/Item Model into
`models/item/<item>.json`, textures into `textures/item/`. (These are not animated.) The Glyphs'
textures are drawn by `tools/art/glyphs.py` from the HUD icons: run it again after repainting an icon.

## Performance

One message starts an effect; clients animate it. At most 32 effects are kept, nothing further than
96 blocks starts, and finished effects are removed. Particle settings in the game are respected.

## Texture folders (vanilla layout)

Everything sits where a vanilla resource pack would put it, so a pack can replace any file by using the
same path under `assets/tides/`:

| Folder under `textures/` | What is in it |
|---|---|
| `item/` | The Glyphs (`<patron>_<ability>_glyph.png`), the Frames, elixirs, Ash of Mending, Stolen Heart |
| `particle/` | The six animated particles, a few frames each (listed in `particles/<name>.json`) |
| `gui/sprites/hud/ability/` | The ability icons, for the HUD and the menu: `<patron>_passive.png`, `_skill.png`, `_ultimate.png` |
| `gui/container/equipment/` | The abilities menu: panel, slots, Frame sockets |
| `gui/container/equipment/themes/` | Each patron's menu backdrop and seal (named in `patron_themes/<patron>.json`) |
| `entity/vfx/` | Textures of the effect models (`geo/vfx/`), such as the ground ring |

## A ready-made texture pack

`tools/make-resourcepack.sh` builds `~/tides-resourcepack` (a normal resource pack holding every texture).
Edit its PNGs, then press F3+T in game. The dev clients (`run/client*/resourcepacks/`) link to it; enable it
under Options > Resource Packs. Re-running the script adds new textures and keeps the ones you changed.
