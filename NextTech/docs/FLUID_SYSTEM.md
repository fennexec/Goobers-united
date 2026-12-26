# NexTech — Fluid System

Pipes, pumps, tanks and three machines that work with fluids (1.2.0), and the base for the fluids of other mods. How to play with
them: [PLAYING.md](PLAYING.md). How an addon uses them: [DEVICE_API.md §8.7](DEVICE_API.md).

## 1. What there is

| Block | What it does | Power |
|---|---|---|
| Glass Pipe, Metal Pipe | hold 500 mB, pass on up to 100 mB/t; visible, or hidden inside a full block. The same but for the look: glass shows the fluid | none |
| Tank | holds 16 buckets; tanks that touch are one, up to 64 | none |
| Pump | takes fluid in below, out at all other sides: 50 mB/t, a bucket a second | 32 FE/t |
| Melter | item → fluid | 64 FE/t |
| Mixer | two fluids → fluid | 64 FE/t |
| Bottler | fluid, with an item or without → item | 32 FE/t |

Fluids: water, lava and every other fluid of the game, and NexTech's **Liquid Slime** and **Magma Cream**. These two are examples:
nothing else needs them yet.

## 2. Units

Everything counts in Fabric's droplets: 81 per millibucket, 81,000 per bucket. Recipes and screens use millibuckets (mB). All
storages are Fabric Transfer API storages (`FluidStorage.SIDED`), so machines, tanks and pipes of other mods connect in both directions.

## 3. Pipes

- **The simulation is plain Java** (`dev.nextech.core.fluid.PipeGrid`). Every pipe is a cell with an amount. Between two joined pipes fluid
  has a speed: the difference in level and gravity push it, friction slows it. Thick fluids (`FluidVariantAttributes` viscosity) have more
  friction. So fluid visibly travels, and nothing is made or lost. Pipes at rest cost nothing: only moving ones are computed.
- **One fluid per pipe.** Two different fluids that meet block each other.
- **Pipes push into** machines and other storages beside them, but never pull out of one. That takes a pump.
- **Tanks are buffers** and need no pump: a tank fills a pipe beside it up to half, and takes what the pipe holds above three quarters. A line that a pump
  fills fills the tank, a line that a machine empties empties it. From tank to tank, or upwards, takes a pump.
- **All pipes that touch are joined.** To keep two lines apart, leave a block between them.
- **Blocks are what counts.** A mixin (`LevelChunkMixin`) reports every block change; it only marks positions. Once a tick
  `LevelFluids` compares each marked position with its block: covered, uncovered, broken, joined. Never loads a chunk: at an unloaded one the
  pipe ends.
- **Hidden pipes:** a full block without a block entity used on a pipe takes its place, and the pipe goes on inside. When that block is mined,
  blown up or pushed away, the pipe is visible again. Sneak-use with an empty hand or a pipe takes it out. Whoever holds a pipe or the Cable Tool sees
  hidden pipes through the blocks.
- **What is beside** a pipe, pump or machine is remembered (`Beside`, on Fabric's `BlockApiCache`), not searched for each tick. Use it for anything that asks every tick.
- **A pipe that is removed loses its fluid** (at most half a bucket).

## 4. Saving

- **Pipes** are the chunk attachment `nextech:pipes` (version 1): the list of fluids, and per pipe its place, whether it is hidden
  and of metal, its fluid and its droplets. It is separate from the cables' data, which is unchanged. A fluid whose mod is missing is kept until something
  else flows in. Data of a newer version is kept as it is, and those pipes do not work.
- **Tanks and machines** save in their block entities. A tank keeps its fluid as an item (`nextech:fluid_contents`).
- Clients get the pipes with the chunk and changes in level at most every 3 ticks (`nextech:pipe_contents`). For drawing only.

## 5. Tanks

A bank is worked out from the blocks and never saved. Each tank keeps its own part, the lowest layer first, so breaking or unloading one
never touches the others. A bank has at most 64 tanks; a larger group works tank by tank. Two fluids never share a bank, and an
empty tank between two fluids stays alone. A comparator reads the whole bank. On the laptop a tank has the level `fill`.
A tank that touches something that only takes fluid, such as a machine's teal port, fills it directly.

## 6. Pumps

- The intake is always below. The pump is smaller than a block and grows a neck to every side where something holds fluid.
- **From the world** a pump uses up source blocks, water too: all sources joined to its intake within 24 blocks (up to 4,096 blocks searched),
  the farthest first. A pool of water that refills itself never runs out; lava does.
- **From a storage** (tank, pipe, machine, cauldron) it takes what is there. Cauldrons give and take only whole buckets.
- With less power it is slower. With nothing to do it looks again twice a second and takes no power in between.

## 7. Machines and recipes

Seen from the front, items and fluids go in at the top, left and right (teal ports) and come out at the back and below (amber ports). Fluid is
pushed into the storage there, items into any item storage, one every 8 ticks. The front has no port. Each tank holds 8 buckets. Data packs and addons add files under
`data/<namespace>/recipe/`; amounts are mB (at most 8,000), `energy` is FE (3,200 if left out).

```json
{ "type": "nextech:melting", "ingredient": "minecraft:slime_ball", "result": { "id": "nextech:liquid_slime", "amount": 250 }, "energy": 3200 }
{ "type": "nextech:mixing", "fluids": [ { "id": "nextech:liquid_slime", "amount": 250 }, { "id": "minecraft:lava", "amount": 250 } ],
  "result": { "id": "nextech:magma_cream", "amount": 500 } }
{ "type": "nextech:bottling", "fluid": { "id": "nextech:magma_cream", "amount": 250 }, "result": { "id": "minecraft:magma_cream" } }
```
A bottling recipe may also have an `ingredient`. Built in: slime ball → 250 mB, slime block → 2,250 mB Liquid Slime; the two others above.

**The animations** (`FluidMachineRenderer`) follow the recipe at work, so every recipe has one without more work: the Mixer stirs the colours of its two fluids
into that of the result, the Bottler pours the colour of its fluid onto the tray and turns it into the result, the Melter lets the item sink into the pot. The colour of
a `StoredFluid` is its own; of any other fluid it is its tint over the average of its picture. The client goes on by itself; the server looks twice a second and at the
end of each recipe, and sends what goes on only if the client would show something else by now. A recipe with more `energy` has a slower animation.

## 8. Not there yet

Valves, filters, pipes of other sizes, fluids that hurt or burn, and pouring stored fluids into the world.
