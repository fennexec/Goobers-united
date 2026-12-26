# NexTech: Oil

A mod of its own on top of NexTech 1.3.0. It adds oil fields under the world, a surveyor to find them, the pumpjack and the refinery. Why it is as it is: [docs/OIL_DESIGN.md](../docs/OIL_DESIGN.md).

## How to play

1. **Look for a seep:** a black, sticky puddle on the surface. There is a large field below. Seeps are only in chunks that are made after the mod was added. An empty bucket takes the oil of one block.
2. **Survey.** Place an Oil Surveyor and give it power (12,800 FE in all). When it has finished, its screen says where the nearest field is. The laptop app **Oil Survey** has a map of the area,
   for laptops up to 96 blocks away. Fields are also in worlds that are already explored.
3. **Build a pumpjack:** a box of 20 Machine Frames, 5 wide, 1 deep and 4 high. Use one with an empty hand, choose the Pumpjack, and build its 16 pieces out of plates, rods, bolts and other materials.
   The wellhead is at the left end, seen from the front. It has to be above the field, best in its middle.
4. **Connect it.** Power goes to the lower block at the right end, 128 FE/t. The oil comes out at the three free sides of the block with the wellhead, into a pipe, a tank or a machine. With a Heavy Coil the motor lifts twice as much.

A field gets weaker the more is taken, down to a tenth, and never runs dry. All pumpjacks on it share what it gives.

5. **Build a refinery:** a box of 40 Machine Frames, 4 wide, 2 deep and 5 high. Choose the Refinery and build its 20 pieces. Power goes to the lower
   front block at the right end, 256 FE/t. Crude oil goes in at the copper mark at the left end, or at any block without a mark. **Diesel** comes out at the yellow mark, **petrol** at the red one, **bitumen** at the
   black one. With a Heavy Burner it does twice as much for twice the power.

Half of the crude oil becomes diesel, for Diesel Generators. Petrol is for the vehicles to come. A Bottler makes lumps of bitumen, and those make asphalt, on which you walk faster. Petrol and bitumen that nobody
takes burn in the flare; only a full diesel tank stops the refinery.

**For operators:** `/nextech_oil nearest` says where the nearest field and the nearest seep are.

## For developers

- It uses only what every addon may use of NexTech; `./gradlew :nextech-oil:check` fails otherwise.
- `./gradlew :nextech-oil:build` makes `build/libs/nextech-oil-<version>.jar` and runs its tests. `:nextech-oil:runClientGameTest` takes pictures (with `NEXTECH_OIL_PART=pumpjack`, `survey` or `refinery` only some). The version is `oil_version` in `gradle.properties`.
- Models, textures, recipes, names and build plans are written by `design/blockbench/generate_oil.py`.
