# NexTech — Data System

This document describes how NexTech persists data, versions it, migrates it, and recovers
from bad data. Sections marked **(M1)** are implemented. The rest are design for later milestones.

## 1. Principles

1. **Every persistent structure has**: a schema version, serialization, validation, a migration
   path, error recovery, and safe handling of missing data.
2. **Never silently discard** invalid or unknown data. Bad entries go to a quarantine list stored
   next to the good data, and the file is backed up before any migration.
3. **Block entities hold the minimum**: the `DeviceId` and a small render cache. Everything else
   lives in world-level stores.
4. **Writes follow the vanilla save cycle** (`SavedData` dirty flag: autosave, `/save-all`,
   shutdown). No stored data is changed from other threads; only the read-back and the known-good copies of two
   files run on the IO pool (§4.1).
5. **Unloaded chunks are never loaded** to read or repair data.

## 2. Categories and where they live

| Category | Store | Scope / file | Status |
|---|---|---|---|
| World-level device registry (identity, type, location, owner, status) | `DeviceRegistrySavedData` | global: `<world>/data/nextech_devices.dat` | **(M1)** |
| Individual device state and configuration | `DeviceStateSavedData` | global: `<world>/data/nextech_device_state.dat`, keyed by `DeviceId` | **(M1)** |
| Block-entity data | `DeviceHostBlockEntity` | chunk NBT: `nextech:device_id`, `nextech:host_version`, `nextech:placement_claim` (§7.4); a battery's charged-item claim id (§7.3) | **(M1)** |
| Pre-migration backups | `DataBackups` | `<world>/nextech/backups/<name>-v<ver>-<timestamp>.nbt` | **(M1)** |
| Mod configuration | `NexTechConfig` | `config/nextech.json` | **(M1)** |
| Network configuration (devices, addresses, router subnets, connections, wireless, access rules) | `NetworkStateSavedData` | global: `<world>/data/nextech_network.dat`, keyed by `DeviceId` (NETWORK_SYSTEM.md §9) | M4 model / M5 file |
| Hidden cable cells (all layers) | `CableAttachment` (Fabric chunk attachment `nextech:cables`) | chunk NBT, `fabric:attachments` (NETWORK_SYSTEM.md §17.10 C, §17.12) | M5 / typed layers H1 |
| Which chunks hold cable data | `CableChunkIndex` | per dimension: `<dimension>/data/nextech_cable_chunks.idx` (`NXCI` v1) | M5 |
| Power topology | `PowerTopology` | per dimension | M3 |
| Computer storage | `DataVolume` | one file per volume, loaded lazily | M6 |
| User information (accounts, groups, ACLs) | `SecurityState` | global | M5 |

The device registry and state stores are **global** (kept in the overworld's data storage) so that
identity stays consistent across dimensions and relocations between dimensions need no
cross-file moves.

## 3. File format (M1)

`nextech_devices.dat`. Vanilla wraps the tag in `{DataVersion, data: {...}}`:
```
data: {
  schema_version: 2,
  devices: [
    { id: "uuid", type: "nextech:diagnostic_device", dim: "minecraft:overworld",
      x: 10, y: 64, z: -3, owner: "uuid"?,
      owner_state: "KNOWN_OWNER|KNOWN_UNOWNED|OWNERSHIP_UNKNOWN", status: "ACTIVE|DORMANT|ORPHANED",
      orphan_reason: "HOST_MISSING|REPLACED|HOST_LOST|REGISTRY_CONFLICT"?,
      created: <game time>, last_seen: <game time>, ...unknown keys preserved... }
  ],
  quarantine: [ { reason: "...", time: <epoch ms>, data: <original tag> } ]
}
```
`nextech_device_state.dat`:
```
data: { schema_version: 2,
        states: [ { id: "uuid", type: "nextech:...", version: 1, data: <type-specific tag> } ],
        provenance: [ ... ], removed: [ ... ], ownership_conflicts: [ ... ],      (§7.4)
        claims_schema: 2, claims: [ ... ], reclaimed: [ ... ], claims_quarantine: [ ... ],   (§7.3)
        quarantine: [ ... ] }
```
Readable UUID strings are used on purpose, because admins may need to inspect and repair files
with NBT editors.

## 4. Load pipeline (M1)

```
raw CompoundTag (vanilla never fails this step: the codec is a pass-through)
  │
  ├─ read schema_version (missing → treated as version 1, logged)
  ├─ version > current  → backup file, log ERROR, load best-effort (unknown keys kept)
  ├─ version < current  → backup file, run MigrationChain; on failure: quarantine the whole tag
  │                        and start with an empty store (the original stays in the quarantine and the backup)
  │
  ├─ for each entry: parse with field-level validation
  │      ok    → record (+ unknown keys kept in a side table and written back on save)
  │      error → quarantine entry {reason, time, data} + log WARN
  │
  └─ DeviceRegistry.restore(records)
         duplicate id        → rejected → quarantined
         duplicate location  → kept, ORPHANED(REGISTRY_CONFLICT)
         ACTIVE at save time → DORMANT (no host loaded yet)
```
The pass-through codec matters. If a `SavedData` codec throws, vanilla logs the error and
creates an **empty** instance, which would then **overwrite the file** on the next save. NexTech's
codec accepts any compound and does all validation itself, so that never happens.

### 4.1 Unreadable files and last-known-good copies
Vanilla 1.21.9 writes saved data **in place** (`NbtIo.writeCompressed` directly on the target
file, no temp file and rename). A crash during the write can leave a truncated file, and a file
that can't be read makes vanilla start with an empty instance. NexTech adds two safeguards
(`dev.nextech.mod.persist.DataFiles`):

1. **Known-good copy.** In `ServerLifecycleEvents.BEFORE_SAVE`, each NexTech file that exists is
   read back and decoded. Only if that works is it copied to `<name>.dat.nextech-bak` (temp file +
   atomic move). A file that fails verification is never copied, and an ERROR is logged
   (*"failed verification; the previous known-good copy is kept"*). The copy is therefore at most
   one save interval old. Since phase 2 of battery banks (docs/BATTERY_BANKS.md §16.4), the registry and
   the device state file are verified by the ownership read-back instead: one read of each on the IO pool,
   the known-good copy written from exactly the verified bytes, retried after 1 s and 3 s when the read
   meets vanilla's in-place write, and the ERROR logged only if the file is still unreadable then. The
   network file keeps the synchronous check.
2. **Recovery on load.** If vanilla can't read the main file, NexTech first copies the
   unreadable file to `<world>/nextech/backups/<name>-unreadable-<time>.dat`, then loads the
   known-good copy (*"Recovered … from its last-known-good copy"*). Only if neither can be read
   does it start empty. Even then, live hosts repair their records with their original UUIDs as
   their chunks load (§6).

Both paths were exercised against a real dedicated server (docs/TESTING.md, script sessions 3 and 4).

## 5. Migration framework (M1)

`dev.nextech.core.data.MigrationChain<T>` is generic over the data representation (NBT
`CompoundTag` in the mod, plain maps in unit tests):
- One `Migration` per version step. The chain is checked at construction for gaps,
  duplicates, and steps beyond the current version.
- Results report which steps ran. Failures are typed (`FUTURE_VERSION`, `UNSUPPORTED_VERSION`,
  `STEP_FAILED`) and carry the input version.
- Every store has its own chain. Device state types have **per-type** chains, so an addon's
  device state migrates on its own.
- Current schema versions: device registry **2**, device state store **2** (its claims section **2**), diagnostic
  device state **1**, host block entity **1**. The registry's step 1 → 2 changes nothing in the file: a record without
  `owner_state` is read as `KNOWN_OWNER` if it has an owner, else as `OWNERSHIP_UNKNOWN`, and saved with it. An older
  state store loads with empty ownership and claims sections. The framework is also unit-tested with synthetic chains.

### Writing a migration
```java
MigrationChain.<CompoundTag>builder("nextech_devices", 2)
    .add(new Migration<>(1, "rename 'dim' to 'dimension'", tag -> {
        // mutate a copy and return it; throwing aborts migration and quarantines the input
        return tag;
    }))
    .build();
```
Bump the version only together with a migration, and add a fixture test (docs/TESTING.md).

## 6. Error recovery summary

| Problem | Behaviour |
|---|---|
| Corrupt entry (bad UUID, unknown status, missing field) | entry quarantined, others load |
| Duplicate id in file | second copy quarantined |
| Two records at one location | second one kept as ORPHANED(REGISTRY_CONFLICT) |
| Record of an unregistered device type (addon removed) | kept unchanged. Hosts of that type cannot exist, so it orphans when its chunk loads |
| Missing registry entry for a loaded host | repaired from the host (`REPAIRED`); its owner only from trusted, agreeing evidence, else `OWNERSHIP_UNKNOWN` (§7.4) |
| Corrupt charged-item claim | kept in `claims_quarantine`, not redeemable; `/nextech energy claims restore` |
| Corrupt id in block-entity NBT | treated as "no id": the host gets a new id, the old record at that location is ORPHANED(REPLACED). Logged |
| Future schema version (downgrade) | backup written, best-effort load, ERROR logged |
| Migration step throws | whole tag quarantined, backup written, empty store, ERROR logged |
| Main `.dat` unreadable (truncated, random bytes) | original copied to `nextech/backups/`, last-known-good copy loaded (§4.1) |
| Main file and known-good copy both missing or unreadable | empty store. Loaded hosts repair their records with the same UUIDs |
| Unparseable config file | renamed to `nextech.json.broken-<time>`, defaults used |

Quarantined data stays in the file indefinitely. `/nextech data quarantine` lists counts.
Purging quarantine is an explicit admin action (planned).

## 7. Device state store (M1)

- Typed access through `DeviceStateSpec<S>`: `Codec<S>`, current version, default factory,
  per-type migration chain. Specs are registered in `nextech-mod` (they use Minecraft codecs).
- Entries are decoded lazily on first access and re-encoded on save. An entry whose type has
  no registered spec, or that fails to decode, **stays in its raw form** and is written back
  unchanged. It is never dropped.
- When a device is removed (`Removed` event), its state is deleted with it; a charged battery's energy has moved
  into a claim first (§7.3). A copy that gets a
  new id starts with default state, so state is never duplicated by copying.

### 7.1 Energy state in the store (M3)
| Spec | Type | Content | Written |
|---|---|---|---|
| `EnergyStorageState.spec(type)` (v1) | battery | `stored`, `remainder` (micro-FE) | `BEFORE_SAVE` and when the device stops being live. The live value is owned by `EnergyWorld`'s cache meanwhile |
| `BreakerState.spec(type)` (v1) | circuit breaker | `tripped`, `reason`, `tripped_at`, `load` | at once on every change |

Both codecs validate their values. An invalid entry decodes to the default (empty battery or
closed breaker), stays in raw form, is logged, and is quarantined if it is ever overwritten (§7).
Values are never applied to another UUID, because the store is keyed by device id and a copied
device gets a new id. Battery banks (POWER_SYSTEM.md §13.4) save nothing: each cell keeps its own entry.

### 7.2 Server state in the store (M11.1)
| Spec | Type | Content | Written |
|---|---|---|---|
| `ServerState.SPEC` (v1) | server | `name`, `discoverable`, `grants` (`laptop`, `name`, `level`), `requests` (`laptop`, `name`, `asked`) | at once on every change |

Grants and requests decode one by one (`LaptopState.lenientList`): an entry with a malformed or
non-canonical UUID, an unknown level, a `NONE` level or a missing time is dropped alone; repeated
laptops and entries over the limits (16 grants, 8 requests) are dropped with a log line, the first
ones kept. The state is keyed by the server's device id: a copy starts with the defaults, and
removing the server deletes it.

### 7.3 Saved servers in the laptop state (M11.2, schema 7)
`LaptopState` schema 7 adds `servers`: a list of `server` (canonical UUID), `name` (the server's name
when saved, cleaned, at most 24 characters) and `saved` (game time). Migration 6 → 7 adds nothing (a
missing list reads as empty), so messages, contacts, groups, files and transfers load as before.
Entries decode one by one: a malformed or non-canonical UUID or a missing id drops that entry alone;
repeated servers and entries beyond 8 are dropped with a log line, the first ones kept. A saved entry
is a bookmark only: it grants nothing, and a replacement server has another id.

### 7.4 Control points in the server state (M11.3, schema 2)
`ServerState` schema 2 adds `controls`: `id` (the exposure's random UUID), `target` (the device's UUID),
`capability` (`switch`, `generator`, `battery_mode`, `redstone`, `breaker`) and `name` (display). Grant
`level` may now be `CONTROL` as well as `VIEW`. Migration 1 → 2 adds nothing (no controls): name,
listing, grants and requests load as before. Entries decode one by one: a bad UUID or an unknown
capability drops that entry alone; repeated ids, repeated device-and-capability pairs and entries past
16 are dropped with a log line, the first ones kept. Keyed by the server's id: a copy starts with none.
Nothing about operations is saved (no pending operation, no duplicate table). A server state of a newer schema or one that
cannot be decoded (truncated, not a compound) fails closed: the defaults are used (no grant, no
control point), the stored entry is written back untouched, and it is quarantined before anything
overwrites it (M11.4 tests).

### 7.3 Charged battery claims
A charged battery item holds no energy, only a claim id (`nextech:battery_claim`); the numbers in its tooltip are
a copy for display. The energy is in the `claims` section of `nextech_device_state.dat` (`BatteryClaims`):
- **ISSUED** when the battery's removal drops it: `stored`, `remainder`, `mode`, the source device and place. In the
  same step the source's own energy becomes 0.
- **REDEEMED** when a battery placed from the item is bound: that battery gets the values, the claim counts as
  zero from then on and stays as a record. Copies of the item place empty batteries.
- `reclaimed` marks devices whose energy an operator moved into a claim (`strand reclaim`).

Every step changes this one file only, so no save order can double energy; a crash can only leave it waiting in
the file. The order-by-order table is docs/BATTERY_BANKS.md §4.3. Claims are kept until an operator purges them.

### 7.4 Ownership provenance
Every device record says how sure its owner is: `KNOWN_OWNER`, `KNOWN_UNOWNED` (placed by a command or a fake
player) or `OWNERSHIP_UNKNOWN` (lost, copied or contradictory). Unknown is stored and final: only an operator
changes it (`/nextech device ownership`). To other code it looks like a device without an owner.
- The registry (`owner_state`) and the device state file (`provenance`) both keep it, so losing one file does not
  lose it. A block placed by a player also keeps a `nextech:placement_claim`, which counts only while fresh or
  confirmed by a file read back from disk.
- `ownership_conflicts` keeps the evidence when sources disagree; `removed` stops deleted devices from coming back.
- The read-back after a save runs in small steps beside the game (docs/BATTERY_BANKS.md §8, §16.4).

## 8. Hidden cable data (H1, typed layers)

Hidden cables are not `SavedData`. Each chunk holds a Fabric attachment (`nextech:cables`), saved by
vanilla with the chunk, and each dimension has a chunk index (`nextech_cable_chunks.idx`, unchanged
`NXCI` version 1). The full format is in NETWORK_SYSTEM.md §17.12. The rules that matter for data
safety:

- **Typed entries.**
  - Each cell is one int: position, link mask and a 3-bit layer.
  - Layers: 0 network, 1 copper energy, 2 reinforced energy; 3–7 cables of other mods, whose kinds §8.2 lists.
  - Bits 29–31 must be zero.
  - At most one entry per (position, layer).
- **Versions.**
  - Version 1 is network-only and is still written for every chunk that holds only network cells.
  - Version 2 is written only when another layer, or damage that only version 2 can place, exists.
  - Both use the same eight fields and tag types (`version`, `gen`, `log_msb`, `log_lsb`, `log_seq`,
    `crc`, `cells`, `damaged`).

  Adding, renaming or retyping a field is not allowed, because an older build would skip the attachment
  (codec failure), drop the field (unknown key) or truncate it (`NbtOps` coercion).
- **CRC** over the stored version and fields. Version 1 CRCs are unchanged from v0.1.0-alpha.1.
- **Never discarded.**
  - Reserved bits, duplicates and out-of-range positions are kept as damaged entries
    and written back.
  - A cell of another mod's cable is an ordinary cell, whether or not that mod is installed.
  - A CRC mismatch or an unreadable version makes the chunk unknown and is written back verbatim.
  - Unknown never removes a saved network link.
- **Storage cap**: 4,096 cells per layer per chunk, enforced only when cells are added (the edit is
  refused before anything is written). Existing data over the cap is kept and used whole, and reported
  by `/nextech cable info`. It is a storage limit, not a performance guarantee.
- **Migration.** There is no migration step: version 1 data is valid as it is and is read in place.
- **Interrupted saves.**
  - The attachment is written with its chunk by vanilla's chunk save, so a chunk holds either its old or
    its new attachment.
  - The index entry is written (atomically) before a chunk's first cell, as before.
- **Downgrade.**
  - v0.1.0-alpha.1 keeps version 2 chunks whole (opaque, unknown, no cable edits, links kept) and works
    normally on version 1 chunks.
  - Verified with the real build by `scripts/cable-compat-test.sh` (NETWORK_SYSTEM.md §17.12 F).
  - v0.1.0-alpha.2 reads other mods' cables as damage: no cable can be edited there, the entries are kept. This build turns them
    back into cells. Checked with stored data in `CableLayerFormatTest`, not with a running alpha.2.

### 8.1 Cable tool layer setting (H2)
The cable tool stores its selected layer in the item component `nextech:cable_layer`. It is saved with the item
(player inventories, containers, dropped items) and synchronised to clients by vanilla.
- **Value:** text naming a layer: `network`, `energy_copper` or `energy_reinforced`. A new tool stores nothing,
  which means network.
- **A cable of another mod** is stored as its id, such as `mymod:gold_cable`, which means the same in every world.
- **Unknown text** (a later build's layer, a cable whose mod is not installed, anything else) is kept unchanged and works as network until the
  player changes the layer.
- **A value that is not text** is read as `invalid`, logged, and treated the same way. The item is never
  dropped for it.
- **Authority:** only the server reads or changes the setting. A creative client can supply any value; it is
  validated on use.
- **Nothing else is persisted:** no world, chunk or player data. The last placed cell and the last use time
  are kept in memory per player (for linking and for telling a held button from a new click) and are lost on
  restart, which is harmless.

### 8.2 Kinds of cable of other mods (M14)
`data/nextech_cable_types.txt` says which kind each cable layer from 3 to 7 is in this world: a header, a line `<layer> <kind id>`
per kind and a CRC32. Cells hold only the layer, so without it they would mean nothing.
- **Written before the first cell** of a kind, the copy `nextech_cable_types.txt.nextech-bak` first, each through a temporary file and an
  atomic move, forced to disk. If that fails, the cable is not laid. A world without such cables has no file.
- **Only grows.** A kind in the file keeps its layer for good, also while its mod is not installed.
- **Damaged:** the copy is used. If neither can be read, nothing is guessed or written over: these cables carry nothing
  and none can be laid until one of the files is restored. The cables themselves are kept.

### 8.3 Pipes (1.2.0)
Pipes are a chunk attachment of their own, `nextech:pipes`: [FLUID_SYSTEM.md §4](FLUID_SYSTEM.md). The cable data did not change.

## 9. Device mounting state (H3)
The mount and facing of the seven mounted devices (docs/NETWORK_SYSTEM.md §17.14) are **block state
properties** only: `face` (`floor`, `wall`, `ceiling`; floor and wall only for the terminal, circuit breaker and
power switch) and `facing` (horizontal). They are saved by vanilla in the chunk palette and in structure files.
- **No NexTech data changed:** device registry, block entities, network, cable and energy persistence are
  untouched; the port mapping is derived from the block state when a cable is traced, never stored.
- **Missing properties** (saved before H3): vanilla fills in the defaults, `floor` and `north`, which is the
  old port mapping. **Invalid values**: the default value; the block and its device are kept.
- **Downgrade**: v0.1.0-alpha.1 ignores the properties and drops them when it saves the chunk again; the device
  comes back at `floor`, `north` with the same identity (checked by `scripts/cable-compat-test.sh`).
