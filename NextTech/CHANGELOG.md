# Changelog

## 1.3.0 (not released yet)

For Minecraft 1.21.9 with Fabric. Back up your world before updating. Everyone on a server needs the new version.

### New
- **Machines you build out of raw materials:** put up a box of Machine Frames, choose what it shall be, and build it piece by piece with plates, rods, bolts, wire, coils, pistons, hoses and circuit boards.
  The next piece shows where it goes and what it takes.
- **Build menu:** use a Machine Frame with empty hands, or hold W on one in your inventory, and choose what to build: machines, and building ideas such as a Magma Cream Tower without a single pipe.
- **Build guide:** watch how it is built. You can stop, wind, turn and zoom it. "Show me where" shows in the world where the frames go. Hold W on a material to see what it is good for.
- **The work is on the real machine:** turn in each bolt, hammer things into place, weld along a seam, lead hoses and wires to their sockets. Hold the key anywhere else on the machine and it is done
  slowly by itself. Others see every bolt go in, and you at work with wrench, hammer or torch. Friends can help. A server can turn it off (`machines.fastenByHand`).
- **The older blocks can be built like this too**, in a single frame: Melter, Mixer, Bottler, Crusher, Electric Furnace, Solar Panel, Battery and Generator. It is cheaper than the recipe, which stays. After three
  of a kind you know how, and the next ones are done in one go.
- **Workbench:** a machine of its own, two blocks wide, on which the parts of machines are made. Choose what you want and hold the use key: what it needs is made too, so a Circuit Board
  comes straight from copper, redstone and gold. You see the materials become the part, and so do others.
- **Upgrades for the Workbench**, mounted by hand: a Press and a Coil Winder make up to four times as many at once, a Soldering Station, a Motor that works by itself with power, and Parts Drawers.
  Circuit Boards, Solar Cells, Turbochargers and Heavy Coils can only be made there, with the right upgrade.
- **Machine Panel and Vented Panel:** cover a finished machine from outside, block by block.
- **Diesel Generator:** the first large machine, 3 by 2 blocks and 2 high, of 19 pieces from the engine block to the control panel. It makes up to 1,024 FE/t, with a Turbocharger and Heavy Coils 2,048.
  The shaft and the fan turn, and the exhaust smokes. Give it Reinforced Cable.
- **Diesel:** a new fluid. A Melter makes 150 mB of it from a piece of coal.
- **For addon mods (API 1.2):** the machine kit. A small class and a data file make a machine with power, tanks, slots, a screen, redstone, the laptop, models and animation
  (docs/MACHINE_KIT.md). An ordinary block can be built in a frame too (`registerSite`), pieces can be optional (`mount`), and workbench recipes are data files (docs/WORKBENCH.md). Pieces can be shapes of any form from Blender or Blockbench (.obj), and building ideas are data files.
  Parts turn, rock or slide in step (`swing`, `slide`), machines press fluid into pipes (`push`), and a laptop app may show a small picture, such as a map (`AppPage.Picture`).
- **NexTech: Oil**, a mod of its own on top of this one, begins in the folder `nextech-oil` (its README says how to play): oil fields, surveyor, pumpjack and refinery.

### Changed
- **Less server time for big factories**, with nothing taken out: power networks are worked out on several processor cores, and solar panels, batteries, machines, pipes and
  open laptop apps cost less. It helps most where thin cable is near its limit: there a server with ten large factories went from 15 back to 20 ticks a second.

## 1.2.0 (2026-12-25)

For Minecraft 1.21.9 with Fabric. Back up your world before updating. Everyone on a server needs the new version.

### New
- **Glass Pipe and Metal Pipe:** fluid travels through them; in glass you see it. They join each other. Use a full block on a pipe and the pipe is hidden inside; mine the block and it is
  back. Sneak-use the block with an empty hand to take the pipe out. Hold a pipe or the Cable Tool to see hidden ones.
- **Pump:** a small block that takes in what is below it, water, lava or what is in a tank, a bucket a second for 32 FE/t. It uses up the source blocks.
- **Tank:** 16 buckets. It feeds the pipes and machines that touch it, no pump needed. Tanks that touch become one. A tank you mine keeps its fluid.
- **Melter, Mixer and Bottler:** turn items into fluids, mix two fluids, and turn fluids into items, and you can watch: the item melts in its pot,
  the two colours are stirred into one, the fluid runs onto a tray and becomes the item. Pipes go in at the teal ports (left, right, top) and
  out at the amber ones (back, bottom). As a first example, slime becomes Liquid Slime, with lava Magma Cream, and that the item Magma Cream.
- **For addon mods (API 1.1):** `StoredFluid` registers a fluid with its bucket in one call; recipes are data files; everything works with Fabric's fluid API
  (docs/FLUID_SYSTEM.md, docs/DEVICE_API.md §8.7).

### Changed
- **Much less server time for big power networks.** As soon as two powered blocks touched each other, the server worked out every tick anew how the energy
  gets through the cables. Now it does so only when cables are near their limit, and then mostly reuses the last result.

## 1.1.0 (2026-12-25)

For Minecraft 1.21.9 with Fabric. Back up your world before updating. Everyone on a server needs the new version.

### New
- **Twin and Quad Generator:** two generators side by side become one Twin Generator (320 FE/t), four in a 2 by 2 wall a Quad Generator
  (800 FE/t). They look different, share their fuel and are one device on the laptop. Start them by hand: pull the cord when the
  needle is in the green. Copper Cable carries 256 FE/t, so give them Reinforced Cable.
- **Solar panels on roofs:** a panel put on stairs lies slanted, and panels up a roof of stairs form one surface.

### Changed
- Generators that already stand side by side stay single until you break one and place it again. So do flat panels on stairs.

## 1.0.0 (2026-12-23)

The core is complete. For Minecraft 1.21.9 with Fabric. Back up your world before updating. Everyone on a server needs the new version.

### New
- **The addon API is stable (1.0):** an addon built for 1.0 works with every 1.x. It is the beta's API, unchanged.
- **Safer cables:** the list of chunks with cables has a second copy that takes over by itself if the first is damaged.

### Changed
- **Much faster laptops on large servers and in large bases.** The Energy app walked the whole power grid again for every device short of power, and
  every app looked through all devices of the server. In a base with 1,600 devices and 4,096 cables the Energy app went from 344 ms to 2.5 ms.
- **A client that floods the server** with laptop requests is ignored beyond a limit normal play never reaches.
- The diagnostic device, a test block for developers, is no longer in the game. If you placed one, it disappears.
- The README is short now; the player's guide is docs/PLAYING.md.

## 0.1.0-beta (2026-12-23)

The core is complete; from here on it is about bugs and what addons need. For Minecraft 1.21.9 with Fabric. Back up your world before
updating. Everyone on a server needs the new version.

### New
- **Electric Furnace:** smelts everything a furnace does, twice as fast, with power instead of fuel.
- **Crusher:** doubles raw iron, gold and copper into dusts, which smelt into ingots. Also cobblestone to gravel to sand, and more
  bone meal from bones. Data packs can add recipes.
- **Charging Pad:** put a laptop on it and it charges.
- All three show up on the laptop, where they can be switched and used in automations and server controls. They follow redstone if you want.
- **Laptop windows** can be moved (drag the title), resized (drag an edge or corner) and maximized (the □ button, or double-click the
  title). Windows in the background keep showing their content, and the laptop remembers where they were.
- **For addon mods:** a device can declare its own states, levels, commands and events. The Devices app, automations and server
  controls then offer them by themselves (API 0.6, docs/DEVICE_API.md §8.3).
- **For addon mods:** own laptop apps with icon, window and notifications, and items the Charging Pad can fill (§8.4, §8.5), and own hidden energy cables that work
  with the cable tool (§8.6).
- **For addon mods:** a guide (docs/ADDON_GUIDE.md) and a complete example addon to copy (`examples/moodlamp`). `buildCapabilities` takes the public
  `CapabilityContainer.Builder` now.
- **NexTech creative tab:** all items in one place. They are no longer in the Redstone tab.

### Changed
- **Files wait for a contact's laptop** that is off or out of reach, and are sent once it is back (up to an hour), like messages.

## 0.1.0-alpha.2 (2026-12-23)

Still an alpha: expect bugs. For Minecraft 1.21.9 with Fabric.

**Before updating a world from alpha.1, make a backup.** Old energy cable blocks turn into hidden cables when their area
loads. This cannot be undone, and alpha.1 cannot use these cables. Everyone on a server needs the new version.

### New
- **Laptop:** a computer with a screen, windows and its own battery. Messages and groups, contacts, files, apps for power, energy,
  devices, network settings, services, automation and settings. Its lid shows what is open.
- **Portable laptop:** break it to take it along with everything on it, or use it in your hand. Others see you carry and open it.
- **Automation:** rules with triggers (timer, signal, battery, switch, breaker, presence), up to two conditions, a delay, and
  actions on switches, generators, batteries, breakers and laptops.
- **Server:** offers status and controls to the laptops you allow.
- **Solar Panel** and **Presence Sensor.**
- **Battery banks:** up to 64 touching batteries of one owner work, and look, like one big battery. Broken batteries keep their charge.
- **Cable Tool:** use it on one device, then on another; the cable finds its way. All cables run hidden inside blocks and show
  through walls while you hold the tool or a cable. Energy cables can branch anywhere.
- **Generator screen** with fuel slot, output, on/off and redstone setting.
- Redstone control for generators and switches, comparator output for batteries and generators, battery modes, and automatic
  reset for circuit breakers.
- Network devices mount on walls and ceilings. New models for every device, moving lids and levers, new icons.
- Crafting recipes for the energy blocks.

### Changed
- **Generators burn fuel.** Generators from alpha.1 are empty after updating.
- **Routers, switches, access points and terminals need power** (1 to 8 FE/t) and are offline without it.
- Copper and reinforced cables are no longer blocks (see above) and have no owner, so the laptop's apps do not list them.
- Wireless reaches laptops too, not only terminals.

### Fixed
- Laying a network cable between three others left an unconnected cable behind. Network cables do not branch: use a Network Switch.

## 0.1.0-alpha.1 (2026-12-10)

First public alpha: devices with permanent identities, FE energy, hidden network cables, router, switch, access point, terminal.
