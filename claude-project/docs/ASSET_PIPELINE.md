# NexTech — Asset Pipeline (Blockbench)

## Directories
```
design/blockbench/
  block/<device_name>.bbmodel        source projects (always committed)
  item/<item_name>.bbmodel
  textures/<device_name>.png         working texture (or textures/<device_name>/*.png when there are several layers)
nextech-mod/src/main/resources/assets/nextech/
  blockstates/<block>.json
  items/<item>.json                  item model definitions (1.21.4+ "items/" format)
  models/block/<block>.json
  models/item/<item>.json
  textures/block/<block>[_suffix].png
  textures/item/<item>.png
  textures/gui/...
```
Rule: every exported model in `assets/` must have its `.bbmodel` source in `design/`. A check that compares the two lists is planned (not implemented yet). Until then, review it by hand. M1 state: `diagnostic_device` (block) has its source in `design/blockbench/block/`.

## Naming
- `snake_case`, the same as the registry id: `nextech:power_cable_lv` → `power_cable_lv.bbmodel` → `models/block/power_cable_lv.json`.
- Variants get a suffix: `_on`, `_off`, `_fault`, `_core`, `_side`, `_connector`.
- Multipart parts (cables): `<block>_core`, `<block>_side`.
- Textures: `<block>.png`, or `<block>_<face|part>.png` when one model uses several textures. Emissive overlays: `<block>_emissive.png`.

## Texture resolution and UV
- **16×16 px per block face (16 texels per block)**, to match vanilla. Detailed small devices may use one 32×32 atlas per model, but the texel density must stay **16 px per block unit** so it lines up with vanilla blocks.
- Blockbench project type: **Java Block/Item**. UV mode: **per-face UV**. Box UV only for entity-like parts.
- No mixed texel densities inside a model. Rotated elements only in 22.5° steps (a limit of the Java block model format).
- Pixel art: no anti-aliasing. Each family uses a shared palette (`design/blockbench/textures/palette_<family>.png`).

## Models and export
- Export with **File → Export → Export Block/Item Model** (Java JSON). Set `parent` to `block/block` or `item/generated` / `item/handheld` as appropriate.
- Elements must fit within −16 to 32 (vanilla limit). Set `display` transforms (gui, ground, fixed, thirdperson, firstperson) in Blockbench before exporting.
- Texture paths in exported JSON: `nextech:block/<name>`, never absolute or project-relative paths.
- Turn ambient occlusion off for models that are not full blocks if it causes artifacts.

## Animation
- Block models in Java JSON cannot hold skeletal animations. Use one of these:
  1. **Blockstate variants** (`on`/`off`/`fault`) for discrete states. This is the default.
  2. **Animated textures** (`.png.mcmeta`) for screens, LEDs and fans.
  3. **BlockEntityRenderer** for moving parts (fans, dials). Use it only when it is needed, because it costs client performance.
- Animation names in `.bbmodel` (for BER-driven parts): `<device>.<action>`, e.g. `server_rack.fan_spin`.

## Registration
- Each block needs: registry entry → blockstate JSON → block model(s) → item definition (`items/<id>.json`) → lang entry → loot table (data) → mining tags.
- Data generation (Fabric datagen) produces blockstates, item definitions, loot tables, tags and lang, so hand-written JSON does not drift. Hand-exported Blockbench model JSON is the exception, because datagen cannot author geometry.

## Placeholder policy
Placeholder models may exist only on dev-only blocks (the diagnostic block in M1). Content blocks are not marked done in ROADMAP.md until their final model and texture are committed.
