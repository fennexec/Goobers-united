# NexTech

An extensible technology framework mod for **Minecraft Java Edition 1.21.9** (Fabric):
devices with persistent identities, a graph-based FE energy system, simulated computer networks,
persistent data and automation. It is built so that other mods can add devices, capabilities
and services without modifying NexTech.

> **Status: 0.1.0-beta.** Everything planned for the core is in it. It can still have bugs: back up your worlds. What is new:
> [CHANGELOG.md](CHANGELOG.md). What is planned: [ROADMAP.md](ROADMAP.md).
> **Want to build a mod on it?** [docs/ADDON_GUIDE.md](docs/ADDON_GUIDE.md).
>
> **Updating from 0.1.0-alpha.2:** back up the world, then replace the file, on the server and every client. Do not go back to alpha.2 with a
> world that holds other mods' cables.
>
> **Updating from 0.1.0-alpha.1:** back up the world first. Old energy cable blocks become hidden cables, which cannot be
> undone; generators start without fuel; routers, switches, access points and terminals need power now.

![The laptop's desktop with the Power Monitor](docs/screenshots/nextech-laptop-windows.png)
![Players using a laptop in the hand](docs/screenshots/l5-carry/hold-1-others-open.png)
![A battery bank of eight batteries](docs/screenshots/battery-banks/nextech-bank-big.png)

## Installing

NexTech 0.1.0-beta was tested only on Minecraft 1.21.9 with Fabric Loader 0.20.1 and Fabric API
0.134.1+1.21.9, with Java 21 (client and dedicated server).

1. Install [Fabric Loader](https://fabricmc.net/use/) for Minecraft 1.21.9, on the client and,
   for multiplayer, on the server.
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) for 1.21.9 and
   `nextech-0.1.0-beta.jar` into the `mods` folder. NexTech is needed on both sides in
   multiplayer.
3. Start the game. NexTech blocks and items are in the NexTech creative tab, and all are craftable.

## Playing: a first network

All blocks are craftable and in the NexTech creative tab.

1. **Network Cable** (16 from 6 copper ingots, 2 redstone and a gold nugget). Use it on a block to
   lay a cable *inside* that block (the block is not changed); use it on a network device or a
   block that already holds cable to lay it next to it. Sneak-use takes a cable out again. For whole
   runs use the **Cable Tool** (see *Playing: laying cables*). A network cable run links at most two
   directions per block (no branches: use a switch), at most 256 blocks long, and never loops.
2. **Router**: hands out addresses. Each of its six faces is its own subnet; it routes between them
   and to routers it is cabled to.
3. **Network Switch**: six ports joined together, for branching a run.
4. **Wireless Access Point**: cable it to the network; terminals without a cable within 64 blocks
   (same dimension) join it automatically. Its open network is named after it.
   The owner (or an operator) can rename the network with a renamed **Name Tag**, or secure it
   with a renamed **Paper** (the paper's name is the key).
5. **Terminal**: use it to see its address and ping every other terminal (replies with their
   round-trip time appear in chat). Sneak-use changes its redstone channel (0–15). A redstone
   pulse into a terminal makes every reachable terminal on the same channel light up and give a
   redstone pulse: a redstone link over the network. To join a secured network, use a Paper
   renamed to the key on the terminal.

6. **Network Analyzer**: use it on any block to see the cable inside it and, on a device, its
   status and where each port's cable leads.

Devices only connect through cable: two network blocks that merely touch are not connected.

## Playing: laying cables

Network, copper and reinforced cables are all laid the same way. They are not blocks: they run *inside*
floors, walls and even open air, and you never see them unless you hold the tool or a cable.

- **Cable Tool** (a network cable, two iron ingots and two sticks): use it on one device, then on another.
  The cable finds its own way, through blocks where it can, and uses the cables you carry. If you have too few,
  it says how many are needed and lays nothing.
- **Choosing the route yourself:** after the first device, use the tool on any block on the way; the cable goes
  there and carries on from that block. Without a start, each use lays a single cable. Holding a cable
  item does that too.
- **Seeing them:** while you hold the tool or a cable, every cable within 24 blocks shows through the walls:
  copper orange, reinforced yellow, network cyan, the selected kind brightest.
- **Selecting the kind:** hold a cable of that kind in the other hand, or sneak-use the tool in the air.
- **Branching:** use the tool on a cable to start a new line from it, or end a line on one. Copper and reinforced cables
  branch anywhere; network cables do not: put a Network Switch where they should split.
- **Connecting two cables that lie side by side:** use the tool on one, then on the other. No cable is used.
- **Removing:** sneak-use the block with the cable in it. Sneak-use in the air stops a route you have started.
- A route connects only its two ends, not what it passes. A device you *place* next to an energy cable joins it.

**Worlds from before:** copper and reinforced cable *blocks* turn into hidden cables, with the same connections, when
their area loads. This cannot be undone, and older versions of NexTech cannot use these cables: back up the world first.

## Playing: power and the laptop

**No electricity, no network.** Routers (8 FE/t), switches (2 FE/t), access points (6 FE/t) and
terminals (1 FE/t) need power: put a generator, solar panel, battery or energy cable against them.
A small network (router, switch, access point, a few terminals) needs about 17 FE/t. Network
devices are served before lamps and laptops, and they work only when fully supplied. Without
power their lights or screens go dark and they stop: a router hands out no addresses and routes
nothing, a switch forwards nothing, an access point drops its wireless clients and accepts none,
a terminal leaves the network (no pings, no redstone signals either way; using it says "No
power"). Nothing is forgotten: when the power returns, devices come back with their settings,
redstone channels, wireless networks, cables and the same addresses. Use one (or the Network
Analyzer) to see `power` and `status`.

**Server** (iron, a network cable, quartz, a redstone block and gold): a wired network device that
hosts services for your devices within 96 blocks of it, without a laptop. It needs 12 FE/t. Its
**Status** service reports your power (production, use, stored energy, problems) and each device's
state to laptops over the network: your own laptops may view it; another player's laptop must ask,
and you allow it to view or control, deny or revoke it on the server's page in the laptop's **Devices** app (where you also
name it). In the laptop's **Services** app you see the servers your laptop can reach (a hidden one
by its address with Find), open one, request access, read its status page by page and save a report
to your Files; saved servers stay in the list, shown as online, offline or gone.

**Remote controls**: on the server's page in the Devices app you can **Expose** your switches,
generators, batteries and breakers near the server (each control separately) and give a laptop
**control** instead of view access (**Allow control**, **Make control**). That laptop's Services app
then has **Controls**: turn a switch on or off, enable a generator, change a battery's mode or a
redstone setting, reset or trip a breaker. Only the laptop's own owner (or an operator) can use them,
your own laptops only view until you grant control, and you can remove a control or revoke access at
any time.

**Machines:** the **Electric Furnace** smelts twice as fast as a furnace (96 FE/t), the **Crusher** turns raw ore into two
dusts that smelt into ingots (64 FE/t), and the **Charging Pad** fills a laptop you put on it (up to 256 FE/t).

**Solar Panel** (3 glass panes, 2 lapis, redstone, 2 iron and a copper cable): up to 32 FE/t in
full sun, a quarter of a fuelled generator, for free. It needs open sky right above it; output
follows the daylight (less in the morning and evening, in rain and thunder, none at night or under
a roof). The cells show a sunlight glint and a green light while it produces. One panel runs a
small network by day; add a battery (100,000 FE) and more panels, or a generator, for the night.

**Battery modes**: sneak-use a battery with an empty hand to switch it between **normal** (charges
and discharges), **charge only** (a reserve: it takes surplus energy but gives none), **discharge
only** (it gives but takes nothing) and **off**. Using it with an empty hand shows its mode; the
laptop's Devices app sets it too (owner or operator), and the Energy app shows it. The mode is kept
with the charge.

**Battery banks**: put your batteries next to each other (also on top) and they become **one big
battery**, up to 64 of them: one window that fills from the bottom over the whole bank, and one cable
anywhere on it is enough. The bank charges and gives as much per tick as all its batteries together
(512 FE/t each), and splits again when you take one out; every battery keeps its own share.
- Only batteries of the **same owner** join. Another player's battery next to yours stays separate.
- You cannot place a 65th. A bigger group (made with commands, or built before this version) shows **red
  rings** and its batteries work one by one.
- Batteries in unloaded chunks are left out until they load again.
- Sneak-use sets one battery's mode. The laptop's Devices app has **Set this cell** and **Set whole bank**.

**Breaking a battery keeps its charge**: a battery with charge, or not in normal mode, drops as an item that
shows both and gives them back **once**, where it is placed; whoever places it owns it. An empty battery in
normal mode drops as a plain one and stacks. The charge is lost if nothing drops (broken in creative mode,
or an explosion that leaves no item).

**Comparators** read NexTech energy like a container: a comparator facing away from a **battery**
gives 0 when it (or its whole bank) is empty, 15 only when it is full and 1–14 in between, following the charge as it
changes; one at a **generator** reads its fuel the same way. Wire it to anything redstone: a lamp
that shows "battery has charge", a low-fuel alarm, a piston gate.

**Redstone control** (off until you choose it): sneak-use a **Power Switch** or a **Generator** with
an empty hand to cycle *ignore* → *on while powered* → *off while powered* (the laptop's Devices app
has the same buttons, owner or operator). The current signal applies at once; after that only a
change of the signal acts, like a trapdoor, so your hand, the Devices app or an automation can still
set it and the last change wins. Example, no laptop needed: a comparator reading a battery feeds a
generator set to *off while powered*: while the battery holds charge the generator rests; when the
battery is empty it runs and recharges it. Builds made before keep ignoring redstone: a terminal's
output never stops the generator under it unless you set it to.

**Presence Sensor** (glass pane, two quartz, redstone, two iron ingots and a copper cable): a small
powered sensor that notices **players** near it (mobs, spectators and other dimensions are not seen).
It needs 2 FE/t: place it on or next to your grid. While someone is within its radius (8 blocks, a
sphere; set 1–32 in the Devices app) it gives a full **redstone signal** on every side and its lens
glows amber; its green light means "powered and watching". Without power it gives no signal and
watches nothing. In the **Automate** app the **Presence** trigger starts an automation when someone
**enters**, when everyone **leaves**, or either: lights on when you come home, "Someone at the door"
on your laptop, a backup generator for a busy workshop. Placing it, loading it, powering it again or
changing its radius never counts as someone arriving or leaving: it starts from what it sees.

1. **Generator**: burns furnace fuel (coal, charcoal, wood, blaze rods, lava buckets…) into up to
   128 FE/t. Use it with fuel to put one in (sneak-use: as many as fit), or feed it with a hopper.
   One coal gives 128,000 FE (50 seconds at full output, much longer when less is used): only the
   energy that is taken burns. It holds up to 20 coal's worth; use it with an empty hand to see
   the fuel left. Its **screen** (use it with an empty hand) has a fuel slot, the fuel left, the output, an on/off
   button and the redstone setting. **Copper Cable** (8 from 6 copper ingots and 6 dried kelp) → devices. Energy devices also connect when they touch. A **Battery** stores surplus and
   gives it back; a **Power Switch** and a **Circuit Breaker** cut a line. Use any energy block
   with an empty hand to see its supply and demand.
2. **Laptop** (iron, glass panes, a redstone block, copper and a network cable). Place it on a
   desk; it faces you. It takes power from a cable or a powered device touching any side, uses
   8 FE/t while on, and charges its own battery (120,000 FE, about 15 minutes of use) at up to
   64 FE/t, also while it is off. Without power it runs on that battery; when the battery is
   empty it switches itself off and closes its lid. Its charge, on/off state, name and inbox
   survive chunk unloads and restarts.
3. **Use** the laptop to switch it on and open its screen; **sneak-use** switches it off. Breaking
   it loses its charge and inbox (only batteries keep their charge).

   The screen is a small **desktop**: a shortcut for every application, and a taskbar with the
   **Apps** launcher, an icon per application, the laptop's name, the time and the battery. Click
   a shortcut, a launcher entry or a taskbar icon to open an application in a window. Several can
   run at once: the focused window (green frame) is in front and is the only one that takes
   input; click a taskbar icon or a window's title bar behind it to switch, or press **Ctrl+Tab**.
   `_` minimizes a window (its taskbar icon brings it back; clicking the focused window's icon
   minimizes it too) and `×` closes it. The launcher also has *Show desktop* and *Shut down*.
   Windows are not remembered: the laptop opens on an empty desktop every time.

   **Notifications**: a message (or an automation alert) that arrives while the laptop is open pops
   up as a toast in the bottom-right corner without taking the focus; alerts are red and stay
   longer. Click a toast to open its application (Messages for messages, Automate for alerts; the
   running window if there is one), or × to close it.
   The **bell** on the taskbar shows how many are unread and opens the notification center: read,
   dismiss or clear them, or click one to open its application. Each player has their own read
   state. Notifications are not saved (the inbox is): they go when the laptop switches off.

   ![A message toast over the Power Monitor](docs/screenshots/nextech-laptop-toast.png)
   ![The notification center](docs/screenshots/nextech-laptop-notification-center.png)

   **Settings** (the crafter icon): *Notify* chooses which notifications pop up: normal and
   important pop-ups, **Do not disturb** (with or without important ones getting through), and
   each notifying application (Messages, Automate) on or muted. A muted application beats
   everything, then the type switches, then Do not disturb. Nothing is lost: every notification
   still goes to the bell's list, unread. The preferences are yours (each player has their own,
   the same on every laptop) and are saved with the world. *General* identifies the laptop
   (name, device id, owner, connection, battery); *System* shows the NexTech OS version, the
   installed applications and the notifications kept.

   ![Settings: notification preferences](docs/screenshots/nextech-app-settings-notify.png)
   ![Settings: Do not disturb on](docs/screenshots/nextech-app-settings-dnd.png)

   ![The laptop desktop](docs/screenshots/nextech-laptop-desktop.png)
   ![The launcher](docs/screenshots/nextech-laptop-launcher.png)
   ![Three running applications: Status and Network behind, the Power Monitor focused](docs/screenshots/nextech-laptop-windows.png)

   The applications:
   - **Use it on the go:** with the laptop in your hand, use it in the air (aim away from blocks) to open it. It runs on its
     battery and joins the wireless networks around you as you walk. Closing the screen puts it to sleep: it uses no
     power, and messages wait until you open it again. Others see you carry it under your arm, and open it.
   - **Take it with you:** break it and place it somewhere else. It is still the same laptop, with its files, messages,
     contacts, charge and open windows. Meanwhile others see it as unavailable and messages wait for it. It stays yours
     even if someone else moves it. If the item is destroyed, an operator can bring the laptop back
     (`/nextech laptop carried`, `/nextech laptop recover <id>`).
   - **Status**: battery, where the power comes from (cables, or the battery with the time left),
     its address and connection (cable, or the access point's network). The owner or an operator
     can rename it.
   - **Network**: every terminal and switched-on laptop it can reach, with address and how many
     routers away; ping one or all.
   - **Messages**: conversations with other laptops. **People** lists your **contacts** (saved
     laptops, reachable or not: ● reachable, ○ unavailable, ✖ gone) and the **nearby laptops**
     reachable now that are not saved. **Chat** opens a conversation (no need to save first), **Save**
     makes a nearby laptop a contact, **Edit** renames or removes one. A contact is the laptop's
     **device**: its name is your laptop's own label (the other laptop is not renamed, and its
     hostname changes never touch the label); conversations show it with a ★. Removing a contact
     keeps its conversation; a contact whose laptop is off, unloaded or removed stays listed; a new
     laptop in the same place is a different device and not the old contact. Up to 32 contacts,
     names up to 24 characters; contacts belong to the laptop (whoever uses it sees them) and show
     no owner. Type below a conversation to send. Each sent message shows *sending…*, then
     *✔ delivered* once the other laptop stored it and sent its receipt. If it cannot get through now
     (off, unloaded, no receipt within 10 seconds) it is *» queued* with the reason and the time
     left, and goes by itself once the laptop is reachable again. You can also write to a saved
     **contact** that is unavailable: the message waits in the queue. A message waits at most one
     hour of server time (three Minecraft days), then is *⌛ expired*; one for a laptop that no
     longer exists is *✖ failed*, and **Retry** sends a failed one again. Every attempt is the same
     message: the other laptop never stores it twice. The queue holds 16 messages (for at most 8
     laptops); a full queue refuses new ones, never drops waiting ones. A conversation is with a laptop's **device**, not its name: a
     laptop renamed to look like another is a separate conversation, told apart by its device tag
     (`[3f2a9c]`). Read and unread are this laptop's own (the sender never sees "read"). Automation
     alerts have their own **Automation** conversation; messages from before this version are kept
     as *Earlier messages* (their senders' names are history, not verified). A laptop keeps 12
     conversations and 100 messages; the oldest go first. Anyone who can use the laptop can read its
     conversations. A laptop that is off or unloaded is not reachable: messages to it wait (see above).
     The sending laptop must be on to send; its queue survives switching off and restarts.
     **Groups**: **People → New group**, a name and up to 7 laptops (contacts or reachable laptops),
     **Create**. A group shows as **◆ name (members)**; each message goes to every member and shows
     how many have it (*✔ 2/3 » 1*); **Info** lists each laptop's copy (delivered, queued and why,
     failed with **Retry**). A member that is off gets its copy later through the queue, without
     holding up the others. **Group** lists the members; the laptop that created the group renames
     it, adds and removes members; the others can **Leave**. Leaving or being removed keeps the
     history. Up to 8 laptops per group and 3 groups per laptop.
   - **Files**: the laptop's files. **New** makes a text file (a name, then the editor: **Save**);
     **Report** saves a *record* with the laptop's state (name, address, battery, reachable laptops,
     counts); the list shows each file's type, size and age, sorted by name, size or date, with the
     storage used. A file opens to **Edit** (text only), **Rename**, **Info**, **Send** and **Delete**
     (asks once more). **Send** goes to a laptop that is reachable, or to a **contact** that is away
     (pick it, choose the name there): then the file is *» waiting* on this laptop, for up to an hour, and goes once
     the other one is back. It is *✔ delivered* only once that laptop confirms it stored it. If it is refused (name
     taken, not enough space, invalid) or you changed the file meanwhile, it is *✖ failed* with the reason and **Retry**
     (the other laptop never stores it twice); **Cancel** stops one that is sent or waits.
     **Transfers** lists what was sent and received (**Open** a received file); a received file
     notifies, and the notification opens it. Limits: 24 files, 16 KB per laptop, 2,048 bytes per
     file, names up to 32 characters (no `/ \ : * ? " < > |`, unique on the laptop ignoring
     case). Files belong to the laptop: anyone who can use it can use them, and other laptops can
     only send it new files, never read, change or delete its files.
   - **Redstone**: pulse every reachable terminal on a channel (0–15), a remote redstone switch.
   - **Power** (Power Monitor): your generators (output, fuel and how long it lasts), solar
     panels (output, daylight), batteries (charge, charging or discharging), what draws power and
     how much, and problems: devices without power (and so offline), and devices in unloaded
     chunks (listed as unloaded, never as unpowered). It covers devices you placed within 96
     blocks of the laptop; the figures are the grid's own from the last tick.
   - **Config** (Network Config): your routers and access points within 96 blocks, and any the
     laptop can reach. Open one: a router shows its six faces (subnet, automatic or transit,
     cabled) with Auto / Transit / Set (a typed subnet such as `10.1.2.0/24`); an access point
     shows its network name, security, clients and range, with Rename, Set key, Make open and Set
     range. Changes need the laptop to reach the device over a working, powered network, and only
     its owner or an operator may make them (others see it read only). Name Tag and Paper still
     work.
   - **Devices** (Device Manager): every device you placed within 96 blocks of the laptop (cables
     are counted, not listed), with its state: online and address, NO POWER, offline, unloaded
     (nothing is known about it until its chunk loads) or missing. Open one for its page. A
     terminal's page sets its **redstone channel** (type it, or − / +) and its **wireless key**
     (set or clear; the key itself is never shown). A laptop's page sets its **hostname** (the
     same rule as the Status app). A **Circuit Breaker**'s page shows whether it is closed or
     tripped (by an overload of how many FE/t, or by hand, and how long ago), what it trips at and
     its load ("not measured" when the grid knows it is far below the limit), and **Reset** / **Trip**
     it from the laptop, exactly as a hand on the block would (breaker triggers see it).
     **Settings** sets its **protection**: the trip threshold (16 FE/t up to its capacity, 1024 by
     default), and the reset after an overload: **Manual** (it waits for you) or **Auto** after a
     delay (1 s to 1 h) with a number of attempts (1–10). An automatic attempt first checks whether
     the overload would still be there and waits another delay if so; a breaker that keeps tripping
     uses up its attempts and then stays off (**LOCKED OUT**) until you reset it. A **Presence
     Sensor**'s page shows its power, whether someone is there and how many players (never who),
     and sets its radius (1–32 blocks). Breakers you have
     not configured keep the server's defaults (512 FE/t, manual). Other devices show their state (fuel, charge, daylight); routers
     and access points are set in Config. Only the owner or an operator can change a device; these
     settings need it loaded, but no network path (a terminal with a wrong key cannot be reached,
     and this is how you fix it). Sneak-use, renamed Paper and commands still work.
   - **Automate** (Redstone Automation): make one of your terminals send a redstone signal on a
     channel **once** (at a game tick, or "+N" ticks from now) or **every N ticks** (20 to
     240,000), with a pulse of 1–200 ticks (default 10) at every reachable terminal on that
     channel, exactly as a redstone pulse into the sending terminal would. Automations run on the
     server: closing the laptop, leaving or a restart do not stop them. Times are game time
     (`/time set` does not move them). If the sending terminal is unloaded, missing, unpowered or
     off the network when a run is due, that run is skipped (a one-shot is then "missed"); nothing
     is loaded for it, and a replaced terminal is never used in its place. A pulse that reaches a
     terminal that is already on is merged into the running one, so an output cannot stay on.
     Up to 16 automations per player; only their owner or an operator can change them.
     **Delay** (every automation, on the editor's Delay line, − / +): wait 1 s, 2 s, 5 s, 10 s,
     30 s, 1, 2, 5, 10 or 30 minutes or 1 hour between the trigger and the action (game time: it
     pauses with the world, and survives a restart). The list shows it ("every 200 t, then 30 s")
     and how many actions are waiting. Examples: everyone leaves → wait 30 s → lights off; breaker
     trips → wait 2 min → reset it. Editing, switching off or deleting an automation drops what it
     had waiting, so an old action never runs with new settings. When the wait ends the target is
     checked again (still there, loaded, yours); otherwise the action is skipped, and a one-shot is
     then shown as missed. At most 64 actions wait per player (1,024 in a world).
     **Conditions** (optional, up to two per automation: the editor's "If" line → Condition, with an
     **If** and an **And if** slot): the action only runs if, at that moment, *every* condition set
     holds (both, when there are two: always AND; there is no OR and no third slot). Each is one of:
     a **Power Switch** of yours is open / closed, a **battery** of yours is
     at least / below a percentage (1–100), a **Presence Sensor** of yours sees someone / nobody, a
     **Circuit Breaker** of yours is tripped / closed, a **Generator** of yours has at least / below a
     percentage of its fuel store (what it holds, enabled or not; empty is 0 %), or it is **day** /
     **night** where the automation's target is (day: sunrise to sunset, time of day 0–11,999;
     the Nether always counts as night and the End as day, as their fixed sky).
     It is read when the action is about to run, so after a delay it is the state *then* that counts.
     If it does not hold the run is skipped ("condition not met"); if the device is gone, unloaded,
     not yours, or a sensor without power, that is never taken as true ("condition unavailable").
     With two, an unavailable one wins over one that is merely false, and the result names the slot
     ("condition not met (and if: switch open)").
     Example: someone arrives → wait 30 s → lights on, only if it is night and the battery is at least 20 %.
     **Events** start an automation too: **Signal** — when a terminal you pick *receives* a redstone
     signal on a channel (a signal that terminal acts on; sending one does not count); **Battery** —
     when a battery's charge falls to a percentage or rises to it (once per crossing; it re-arms 2
     points back, and switching it on while the battery is already past the threshold does not fire
     it). Signals sent by automations never start automations, so automations cannot set each other
     off, and an event automation runs at most once a second.
     **Switch** — when a Power Switch you pick **opens**, **closes**, or either (by hand, a lever or
     other redstone, the Devices app, a command); **Breaker** — when a Circuit Breaker **trips**
     (overload or by hand), **resets** (by hand, a command or automatically), or either. Only real
     changes count: a switch set to the state it already has, a breaker that stays tripped, or a
     chunk loading never fires. A switch changed by an automation's own action (Switch, or Redstone
     applying its signal) starts no automation. Example: Breaker trips → Message "Overload in the
     workshop"; Switch opens → Gen disable.
     **Breaker** (the seventh action) **resets** or **trips** one of your circuit breakers. With the
     Breaker trigger it makes an auto-recloser: Breaker trips → Breaker reset (it trips again after
     20 ticks if the overload lasts, and resets at most once a second); a reset or trip made by the
     action itself starts no automation.
     **Actions**: besides a redstone pulse, an automation can turn a **Power Switch** on or off, or
     **enable or disable a Generator** (the action button on the "To" line cycles Pulse / Switch /
     Gen; On/Off picks the state). For example: battery falls to 25 % → enable the backup generator;
     battery rises to 80 % → disable it. A disabled generator produces nothing and burns no fuel,
     keeps its fuel and still takes more; the Devices app shows it and can enable it again.
     **Battery** (the fourth action) sets one of your batteries to **Normal**, **Charge** only,
     **Discharge** only or **Off** (pick the mode on the "Set to" line; the picker and the line show
     the battery's mode now). It always sets that mode, never cycles: running it again changes
     nothing. For example: battery falls to 25 % → set it to charge only (a reserve nothing drains);
     rises to 80 % → back to normal. **Bank** does the same for every battery of a bank. A battery
     trigger or condition on a battery in a bank reads the whole bank.
     **Redstone** (the fifth action) sets how one of your **Power Switches** or **Generators**
     follows redstone: **Ignore**, **On** while powered or **Off** while powered (the same setting
     as sneak-use and the Devices app; the picker lists only switches and generators, with their
     mode now). The signal it receives at that moment applies at once, and later signals act as
     usual; *Ignore* stops redstone from acting. It always sets that mode, never cycles. For example:
     battery falls to 25 % → set the backup generator to *On* while powered, so a lever decides;
     rises to 80 % → *Ignore* again.
     **Message** (the sixth action) sends an **alert** to one of your laptops: a short text (up to
     48 characters) arrives in its **Messages** inbox from "automation", with a chime, and in your
     chat if you are online, wherever you are. The laptop must be on. A repeated alert replaces its
     earlier copy instead of filling the inbox, so other messages are never pushed out. Examples: a
     pressure plate at your door feeds a terminal → *Signal* trigger → "Someone is at the door";
     battery falls to 20 % → "Battery low"; *Once* in 6,000 ticks → "Furnace is done".
   - **Energy**: your grid around the laptop (devices you placed within 96 blocks), from the
     simulation's own last tick. **Summary**: production and use (FE/t), net, stored energy (FE) and
     capacity, devices online and unloaded, whether everything gets what it needs, and each grid
     network. **List**: every device and what it does now (generator output, fuel and enabled state,
     solar output and daylight, battery charge and flow, switch on/off, breaker, what consumers get).
     **Problems**: only what the simulation shows (a grid short of supply, a consumer not getting
     its share, a disabled or empty generator, a network device without power, a tripped breaker,
     an open switch). **Info** on a device: where it is (position, dimension, distance and
     direction from the laptop). Unloaded devices are listed as unloaded and counted nowhere.
     **Connections**: a device's page says how it is connected, from the grid's own cable links:
     its power source and how many cables away, or why it has none: *cut off* by an open switch or
     a tripped breaker (named, with the source beyond it), *no power source* in its grid, *nothing
     connected* to it, a source that *gives nothing now* (no fuel, disabled, night), or a grid whose
     supply is *all used* (not enough generation). A switch's or breaker's page shows the grids it
     separates and which side is cut off. **Grid** opens the device's grid: what it makes and uses,
     storage, devices and cables on it, the open switches and tripped breakers on its border (and
     whether a source lies beyond each), what is short, and your devices on it. Problems give the
     same causes, and the List shows cable runs that connect no device. Where a grid touches an
     unloaded chunk, it says what lies beyond is not known; an unloaded device is never called
     disconnected. Other players' devices are only described ("another player's generator").
     The **Network Analyzer** adds one "energy" line for energy blocks: grid, devices and cables,
     its source or why it has none.
4. The laptop joins the network like a terminal: a network cable on any side, or with no cable
   the nearest access point in range. A renamed Paper used on it sets its key for secured
   networks. Terminals' pings reach laptops too.

Example: terminal — cable — router — cable — switch — cables — two terminals, plus an access point
cabled to the router for a terminal across the room.

## Known limitations (0.1.0-beta)

- Only the laptop has a screen to use; a terminal shows its last lines on its screen and reports in full through chat.
- Laptop notifications are not saved and only messages and automation alerts notify; Settings
  has no options beyond notifications yet.
- One laptop window per application. Drag its title to move it, an edge or the lower corners to resize it; □ or a
  double-click on the title maximizes it. A small window cuts off what does not fit. They stay open until the laptop is shut down; its lid shows them as they were left, not live.
- Power sources: the fuel generator and the solar panel. Solar has no night storage of its own (use batteries).
- Worlds from 0.1.0-alpha.1: generators start without fuel, and routers, switches, access points
  and terminals stay offline until they are powered. Energy cable blocks become hidden cables for good.
- Batteries placed before battery banks without a known owner (by commands) stay single until an operator
  assigns an owner (`/nextech device ownership`).
- A crash between breaking and placing a charged battery can leave its charge only in the server's data; an
  operator can give it back (`/nextech energy claims`, `strand`). It is never doubled.
- A laptop's or generator's charge/fuel may lose up to one second of change on a crash.
- Files are text and laptop reports only (no folders, no binary files), 16 KB per laptop; up to 8
  files wait for contacts that are away, on the sending laptop, which must be on to send them;
- Groups hold at most 8 laptops (3 groups per laptop), with no invitations or ownership transfer; queued messages wait at most one hour of server time; a laptop shows the last 12 events of its activity log, and only
  while it is loaded (the log is not saved).
- Terminals get addresses only from a router; a network without one has no addresses.
- Wireless reaches terminals and laptops, in the same dimension, within the access point's range
  (64 blocks; 8–256 with `/nextech net wifi <pos> range`).
- A terminal's ping or redstone signal reaches the nearest 64 online terminals (signals: only those
  on its channel).
- NexTech never keeps chunks loaded. Network blocks in unloaded chunks are offline until a player
  (or a vanilla force-load) loads them again; addresses survive unloads and restarts.
- The cable chunk index (`data/nextech_cable_chunks.idx` in each dimension) has a single copy. If it
  is damaged, new cables cannot be added there until an operator runs
  `/nextech cable reset-index confirm` (run it without `confirm` first: it explains the risk; the
  old file is kept as a `.bak-<time>` copy). Back up the world before a reset.
- Tested multiplayer: one dedicated server with two clients on the same machine. Survival-mode
  crafting is covered by recipes and GameTests, not by the two-client run.
- Only tested on Minecraft 1.21.9; other versions are not supported.

## Requirements

| | Version |
|---|---|
| Minecraft | 1.21.9 |
| Fabric Loader | ≥ 0.20.1 |
| Fabric API | ≥ 0.134.1+1.21.9 |
| Java | 21 |

## Building

```bash
./gradlew build                         # compile all modules, run unit tests, build jars
./gradlew :nextech-mod:runGameTest      # in-world integration tests on a headless server
./gradlew :nextech-core:networkBenchmark   # network engine benchmark (also energyBenchmark)
scripts/server-integration-test.sh      # dedicated-server restart/unload/corruption test
./gradlew :nextech-mod:runClient        # development client
./gradlew :nextech-mod:runServer        # development dedicated server (type commands into the console)
./gradlew :nextech-core:energyBenchmark # energy engine benchmark (100 / 1,000 / 10,000 nodes)
```
The release jar is `nextech-mod/build/libs/nextech-<version>.jar`. It bundles the API and core
libraries. See [docs/TESTING.md](docs/TESTING.md) for what each test covers.

The first build downloads Minecraft through Loom. That needs access to Mojang's servers
(`*.mojang.com`, `*.minecraft.net`) as well as `maven.fabricmc.net`.

## Repository layout

```
nextech-api/    public, loader-independent contracts (pure Java)
nextech-core/   domain logic: device registry, events, migrations, config (pure Java)
nextech-mod/    the Fabric mod: integration, persistence, content, client
design/         asset generators and Blockbench sources (docs/ASSET_PIPELINE.md)
docs/           system documentation
scripts/        test automation
```
Dependency direction: `nextech-mod → nextech-core → nextech-api`.

## Documentation

- [ARCHITECTURE.md](ARCHITECTURE.md): overall design, modules, tick pipeline, risks
- [ROADMAP.md](ROADMAP.md): milestones and status
- [docs/ADDON_GUIDE.md](docs/ADDON_GUIDE.md): make your own addon, with the example in [examples/moodlamp](examples/moodlamp)
- [docs/DEVICE_API.md](docs/DEVICE_API.md): device and capability API, identity rules, compatibility policy
- [docs/DATA_SYSTEM.md](docs/DATA_SYSTEM.md): persistence, versioning, migration, recovery
- [docs/POWER_SYSTEM.md](docs/POWER_SYSTEM.md): FE energy system (model, allocation policy, performance)
- [docs/BATTERY_BANKS.md](docs/BATTERY_BANKS.md): battery banks, charged items, ownership and recovery
- [docs/NETWORK_SYSTEM.md](docs/NETWORK_SYSTEM.md): simulated network design
- [docs/COMPUTER_SYSTEM.md](docs/COMPUTER_SYSTEM.md): computer and desktop architecture
- [docs/ASSET_PIPELINE.md](docs/ASSET_PIPELINE.md): asset generators, validation and conventions
- [docs/VISUAL_STYLE.md](docs/VISUAL_STYLE.md): hardware visual language (palette, materials, lights)
- [docs/TESTING.md](docs/TESTING.md): test strategy, procedures and latest results

## Admin commands (permission level 2)

```
/nextech version | device stats | device list [page] | device info <uuid>
/nextech device at <pos> | device orphans | device purge-orphans | data quarantine
/nextech device ownership list [unknown|conflicts|quarantined] [page] | show <device>
/nextech device ownership resolve <device> owner <player>|unowned [confirm]
/nextech device ownership resolve-area <from> <to> owner <player>|unowned [confirm]
/nextech energy node <pos>     (a battery also shows its bank)
/nextech energy claims list [issued|redeemed|quarantined] | show <claim> | give <claim> <player>
/nextech energy strand list [orphaned|dormant] [page] | reclaim <device> [--uncertain] [--confirm]
/nextech chunk <pos>     (read-only: is the chunk loaded, its ticket level, which tickets and players keep it)
/nextech cable info|place|remove <pos> | cable stats | cable reset-index [confirm]
/nextech net status <pos>
/nextech net wifi <pos> open <name> | secured <name> <key> | range <8-256>
/nextech net terminal <pos> key <key>|clear
/nextech net router <pos> <face> auto|transit
```

## Configuration

`config/nextech.json` is created on first start. Every key is documented inside the file.
Invalid values fall back to defaults with a warning, unknown keys are kept, and a file that
can't be parsed is renamed rather than overwritten.

## Reporting bugs and contributing

Report bugs and suggestions as issues on
[github.com/fennexec/Goobers-united](https://github.com/fennexec/Goobers-united/issues). Please
include the NexTech, Minecraft, Fabric Loader and Fabric API versions, the steps to reproduce, and
`logs/latest.log`. Pull requests are welcome. Run `./gradlew build` (unit tests and GameTests)
before you open one, and see [ARCHITECTURE.md](ARCHITECTURE.md) and [docs/](docs/) for the design.
Contributions are accepted under the MIT license.

## License

NexTech's code, models and textures are released under the [MIT License](LICENSE),
Copyright (c) 2026 fennexec.

The MIT license covers only NexTech itself. Minecraft is Mojang's proprietary software, and
NexTech is not affiliated with or endorsed by Mojang or Microsoft. Fabric Loader and Fabric API
are separate projects under their own licenses (Apache-2.0); they are not bundled in the release
jar. The screenshots in `docs/screenshots/` show Minecraft's own textures and interface,
which belong to Mojang and are not covered by the MIT license.

NexTech takes gameplay inspiration from MrCrayfish's Device Mod, but it contains no code or
assets from it. All code, models and textures are original.
