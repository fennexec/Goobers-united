# The machine kit

Machines of one or many blocks that a player builds piece by piece out of raw materials. An addon describes one with a small Java class (what it does)
and a data file (how it is built and what it looks like). It needs no client code. NexTech's own diesel generator is made with nothing else.

## 1. What a player sees

1. All larger machines stand in the same **Machine Frame**. A player puts up a box of frames as large as the machine; frames that touch look like one.
2. **Choose:** use a frame with an empty hand or a material, pick a machine, and press **Build it here**. If frames are missing, it says how many and shows where they go. The front turns towards the
   player if the box is right for it, or else to the side. Sneak-use on a frame builds the same as last time.
3. **Pieces are made of materials:** plates, rods, bolts, wire, coils, pistons, hoses, circuit boards. Look at the machine: the next piece shows see-through where it goes, and a panel says what it takes and
   how much of that is in the inventory. Use the machine, and the materials become the piece; both hands push it in.
4. **Then the piece is fastened, on the machine itself.** Its bolts, seams and loose ends are marked:
   - **Bolts:** aim at one and hold the use key. **Weld:** hold it and follow the glowing point along the seam. **Hammer:** strike when the ring closes, such a blow counts double.
   - **Pipes and wires:** hold the use key on a loose end, lead it to its socket and let go.
   - Holding the key anywhere else on the machine does all of it by itself, only slowly.
   Until then the piece is loose and nothing else goes in. Everybody sees each bolt go in and the player at work: turned to the place, kneeling at a low one, with wrench, hammer or torch. Several players
   can work on one piece. What machines and other mods put in holds at once, and `machines.fastenByHand` in the server's config turns the work off for everybody.
5. A **better version** of a piece, such as the Turbocharger, is put in by using its material on the machine; what the old one was made of comes back. This works on a finished machine too.
6. Sneak-use with an empty hand takes the last piece out of an unfinished machine, all materials come back; without pieces it is plain frames again. On a finished one it changes the redstone mode, as
   on NexTech's other machines.
7. **Panels** cover a finished machine, one block and side each: the plain **Machine Panel** and the **Vented Panel**. In hand they show where they go. The other kind swaps them; sneak-use with
   an empty hand takes the one aimed at off. They are only for looks: cables, pipes and the screen work as before.
8. A finished machine opens its screen from any of its blocks. Broken at any block, the whole machine falls apart into its frames, materials and panels. The fluid in it is lost.

**The build menu:** use a placed Machine Frame with empty hands, or hold the forward key (W) with the mouse on one in an inventory. It shows every machine and building idea of all mods, each with
a turning picture. A click opens its guide.

**The build guide:** a film shows how the machine is built and where cables and pipes go. It can be stopped, wound, turned and zoomed. **Show me where** closes it and shows in the world where the
frames go, as long as the player holds Machine Frames. Holding W on a material shows what it is good for. Menu and guide are made from the build plan: **your machine has both without any work.**

**Cables connect at the control block only:** the lower front block on the right, as seen from the front. Give your model terminals there.
Pipes, hoppers and redstone work at every block.

## 2. The Java side

```java
public static final MachineKit<OilHeater> HEATER = MachineKit.register(
        ResourceLocation.fromNamespaceAndPath("mymod", "oil_heater"), MyPlugin.HEATER, new MachineSize(2, 2, 1), OilHeater::new);

public final class OilHeater extends MachineKitBlockEntity {
    private final MachineTank oil = addTank("oil", 4000, f -> f.isOf(MyMod.CRUDE_OIL), MachineTank.Flow.IN);
    private final MachineTank hot = addTank("hot", 4000, f -> false, MachineTank.Flow.OUT);

    public OilHeater(BlockPos pos, BlockState state) { super(pos, state); }

    @Override protected long maxInput() { return weakest("power"); }           // FE/t, from the parts' stats
    @Override protected long input() {                                         // what it can use now
        return oil.amount() >= 10 * MachineTank.MB && hot.amount() < hot.capacity() ? maxInput() : 0;
    }
    @Override protected void powered(long fe) {                                // so much work is done
        hot.add(FluidVariant.of(MyMod.HOT_OIL), oil.take(fe * MachineTank.MB / 20));
    }
}
```

`MyPlugin.HEATER` is an ordinary `DeviceType` that your plugin registers. What it declares decides what the machine can do:

| Capability | Then override |
|---|---|
| `MACHINE` (always declare it) | nothing: on/off, redstone and status are done |
| `ENERGY_PRODUCER` | `maxOutput()`, `output()`, `delivered(fe)` |
| `ENERGY_CONSUMER` | `maxInput()`, `input()`, `powered(fe)` |
| `FEATURES` | `buildCapabilities`: call `super`, add your `DeviceFeatures` (DEVICE_API.md §8.3) |

More to override: `work()` (once a tick), `speed()` (0 to 100: how fast parts turn, smoke rises and it sounds), `progress()` (a bar on the screen),
`activity()` (a few words; about 21 letters fit on the screen), `signal()` (comparator), `partsChanged()`, `fluids(cell, side)` (which tank is reached where: return `tank.outside()`).

- **Fluid out:** pipes never pull. Call `push(tank, cell, side, most)` in `work()` to press fluid out of a tank into the pipe, tank or machine at a side; otherwise it takes a pump.
- **Never change** a machine's id, the ids of its tanks and steps, or the order of its slots. Worlds are saved with them. Never make it larger.
- Up to 5 x 5 x 5 blocks, 64 steps with up to 16 spots each, 16 tanks (the screen shows 4, beside at most 6 parts), 54 slots.
- `MachineSize.ONE`: a machine of one block has an item of its own instead of frames. Without a build plan it is finished as soon as it is placed, and takes a normal block state and model.
- A larger machine **needs** a build plan with at least one step.
- What you save yourself goes into `saveAdditional` and `loadAdditional`, both with `super`.

## 3. The build plan

`data/<mod>/nextech/build_plan/<machine>.json`. The server sends it to every player. A mistake in it stops the world from loading, with the reason in the log.

```json
{
  "frame": [ { "model": "mymod:machine_part/heater_frame" } ],
  "steps": [
    { "id": "burner",
      "parts": [
        { "name": "Burner", "needs": [ { "item": "#c:plates/iron", "count": 4 }, { "item": "nextech:bolts", "count": 2 } ], "stats": { "power": 64 },
          "models": [ { "model": "mymod:machine_part/burner", "at": [0, 4, 0] } ],
          "moving": [ { "model": "mymod:machine_part/burner_fan", "axis": "x", "pivot": [8, 8, 8], "turns": 2 } ],
          "effects": [ { "particle": { "type": "minecraft:smoke" }, "at": [8, 33, 8], "speed": [0, 0.05, 0], "every": 4 } ] },
        { "id": "better", "name": "Better Burner", "needs": [ { "item": "mymod:better_burner" } ], "stats": { "power": 128 }, "models": [ { "model": "mymod:machine_part/better_burner" } ] }
      ],
      "from": [0, 14, 0], "sound": "minecraft:block.anvil.land", "fasten": "bolts",
      "spots": [ { "at": [4, 6, 2], "side": "north" }, { "at": [12, 6, 2], "side": "north" } ] }
  ],
  "text": "Makes hot oil from crude oil.",
  "running": { "sound": "minecraft:block.piston.contract", "every": 4, "volume": 0.12, "pitch": 0.6 },
  "notes": [ { "text": "Fill in crude oil with a pipe.", "cell": [0, 0, 0] } ]
}
```

- **Places** are sixteenths of a block for a machine that faces north, from the lower north-west corner of the control block: x to the east, y up, z to the south.
- **Steps** are built in their order. Several `parts` in one step are upgrades of each other; each but the first needs an `id`, and a first material that tells it from the others.
- **`"optional": true`** beside a step's `id`: the machine is finished without it, and a player adds it to the finished machine. Your own screen offers it and calls `mount(player, step)`; the Workbench
  ([WORKBENCH.md](WORKBENCH.md)) is an example. Answer `used` to open that screen, `movement` if not everything moves at once, and `contents` for items you keep outside the slots.
- **`needs`** is what a piece is made of: items or tags, up to a stack each.
- **`moving`** turns while the machine runs; `turns` is turns per second at full speed. With `"swing": 15` it does not go round but rocks 15 degrees to each side, with `"slide": [0, 6, 0]` it goes
  6 sixteenths up and down; `turns` then counts strokes. `phase` (0 to 1) lets it rock a part of a stroke ahead. Parts with the same `turns` stay in step: crank, rods and beam of the pumpjack
  (`nextech-oil`) are done like this. A machine without steps may have `moving` beside `frame`. **`from`** is where a part slides in from.
- **`fasten`** is the work when the piece is in: `bolts` (if you write nothing), `hammer`, `weld`, `pipes`, `wires` or `none`.
- **`spots`** are the places it is done at, and the `side` they are reached from. `from` is where a hose begins or a seam starts. `model` is seen once a spot is done: the hose, the seam; for bolts there
  is one already. **Without `spots`** they are put on the front of the piece, so a plan works without them.
- **`notes`** (up to 8) are what the build guide says of the finished machine; `cell` is a block to point out. Where cables connect it says by itself.
- **`text`** is what the machine is good for, in a line. The build menu shows it.
- **`frame`** is seen from the choice on, in place of the plain frames.
- **`stats`** are yours: ask with `weakest("power")`, `total("power")` or `part("burner")`. The tooltip shows them if there is a name
  `machine_stat.power`, such as `"Power: up to %s FE/t"`. The names are shared by all mods.

### Building ideas

Something worth building from ordinary blocks can be in the build menu too: `data/<mod>/nextech/build_idea/<name>.json`.

```json
{
  "title": "Oil Corner", "text": "A tank that feeds a heater.",
  "steps": [
    { "title": "Place a Tank", "text": "Any height will do.",
      "blocks": [ { "state": { "Name": "nextech:tank" }, "at": [ [0, 0, 0] ] } ] }
  ],
  "notes": [ { "text": "Fill it with a pump.", "cell": [0, 0, 0] } ]
}
```

- Up to 9 x 9 x 9 blocks. The front is to the north. Write each block with the properties it has when all is built: it is drawn like that.
- Blocks the game draws by code, such as chests and signs, stay invisible. A barrel is fine. Fluids are not shown.
- **Test that it works.** `BuildIdeaGameTests` places NexTech's ideas like a player, compares the blocks with the file and runs the Magma Cream Tower until cream comes out.

## 4. Models

Every file in `assets/<mod>/models/machine_part/` is loaded, of two kinds:

- **`.json`**: ordinary block models from Blockbench. A file reaches from -16 to 32, so split a machine wider than three blocks, and use `at` to put the pieces in place.
- **`.obj`**: shapes of any form and size, for round, bent and bevelled things. Blender and Blockbench (Generic Model) write them. One unit is a block. The name of a face's material is its texture, such as
  `mymod:block/steel`; with `#glow` behind it, it is bright in the dark. The direction of each corner (`vn`) decides how it is lit: smooth on a pipe, hard on an edge. Colours of
  corners (`v x y z r g b`) darken the texture, for soft shadows. A texture does not repeat: u and v go from 0 to 1. Faces are seen from both sides only if you make both.

Groups (`g`) whose names begin with `near` are left out of **moving** parts more than 20 blocks away, those with `far` are drawn instead. Everything else always shows. Give a moving part with more than
about 50 faces a simple `far` group: it is drawn anew in every picture.

**The look:** square, like Minecraft, with textures of 16 pixels to a block (VISUAL_STYLE.md §4). NexTech's own shapes are written by `design/blockbench/kit_mesh.py`: boxes with small bevelled
edges, square pipes and bolts, drums and wheels in steps like a pixel art circle, fan blades, and the soft shadows. A connection for a pipe is 6 pixels wide, as the pipe is. Keep a part below 2,000 faces.

The block state of a machine with a plan is:

```json
{ "variants": { "": { "fabric:type": "nextech:machine_kit", "particle": "mymod:block/heater_metal" } } }
```

An item can show a part's model by itself; the display settings are in the `base` model:

```json
{ "model": { "type": "minecraft:special", "base": "mymod:item/burner", "model": { "type": "nextech:machine_part", "model": "mymod:machine_part/burner" } } }
```

**Panels:** the two of NexTech fit every machine that stands in frames; you need to do nothing. For a kind of your own register a `MachinePanelItem` with its model. The model is one `.obj` file for the north
side of a block, with sixteen groups `p0` to `p15` of which one is drawn: add 1 if the machine goes on to the west, 2 to the east, 4 below, 8 above. Where it goes on, let the panel reach the block's
edge, elsewhere end two sixteenths before it, at the beam. An item model shows a single group with `"only": "p0"` beside `"model"`. `panel()` in `design/blockbench/generate_diesel.py` writes all sixteen.

You also add the names, recipes, and the block in `minecraft:mineable/pickaxe`. Without a loot table the machine drops its frames.

### An ordinary block, built in one frame

A block that has nothing to do with the kit can be built like this too: `MachineKit.registerSite(id("drill_site"), MyMod.DRILL)`, and a build plan `drill_site`. The player builds it in one Machine Frame; when the
last piece holds, your block takes its place, facing the same way, as if the player had placed it. The block itself needs no change and costs nothing more. NexTech's Melter, Mixer, Bottler, Crusher, Electric
Furnace, Solar Panel, Battery and Generator are done like this; `design/blockbench/generate_sites.py` cuts their pieces out of the blocks' own models.

- It takes less than the recipe on the crafting table, which stays for automatic crafting.
- Who has built a kind of block three times by hand does the next ones in one go, if all materials are in the inventory: a roof of solar panels is not a hundred games.

## 5. The diesel generator

3 blocks wide, 2 deep, 2 high, 19 pieces: engine block, pistons, cylinder head, valve cover, injectors, starter, fan, radiator, coolant hoses, housing, coils, end cover, terminal box, shaft, fuel tank, fuel
filter, exhaust manifold, muffler and control panel.

| | Valve cover | Coils |
|---|---|---|
| 1,024 FE/t | plain | Copper Coils |
| 2,048 FE/t | with a Turbocharger | Heavy Coils |

The weaker of the two counts. Diesel holds 1,000 FE per mB, the tank 8,000 mB. It burns only what the grid takes; idling is free. It takes every fluid in the tag
`nextech:diesel_fuel`, which includes `c:diesel`. Until the oil mod is there, a melter makes 150 mB of diesel from a piece of coal.

## 6. What it costs

- One block entity per machine, however large. The other blocks have none: their block state says where the control block is.
- Nothing is checked every tick. Parts are worked out when one changes, and so are `weakest(…)` and `total(…)`: ask them as often as you like.
- 1,280 diesel generators in 40 factories ran on one server at 20 ticks a second (docs/TESTING.md, 2026-12-26).
- Players are sent the parts when they change and the speed in fifths, at most twice a second. Angles, smoke and sounds are worked out by each client.
- What stands still is part of the chunk, like any block. Each block draws the faces that lie in it. Only `moving` models are drawn anew in each picture.
- Measured on the developer's computer, 100 running generators in view: a picture took 0.3 to 0.7 ms longer (three runs, about 1.2 ms in all). The server's tick time did not rise measurably. This is the computer's
  processor; the graphics card draws about 5,000 faces for each generator, which was not measured by itself.
  Smoke is shown up to 48 blocks away, and only the four nearest machines within 16 blocks are heard.
