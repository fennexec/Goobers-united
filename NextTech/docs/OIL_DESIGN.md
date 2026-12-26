# Oil: the design

What the oil mod shall do. It is a mod of its own, built on NexTech ([MACHINE_KIT.md](MACHINE_KIT.md), [FLUID_SYSTEM.md](FLUID_SYSTEM.md)). **Nothing of this is built yet**
but the diesel generator and diesel itself, which are in NexTech. Decided with the user on 2026-12-25: fields are hidden, slow down but never run dry, and there is oil below bedrock.

## 1. Fields

- A field is not blocks. Each area of the world has a richness worked out from the world's seed. So fields exist in worlds that are already explored, and cost nothing until somebody pumps.
- Saved is only how much was taken out of an area.
- **Seeps:** small puddles of oil on the surface above rich fields, only in newly made chunks.
- **Survey app** on the laptop: shows how rich the area around a surveying device is.

## 2. Getting it out

| Stage | Machine | Reaches |
|---|---|---|
| 1 | Pumpjack, built in machine frames | the field in the rock |
| 2 | Deep drill, a large box of machine frames, late in the game | the reservoir below bedrock |

- A field gives less the more was taken, down to a **trickle that never ends**. The reason in the game: oil seeps up through cracks in the bedrock from a far larger reservoir below.
- The **deep drill** goes through the bedrock into that reservoir. It gives much and steadily. Proposed: it needs much power, wears out drill heads, and must stand on a field, where the cracks are.
- Bedrock is not removed. The drill string is part of the machine, so nobody gets a hole into the void.

## 3. After that

Crude oil goes by pipe to a refinery (a large box of machine frames), which makes diesel and by-products. Diesel from coal in the melter stays as the poor way.

## 4. Order

1. ☑ Machine kit in NexTech.
2. ☑ Diesel generator, and 100 of them measured.
3. ☐ The mod: fields, survey, pumpjack, crude oil.
4. ☐ Refinery, then the deep drill.
5. ☐ Load test with whole oil factories, then a release.

## 5. Open

How large a field's area is, how much it holds, and what the trickle gives. To be set by trying it in the game.
