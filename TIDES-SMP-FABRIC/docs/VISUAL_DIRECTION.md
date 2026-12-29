# Visual direction: carved light

Every effect is made of the same few things, so that all eight patrons look like one mod and still like
Minecraft:

- **Pixel art, never gradients.** Sprites are four-tone greys lit from the top left, with ordered dithering
  where light fades, as vanilla art is made. Nothing is anti-aliased and nothing glows by blur.
- **One colour a patron.** Arbiter gold, Bulwark steel blue, Drifter green, Mirage violet, Marauder red,
  Farsight teal, Hermit indigo, Wraith soul cyan. Art is drawn grey and tinted, so one sprite serves all.
- **Six particles, each with a job.** `glint` blinks (a hit, a charge, a path of light); `mote` drifts
  (ambient presence); `wisp` climbs like a flame (fire, spirits); `rune` changes glyph as it floats
  (magic being written); `shard` tumbles and falls (an impact's debris); `veil` comes apart (smoke, dust).
- **Writing on the ground.** The big rings are circles of carved glyphs and ticks, not outlines; they are the
  mod's signature and appear in every patron's colour.
- **The ground answers.** Heavy blows (Sanctuary Dive, Counterpunch, Siege Spike) throw up pieces of the
  actual blocks underneath, and dust in the ground's own colour rolls away, so a blow on sand and a blow on
  stone differ. A held gale lifts the ground in a spiral.
- **Anticipation, impact, follow-through.** The Counterpunch gathers flame inwards before it lands; heavy
  impacts tremble the camera for half a second (stronger nearby, off with `-Dtides.noshake=true`); effects
  then fade out over several ticks rather than vanishing.
- **Restraint.** White squares and vanilla puffs were cut to a third; large flat shapes are translucent.

## What was considered and left out

- **Custom shaders.** They conflict with Iris and Sodium and need a fallback for each; carved, emissive
  pixel art gives the same read without that risk.
- **Animated textures on the effect models.** GeckoLib 4 for 1.21.1 does not animate model textures
  reliably; motion comes from the models' own animations and from the animated particles.
- **Realistic or high-resolution assets.** Everything stays 8×8 (particles) or 64×64 (rings), blown up with
  nearest-neighbour like the rest of the game.

## Tools

`tools/art/particles.py` draws the particle frames, `tools/art/effects.py` the ring, rune ring, crescent,
beam and crystal textures and bevels the line drawings in `tools/art/source/vfx_lines/`; `tools/art/glyphs.py`
makes the Glyph item art. All of them write straight into `src/main/resources`.
