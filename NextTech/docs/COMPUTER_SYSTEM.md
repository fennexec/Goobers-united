# NexTech — Computer System Architecture

Status: **Partly built.** The laptop application framework (§2), the desktop with its window
manager (§2.2, M8.1), notifications (§2.3, M8.2), Settings with per-player preferences (§2.4,
M8.3), conversations (§2.5, M9.1), contacts (§2.6, M9.2), offline delivery (§2.7, M9.3), group conversations (§2.8, M9.4) and files with transfers (§2.9, M10) exist; folders, users, the terminal and the planned public API (§2.1) do not.

The goal is a full in-game desktop environment (desktop, windows, applications, files, user
profiles, settings, network administration, terminal, peripherals) that addons can extend
through an application API.

## 1. Layers and boundaries

```
┌──────────────────────── CLIENT (presentation only) ────────────────────────┐
│  Window manager  ·  App views (renderers)  ·  Input capture  ·  Theme      │
└───────────────▲──────────────────────────────────────────────┬─────────────┘
                │ view-model diffs (S2C payloads)               │ UiActions (C2S payloads)
┌───────────────┴──────────────────── SERVER (authoritative) ─▼─────────────┐
│  ComputerSession (OS state) ── AppRuntime ── App instances                  │
│        │                          │                                         │
│  UserProfiles             Virtual filesystem (VFS) ── DataVolumes           │
│        │                          │                                         │
│  Hardware capabilities (CPU, RAM, storage, NIC, display, peripherals)       │
│        │                                                                    │
│  Physical computer device (DeviceId, block entity host)                     │
└─────────────────────────────────────────────────────────────────────────────┘
```

| Layer | Responsibility | Lives in | Persisted where |
|---|---|---|---|
| **Physical device** | The block or item in the world. Holds only its `DeviceId` | mod (host) | block entity: id only |
| **Hardware capabilities** | CPU tier (app tick budget), RAM (concurrent apps), storage bays, NIC, display, peripheral ports. Exposed as capabilities | api (interfaces) + mod (impls) | device state store |
| **OS state** (`ComputerSession`) | Power and boot state, logged-in user, running apps, system settings | core (logic) + mod (wiring) | `ComputerState` SavedData keyed by DeviceId |
| **User profiles** | Accounts per computer: name, salted PBKDF2 hash, optional link to a player UUID, home directory, preferences | core | inside `ComputerState` |
| **Application runtime** | Starts, ticks and stops app instances. Enforces CPU and RAM budgets. Routes UiActions to apps | core + mod | app state through the VFS |
| **Virtual filesystem** | POSIX-like path tree, files and directories, permissions (owner/group/other), mounts | core | one `DataVolume` file per drive (docs/DATA_SYSTEM.md) |
| **Window manager** | Window positions, z-order, focus, minimise/maximise | **client only** | optional per-profile layout in user preferences |
| **Input system** | Keyboard and mouse capture in the computer screen, mapped to typed UiActions | client capture, server validation | — |
| **Network applications** | The message API (`NetworkService.send` / `listen`, docs/NETWORK_SYSTEM.md §7) over the computer's `nextech:network_device` capability | core network + app | — |

**Rules**
1. The client never decides anything. It renders view models and sends intentions. Every
   UiAction is validated server-side (menu open, distance, permission, rate limit, payload size).
2. Computer storage is **never** kept in block-entity NBT. Drives are `DataVolume`s with their own
   files, loaded lazily and subject to quotas. That keeps chunk saves small and lets a drive
   move between computers.
3. Hardware is reached through **capabilities**, so peripherals from other mods (printers,
   cameras, robot arms) plug in without changes to the OS.

## 2. Laptop application framework (built 2026-12-10)

The laptop's first framework is deliberately small and lives in `nextech-mod`
(`dev.nextech.mod.laptop`), not in the public API: it may still change, and the public API stays
as it is. It is the start of the planned framework below, without files, users or windows.

- **`LaptopApp`** (server): `id()`, `title()` (the tab label), `view(AppSession)` → `AppView`,
  `act(AppSession, action, fields)`. Both run on the server thread for a laptop that is on and a
  player at it; the app checks everything else (that a device it is asked about is one it listed,
  that the player may change it) and keeps its work bounded (about one view a second while open).
- **`AppView`**: a declarative screen: title, lines of coloured spans (`Tone`: text, dim,
  heading, good, warn, bad, accent) with up to four buttons each, up to four text fields with
  form buttons, and a feedback line. Every list and string is bounded on the wire.
- **`AppSession`**: one player's running app window on one laptop: the app's selection and the
  last feedback. In memory only. Since M8.1 a player has one session per running app window
  (`AppSessions`, §2.2); a session ends when its window closes, the player
  disconnects or walks away, or the laptop goes off, is removed or unloads.
- **`LaptopApps`**: the registry, in desktop order. NexTech registers Power Monitor (`power`),
  Network Config (`netconfig`) and Device Manager (`devices`); another mod can `LaptopApps.register(app)` during its
  initialisation, and the app appears on the desktop, in the launcher and on the taskbar **with
  no client code** (its icon is the item named by the optional `LaptopApp.icon()`, else a lettered
  tile): the client's `AppPanel`
  draws any `AppView` and sends back only the pressed button's action and the field texts.
- **Wire**: `LaptopAppActionPayload` (C→S: the window lifecycle `open`, `focus`, `blur`, `close`,
  `close_all`, or a button action plus fields) and
  `LaptopAppPayload` (S→C: the view). App requests pass the same checks as every laptop action in
  `LaptopActions` (alive, same dimension, within 8 blocks, chunk loaded, rate limit, laptop on),
  and the view of the player's focused app window is resent with each periodic refresh.
- **`Site`**: what an app may look at: device records in the laptop's dimension within 96 blocks
  (records only, so nothing is loaded), filtered by the laptop's owner where an app needs "yours".

The four original views (Status, Network, Messages, Redstone) are built-in applications drawn from
their own payload (`LaptopScreenPayload`); since M8.1 they run in desktop windows like the server
apps (§2.2).

**Device Manager** has no generic property editor: each setting is an explicit operation of one
device class (`term:channel`, `term:key`, `term:clearkey` on a `TerminalBlockEntity`; `lap:rename`
on a `LaptopBlockEntity`), and every other combination is refused. The settings go through the
same methods as the item and command paths (`TerminalBlockEntity.setChannel/validKey/setKey`,
`LaptopBlockEntity.rename`), so there is one rule for each. The device is looked up again in the
laptop's scope on every action; a selection that no longer resolves is dropped. A circuit breaker's page
(`brk:reset`, `brk:trip`, owner or operator) calls `EnergyWorld.resetBreaker` / `tripBreaker`, the path of a
hand on the block and of `/nextech energy breaker`: persisted at once, the grid follows in the next TOPOLOGY
phase, and the transition is a manual one (breaker triggers fire). It shows the persisted trip state (reason,
load at the trip, time since), the trip rating, and the load the grid measured last tick (none is shown when
the grid's fast path did not measure it, because it was certainly below every limit). Its **Settings** view
(selection `<id>|settings`, owner or operator) sets the protection (`brk:set` with `threshold`, `delay`,
`retries`, each parsed and bounds-checked here: 16 to the capacity, 20–72,000, 1–10; `brk:policy:MANUAL|AUTO`)
through `EnergyWorld.configureBreaker`, the one setter; the page shows the policy, the countdown to the next
automatic attempt (attempts used) or the lockout. A presence sensor's page shows power, presence and the
number of players it sees (a count, never names), and sets its radius (`ps:radius`, owner or operator,
1–32 checked here; a change starts a fresh baseline). The settings view holds only the policy line besides the
form, so it fits the screen at the normal GUI scale.

A battery's page shows this cell and, in a bank, the bank's totals and members. "Set this cell" changes one battery;
"Set whole bank" appears only for a COMPLETE bank whose cells the player may all configure. The request names the
bank the page showed by a fingerprint, which the server uses only to refuse when the bank has changed since.

**Redstone Automation** (`automation`) is the first app whose work outlives the screen: the app only
edits `Automation` records; `dev.nextech.mod.automation.Automations` runs them on the server in the
NETWORK tick phase from an index ordered by next run (at most 32 per tick), sending through
`TerminalBlockEntity.sendSignal(channel, ticks, …)`, the path a redstone pulse into the terminal uses.
Records are world data (`data/nextech_automations.dat`, schema 1; unreadable entries are kept aside,
not run). Rules at run time: the sender is looked up by device id and must be a loaded terminal its
automation's owner may still configure (owner of the device, or operator now); otherwise the run is
skipped with a reason. Game time is the clock, so a restart neither skips nor repeats runs; after a
crash, a run since the last autosave may happen again. The receivers' pulse end is a vanilla
scheduled block tick, saved with the chunk; a terminal found lit without one gets one when it binds.

**Event triggers** (schema 2: an optional `trigger` with source device id, channel, threshold, direction):
- *Signal received* (`ON_SIGNAL`): `TerminalBlockEntity#onSignal` reports a delivered SIGNAL message that
  the terminal acts on (its own channel, so it pulses) to `Automations#signalReceived`, with the message id.
  Pings, sending, and output changes are not receptions. One message id is one event (a repeated report
  within the tick is ignored). Signals sent by automations carry a marker (`<ch>:<ticks>:a`): they pulse
  the receivers but are never reported, so no automation can start another (no chains, no loops), and
  schedules cannot start event automations either.
- *Battery threshold* (`ON_BATTERY`): `EnergyWorld` reports stored and capacity of each watched battery to
  `Automations#batteryObserved` in the energy SYNC phase: its bank's totals when it is in a COMPLETE bank, nothing in
  a partly loaded one, otherwise its own. A bank that merges, splits or changes status starts a new baseline. Falling fires when `stored × 100 ≤ threshold × capacity` after being armed, and
  re-arms above threshold + 2 points; rising is the mirror image. The edge state is memory only: the first
  reading after a server start, a save of the automation, switching it on, or a gap of more than a tick
  (unloaded, out of the grid) is a baseline: past the threshold, it waits to re-arm; it never fires.
- Fired triggers go into a queue (at most 256; more are dropped and counted), handled first each tick
  (at most 64 events), sharing the 32 runs per tick with schedules; an event automation runs at most once
  per 20 ticks (`lastRun` is saved, so this holds across restarts); automations of one event run in id
  order. At run time the source must still be that device, of its kind, loaded, and the owner's to
  configure; otherwise the run is skipped with a reason. Queued events are not saved: at most one tick of
  events is lost at a stop, and nothing is replayed on load.
- *Switch changed* (`ON_SWITCH`) and *breaker changed* (`ON_BREAKER`), schema 7: the trigger's `change`
  (ANY, OPEN, CLOSE: a switch opens/closes, a breaker trips/resets) is required for these modes; a missing or
  unknown filter or mode fails to decode, so the entry is quarantined. Detection uses the grid's own state,
  never polling: a switch's transition is reported by `EnergyWorld.refresh` (TOPOLOGY phase) when the closed
  state it applies differs from the one it last applied to that node, whatever changed the block (hand,
  redstone, Device Manager, command, `/setblock`, an automation); a node that is new (placed, loaded,
  rebuilt after an unload) has no previous state, so loading is never a transition. A breaker's is reported
  by `EnergyWorld.putBreakerState`, through which every trip (overload in the POWER phase, by hand,
  command) and reset (by hand, command, automatic reset) passes, when the tripped flag changes; staying
  tripped reports nothing, and an unchanged request returns UNCHANGED before it. Matching automations are
  queued in id order into the same queue, with the same limits, gap and run-time source checks as the
  other events.
- *Presence* (`ON_PRESENCE`), schema 9: the source is a presence sensor; the same required `change`
  filter, where CLOSE = someone arrives (nobody → someone) and OPEN = everyone has left (someone → nobody),
  shown as Enters / Leaves. `PresenceSensorBlockEntity` reports a change of its reading to
  `Automations.presenceChanged` only between two powered readings of the same baseline: placement,
  chunk or world load, power restored and a radius change start a fresh baseline and report nothing,
  and losing power clears the output without a "leave". The sensor reads the level's player list, so a
  partly unloaded area only means nobody can be in the unloaded part; an unloaded sensor does not tick
  at all. No action moves players, so actions cannot make presence events; an action that cuts the
  sensor's power ends in a silent baseline (tested), and the usual gap, queue and per-tick limits apply.
- Loop policy: a switch state set by an automation's own action (SWITCH, or REDSTONE applying the current
  input at once) is marked (`Automations.ownChange`, memory only, for 3 ticks); the transition the grid
  reports for it next is counted (`ownTransitions`) and starts no automation, as automation-sent signals
  start none. Everything else is a real event, including redstone that an automation caused indirectly
  (a terminal's pulse wired to a switch): such a physical loop is the player's build, like a redstone
  clock, and is held by the existing limits: each automation runs at most once per 20 ticks (transitions
  inside the gap are dropped and counted, not queued), the queue holds at most 256 events, 64 are handled
  and 32 run per tick; switching the automation off ends it.
- *Breaker* action (schema 8: kind BREAKER, `on` = reset, otherwise trip): the target is a circuit breaker,
  checked like every target; `EnergyWorld.resetBreaker` / `tripBreaker` ("breaker reset", "breaker tripped",
  "breaker already closed/tripped", "skipped: target not in the grid"). The breaker transition is reported
  at once (inside `putBreakerState`), so the action marks it as its own change before calling and removes
  the mark when nothing changed: its own trips and resets start no automation. A real overload trip is an
  event, so an ON_BREAKER/OPEN automation with a reset action is an auto-recloser, held to one run per
  second by the event gap.

**Delays** (schema 10: an optional `delay` in ticks, 0 to `Automation.MAX_DELAY` = 72,000, one hour;
absent = 0, which is exactly the behaviour before; out of range fails to decode, so the entry is
quarantined). With a delay, the trigger *fires* as before (schedule bookkeeping, the event gap from
`lastRun`, the event source checked), but instead of acting it adds a `PendingAction`: a number (`seq`,
never reused), the automation, its owner, the fire and due game ticks, and the target, action, channel
and pulse at that moment. Its result reads "action waits until tick T"; a one-shot is then DONE.
- **Running:** each NETWORK tick, due pending actions run first, in (due, seq) order, within the shared
  `MAX_PER_TICK` (32) runs, before events and schedules; the rest wait for the next tick. A due action runs
  only if its automation still exists, is enabled and still has the same target, action, channel and pulse
  (`PendingAction.matches`); then the target is checked and the action done by the same code as an
  immediate run (target by id, type, ACTIVE and live, owner or operator; never loaded): its result
  "… (delayed, at tick N)" replaces `last` (`runs` and `lastRun` stay the trigger's); a one-shot whose
  delayed action is skipped becomes MISSED.
- **Cancelled:** editing an automation (any `put` over an existing one: the editor's Save, switching it on
  or off) or deleting it removes all its pending actions (`cancelledPending` counts them), so an old
  action can never run against a new target or with new settings.
- **Limits:** 64 waiting per owner, 1,024 in the world (`Automations.limitProblem`, the owner's first):
  a fire beyond them is "skipped: …" (a one-shot is missed). The event gap applies when the event arrives,
  so one event automation adds at most one pending action per second; a repeating one at most one per
  interval.
- **Restart:** pending actions are saved in `nextech_automations.dat` (`pending`, `next_seq`) with absolute
  due ticks (game time is saved with the world): a restart neither resets nor repeats a wait, and a done
  action is removed before the next save, so it is not replayed (after a crash, one done since the last
  autosave may run again, as for immediate runs). Pending entries that do not decode, have a due tick
  before their fire tick or more than an hour after it, repeat a number, or belong to no automation are
  quarantined and never run.
- **Loops:** a delayed action runs through the same code, so its own switch or breaker change is marked
  when it runs and its pulse is an automation signal: they start nothing, as immediate ones.

**Conditions** (up to two, both must hold; schema 11: an optional `condition` {`kind`, `source` device id, `threshold`}; absent = none,
exactly as before): kinds SWITCH_OPEN / SWITCH_CLOSED (a power switch), BATTERY_AT_LEAST / BATTERY_BELOW (a
battery, or its whole bank; threshold 1–100 %, exact: `stored × 100 ≥ threshold × capacity`), PRESENCE_SOMEONE / PRESENCE_NOBODY (a
presence sensor); other kinds take threshold 0. An unknown kind, a bad threshold or a malformed condition fails
the automation's decoding, so it is quarantined and never runs without its condition. The automation and the
delayed-action codecs are unchanged otherwise (the condition sits with `delay` in the second map codec).
- **When:** in `Automations.targetRun`, the shared path of immediate and delayed actions, after the target
  checks and immediately before the action; a delayed action reads it when its delay ends, never a value
  from when it fired. Triggers, the event gap, queue order and limits, delays, cancellation and loop marks
  are untouched (an edit that changes the condition cancels what waits, as any edit).
- **Source:** resolved by id at that moment: of the kind's type, ACTIVE and live (never loaded for it), and
  the automation owner's to configure (or an operator). A removed or replaced source (new id) is
  "skipped: condition unavailable (source missing)", a dormant one "(source unloaded)", another player's
  "(source not its owner's)", a battery without its storage "(battery not ready)", one in a partly loaded bank
  "(bank partly unloaded)", a presence sensor
  without power or before its first reading "(sensor off or not reading yet)": unavailable is never true.
  A false condition is "skipped: condition not met (switch open | battery 19% | nobody there …)". Either way
  the run counts as skipped: a one-shot becomes MISSED.
- **Read only:** it reads `switchClosed()`, the storage's stored/capacity and `PresenceSensorBlockEntity.reading()`;
  nothing is written, no event is sent (a watcher of the source sees nothing).
- **Added in schema 12:** BREAKER_TRIPPED / BREAKER_CLOSED (a circuit breaker's saved trip state,
  `EnergyWorld.breakerState`, the one trips and resets write), FUEL_AT_LEAST / FUEL_BELOW (a generator's stored
  fuel, `GeneratorBlockEntity.fuel()`, against its fixed store `MAX_FUEL`, exact, 1–100 %; an empty generator
  is 0 %, a disabled one still has its fuel; a generator whose fuel is not loaded yet (`!ready()`) is
  "unavailable (generator not ready)"), and DAY / NIGHT, which have no `source` (a time condition with one, or a
  device condition without one, fails to decode). Day/night is read in the level of the automation's target
  (the host just checked), so nothing dimension-specific is stored: `Condition.isDay(fixedTime, dayTime)` takes
  the dimension's fixed time if it has one (the Nether 18,000: night; the End 6,000: day), otherwise the level's
  day time, modulo 24,000; day is 0–11,999 (sunrise to sunset), night 12,000–23,999. No target level: "unavailable
  (no world for the time of day)". Results: "condition not met (breaker closed | fuel 24% | night …)".
- **Added in schema 13: a second condition.** An optional `and_condition`, the same record and codec as
  `condition` (absent = none, so every older automation reads unchanged and a one-condition automation behaves
  exactly as before). `Automation.conditions()` lists the configured ones ("if", then "and if"); either slot may be
  empty. The combination is always AND: `Automations.conditionsProblem` reads every configured condition with the
  unchanged `conditionProblem` (all read only) and the action runs only if all are available and hold. If any is
  unavailable the result is that one ("condition unavailable": never true, and never hidden behind another that
  is merely false), otherwise the first "condition not met". With one condition the result is exactly the old
  text; with two it names the slot: "skipped: condition not met (and if: switch open)", "skipped: condition
  unavailable (if: source not its owner's)". A malformed `and_condition` (unknown kind, bad percentage, missing
  source, a time condition with a device, not a record) fails decoding like a bad `condition`: the automation is
  quarantined, never run without it, never dropped. No OR, no nesting, no third slot.
- **Apps of other mods** (M14; docs/DEVICE_API.md §8.4): `AddonApp` runs them behind the same `LaptopApp` as NexTech's own, after them
  in every list, at most 20. The launcher's columns get narrower with many apps; running apps may take the hostname's room on the taskbar.
- **Devices of other mods** (M14, schema 16; docs/DEVICE_API.md §8.3): with such a device type registered, *Device* appears as a
  trigger, condition and action. It works on the features the type declares; watched ones are read once a tick, a level
  re-arms like a battery. Data holds only the feature's id and value; one the type no longer declares is skipped, and shown so.
- **Editor:** the edit page's "If" line (and, with two, an "and if" line) opens a condition view: one line
  "Editing If | And if (both must hold)" with [If] [And if] [Done] (one line, so the page still fits beside the
  percentage field); for the slot being edited: None /
  Switch / Battery / Presence and a second row Breaker / Generator / Time; Time has no device picker; Generator
  shares the percentage field; a source picker listing only devices the player may configure, the required
  state, a percentage field for batteries and fuel. Both slots are checked again on Save (device by id, of its
  type, one the player may configure: a source removed or replaced after it was picked is refused, naming the
  slot). The list shows "if <device> is closed / at least 20% / sees someone" and, for a second, "and if …".

**Actions** (schema 3: an optional `action` {kind PULSE | SWITCH | GENERATOR, on}; absent = PULSE, as every
older record): the automation's `target` is the device acted on, and its type must match the action
(`Automations.targetTypes`): a terminal, a power switch, a generator, a battery; a power switch or a
generator for REDSTONE. At run time it is resolved by id
(of that type, loaded, the owner's to configure), or the run is skipped with the reason; nothing is
loaded and a replacement (new id) is never touched. *Switch*: `PowerSwitchBlock.setClosed`, the path of
players and `/nextech energy switch`: the block state is the switch, saved with the chunk, and the grid
rebuilds the topology in the next TOPOLOGY phase; the result is "switch turned on/off" or "switch already
on/off". *Generator*: `GeneratorBlockEntity.setEnabled`, stored at once in `GeneratorState` with the fuel
(absent in older data: enabled); a disabled generator offers 0 FE/t, so the grid takes nothing and no
fuel burns; it keeps its fuel and accepts more by hand or hopper; the next POWER phase sees the change.
Results "generator enabled/disabled" or "already …". A run counts as done (a one-shot is DONE) unless its
result starts with "skipped". Actions send no signals, so they start no automation; a battery/generator
control loop advances only with real charge crossings (hysteresis, one run per second).

*Battery* (schema 4: kind BATTERY with `battery_mode`, a `StorageMode` name; absent in older data: BOTH,
unused by other kinds; an unknown kind or mode fails to decode, so the entry is quarantined and never
runs): `BatteryBlockEntity.setMode`, the setter of sneak-use and the Device Manager, which changes the
storage's mode and stores it at once in the battery's `EnergyStorageState`; the next POWER phase's charge
and discharge limits follow it. Results "battery set to <mode>" or "battery already <mode>" (an explicit
mode, so repeating is idempotent). A mode change does not change the charge, so it is no threshold
crossing by itself. It sets one cell, also in a bank.

*Bank* (schema 14: kind BATTERY_BANK with `battery_mode`; a new kind only, older data unchanged): the target is one
battery; its bank is looked up when the action runs, never stored. `BankModes.set` sets every member, or none: the
bank must be COMPLETE (a lone battery is a bank of one) and every member the owner's to configure. Results "bank of
4 cells set to charge only", "bank already charge only", or "skipped: bank partly unloaded | battery group too large
| battery ownership unknown | bank membership is being updated | …". The Automate app offers it beside "Battery",
with one row per bank (docs/BATTERY_BANKS.md §9).

*Redstone mode* (schema 5: kind REDSTONE with `redstone_mode`, a `RedstoneControl` name: IGNORE,
ON_WHEN_POWERED, OFF_WHEN_POWERED; written only for REDSTONE and required there: a REDSTONE entry without
it, or with an unknown name, fails to decode and is quarantined, never guessed as IGNORE): the target is a
power switch or a generator, checked by id, type, load and permission at every run like the others.
`PowerSwitchBlock.setRedstone` / `GeneratorBlock.setRedstone`, the setter of sneak-use and the Device
Manager: it sets the block state's `redstone` (saved with the chunk), records the current input in
`powered` and, unless IGNORE, applies it at once (`setClosed` / `setEnabled`); later input changes act as
before. Nothing else changes (switch state only through that rule, fuel, owner, id). A generator must be
bound (`ready`). Results "redstone set to <mode> (switch on|off / generator enabled|disabled)" or "redstone
already <mode> (…)". It emits no redstone and sends no network signal, so it starts no automation.

*Message* (schema 6: kind MESSAGE with `text`, written only for MESSAGE and required there; 1 to 48
characters, no control characters or `§`, no leading or trailing spaces (`Automation.validMessage`, also in
`problem()`), otherwise the entry is quarantined): the target is a laptop, checked like every target, and it
must be on ("skipped: the laptop is off", so a one-shot is missed). `LaptopBlockEntity.alert` puts a `Mail`
(from `automation`, address `auto:<first 8 characters of the automation id>`) in the inbox in the laptop's
device state, after removing an earlier mail with the same address and text: one copy per automation and
text, so a repeating alarm keeps a single, updated entry and never pushes other messages out of the
20-message inbox. It logs "Alert: <text>" and rings a bell. Delivered by the server, not over the network
(as the other actions). If the automation's owner is online they get the text as a gold system chat line
"[<hostname>] <text>"; nobody else sees it. Results "message delivered" or "message delivered (replaced its
earlier copy)". The App takes the text from its form on Save (never from the client's draft), trimmed and
checked.

**Energy** (`energy`) reads `EnergySurvey`: the laptop owner's devices within 96 blocks (`Site`), each with
its node status from the energy world's last tick and the report of the grid network it is in. Totals are
sums of those (production: produced; use: received by non-batteries; storage: the batteries' own stored and
capacity; flow: their net storage, once per bank). A bank is one row; its page shows the cell, the bank and its
cells, and says "loaded cells" when more may be unloaded. Problems are only what these show: a network whose consumers (not
batteries, not laptops, which run on their own batteries) got less than they asked while all supply was
used; a consumer getting less than it asked; a disabled or empty generator; a network device without power;
a tripped breaker; an open switch. Unloaded devices are listed as such and counted nowhere. Read only.

**Connectivity** (`EnergyDiagnostics.trace`, on demand, nothing stored): a breadth-first walk over the
energy world's per-face node links, at most 4,096 nodes. Phase 1 covers the start's side: it does not
cross an open switch or tripped breaker (network −1) and does not continue through devices (they do not
conduct), so it is exactly the start's network; it records the nearest generator, solar panel or battery
and the path to it, the cables, and the interruptions on the border. Phase 2 (only when the side has no
source) crosses the interruptions to find a source beyond and the interruption on the way. A face with no
link whose position is in an unloaded chunk, or holds a device the registry has dormant, marks an *edge*:
beyond it nothing is known, so the start is never called disconnected for it. The survey walks once per
grid network (and once per device for its own path to the source). Causes: a supplied grid whose sources
offer nothing "gives nothing now"; one with unmet demand and all its offer used is "all used (not enough
generation)"; otherwise "cut off from <source> by the open/tripped <device>", "no power source in the
loaded part … (it reaches an unloaded area)", "nothing is connected to it", or "no power source is
connected to its grid". Devices not the laptop owner's are described ("another player's generator"),
never named or placed. The Grid page caps its lists at 24 and walks the far side of at most 8 bordering
interruptions.

### 2.1 Planned API


Server side (`nextech-api`, no Minecraft types):
```java
public interface ComputerApp extends Keyed {            // registered in an AppRegistry
    AppDescriptor descriptor();                          // name, icon id, required capabilities/permissions
    AppInstance launch(AppContext context);
}
public interface AppContext {
    UserProfile user();  VirtualFileSystem files();  Optional<NetworkService> network();
    <T> Optional<T> hardware(CapabilityKey<T> key);       // e.g. a printer peripheral
    void publish(ViewModel model);                       // diffed and synced to viewers
}
public interface AppInstance {
    void onAction(AppAction action);                     // already validated and decoded
    void tick(AppTickBudget budget);                     // bounded work per tick
    void close();
}
```
Client side (`nextech-mod` client source set): `AppViewFactory` registered against the app id,
which renders the app's `ViewModel` inside a window.

Built-in apps (later milestones): Files, Terminal, Settings, Users, Network Config, Power
Monitor, Device Manager, Server Admin.

**Terminal:** a server-side shell with built-in commands (`ls`, `cd`, `cat`, `ping`, `ip`, …)
that addons can extend through a `ShellCommand` registry. **No arbitrary user code runs in the
first versions.** A sandboxed scripting language may follow, with strict instruction budgets.

### 2.2 Desktop and window manager (M8.1, built 2026-12-12)

The laptop screen is a small desktop instead of a row of tabs. Everything about windows is
client presentation; everything an application does stays on the server.

```
CLIENT  LaptopScreen (shell: desktop, taskbar, launcher, window frames, input routing)
          ├─ WindowManager      open · focus · minimize · restore · close · taskbar toggle · cycle
          └─ WindowContent      StatusWindow · NetworkWindow · MessagesWindow · RedstoneWindow
                                AppWindow (AppPanel: any server app's AppView)
             ▲ LaptopScreenPayload / LaptopAppPayload (focused app only)   │ LaptopActionPayload
             │                                                             ▼ LaptopAppActionPayload
SERVER  LaptopActions ── AppSessions (per player: one AppSession per running app window, one active)
                         └─ LaptopApp.view / act (unchanged)
```

- **`WindowManager`** (`dev.nextech.mod.laptop.desktop`, pure Java, no Minecraft types, unit
  tested): the windows bottom to top, each `NORMAL` or `MINIMIZED`, with a cascade slot (0–2) and
  its opening order (the taskbar order). One window per application; the focus is always a shown
  window or none (the desktop). `accepts(app)` is true only for the focused one. A listener hears
  `opened`, `closed` and `focused`. It sits in the common source set only so that JUnit can test
  it; only the client creates one.
- **Operations**: *open* (a new window, focused; an application already running is restored and
  focused instead), *focus* (raise; restores a minimized one), *minimize* (the topmost shown
  window gets the focus, else the desktop), *restore*, *close* (ends the session, focus as for
  minimize), *taskbar* (not running: open; running, unfocused: focus; focused: minimize),
  *cycle* (next in taskbar order, Ctrl+Tab), *show desktop* (minimize all), *close all*, *place* (move or resize: a `Place`
  made to fit the 408×198 desktop, at least 150×70; null: back to the cascade).
- **Shell** (`LaptopScreen`, client source set): 416×224 GUI pixels. The desktop (gradient,
  shortcuts in columns: icon over name) shows when no window is shown. The taskbar holds the
  **Apps** launcher button, one icon per application (focused: highlighted with a green bar;
  running: blue mark; minimized: grey mark; tooltip with the name), the hostname, the in-game
  time and the battery. The launcher lists every application (icon, name, a dot when running)
  with *Show desktop* and *Shut down*; Esc or a click outside closes it. Windows cascade (4 px
  right, 14 px down per slot) so the title bars of windows behind stay visible; the focused one
  has a green frame and title bar with minimize (`_`), maximize (`□`) and close (`×`); the others are drawn
  dimmed, with their content as last known. Clicking a window behind focuses it. Dragging a title moves
  the window, dragging the left, right or lower edge (4 px) resizes it, a double-click on the title maximizes it
  or puts it back. Content that does not fit is cut off, and what is cut off takes no clicks.
- **Input routing**: every shown window's content has its widgets in its own `Pane`, but only the focused
  one's are the screen's (rebuilt on every window change), so clicks, keys and the mouse wheel cannot reach another window; the wheel scrolls the
  focused window only when the pointer is over it. While the launcher is open, no window content
  takes input. Messages are marked read only in the focused window.
- **`WindowContent`**: `init(area)` (add widgets), `detach()`, `refresh()` (new
  snapshot), `render`, `scroll`, `dispose()` (window closed: drop transient state such as the
  Messages draft and recipient, the Network scroll position, the Redstone channel, the typed
  hostname). State survives unfocusing, minimizing and resizing. `AppWindow` serves every
  registered `LaptopApp`; a view that arrives while it is unfocused is kept for its next focus.
- **Sessions** (`AppSessions`, server): per player, one laptop, one `AppSession` per running app
  window and an *active* one. `open` starts a fresh session and makes it active, `focus` makes an
  existing one active (or a fresh one if the server has none), `blur` (a built-in window or the
  desktop got the focus) streams no app view, `close` ends one session, `close_all` (the laptop
  went off) ends all. A screen that closes only sends `blur`: its sessions wait for the player to come back. A button action goes to its own app's session. Requests touch only the
  sender's sessions; a request for another laptop drops the old laptop's sessions. Lifecycle
  requests always update the bookkeeping; the view sent in answer and button actions keep the 5
  tick rate limit (separate counters), and the next refresh sends a view skipped that way.
  **Sweep**: every 20 ticks, sessions are dropped if the player left, died, changed dimension or
  is over 10 blocks away, or the laptop is off, removed or unloaded; all are dropped when the
  server stops. A closed or vanished screen therefore never keeps a session or
  a laptop reference alive for long.
- **Left open** (built 2026-12-22): closing the screen is not shutting down. While the laptop is on it keeps the
  window layout: `WindowManager.layout()` (application ids, order, minimized, moved places; never content), sent by the client with
  the `DESK` action when it changed, checked by `LaptopBlockEntity.setDesk` (unknown apps and malformed parts
  dropped), saved in the block entity (`nextech:desk`) and sent to clients in its update tag. Going off clears it.
  Opening the laptop again: the same client shows the same screen object (typed texts, pages, scroll positions), as
  long as the laptop still has the layout it left; otherwise the windows are restored from the layout.
- **On the lid**: `LaptopRenderer` draws the desktop on the open lid, up to 32 blocks away. The player who left it
  sees a picture of their own last frame (`LaptopScreens`, 408×216, memory of this client only, at most 16) with the
  time now over it; the rest of the picture stands still until the laptop is used again. Everyone else, and that
  player after joining again, sees the windows drawn from the layout with bars in place of their content, so
  messages stay private. Past 32 blocks the block model's own desktop texture shows.
- **Terminal console**: `TerminalRenderer` shows a powered terminal's last 8 lines (pings, replies, failures, signals,
  channel changes; `TerminalBlockEntity.console()`, saved as `nextech:console`). Chat still gets the full text.
- **Not public**: `WindowManager`, `AppSessions` and the shell are internal; nothing was added to
  `nextech-api`. `LaptopApp.icon()` is a default method (existing apps need no change).

**Limitations**: one window per application; an unfocused server application's view is not refreshed; built-in applications are client-drawn views of the
laptop snapshot rather than server apps; several
players at one laptop each have their own desktop (no shared view); a launcher with more than
nine applications grows a second column, and the taskbar has room for about thirteen.

**The lid (M12.3).** Switching a laptop on by hand opens its lid first: `LaptopScreens.used` holds the screen back until
the lid is up (14 ticks), and drops it if the player opened something else meanwhile or the laptop went off again.
*Shut down* in the launcher closes the screen, so the lid is seen closing. The movement is client display only: `Swing`
in the block entity follows the block state, `Reach` draws the arm (through the mod's one mixin,
`ItemInHandRendererMixin`, client only), and `DeviceTouch` tells it that the player used the device.

### 2.3 Notifications (M8.2, built 2026-12-12)

The desktop's shared notification system: an application tells the player something without the
player opening it. Messages is its first user; the model is internal and source-attributed, so
later NexTech applications add notifications the same way.

- **Model** (`dev.nextech.mod.laptop.notify`, pure Java, unit tested): `Notification` (id, source
  application's desktop id, title ≤ 48, body ≤ 128 characters, severity `NORMAL` or `IMPORTANT`,
  game time); `NotificationLog`, one per laptop: the newest 16, ids increasing for the laptop's
  lifetime, and per player which ones they read or dismissed (16 players at most, least recently
  active dropped first; dropped state only means "unread again"). `view(player)` is newest first
  without that player's dismissed ones.
- **Owner and lifetime**: the server, in memory (`LaptopBlockEntity.notifications()`). Not saved:
  switching the laptop off empties it (ids keep increasing), unloading drops it. The **inbox stays
  the record of messages**; a notification only points at the application.
- **Sources**: `onChat` (a message delivered over the network) adds "Message from <hostname>"
  with the text; `alert` (an automation's MESSAGE action, laptop on) adds an important "Automation
  alert" (attributed to Automate since M8.3). Delivery, receipts, inbox capacity, persistence and validation are unchanged; the sender
  gets no notification. A future application calls `laptop.notifications().add(appId, …)`.
- **Wire**: `LaptopScreenPayload.notes`, built per player: their entries (id, app, title, body,
  important, age, read), at most 16, strings bounded, the severity a boolean. Requests in
  `LaptopActionPayload`: `NOTE_READ` (an id, or −1 with an app id or "" for all), `NOTE_DISMISS`
  (an id), `NOTE_CLEAR`. They change only the sender's own state, so they always apply; the
  snapshot sent back is rate limited by its own counter: the screen marks alerts of the application in front read by
  itself, and that must not use up the player's next click. An unknown id changes nothing.
- **Client** (`NotificationCenter`, delegated to by `LaptopScreen`):
  - *Toasts* (`ToastQueue`, pure Java): at most 3 shown, stacked above the taskbar's right end
    (newest nearest it), 8 more waiting (oldest dropped). 5 s, important 8 s with a red frame,
    title and "!"; a bar shows the time left. A click opens the application, × closes the toast
    (the notification stays unread). Toasts lie over the windows and take only clicks on themselves.
  - *No duplicates*: the screen's first snapshot sets the newest id it has seen; only later
    notifications with a larger id are toasted, once. Refreshes, window switches and reopening the
    laptop therefore never repeat a toast; what arrived while the screen was closed shows as unread
    in the center.
  - *Focused application*: a notification of the focused application is marked read instead of
    toasted, and focusing an application marks its notifications read.
  - *Taskbar bell* (the vanilla bell item) with a red unread count; it opens the *notification
    center*: newest first, unread rows highlighted with a blue dot, read ones dimmed, important ones
    with a red edge, age; per row × (dismiss); *Mark all read*, *Clear all*; the wheel scrolls.
    Clicking a row (or a toast) marks it read and opens its application through
    `WindowManager.open`, which focuses a running window instead of opening a second one. Like the
    launcher, the center hides the windows' widgets while open and closes on a click outside or Esc.
  - The screen closing drops its toasts; nothing else is kept on the client.

**Limitations**: notifications do not survive the laptop switching off, unloading or a restart (the
inbox does); 16 per laptop; no sound of their own (the laptop's chime and bell play in the world as
before); only Messages notifies; no per-application settings or do-not-disturb.

### 2.4 Settings and preferences (M8.3, built 2026-12-12)

**Settings** is an ordinary server `LaptopApp` (`settings`, icon: the crafter), drawn by the generic
panel like every other app. Its first line chooses one of three pages (buttons *Notify*, *General*,
*System*; the current one greyed):

- **Notify**: the player's pop-up preferences, each with *On* / *Off*: normal pop-ups, important
  pop-ups, Do not disturb, "important ones still pop up" (during Do not disturb), and one line per
  notifying application (Messages, Automate). Two lines state the precedence and that nothing is
  lost.
- **General**: this laptop's name, device id, owner (you / another player / nobody), connection,
  address, battery and power source. Renaming stays in Status and Devices.
- **System**: NexTech OS (the mod's version) and Minecraft version, installed applications,
  notifications kept on this laptop and unread for you, and whether your preferences are the
  defaults or saved.

**Preferences** (`LaptopPrefs`, pure Java): `normalToasts`, `importantToasts`, `dnd`,
`importantInDnd`, and `muted` (at most 32 application ids of at most 64 characters). Defaults:
everything pops up. They decide **only whether a notification pops up as a toast**; every
notification is still kept, listed in the notification center and unread until read, and focusing
an application still reads its notifications. Precedence, first match wins:

1. the source application is muted → no pop-up (important ones too);
2. its type is off (normal or important pop-ups) → no pop-up;
3. Do not disturb → only important ones pop up, and only if "important ones still pop up";
4. otherwise → pop-up.

The server applies them: each `LaptopScreenPayload.Note` carries `toast`, computed from the viewing
player's preferences, and the client toasts only notes with `toast` set (still only once, by the
same newest-id rule). A change applies to notifications that arrive afterwards.

**Notifying applications** (`NotificationSources`): Messages (`local:messages`, messages from other
laptops) and Automate (`automation`, automation alerts; since M8.3 alerts are attributed to
Automate, so clicking one opens Automate). An internal application that starts notifying registers
one `Source` and gets its Settings line; nothing is public API.

**Persistence** (`LaptopPrefsSavedData`, `data/nextech_laptop_prefs.dat`, overworld, schema 1): a
list of `{player, normal, important, dnd, important_in_dnd, muted}`; only players who changed
something have an entry (back to the defaults removes it); at most 4,096 entries (a new player
beyond that is refused with a message, existing ones can still change). Reading never throws: an
entry that does not decode is skipped and that player gets the defaults (logged), a missing or
wrongly typed flag reads as its default, non-string muted ids are ignored, a newer schema is read
best-effort. Preferences belong to the player on this server, not to a laptop: the same on every
laptop, unaffected by a laptop switching off or unloading, and never shared between players.
Every change is a Settings action checked on the server (`set:<normal|important|dnd|dndimportant>:<on|off>`,
`app:<registered id>:<on|off>`); anything else changes nothing and says "Unknown setting".

**Taskbar** (fix): the launcher button is a glyph (label "Apps", with a tooltip), application icons
are 18 px on a 19 px step, and the hostname takes the room between the bell and the clock, ending in
"…" when it does not fit (`LaptopScreen.taskbarLayout()`).

### 2.5 Conversations (M9.1, built 2026-12-12)

Laptop-to-laptop messages are conversations. The domain is `nextech-core`
(`dev.nextech.core.messaging`, no Minecraft types, unit tested); `nextech-mod` adds persistence,
networking and the Messages window. Nothing is public API.

- **Identity.** A conversation with another laptop is keyed by that laptop's **device UUID as the
  network engine reports it** (`Message.source()`: set by the dispatcher from the sending
  endpoint, which `checkSender` validates and which only that device's host can hold). The
  payload's hostname is display metadata: two laptops with the same name are two conversations,
  shown with a 6-character device tag. Other kinds: `AUTOMATION` (alerts, read only) and `LEGACY`
  (migrated messages, read only). A client never supplies a sender.
- **Messages** (`ChatMessage`): number, direction, text ≤ 128, time, status, failure reason, and
  for legacy and automation messages a display-only author/origin. **Status transitions** (all
  others refused, `MessageStatus.canBecome`): outgoing `SENDING → DELIVERED`, `SENDING → FAILED`
  (reason kept), `FAILED → SENDING` (retry: same message, same number); incoming `UNREAD → READ`.
  Read state is **the receiving laptop's own**: no read receipt exists, so a sent message is never
  shown as read.
- **Wire** (channels `nextech:chat` / `nextech:chat_ack`): `v2\n<number>\n<hostname>\n<text>`; the
  receipt `v2\n<number>\n<hostname>` is sent by the receiver only after it stored the message (or
  found it already stored). The pre-M9.1 formats are still read (no number: never deduplicated).
- **Delivery.** `DELIVERED` comes only from a receipt whose source device is the conversation's
  device and whose number names a message being sent. The engine's delivery callback only reports
  failures (no route, offline, no address…: the existing reason texts). A message with no receipt
  within `RECEIPT_TICKS` (200 ticks) fails as "no receipt". Only a laptop reachable now can be
  messaged or retried; nothing loads a chunk. At most 8 messages are in flight per laptop.
- **Repeats.** The receiver remembers the last 32 incoming numbers per conversation (saved): a
  repeat (a retry whose first copy arrived but whose receipt was lost) is stored once and confirmed
  again.
- **Bounds** (`ConversationStore`, applied after every change and on loading): at most 12
  conversations and 100 messages. Over the message bound the oldest message of the least recently
  active conversation goes; over the conversation bound the least recently active conversation.
  A message being sent, and its conversation, are never evicted.
- **Persistence**: laptop device state schema 2 (`conversations`, `next_message_id`). Migration
  1 → 2 puts the old inbox into one `LEGACY` "Earlier messages" conversation, every message READ
  with its original name and address kept per message as unverified history: no UUID is guessed
  and nothing is merged by name (old automation alerts included). Decoding is lenient per
  conversation and message (a malformed one is dropped; the laptop's other state is kept); a
  message still `SENDING` when the server stopped loads as `FAILED` "interrupted". In memory, a
  message still sending after a chunk reload times out from the reload.
- **Access**: whoever can use the laptop (the usual laptop checks: alive, within 8 blocks, laptop
  on, rate limit) reads its conversations, as before. Requests: `MESSAGE` (a reachable laptop's
  device id and text), `OPEN_CHAT` (show a conversation and mark it read; only this laptop's own
  conversations, or a reachable laptop's new one; anything else shows the list), `RETRY`
  (conversation key + number of this laptop's failed message), `DELETE_CHAT`. The snapshot carries
  conversation summaries (≤ 16) and only the open conversation's messages (≤ 100), chosen by the
  conversation the player's refresh names.
- **Client** (`MessagesWindow`): list (unread count, name, tag, reachable ●/○, last line), New
  (reachable laptops, **Chat**), conversation (history with *sending… / ✔ delivered / ✖ failed*,
  the failure reason, **Retry**, reply box disabled while unreachable, **Delete**). A message
  notification opens its conversation.

**Limitations** (as of M9.1; contacts and offline delivery came in §2.6 and §2.7): no groups, no read receipts, no cross-dimension messages
(the network is per dimension), laptop-level privacy.

### 2.6 Contacts (M9.2, built 2026-12-12)

- **Model** (`nextech-core`, `Contact`, `ContactBook`): a contact is another laptop's **device
  UUID** with this laptop's own label. At most **32** contacts per laptop, in the order added;
  names are cleaned (control and formatting characters removed, whitespace folded, trimmed) and
  cut to **24** characters; a name empty after cleaning is refused. Adding a device already saved
  changes nothing (its label kept); adding to a full book is refused (nothing is ever evicted);
  names may repeat (the device tag tells them apart).
- **Server rules** (`LaptopActions` → `LaptopBlockEntity`): `ADD_CONTACT` (target device) only for
  a laptop in this laptop's `peers()` now, the reachable list the server builds from the network
  engine; the first label is that laptop's hostname as the server knows it (nothing from the
  client). `RENAME_CONTACT` / `REMOVE_CONTACT` only for a contact this laptop has. All need the
  usual laptop checks (alive, within 8 blocks, laptop on, rate limit); anything else changes
  nothing and the activity log says why. Removing a contact never touches its conversation or the
  other laptop. Contacts are not authorization: saving a laptop gives no access to it, and message
  access stays at laptop level.
- **Lifecycle**: a contact is never removed because its laptop is absent. The snapshot shows each
  contact's state: *reachable* (in `peers()`, with its current hostname), *unavailable* (the device
  record exists, ACTIVE or DORMANT, but it is not reachable: off, unloaded, another network or
  dimension; no hostname shown) or *gone* (no device record, or ORPHANED). Nothing is loaded to
  find out. A replacement laptop gets a new UUID and is not the old contact.
- **Persistence**: laptop device state schema 3 adds `contacts: [{device, name}]` (2 → 3 adds none,
  conversations untouched). Decoding is per entry: a bad UUID, a missing or blank name or a
  non-compound is dropped; a repeated device keeps the first; past 32 the excess is dropped with a
  warning in the log (never silently); the laptop's other state is kept.
- **Privacy**: contacts belong to the laptop (anyone who can use it sees and edits them, as with
  its conversations); a contact carries a label, tag, state, hostname and whether a conversation
  exists, never an owner.
- **Client**: Messages **People** (Contacts: ★ label, tag, state, **Chat** (when reachable or with
  history), **Edit**; Nearby laptops: hostname, tag, address, **Chat**, **Save**) and a contact page
  (device, state, name field, **Rename**, **Remove**). Conversations show a contact's label with ★.

**Limitations**: no contact sharing or import, no blocking, no per-player contacts, contacts of a
removed laptop stay "gone" until removed by hand.

### 2.7 Offline delivery (M9.3, built 2026-12-12)

The outgoing queue is **the waiting messages in the conversations** (no second store): an outgoing
message in `SENDING` or `QUEUED` is a queue entry, with its original number, text, creation time,
state, reason and `expires` deadline.

- **Statuses and transitions** (`MessageStatus.canBecome`, everything else refused):
  `SENDING → DELIVERED | QUEUED | FAILED | EXPIRED`; `QUEUED → SENDING | FAILED | EXPIRED | DELIVERED`;
  `FAILED → SENDING | QUEUED | DELIVERED`; `EXPIRED → DELIVERED`; `DELIVERED` final;
  incoming `UNREAD → READ`. A temporary failure (refused by the network, no receipt within 200
  ticks) is `QUEUED` with its reason, never `FAILED`. A valid receipt from the intended device
  always ends in `DELIVERED` (it proves the message was stored there), whatever the sender was
  waiting for; a receipt from any other device, for another number, or malformed changes nothing.
- **Who may be queued for**: `MESSAGE` to a laptop reachable now is sent at once (as before). To a
  laptop not reachable now it is queued only if it is a saved **contact** whose device record still
  exists (ACTIVE or DORMANT); a contact that is gone, a non-contact and an unknown device are refused.
  The recipient is always the device UUID.
- **Limits** (`ConversationStore`): 16 waiting messages per laptop, 2,048 characters of waiting text
  (16 × 128), waiting messages in at most 8 conversations (so the 12-conversation bound can always
  be kept without touching them), 8 in flight; lifetime 72,000 ticks (one hour of server time,
  three Minecraft days: long enough to cover a friend logging off for the evening, short enough
  that the queue never fills with dead mail). A full queue refuses the new message with the
  reason; waiting messages are never evicted (nor their conversations).
- **Delivery cycle** (per sending laptop, every 40 ticks, only when it has waiting messages):
  waiting messages past their deadline become `EXPIRED` ("not delivered in time", kept in the
  conversation); queued messages for a device with no record (or ORPHANED) become `FAILED` ("the
  laptop no longer exists"); while the laptop is on, up to 4 due messages, oldest number first,
  whose laptop is in `peers()` are sent again (`QUEUED → SENDING`, same number). After a failed
  attempt a recipient waits 10 s, doubling to at most 2 min (in memory; reset by a receipt).
  `peers()` is computed only when something is due; nothing is loaded; an unloaded sender waits
  until it is loaded; a replacement laptop has a new UUID and is never sent another's messages.
- **Manual retry**: only a `FAILED` message that has not expired: sent at once if its laptop is
  reachable, else queued if it is a contact that still exists; same number; a second click finds
  it no longer failed. `EXPIRED` is never retried. No cancel: deleting the conversation drops its
  waiting messages.
- **Duplicates.** Every attempt carries the original number. Messages are `v3\n<number>\n<low>\n<hostname>\n<text>`,
  where `low` is the sender's lowest number in that conversation it may still send again (sending,
  queued or failed). The receiver remembers the numbers it accepted at or above `low` (the highest
  64, saved with the conversation) and drops those below; a number it remembers, or still has in
  the conversation (up to 100 messages), is a repeat: confirmed again, never stored again. A repeat
  could only slip through if more than 64 newer messages from the same sender arrived while an
  older one stayed unconfirmed, which the 16-message queue makes practically impossible; it would
  need over 48 delivered messages and a lost receipt for one still waiting. The `v2` format is
  still read.
- **Persistence and recovery**: laptop state schema 4 (messages get `expires`; 3 → 4 adds none).
  Loading turns `SENDING` into `QUEUED` ("interrupted by a restart: will try again", same number);
  waiting messages over the limits become `FAILED` ("queue limit on load"), newest first, never
  dropped; delivered messages stay delivered; expiry happens on the first cycle after loading.
  Malformed messages are dropped one by one, the laptop's other state kept.
- **Crash consistency**: every laptop's state is in one world file (the device state store), so a
  save writes the sender's and the receiver's state together. The receiver sends its receipt only
  after storing the message, and the sender records `DELIVERED` only on that receipt, so any save
  that contains `DELIVERED` also contains the stored copy. A crash loses what happened since the
  last save on both sides alike: at worst a message is sent again after the restart (recognised as
  a repeat and confirmed) or the sender forgets having written it; never a duplicate, never a
  `DELIVERED` without a stored copy.
- **UI**: *» queued* (the reason and the time left on the bottom line), *sending…*, *✔ delivered*,
  *✖ failed* (with **Retry**, reason shown), *⌛ expired* (no Retry, why shown). The reply box is
  open for a reachable laptop or an unavailable contact ("it will be queued"); People's **Chat**
  works for unavailable contacts.

**Limitations**: the sending laptop must be on and loaded to send; the queue lives on the sender
(nothing is stored in the network); no read receipts; no cross-dimension delivery; deadlines count
server time (game ticks), so a stopped server does not age messages.

### 2.8 Group conversations (M9.4, built 2026-12-12)

A group is a conversation between up to 8 laptops. It is one more conversation kind
(`grp:<uuid>`) in the same `ConversationStore`, sent over the same `nextech:chat` channel and
delivered by the same M9.3 queue: there is no second store, queue or protocol.

- **Model** (`Group` in `nextech-core`): id, name (cleaned like a contact label, at most 24
  characters), owner (a device UUID), members (device UUIDs, the owner first, no repeats, at most
  8), a revision (+1 on every change), the creating laptop's random nonce, and whether this
  laptop has left. The id is `UUID.nameUUIDFromBytes("nextech-group:" + owner + ":" + nonce)`:
  it is **bound to its owner**, so no other laptop can present itself as the owner of an existing
  group (checked on every receive and on load). A laptop keeps at most 3 groups; group
  conversations are never evicted by the conversation bound.
- **Who may do what** (checked on the server, at the owning laptop): the owner creates the group,
  renames it, adds and removes members; a member writes and leaves; the owner cannot leave (it
  stays in the group). A laptop may be added only if it is reachable now or is a saved contact
  whose device still exists and is a laptop, never itself or an arbitrary id. Actions go through
  the laptop's normal access (anyone who may use the laptop may use its groups; no owner-only or
  operator rights; no player ownership shown). Changes travel as event messages (created, members
  changed, left) carrying the group header; a receiver applies an owner's header only if its
  revision is not older than the one it knows; a member's "left" event removes only that member.
- **One message, one delivery per recipient** (`Delivery`): an outgoing group message holds a
  state per other member (`SENDING`, `QUEUED`, `DELIVERED`, `FAILED`, `EXPIRED`, with a reason),
  with the M9.3 transitions. Its overall status is a summary (sending if any is, else queued if
  any is, delivered when all are, …). Each delivery is retried, backed off, expired and failed on
  its own by the M9.3 delivery cycle; a removed laptop's delivery fails ("the laptop no longer
  exists"), a removed member's fails ("no longer in the group"), and leaving or being removed
  fails your own waiting ones. Manual **Retry** retries one failed delivery.
- **Receipts**: `g1\n<group>\n<number>\n<hostname>`, accepted only for an existing group, a
  message with that number, and a delivery to the **authenticated** sending device (the network
  engine's source); anything else (another group, another number, a non-recipient, malformed)
  changes nothing.
- **Messages** are `g1\n<group>\n<number>\n<low>\n<event>\n<revision>\n<owner>\n<nonce>\n<members>\n<name>\n<hostname>\n<text>`
  (bounded and parsed strictly). The author is the network source, never a field. A receiver
  accepts an unknown group only from its owner, with an id matching the owner and nonce, and only
  if both are members; a known group only from a current member while it is itself one. Repeats
  are recognised per author (each author's numbers, low-water marked, at most 64 kept, for at
  most 8 authors), so a message sent again is confirmed again and stored once, with one
  notification. A refused message gets no receipt.
- **Bounds**: the M9.3 limits apply to group messages (16 waiting messages, 2,048 characters,
  8 conversations with waiting messages, 8 in flight), plus at most 64 waiting deliveries. A
  group message takes one waiting message and up to 7 deliveries.
- **History**: membership changes never delete messages; a removed or departed laptop keeps the
  group's history (read-only, "you are no longer in this group") and can delete it then; an
  active group cannot be deleted.
- **Persistence**: laptop state schema 5 (4 → 5 adds no data). Groups, deliveries, events and the
  per-author seen numbers are saved. On load, a group whose id does not match its owner, a group
  conversation without its group, and a malformed delivery are dropped on their own (logged); the
  bounds are enforced; interrupted deliveries wait again ("interrupted by a restart"); delivered
  ones stay delivered, expired ones expired. The M9.3 crash argument holds per delivery.
- **UI**: the list shows a group as **◆ name (members)**, "(left)" when left; a message's status
  reads *✔ 2/3 » 1 ✖ 0*; **Info** shows each recipient's state and reason with **Retry** for a
  failed one; **People → New group** (a name, up to 7 laptops picked from contacts and reachable
  laptops, **Create** opens the group); **Group** lists the members (owner, you, reachable),
  with **Rename**, **Remove**, **Add** for the owner and **Leave** for a member. A group message
  notifies "<who> in <group>", and the notification opens the group.

**Limitations**: no invitations or acceptance (a member is added by the owner), no ownership
transfer (if the owner's laptop is removed, the members can still write, but nobody can change the group), at most 8 members and 3
groups per laptop, no read receipts, no cross-dimension delivery; a member only learns of a
change when a message reaches it.

### 2.9 Files and transfers (M10, built 2026-12-12)

A laptop has a flat, bounded collection of files (`FileStore` in `nextech-core`) and a log of its
file transfers (`TransferLog`). Both are part of the laptop's saved state; the Files application
shows them.

- **Files** (`StoredFile`): a random **id** made by the server (never the name: renaming keeps
  it; a replacement laptop has new storage), a **name**, a **format**, the content, created and
  modified times (game ticks) and a **revision** (+1 on every content change). Names are trimmed;
  they must be 1–32 characters, not start with a dot, contain none of `/ \ : * ? " < > |` and no
  control character; they are unique on the laptop ignoring case (a duplicate is refused, never
  renamed silently).
- **Formats**: `txt`, plain UTF-8 text (line breaks; tabs become spaces and other control
  characters are removed when typed; at most 64 lines), viewed and edited; `rec`, a *record*: up
  to 32 flat fields (key ≤ 24 characters, value ≤ 96, no nesting), written by the laptop
  (**Report**: hostname, device tag, address, battery, cables, day, reachable devices, contacts,
  conversations, files), view only. No binary or executable format; nothing is deserialized
  beyond these fields.
- **Limits**: 24 files, 2,048 bytes per file (UTF-8 bytes of text; key + value + 2 per field), 16 KB
  per laptop. An operation that would exceed a limit is refused with the reason; nothing is
  evicted; an edit is all or nothing (a refused edit leaves the old text).
- **Operations** (server actions, each checked against the laptop's own state, through the
  laptop's normal access: a player in reach of a laptop that is on): create, open (the content is
  sent only to that player, only for a file of that laptop), save, rename, delete, report, send,
  cancel, retry. The action text bound is 2,200 characters (a file id and a whole file); the server
  checks the byte size.
- **Transfers** (`Transfer`): id (random, made by the sending server), direction, the other
  laptop's device (the destination, or the authenticated sender), its name (display), the source
  or stored file, the source revision, the name at the destination, format, size, state, reason,
  attempts, times. States: `SENDING → COMPLETED | FAILED | CANCELLED | QUEUED`;
  `QUEUED → SENDING | COMPLETED | FAILED | CANCELLED`; `FAILED → SENDING | QUEUED` (Retry)
  `| COMPLETED` (a late, valid confirmation); `COMPLETED` and `CANCELLED` are final. An incoming
  transfer is recorded only once its file is stored (`COMPLETED`). There is no separate
  "preparing" state or progress percentage: a file goes as one message, so *sending* means "sent,
  waiting for the confirmation".
- **Protocol** (`TransferWire`, on the laptop's endpoint, channels `nextech:file` and
  `nextech:file_ack`): `f1\n<transfer>\n<format>\n<name>\n<hostname>\n<content>` (a record as
  `key TAB value` lines), at most 4,000 bytes, under the network engine's 4,096-byte message
  limit, so no chunking; answers `f1\n<transfer>\nok` or `f1\n<transfer>\nno\n<reason>`. The
  sender is never a field: the receiver uses the engine's authenticated source.
- **Sending**: to a laptop that is on and reachable now it goes at once (at most 4 in flight). To a saved
  **contact** whose laptop is away but still exists it is queued: state `QUEUED`, at most 8 waiting, never
  this laptop, a made-up id or an unknown device. Without an answer the same transfer is sent again every
  100 ticks, 3 times, then it waits ("no confirmation"; the next try after 10 s, doubling to 2 min); one whose
  destination stops being reachable waits too. While this laptop is on, it looks every 40 ticks for the
  destinations of waiting transfers and sends them with the same id. A transfer fails after 72,000 ticks
  ("not delivered in time"), when the destination no longer exists, when the source file was changed or
  deleted, or when the destination refuses it. Retry (only `FAILED`) starts a new hour. Cancel (sending or
  waiting) is final: a delayed confirmation never completes it (the other laptop may already have stored the file).
- **Receiving** (only a laptop that is on): the file is parsed and checked (format, name, content,
  size), then the storage (count, space, name). A refusal is answered with its reason and stores
  nothing. An accepted file gets a new id, is stored in the laptop's saved state together with its
  incoming record, and only then answered `ok`, with a notification ("File from …", opening the
  file) and a chime. A repeat of a transfer already stored (same authenticated sender, same id) is
  answered `ok` again without storing anything or notifying. If that record has been dropped (32
  records kept), the repeat is refused because the name is taken, so it still makes no copy.
- **Completion**: an answer changes only an outgoing transfer of this laptop whose destination is
  the answering device; forged, malformed or other devices' answers change nothing.
- **Authorization**: a remote laptop can only offer a new file; no message reads, lists, changes or
  deletes files. Local file management is the laptop's shared access (no owners, no operator
  rights). Receiving a file grants the sender nothing.
- **Lifecycle**: a sender that switches off lets its transfers wait ("this laptop was switched off"); a
  destination that is off or unloaded makes them wait ("not reachable now"), one that was removed or
  replaced (a new device id) fails them. An unloaded sender keeps its transfers and resends once
  loaded. Nothing is force-loaded; the queue is on the sending laptop, which must be on to send.
- **Persistence**: laptop state schema 6 (5 → 6 adds none). Files and records are decoded one by
  one: a malformed file (a bad name, too large, unknown format, a record with text) or record is
  dropped on its own and the laptop's other state is kept; files left out by the limits are
  logged with the count. The limits are
  enforced on load (the first files kept). A transfer that was `SENDING` loads as `QUEUED`
  ("interrupted by a restart: will try again"); completed and cancelled stay so.
- **Crash consistency**: every laptop's state is in one world file, so a save holds both laptops
  together. The receiver answers only after storing the file in its state; the sender records
  `COMPLETED` only on that answer. So a save with `COMPLETED` also holds the stored file. A crash
  earlier leaves the transfer `QUEUED` (interrupted) on the sender; sending it again is idempotent (answered
  `ok` if the file was stored, stored once otherwise).
- **UI** (Files, desktop icon: a chest, the existing item-icon fallback): the list (name, type,
  size, age; by name, size or date; storage bar and count; New, Report, Transfers), a file (text
  or the record's fields; Edit, Rename, Info, Send, Delete with a confirmation), the editor (byte
  count, Save), New, Rename, Info (properties), Send (reachable laptops, Pick, the name there) and
  Transfers (↑/↓, name, other laptop, state or reason; Cancel, Retry, Open). Notifications come
  from the "Files" source (on/off in Settings) and open the file or the transfers.

**Limitations**: no folders, no binary files, 16 KB per laptop; one file per message; a cancelled file may already be stored at the destination; the destination
names a received file as sent (a conflict is refused, not renamed); laptop reports are the only
records.

### 2.10 Servers and services (M11.1, built 2026-12-12)

M11 makes the network useful through hosted services. M11.1 adds the **Server** block, its
settings and access table, the service protocol and the **Status** service; the laptop's Services
app (M11.2) and the Control service (M11.3) come later. Decisions approved for M11: one standalone
Server block; grants bound to authenticated laptop device ids; real network messages; a server's
scope is its owner's devices within 96 blocks; configuration only locally in the Devices app; no
new public API (reconsidered in M14).

- **Hardware** (`ServerBlock`, `ServerBlockEntity`, `NetworkKind.SERVER`, device type
  `nextech:server`): a full block facing the player who placed it, with one wired interface (cable
  on any face, no wireless). It needs **12 FE/t** of grid power (network priority 10, all or
  nothing, as routers): without it the device is offline on the network and its front lights go dark
  (`powered=false`). It works without any laptop. Recipe: iron, network cable, quartz, a redstone
  block, gold. Using it shows its status in chat; `/nextech net status <pos>` prints the same,
  `/nextech net server <pos> name <name>|show|hide` sets the name and listing (operators).
- **Settings** (`ServerState`, device state, schema 1; schema 2 adds control points, §2.12): name (0–24 characters, one line, cleaned),
  `discoverable` (whether laptops may list it in M11.2; default yes), grants and waiting requests.
  It is keyed by the device id, so a copy (new id) starts with the defaults, and breaking the server
  deletes them with its record. Grants and requests decode one by one: a malformed or repeated entry
  is dropped on its own (logged), never the whole state.
- **Access** (`ServiceAccess` in `nextech-core`): deny by default. A laptop is identified only by the
  device id the network engine authenticates on its message (`Message.source()`), never by a name
  or a player id in the payload. Levels `NONE < VIEW < CONTROL`. A laptop the device registry records
  as owned by the server's owner gets **VIEW** automatically (never CONTROL). Any other laptop sends
  an access request; the owner (or an operator) allows it (VIEW) or denies it in the Devices app, and
  may revoke a grant. At most **16 grants** and **8 waiting requests** (a request waits 72,000 ticks;
  when 8 wait, new ones are refused, nothing is evicted). A replaced laptop has a new id and inherits
  nothing; a grant of a removed laptop is shown as "laptop gone". CONTROL grants and control points:
  §2.12.
- **Protocol** (`ServiceWire`, channels `nextech:service` laptop → server and
  `nextech:service_reply` server → laptop): request `s1\n<request id>\n<operation>[\n<page>]`
  (operations `status <page>` and `access`), at most 128 bytes; reply `s1\n<request id>\n<code>[\n<body>]`,
  at most 4,000 bytes, with codes `ok`, `granted`, `pending`, `full`, `denied`, `bad`, `unavailable`.
  A status page is a head line (page, pages, tick, device total, problems not listed) and lines
  `h` (summary field), `p` (problem), `d` (device), each field at most 64 bytes. Decoding checks the
  size first, then every line and field; nothing in a message is trusted.
- **Request handling**, on the server, for every request, in order: the server is loaded, powered
  and the destination (a dormant or unpowered server is offline and finds no live host); the
  sender's rate (one request per device every **10 ticks**) and the tick's budget (**8 answers per
  server per tick**), both before decoding (`RequestLimiter`; a request over a limit is dropped
  without an answer, at the cost of one map lookup; at most 80 senders are remembered); decoding (an
  unreadable request without an id is dropped, one with an id is answered `bad`); an owner (an
  unowned server, such as a copy made with `/clone`, answers `unavailable`); the sender is a laptop
  in the device registry (else `denied`); its access now (a status page needs VIEW). Nothing is
  queued: each admitted request gets exactly one reply message.
- **Status service** (`ServerStatus`): one report, taken when asked and reused for **20 ticks**
  (one pass over the device registry and one energy survey, `EnergySurvey` generalised from the
  laptop to any device host). Page 0: server name, power (adequate / underpowered), production, use
  (and demand), stored energy, devices *available* (loaded) and *offline* (network devices without
  power), *unloaded* (dormant records) and *missing* (orphaned records), presence sensors (how many see
  someone, never who), and up to 6 problems (the Energy app's diagnosis; the rest counted). Pages 1–7:
  12 devices each, nearest first, worded as in the Energy app (at most 84 listed, the rest counted).
  Only records the registry keeps are counted; an unloaded device is counted as unloaded and nothing
  else is claimed about it; nothing is loaded for a report.
- **Laptop client** (`LaptopServices`, memory only): sends requests and keeps the last outcome per
  server (at most 8 servers): one request waiting per server, at least 10 ticks between requests to a
  server, a 40-tick timeout, `UNDELIVERED` when the network reports the request did not arrive. A
  reply counts only from the server the request went to and with the request's id. Switching the
  laptop off drops everything. The Services app (§2.11) shows it.
- **Configuration UI** (Devices app, server page): name (Rename opens its own view with the name
  field, because a form leaves little room in the window), listed or hidden (Hide/Show), the waiting
  requests first (name, id prefix, age; Allow view, Allow control, Deny), then the allowed laptops
  (name, id prefix, level; Make control / Make view, Revoke), then the control points (Expose,
  Remove, §2.12), then the address and power. Changes need the server's owner or an operator, checked on the
  server for every action; ids are parsed exactly and looked up in the table again.
- **Lifecycle**: no power → offline, nothing answered, settings kept; chunk unloaded → dormant,
  nothing answered, settings kept, nothing force-loaded; loaded again → the same id and settings;
  broken by a player → record and settings deleted (a command replacing the block orphans the
  record, as for every device); restart → settings kept, request limits and the report cache
  (memory) start empty; copied (`/clone`) → a fresh id, no owner, default settings, answers
  `unavailable`.

**Limitations (M11.1)**: the status covers the
owner's devices within 96 blocks of the server, in its dimension; messaging is per dimension, so a
server serves laptops in its dimension only; any player at an allowed laptop can view through it
(laptop-level access, as for messages).

### 2.11 Services app (M11.2, built 2026-12-12)

The laptop's **Services** app (`ServicesApp`, id `services`, a server-built `LaptopApp`; icon: the
server block item, the existing item-icon fallback until M12) makes servers usable. Everything it
shows comes from the laptop's service client (`LaptopServices`) and the server's own replies over the
M11.1 protocol; the server decides every answer.

- **Protocol addition** (`ServiceWire`): operation `info` (no argument, no side effect). Reply `ok`
  with `<name>\t<services>\t<access>`, where access is `none`, `pending`, `view` or `control`: only
  the asking laptop's own access, never other laptops, grants, requests or settings. It is checked
  and limited like every request (an unowned server answers `unavailable`, a device that is no laptop
  `denied`).
- **Status additions** (`ServerStatus`): summary fields *Batteries* (loaded of all, charge, how many
  charge or discharge), *Generators* (producing, idle, out of fuel, disabled; solar panels count as
  producing or idle) and *Breakers* (all closed, or how many tripped), from the same energy survey.
  The summary holds at most 14 fields (was 10).
- **Discovery** (`LaptopServices.discover`): the servers the network tracks as online
  (`NetworkBlocks.onlineServers`), loaded in the laptop's own level, reachable by the engine's routes
  (`route(...).reachable()`), and discoverable; nearest first, at most 32. It is computed only when a
  Services view asks, and the walk (one route per online server) is reused for 20 ticks by discovery,
  Find and every lookup of a server, filtered by the engine's online state at the moment of use (M11.4:
  a server that goes offline or is removed drops out at once; a route that appears or disappears shows
  within 20 ticks). A hidden server is never listed; whoever knows its
  address finds it with **Find** (online and reachable only). Nothing is loaded: an unloaded server
  is not online. Discovery shows the server's display name and address, its services and this
  laptop's access as last learned from the server.
- **Availability** of a known server (registry and engine only): *online* (reachable now), *online,
  but not reachable from here* (no route, or another dimension), *offline (unloaded or no power)*
  (its record exists, the device is offline), *gone (removed or replaced)* (no record, an orphaned
  record or not a server).
- **Access as learned** (`LaptopServices.Known`, memory): from info replies, status replies (`ok` →
  view, `denied` → none) and access replies (`granted`, `pending`). The app shows *view (allowed)*,
  *request pending*, *no access*, *access revoked* (view before, none now), *request denied or
  expired* (pending before, none now), and the last request's trouble: *request timed out*, *server
  unavailable*, *access denied*, *refused*. Losing access drops the cached status of that server.
- **Status pages** (`LaptopServices.CachedPage`, memory, per server, at most 8 servers): a page is
  kept only from an `ok` reply that the server the request went to sent with the request's id, and
  that parses; pages past the report's current length are dropped. The Status view asks for its page
  when it has none or it is older than 100 ticks (one waiting request per server, 10 ticks apart,
  through the client), shows *Updated Ns ago*, and **STALE** when the page is older than 200 ticks,
  the server is not online, or a later request failed. A late, repeated, malformed or mismatched reply
  changes nothing.
- **Views**: Browse (listed servers with address, services, access, saved mark; saved servers with
  their availability; Find), Find (address form), a server (state, address, services, access,
  saved; Save / Forget, Status, Request access, Refresh; an info request goes out when the page
  opens and at most every 100 ticks while it stays open), Status (page *n of m*, Prev / Next,
  Report; page 1 the summary and problems, the next pages the devices), Save report (file name form).
  The selected server is kept in the session by the server: a button can only open a server that
  discovery lists or that is saved (Find opens the server it found).
- **Saved servers** (`SavedServer` in `nextech-core`, laptop state schema 7): server id, its name
  when saved, game time; at most 8, one per server. Saving needs the server to be reachable now.
  A saved entry is a bookmark, never access, and a replacement server (a new id) does not inherit it.
- **Reports** (`StatusReportFile`): Save report writes a `rec` file into this laptop's own Files
  under the typed name (default `<server> status`) through `FileStore.createRecord` with exactly that
  name: a taken name (ignoring case), an invalid name, 24 files or 16 KB refuse it with the store's
  reason, and nothing is overwritten, renamed or evicted. Fields: report, server, server id, received
  (day and age), the summary fields, the problem count and problems, then devices while 32 fields and
  2,048 bytes allow (with *devices listed: n of total*). Only pages the laptop received are written;
  without the summary page nothing is saved.

- **Taskbar**: with a seventh application the taskbar keeps 175 px on its right (was 150) for the bell,
  a default hostname, the clock and the battery; applications past it get a taskbar icon only while
  they run (the launcher and the desktop list every one).

**Limitations (M11.2)**: the access shown in Browse is what the laptop last learned (it is asked when
a server page opens, not for every listed server); learned access and status pages are memory only
(switching the laptop off or a restart forgets them); a hidden server is only found by its exact
address; no push updates (the Status view asks while it is open).

### 2.12 Control services (M11.3, built 2026-12-12)

A server's owner can let chosen laptops operate chosen devices over the network. Nothing is exposed
or granted by default.

- **Access levels** (`AccessLevel`): `VIEW` reads Status; `CONTROL` reads Status and uses the exposed
  control points (CONTROL includes VIEW). Laptops owned by the server's owner get VIEW automatically,
  never CONTROL. A saved server or a waiting request grants nothing. The server's current grant is
  the only authority: a request carries no level, player or owner.
- **Granting** (Devices app, server page, owner or operator, on the server): a waiting request has
  **Allow view**, **Allow control** and **Deny**; an allowed laptop has **Make control** / **Make view**
  and **Revoke** (`ServiceAccess.setLevel`). Changes apply from the next request. Limits unchanged:
  16 grants, 8 waiting requests.
- **Control points** (`ControlPoint`, server state schema 2): a random exposure id, the target's
  device id, one capability, its name when exposed (display). At most 16 per server, one per device
  and capability. The owner exposes them on the server page (**Expose** lists the owner's devices in
  the server's scope with a capability not exposed yet) and removes them (**Remove**); a removed point
  is refused from the next request. Exposing checks the device's registry record on the server: not
  orphaned, the server owner's, the server's dimension, within 96 blocks, a type with that capability.
  Never a position: a copied or replaced device has another id, so an exposure never follows it.
- **Capabilities** (`ControlCapability`, each one the device's own operation, the one hands, the
  Devices app and automations use):

  | Capability | Devices | Values | Operation |
  |---|---|---|---|
  | `switch` | Power Switch | on, off | `PowerSwitchBlock.setClosed` |
  | `generator` | Generator | enable, disable | `GeneratorBlockEntity.setEnabled` (keeps its fuel) |
  | `battery_mode` | Battery | normal, charge, discharge, off | `BatteryBlockEntity.setMode` |
  | `redstone` | Power Switch, Generator | ignore, on_when_powered, off_when_powered | the block's `setRedstone` |
  | `breaker` | Circuit Breaker | reset, trip | `EnergyWorld.resetBreaker` / `tripBreaker` |

  A remote operation is a manual change like one in the Devices app: switch and breaker triggers see it.
- **Protocol** (`ServiceWire`): `controls` lists the exposed points (CONTROL only): per point its id,
  capability, device name, place, state now and availability (`a` available, `u` not loaded, `x` no
  longer valid), at most 16, under 4,000 bytes. `control <point> <value>` (a value of lower-case
  letters and `_`, at most 24) carries out one operation. Replies: `ok` (what it did, also "already
  on"), `denied` (no CONTROL now: "this laptop has view access only" or "no access"), `not_exposed`,
  `unsupported` (not a value of that capability), `rate_limited`, `target_unavailable` (not loaded, not
  ready, not in the grid), `target_invalid` (gone, replaced, no longer the owner's, out of scope),
  `unavailable` (the server has no owner), `bad` (malformed). Only fixed texts are sent, never exception
  messages or other device data.
- **Checks for every `control` request, on the server, in order**: the M11.1 checks (loaded, powered,
  limits before decoding, decoding, owner, a laptop sender); a repeat of an answered request (same
  laptop, same request id) gets the same reply and runs nothing; the laptop's grant now is CONTROL;
  the point is exposed now; the value is one of its capability; the control limits; then the target,
  looked up again (record exists and is not orphaned, type has the capability, the server owner's,
  same dimension, within 96 blocks, loaded with the matching block; nothing is loaded for it); then
  the device's operation on the server thread.
- **Limits** (`ControlLimiter`, memory): one control operation per laptop every 20 ticks, at most 2 per
  server per tick (over either: `rate_limited`, answered, never queued); the last 64 control replies
  per server for repeats. All M11.1 limits still apply first (one request per laptop per 10 ticks, 8
  answers per server per tick). A restart forgets both: no operation is stored, so none is replayed.
- **Player rule**: a network message carries only the authenticated laptop. The laptop applies the
  existing configuration rule before it sends: only the laptop's recorded owner or an operator may use
  controls through it (`NetworkBlockEntity.mayConfigure`). Since M11.4 the rule is enforced at the
  laptop's only control send path, `LaptopServices.control(player, ...)`, for every caller and at the
  moment of sending (refused: `NOT_ALLOWED`, nothing sent); the generic `request(...)` refuses the control
  operation. Every app action arrives as its own validated message (the sending player, alive, within
  reach of that laptop, the laptop on; sessions belong to that player and that laptop), so opening,
  focusing, refreshing or reusing a window decides nothing. Anyone else at the laptop sees the controls
  greyed out and may still use its other functions (Status). The server cannot be told a player, so it
  cannot be lied to about one; a sender is a laptop only if the registry says so, and only NexTech's
  laptop sends as a laptop.
- **Services app**: the server page's **Controls** button works only with CONTROL; with VIEW it reads
  "Controls: not available (this laptop has view access)". The Controls view asks for the list when it
  opens, every 100 ticks and after each operation, shows each point (capability, device, place, state
  or UNAVAILABLE / INVALID with the reason) and only its capability's values as buttons, disabled while
  a request waits, when the list is stale (200 ticks) or the server offline, for an unusable target, and
  for a player who may not operate the laptop. It shows "Waiting for the server: ...", then "Done: ..."
  or "Refused (...): ...", or "No answer: it may not have happened" (kept until the next operation); the
  state shown is always the server's next list, never assumed.

**Limitations (M11.3)**: control points are configured on the server's own page only (locally); a
player check runs in the laptop (the server authorises the laptop); duplicate detection is in memory
(64 replies per server). There is no path that could submit an old control request after a restart:
the engine drops messages pending at shutdown (`NetworkPersistenceTest.pendingMessagesAreNotDeliveredAfterRestart`),
the laptop never resends a control request (one send; a lost one ends as timed out or undelivered),
and nothing about requests is saved by the laptop or the server. Controls target only NexTech's
switches, generators, batteries and breakers.

### 2.13 Carrying a laptop (L5, built 2026-12-23)
Breaking a laptop picks it up; placing the item puts the same laptop down, anywhere, another dimension included. Use in
the hand: §2.14.
- **What goes along:** everything stored under its device id (files, messages, contacts, groups, saved servers, charge, name,
  key), its open windows, and everything others keep about it: contacts, group membership, service grants, automations. It
  shuts down first; a transfer under way fails as when it is switched off. Its network cable stays behind.
- **`DeviceStatus.STOWED`:** the registry record stays, at no position, with a *stow ticket* (a random UUID). The item
  (`nextech:carried_laptop`) holds the device id and the ticket; its name, charge and windows are for display and never trusted.
- **Placing:** only the current ticket moves the laptop (`Outcome.RESTORED`). Each pickup makes a new ticket, so
  a copied or old item places a blank laptop, with a message.
- **Ownership does not move.** A laptop stays its owner's, whoever picks it up or places it; one known to have no owner becomes
  the placer's. As before, anyone who can open a laptop can read it.
- **For others** it is unavailable, not gone: messages wait (§2.7) and expire as usual. It is in no device list
  while carried; an automation that targets it is skipped ("target is being carried").
- **Blank laptops** (nothing ever stored) stay plain, stackable items. Creative breaking hands a used laptop over; explosions
  always drop it. Removed without any drop (`/setblock`, `/fill`, `doTileDrops` off), it is deleted, as every device.
- **Crashes:** the registry is written right after a pickup, because the game saves a changed chunk within seconds. If the block comes
  back (older chunk), it is the laptop again and the item is void. If the registry is older, the record becomes ORPHANED.
- **Operators:** `/nextech laptop carried` lists carried and missing laptops, `recover <id> [player]` gives a new item and voids
  earlier ones (for an item that burnt), `delete <id> --confirm` deletes a carried one for good.
- **Older builds** do not know STOWED: they set such records aside in the registry's quarantine and keep the stored data.

### 2.14 Using a laptop in the hand (L5, built 2026-12-23)
Using a carried laptop's item in the air opens its screen; on a block it is placed (§2.13).
- **`HeldLaptop`** is the same `LaptopBlockEntity`, but in no chunk: it is where its player is, so wireless range, nearby lists and
  sounds follow them (coverage is checked again every 10 ticks while they move). It has no cables and no grid power and
  runs on its battery. The screen's requests name `LaptopActionPayload.HELD` instead of a block.
- **`HeldLaptops`** runs one per player, from the use until the screen closes (`FOLD`), the item leaves the hands, the player dies,
  leaves or changes dimension, the battery is empty, or the screen has been silent for 100 ticks. Then it sleeps: nothing is used,
  messages wait, the open windows are kept in the item.
- **Registry:** the record stays STOWED; `DeviceManager.hold` makes the device live without a position (`isHeld`). A crash therefore
  has nothing to undo and the item stays good. The grid and the cable tracer skip held devices.
- **One user at a time.** A copy with the same ticket cannot open a laptop in use; placing the item ends its use first.
- A laptop never charged cannot start; it has to be placed and powered once. A full battery (120,000 FE) runs it for 15 minutes.
- **How it looks** (`HandLaptop`, client): shut, it is carried under the arm, which hangs still while the laptop bobs with the steps;
  in use it is raised in both hands and its lid opens (16 ticks), and only then its screen shows. Closing is the way back. Which
  of the two is right is the item component `nextech:laptop_open`, set and removed by `HeldLaptops`, so everyone near sees it; a mark
  left behind is removed by `LaptopItem.inventoryTick`. Players and mannequins are drawn this way, armour included; in first person
  it replaces the game's item and hands.

## 3. Multiplayer
- Several players may watch the same computer. Each receives the same view-model diffs.
- Only the logged-in session's input is accepted. Others are spectators unless permitted.
- State changes use revision counters to reject stale actions (ARCHITECTURE.md R13).

## 4. What M1 already provides for this
- Persistent `DeviceId` for each computer (identity survives restarts and unloads, and copies get new ids).
- The capability system that hardware and peripherals will use.
- Versioned, migrating, quarantining persistence (the base for `ComputerState` and `DataVolume`).
- The server-authoritative sync foundation (block-entity sync plus a typed S2C payload).
