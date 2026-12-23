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
Rule: every model with custom geometry in `assets/` has its `.bbmodel` source in `design/`. Full-cube
placeholders that use a vanilla parent (`cube_all`, `cube_bottom_top`) have no source until they are remodelled (M12.3).

## Generators (M12.1)
Models and textures are **generated**, not drawn by hand. Each device has one script,
`design/blockbench/generate_<device>.py`. It describes the device once (pixel art and element list) and writes
three things from that description, so they cannot drift apart:
- textures to `assets/nextech/textures/block/` and a working copy to `design/blockbench/textures/`;
- Java block models to `assets/nextech/models/block/`;
- Blockbench projects to `design/blockbench/block/<model>.bbmodel` (Java Block format, textures embedded), for
  looking at or editing in Blockbench.

Shared code lives in `design/blockbench/nextech_style.py` (keep it small):
- the palette and status colours (docs/VISUAL_STYLE.md §2);
- material painters (`frame`, `brushed`, `plastic`, `seam_h`/`seam_v`, `vents`);
- the shared `indicators` texture and `led()`, an emissive LED on a full-cube face given in texture pixels;
- `element`, `face` and `cube_faces`, and the writers that emit the model JSON and `.bbmodel` (`write_device`);
- shaped devices (M12.3): `box` samples each face from a texture painted as that face is seen (`view_uv`, Minecraft's
  default UV), so parts at different depths share one picture; `solid` (a flat swatch of the shared `device_parts`
  texture for small parts); `led_at` and `glow` (emissive LED or lit screen on a face at any depth, inside the
  collision box); `digit` / `socket` (port numbers 0–5 in a 3×5 font, network sockets); `translated` and `tipped`,
  which derive a wall model from the floor model (cullfaces recomputed, UVs kept).

| Script | Writes | Uses `nextech_style` |
|---|---|---|
| `generate_laptop.py` | `laptop`, `laptop_on` (the base), `laptop_lid`, `laptop_lid_screen` (drawn moving), `laptop_whole` (the item) | yes |
| `generate_server.py` | `server`, `server_off` | yes |
| `generate_battery.py` | the pictures `BatteryModel.java` draws a bank from (three animated), the block state naming them, and `battery_item` | item only |
| `generate_solar_panel.py` | its models | yes |
| `generate_generator.py` | the generator's models, textures and block state | yes |
| `generate_electric_lamp.py` | `electric_lamp`, `electric_lamp_on` | yes |
| `generate_network_analyzer.py` | the analyzer's hand model, sprite and item definition (chosen by display context) | yes |
| `generate_cables.py` | the three cable coil items | palette only |
| `generate_presence_sensor.py` | `presence_sensor`, `_active`, `_detecting` and their `_wall` models (tipped from the floor models) | yes |
| `generate_mounted_devices.py` | the hardware models of router, switch, access point, terminal, circuit breaker, power switch (every state without its lever, floor, derived `_wall`, and `_ceiling` with turned markings for router, switch, access point), their textures and `device_parts`; the item models and item definitions of all seven mounted devices; the mounted blockstates of these six and the presence sensor (M12.3, H3) | yes |
| `generate_app_icons.py` | laptop OS app icons, `textures/gui/sprites/app/<name>.png` (M12.2) | yes |

**App icons (M12.2).** Each laptop application's icon is a GUI sprite `nextech:app/<name>`, which is the texture
`assets/nextech/textures/gui/sprites/app/<name>.png` (16×16, put into the GUI atlas by the game). The ids live in
one place, `dev.nextech.mod.laptop.AppIcons` (plain strings, so server apps can use them). Server apps return one
from `LaptopApp.icon()`; the five built-in client apps use them in `LaptopScreen.entries`; the bell uses
`AppIcons.NOTIFICATIONS`. The client draws every app and notification icon through `DesktopEntry.drawIcon` /
`DesktopEntry.drawSprite` with `GuiGraphics.blitSprite`. An `icon()` that is not a sprite id (another mod's app)
still works: an item id draws the item, and "" or an unknown sprite draws a lettered tile, never the
missing-texture pattern. To add an icon:
1. Draw it in `generate_app_icons.py` (the tile, then the symbol; docs/VISUAL_STYLE.md §8).
2. Add its constant to `AppIcons` (and to `AppIcons.ALL`).
3. Return it from the app's `icon()`.
4. Run the generator and `validate_assets.py --regen`.

**Mounted devices (M12.3).** A mounted device's models must stay inside its H3 collision box: `validate_assets.py`
reads the boxes from the `DeviceMounting` declarations in the Java source and checks every element (LEDs included) of
every model its block state uses, the floor box for floor and ceiling variants and the wall box for wall variants. It
also checks that each `_wall` model is exactly its floor model moved onto the wall (or tipped, for the presence
sensor), and that each printed port number is the port that face really has (`NetworkKind`, `CableFace` order,
`LevelCableWorld.wiredIndex`) and is drawn where `PORT_LABELS` says. Never edit a wall model or a port number by hand:
change the floor model or the generator and re-run it. A `_ceiling` model must keep the floor model's parts (each
unchanged, swapped with another, or a front part turned about the front's centre) and use the floor textures or
their `_ceiling` copies, whose port numbers are turned the other way.

`AppIconsTest` (unit) checks that each registered app has its own NexTech sprite and that every sprite exists at 16×16.

**Regenerate** (needs Python 3 and Pillow), from the repository root:
```
python3 design/blockbench/generate_laptop.py      # one device
for g in design/blockbench/generate_*.py; do python3 "$g"; done   # all
python3 design/blockbench/validate_assets.py      # then validate
```
Output is deterministic: regenerating unchanged scripts gives byte-identical files.

**Validate**: `python3 design/blockbench/validate_assets.py` exits 1 on any error. It checks:
- every model named by a blockstate or item definition exists, and so do its parents and textures;
- every `#variable` a face uses is defined;
- nothing in `models/` or `textures/` is unused;
- names are `snake_case` and textures are 16×16 (taller only with a `.mcmeta` animation);
- element coordinates, rotations and `light_emission` are in range;
- the working copies in `design/blockbench/textures/` equal the resources;
- no stale `.bbmodel` is left;
- the battery's block state names exactly the sprites `BatteryModel.java` takes;
- app icons: the ids in `AppIcons` and the files in `textures/gui/sprites/app/` match one to one; every NexTech
  app's `icon()` returns an `AppIcons` constant; and no client code draws an item as an icon outside
  `DesktopEntry`'s fallback.

`--regen` also runs every generator first and reports each file whose bytes changed. Use it before a
commit to prove the committed assets are the generators' output.

**Adding or updating a device asset:**
1. Read docs/VISUAL_STYLE.md. Copy the closest `generate_<device>.py` (full cube whose cells join into one machine: battery with `BatteryModel.java`;
   full cube with facing: server; custom shape: laptop).
2. Paint the textures with the `nextech_style` helpers and list the elements. LEDs go in through `led()` and only
   in the lit state's model.
3. Keep the blockstate and item definition as they are (state names and model names are the contract). If
   textures are renamed or dropped, delete the old files.
4. Run the generator, then `validate_assets.py --regen`.
5. A mounted device (docs/NETWORK_SYSTEM.md §17.14) needs a floor and a `_wall` model; the ceiling is the floor
   model turned (`x = 180`). Its blockstate rotations must match `DeviceOrientation`, which
   `MountedModelRotationTest` checks. `NEXTECH_CLIENT_ONLY=mounting` runs only `MountedDeviceClientTest`,
   `NEXTECH_CLIENT_ONLY=screens` the laptop and terminal screens (`DeviceScreenClientTest`).
6. Look at it in the game. Add or extend a scene in `HardwareVisualClientTest`, then run
   `NEXTECH_CLIENT_ONLY=hardware ./gradlew :nextech-mod:runClientGameTest`, which runs only that scene (about
   40 s). Review the screenshots by day and by night.

## Naming
- `snake_case`, the same as the registry id: `nextech:power_cable_lv` → `power_cable_lv.bbmodel` → `models/block/power_cable_lv.json`.
- Variants get a suffix: `_on`, `_off`, `_fault`, `_core`, `_side`, `_connector`.
- Multipart parts (cables): `<block>_core`, `<block>_side`.
- Textures: `<block>.png`, or `<block>_<face|part>.png` when one model uses several textures. Lights are not separate overlay textures: they are emissive elements using the shared `indicators.png` (VISUAL_STYLE.md §6).

## Texture resolution and UV
- **16×16 px per block face (16 texels per block)**, to match vanilla (docs/VISUAL_STYLE.md §4). Detailed small devices may use one 32×32 atlas per model, but the texel density must stay **16 px per block unit** so it lines up with vanilla blocks.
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
- **Lids and levers (M12.3)** use the third way. The block models of laptop, power switch and circuit breaker leave the
  moving part out; `MovingParts` lists the part models (`part("<name>")`, which is also how `validate_assets.py` knows
  they are used), where they turn and how far. The pivots there are the generators' `LID_PIVOT` and `LEVER_PIVOTS`:
  change both together. `<device>_whole` is the complete device for the item. To add one: a `<device>_lever` model,
  a `MovingPartHost` block entity, its line in `MovingParts`, and `LeverRenderer` registered for it.
- Animation names in `.bbmodel` (for BER-driven parts): `<device>.<action>`, e.g. `server_rack.fan_spin`.

## Registration
- Each block needs: registry entry → blockstate JSON → block model(s) → item definition (`items/<id>.json`) → lang entry → loot table (data) → mining tags.
- Data generation (Fabric datagen) produces blockstates, item definitions, loot tables, tags and lang, so hand-written JSON does not drift. Hand-exported Blockbench model JSON is the exception, because datagen cannot author geometry.

## Placeholder policy
Placeholder models may exist only on dev-only blocks (the diagnostic block in M1). Content blocks are not marked done in ROADMAP.md until their final model and texture are committed.
