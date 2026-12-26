# NexTech — Visual Style (hardware)

The rules every NexTech device model and texture follows (M12.1), and the laptop OS app icons (M12.2, §8). The values live in code in
`design/blockbench/nextech_style.py`; how to produce assets is in [ASSET_PIPELINE.md](ASSET_PIPELINE.md).
Reference devices: **laptop** (compute), **server** (network), **battery** (energy).

## 1. Family identity
- **Graphite casing** from one five-step ramp (below). No other greys on a casing.
- **1 px dark outer edge** (`G0`) on every full face; **1 px highlight bevel** (`G4`) just under the top edge.
- **Recessed seams**: a `G1` line with a `G4` line under it. At most two seams a face.
- **Detail density**: about one feature per 4×4 px area. Leave flat areas, so the silhouette and the
  functional parts (screen, bays, gauge, ports) read first.
- **Same family, different shapes**: the outline and the main feature tell the category apart (a laptop's
  open lid, a server's drive caddies and rack ears, a battery's gauge and terminals). Colour is not enough.

## 2. Palette
| Name | RGB | Use |
|---|---|---|
| `G0` | 20 21 24 | outer edge, deepest shadow, port holes |
| `G1` | 33 35 39 | recesses, seams, vents, slots |
| `G2` | 48 51 56 | dark body (plastic) |
| `G3` | 64 67 73 | body (metal) |
| `G4` | 88 92 99 | highlight bevel, handles, caddy faces |
| `BRUSH` | 71 74 80 | second tone of brushed metal |
| `SCREEN` / `SCREEN_LIT` | 12 18 22 / 14 34 44 | unlit glass / lit display background |

**Shaped-device ramp** (M12.3, the seven mounted devices of §9). Small devices are seen smaller and have far more
edge per face than a full block; on the G ramp they rendered close to black. The third pass (2026-12-22) follows the battery instead: calm
`G2` bodies in a bright `K2`/`K3` metal edge, holes and glass in `G0`/`SCREEN`, so depth reads by contrast:
| Name | RGB | Use |
|---|---|---|
| `K1` | 46 49 55 | slots, shadow lines |
| `K2` | 78 82 90 | edge lines, recessed panels, shadow rows |
| `K3` / `K3B` | 108 113 122 / 118 123 132 | metal edges lit from above, small metal parts |
| `K4` | 152 158 168 | bevels, socket rims, light parts (the access point's dome) |
| `HAZARD` | 236 200 52 | safety yellow: hazard stripes and the lightning mark only |

The laptop and server keep the G ramp (M12.1, unchanged); so does the battery, but for its frame (`K2`, `K3`).

**Category accents** (one per device, used sparingly, never as a casing colour):
| Category | Accent | Where |
|---|---|---|
| Compute | cyan `64 200 232` (+ `160 236 250`) | screen UI, laptop lid mark |
| Network | teal `38 200 160` | port and link lights |
| Energy | amber `255 166 36` (+ `255 210 120`) | charge gauges, positive terminals |
| Control / safety | status green / red | switch and breaker positions (M12.3) |

**Status colours** (the same on every device; status lights only use these):
| Colour | RGB | Meaning |
|---|---|---|
| Green | 72 220 96 | OK, powered |
| Amber | 255 166 36 | warning or activity |
| Red | 232 64 52 | fault |
| Dark grey | 46 48 52 | unlit indicator |

A level display (the battery gauge) uses its category accent, not a status colour.

## 3. Materials
- **Brushed metal** (server cabinet): `G3` / `BRUSH` in short horizontal streaks
  (`brushed()`). It is deterministic, so regenerating changes nothing.
- **Plastic** (laptop shell, caps): flat `G2` with one `G3` highlight row along the top (`plastic()`).
- **Glass and screens**: dark `SCREEN`, with a 1 px glare when unlit. A lit screen is its own element with
  `light_emission`.
- **Indicator LEDs**: 1–2 px. They are dark grey in the texture. When lit they are an emissive element (§6).

## 4. Textures and models
- **16 px per block unit**, 16×16 textures. No mixed texel density. Pixel art, no anti-aliasing.
- Model format: Java block model JSON (`parent: minecraft:block/block`) with per-face UV. Rotations
  only in 22.5° steps about one axis. Coordinates within −16..32.
- Names are `snake_case`. A texture is `<device>_<face|part>`, for example `server_front` or `battery_side`.
  State variants are separate models, for example `server` / `server_off`. They
  share the same textures wherever the state difference is only lights.
- **Joined cells** (batteries of one bank): the bank is one machine. Every flat surface has one 2 px frame, one recessed
  window or lid, one glass reflection and one pair of terminals, whatever its size (`BatteryModel`, a custom client
  model). Pictures that run across cells repeat every 16 px without a seam and with low contrast. A cell of a group
  over the limit has a red ring in its window and lid.
- One shared texture, `indicators.png`, holds the LED colours as 4×4 cells. LED elements map into a cell's centre.
- **Machine parts** may have any shape (MACHINE_KIT.md §4), but they stay square to fit pipes, tanks and the rest of Minecraft: rods, hoses and bolts are square, drums and wheels go in steps like a
  circle in pixel art, pipes turn at right angles. Only fan blades are bent. Boxes have a small bevel (0.35 px) in a lighter, worn tone. Every material has five tones from shadow to light (`TONES` in `generate_diesel.py`):
  soft patches of three of them, a few scratches, bright edges. Depth comes from real geometry (bolts, ribs, grooves) and from soft shadows in the corners' colours, never from blurred textures.
- Models are generated, never hand-edited (ASSET_PIPELINE.md).

## 5. Proportions and direction
- **Full-cube devices stay full cubes.** Detail is in the texture. The only geometry outside the cube is
  LEDs, 0.05 px proud of the face. Collision, outline, occlusion and block light stay the same as before.
- **Non-full devices keep their outer bounds** (laptop: base 2..14 × 2..12; the lid leans 22.5° back about the hinge).
- **Devices with a facing** (laptop, server): the model's front is **north**, and the blockstate rotates it with
  `y`. The front must be recognisable and the back distinct (ports, PSU, hinge). The two sides match, and
  directional side detail is mirrored with the UV (`west: [16,0,0,16]`), so both sides put it at the back.
- **Devices without a facing** (battery, generator, router…): all four sides read the same and the top and
  bottom are distinct. Do not add a facing property for looks.
- **Ports and cable entries** are centred on the face inside x/y 5..11, the 6 px cable core (server back).

## 6. Emissive indicators (verified on 1.21.9)
- An element's `light_emission` (0–15, block models since 1.21.2) lights **that element's faces only**. It
  never lights other blocks. Block light stays the block's own `lightLevel` (for example the server's 3 when
  powered). It needs no renderer and no render-layer change.
- LEDs also set `"shade": false`, so every side glows equally, and `cullface` to the face they sit on, so
  they vanish with that face.
- **Powered vs unpowered**: the lit LEDs exist only in the powered or charged model. The unpowered model
  shows the same texture with dark-grey spots.
- Lit screens use `light_emission` 12. Indicator LEDs and gauges use 15.
- Checked in-game by `HardwareVisualClientTest` at noon and at midnight (`nextech-hw-night*`): LEDs, gauge
  segments and the laptop screen glow, nearby blocks stay dark, and there is no z-fighting.

## 7. Status of the roster
| Device | State |
|---|---|
| Laptop, server, battery | M12.1 standard |
| Router, network switch, access point, terminal, circuit breaker, power switch, presence sensor | M12.3 hardware models (§9), revised (third pass) |
| Generator, solar panel | Redesigned 2026-12-23 on `nextech_style`; panels side by side join into one field |
| Cables | Coil items, 2026-12-23; laid cables are invisible except with the tool or a cable in hand (NETWORK_SYSTEM.md §17.15) |
| Electric lamp | 2026-12-23: metal cage around recessed frosted glass, alike on all six sides; lit glass is emissive |
| Network analyzer | 2026-12-23: a model in the hand (lit screen toward the player), a sprite in the inventory, on the ground and in frames |
| Diagnostic device | Developer-only placeholder (stays) |

## 8. Laptop OS app icons (M12.2)
- **Symbols, not blocks.** An icon is an application symbol, never a small picture of a NexTech block or a vanilla item.
- **One tile for all.** Every icon is a 16×16 sprite. It uses the same graphite tile: `G2` body, a 1 px `G0` edge
  with clear corner pixels (rounded), a `G3` highlight row on top and a `G1` shadow row at the bottom. The symbol
  sits in the 10×10 area x/y 3..12, at most 3 colours from the palette, 1–2 px strokes, no anti-aliasing.
- **Accent per category:**

| Accent | Apps | Symbol |
|---|---|---|
| Cyan (system information) | Status, Devices, notifications | pulse line on a screen, chip with pins, bell |
| Teal (network) | Network, Config, Services | linked nodes, sliders, stacked service units with link lights |
| Amber (energy) | Energy, Power | lightning bolt, meter with a needle |
| Green / red (control) | Automate (green), Redstone (red) | repeat cycle around a run mark, square signal wave |
| Violet `150 144 236` (communication) | Messages | speech bubble |
| Pale graphite `172 178 188` (neutral) | Files, Settings | folder with a document (cyan label), gear |

- Two icons of one category must differ in silhouette (the network nodes and the Automate cycle were made
  distinct in review).
- Icons are drawn at 16×16 GUI px (×2 at GUI scale 2) on the desktop, in the launcher and on the taskbar, and at
  10×10 in window title bars. Details must survive the 10 px size: no single-pixel meaning.
- The bell (`notifications`) marks the notification center. It is also the icon of a notification whose
  application the desktop does not list.

## 9. Mounted device hardware (M12.3)
Seven devices that mount on floor, wall and ceiling (H3). They share the graphite family; each has its own outline.
- **Inside the collision box.** Every element, LEDs included, stays inside the device's H3 box (the box is never
  changed for looks; `validate_assets.py` checks it against the Java source). Depth comes from recessing bodies, not
  from parts that stick out.
- **Painted as seen.** Each texture is painted as its face is seen from outside, and every part samples it where it
  lies (`view_uv`), so a recessed panel, a frame and a protruding part show one consistent picture. Small parts
  (antennas, fins, levers, handles) use flat swatches of `device_parts`.
- **Wall = floor moved.** The wall model is the floor model moved against the wall (the presence sensor: tipped onto
  it). The ceiling is the floor model turned upside down by the block state, so text on a ceiling unit reads upside down.
- **Port numbers** (router and switch: port *i* on the face with `CableFace` ordinal *i*: down 0, up 1, front 2,
  back 3, west 4, east 5) are printed (`PORT_LABEL`, muted teal, not lit) in a 3×5 font beside each face's socket and checked against
  the port map. The socket, a dark opening in a light rim, is the feature; the number is secondary. The access
  point and terminal have one port, on every face: their sockets carry no number.
- **No ambient occlusion** on these models (as on the laptop): it darkens the inset faces of small models.
- **Ceiling models** (`<model>_ceiling`, router, switch, access point): the block state hangs the floor shape
  upside down, so the ceiling model draws every number and symbol turned in place (and lays the switch's port
  band out turned), and they read upright from below. Shape, ports and all other parts are the floor model's;
  `validate_assets.py` checks that. Devices without markings hang the floor model.
- **Items** (`models/item/<device>.json`) show the block model centred and scaled per display; in the hands the
  front faces the player.
- **Lights follow state.** LEDs and lit screens exist only in the powered (or active) model. The breaker and the
  power switch have no powered state: their state is shown mechanically (lever, flag, handle, painted marks).

- **Moving parts.** The switch's and breaker's levers swing half a turn outwards in 4 ticks, the laptop's lid opens or
  shuts in 10, with a soft start and end. In first person the player's own arm reaches for the part (3 ticks; the part
  waits for it), follows it and comes back (5 ticks); a held item is lowered meanwhile. A change by redstone, a trip or
  another player moves the part without the arm. A part out of sight is simply where it belongs. Parts are drawn up to
  96 blocks away.

| Device | Outline | Identity |
|---|---|---|
| Router | 12×9 body in a light front frame, three-fin heatsink over the left of the top, two antennas along the back corners | the port-2 socket (a real 1 px opening) as the front's main feature, its engraved number, 2×3 port map (one light per port); port 1 socket and number beside the heatsink; power light on top |
| Network switch | full 12×12 slab, front plate 1 px behind rack-ear tabs | port band: six cells in port order; cell 2 is the only physical socket (a real opening in a light rim), the others tall link lights over shallow windows; vent strip |
| Access point | octagonal plate, black glass front with a raised source stud, foot | wireless sign: two unbroken arcs over the stud, metal when off, glowing teal when powered; thin teal ring at the plate's edge; its port on the back |
| Terminal | keyboard deck below, screen housing set back above | screen (dark, or its console drawn by `TerminalRenderer`, with the amber signal bar), keys, trackpad, power light |
| Circuit breaker | tall narrow enclosure (8 of 12 px) in a metal rim | green or red light window, amber T lever (up: normal, down: tripped; pivot in `LEVER_PIVOTS`), hazard foot |
| Power switch | full-width square plate in a metal rim | amber grip bar on two arms (up: closed, down: open; pivot in `LEVER_PIVOTS`) over a line: whole and green, or broken with a red end |
| Presence sensor | stepped dome: base, body, two lens tiers | faceted concentric lens; 4×2 front light dark (off), green (active), amber (detecting) |

The access point's mark was chosen in-game: split arcs, light or dark, read as a face or as noise at normal
distance; two unbroken arcs over the stud read as the wireless sign.

