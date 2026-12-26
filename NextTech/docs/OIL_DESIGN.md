# Oil: the design

What the oil mod shall do. It is a mod of its own, built on NexTech ([MACHINE_KIT.md](MACHINE_KIT.md), [FLUID_SYSTEM.md](FLUID_SYSTEM.md)). **Built are** the diesel
generator and diesel (in NexTech), stage 3 below and the refinery: the mod `nextech-oil` in this repository, with a jar of its own. How to play with it: [its README](../nextech-oil/README.md). Decided with the user on 2026-12-25: fields are hidden, slow down but never run dry, and there is oil below bedrock.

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

Crude oil goes by pipe to a refinery (4 x 2 blocks, 5 high), which makes diesel and by-products. Diesel from coal in the melter stays as the poor way.

| | |
|---|---|
| Refinery | 20 mB/t of crude oil for 256 FE/t, or 40 mB/t for 512 FE/t with the Heavy Burner; with less oil it takes less power |
| Diesel | half of it. Its tank full: the refinery stops |
| Petrol | three tenths. For the vehicles to come |
| Bitumen | a fifth. 250 mB are a lump (Bottler); one lump, sand and gravel are 8 asphalt, on which everybody is faster |
| Flare | burns petrol and bitumen that find no room, so that nobody has to use them |

Each product has a connection of its own, and no two are side by side, because pipes beside each other join.

## 4. Order

1. ☑ Machine kit in NexTech.
2. ☑ Diesel generator, and 100 of them measured.
3. ☑ The mod: fields, survey, pumpjack, crude oil, seeps.
4. ☑ Refinery. ☐ Then the deep drill.
5. ☐ Load test with whole oil factories, then a release.

## 5. The numbers (stage 3)

First values, chosen at the desk and not yet proved in a long game. All but the places of the fields can still be changed at any time.

| | |
|---|---|
| Regions | 384 x 384 blocks; half of them have one field, which lies inside its region |
| A field | 48 to 112 blocks in radius, uneven; its middle is rich, its edge a fifth of that; large ones are rare |
| It holds | 4,000 to 40,000 buckets |
| It gives when fresh | 20 to 60 mB/t, all pumpjacks on it together |
| Trickle | a tenth of that, for ever |
| Seeps | one to three above each field from 0.35 of the largest size on; only on land |
| Pumpjack | 10 mB/t for 128 FE/t, or 20 mB/t for 256 FE/t with a Heavy Coil in its motor, times how good the place is |
| Surveyor | 12,800 FE, at most 64 FE/t; sees 132 blocks to each side |

What a field gives falls evenly with what was taken. Several pumpjacks share it, so more of them empty a field faster, but do not multiply the trickle.

**In the code:** `OilMap` works out the fields from the seed (**never change it**: the fields of every world would move; `OilMapTest` watches over it). `OilUse` shares a field out.
`OilFields` saves what was taken in `data/nextech_oil_fields.dat` of the dimension. Which dimensions have oil says the dimension type tag `nextech_oil:has_oil`.

## 6. Open

Whether the amounts feel right in a long game. Seeps on the sea floor. Whether diesel is too good: 10 mB/t of crude oil are 5 mB/t of diesel, enough for 5,000 FE/t.
