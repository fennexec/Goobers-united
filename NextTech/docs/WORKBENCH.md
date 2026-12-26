# The workbench

Where the parts of machines are made. Code: `dev.nextech.mod.content.workbench`, client `WorkbenchScreen`, `WorkbenchRenderer`; models, plan and recipes: `design/blockbench/generate_workbench.py`.

## 1. What a player does
- **Build it:** four Machine Frames, two wide and two high, choose "Workbench", five pieces (shelf, worktop, cabinet, tool board, lamp).
- **Make something:** use it with an empty hand, choose, "Make". What is needed for it is made first: a Circuit Board needs copper ingots, redstone and gold nuggets, the plates and the wire come by
  themselves. Materials are taken from the bench's slots first, then from the inventory. Then hold the use key on the bench. What is finished goes into the pocket of who works.
- While work lies ahead, sneak-use with an empty hand opens the screen. "Stop" gives back every material that is not used up yet.
- **Upgrades** are optional pieces: click one in the screen, then fasten it like any piece.

| Upgrade | What it does | Only with it |
| --- | --- | --- |
| Press | plates, rods, bolts, panels: 8 at once instead of 2 (pistons 4 instead of 1) | Turbocharger |
| Coil Winder | wire and coils: 8 at once instead of 2 | Heavy Coil |
| Soldering Station | | Circuit Board, Solar Cell |
| Motor | works by itself for 40 FE/t; "Repeat" makes something for as long as there is stock | |
| Parts Drawers | 12 slots instead of 6 | |

- **Automation:** hoppers fill the slots (only with what some recipe uses) and empty the three slots on the right. If those are full, the finished piece waits on the bench.
- The four items in the last column cannot be made at a crafting table. Everything else can, and everything an upgrade is made of can, so nobody gets stuck.

## 2. How it works
- The machine is one of the kit (docs/MACHINE_KIT.md); an upgrade is a step with `"optional": true`.
- `BenchPlanner` works out an order once, on the client to show it and on the server to do it. The raw materials then lie in the bench's *bag*; each piece of work takes from it and puts into it. The bag is
  saved, given back when the order is stopped, and dropped when the bench breaks. So there is no moment in which an item exists twice or not at all.
- Clients are told what lies on the bench when a piece of work begins and when its speed changes, not every tick; they work out the rest. The press, the spindle and the iron follow the piece of work
  (`MachineKitBlockEntity.movement`), so they rest in between.

## 3. Recipes
Data files, `data/<mod>/recipe/…json`; addons add their own.

```json
{ "type": "nextech:workbench",
  "needs": [ { "item": "nextech:copper_wire", "count": 2 }, { "item": "#c:plates/copper" } ],
  "result": { "id": "nextech:circuit_board", "count": 2 },
  "station": "soldering", "required": true, "work": 60, "batch": 4 }
```

`station` is `press`, `winder`, `soldering` or left out; with `required` it cannot be made without. `work` is in ticks for one pair of hands. `batch` is how many are made at once with the station, without it a quarter.
