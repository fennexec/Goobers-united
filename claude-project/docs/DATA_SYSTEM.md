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
   shutdown). Nothing writes from other threads.
5. **Unloaded chunks are never loaded** to read or repair data.

## 2. Categories and where they live

| Category | Store | Scope / file | Status |
|---|---|---|---|
| World-level device registry (identity, type, location, owner, status) | `DeviceRegistrySavedData` | global: `<world>/data/nextech_devices.dat` | **(M1)** |
| Individual device state and configuration | `DeviceStateSavedData` | global: `<world>/data/nextech_device_state.dat`, keyed by `DeviceId` | **(M1)** |
| Block-entity data | `DeviceHostBlockEntity` | chunk NBT: `nextech:device_id`, `nextech:host_version` | **(M1)** |
| Pre-migration backups | `DataBackups` | `<world>/nextech/backups/<name>-v<ver>-<timestamp>.nbt` | **(M1)** |
| Mod configuration | `NexTechConfig` | `config/nextech.json` | **(M1)** |
| Network configuration (devices, addresses, router subnets, connections, wireless, access rules) | `NetworkStateSavedData` | global: `<world>/data/nextech_network.dat`, keyed by `DeviceId` (NETWORK_SYSTEM.md §9) | M4 model / M5 file |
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
  schema_version: 1,
  devices: [
    { id: "uuid", type: "nextech:diagnostic_device", dim: "minecraft:overworld",
      x: 10, y: 64, z: -3, owner: "uuid"?, status: "ACTIVE|DORMANT|ORPHANED",
      orphan_reason: "HOST_MISSING|REPLACED|HOST_LOST|REGISTRY_CONFLICT"?,
      created: <game time>, last_seen: <game time>, ...unknown keys preserved... }
  ],
  quarantine: [ { reason: "...", time: <epoch ms>, data: <original tag> } ]
}
```
`nextech_device_state.dat`:
```
data: { schema_version: 1,
        states: [ { id: "uuid", type: "nextech:...", version: 1, data: <type-specific tag> } ],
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
   one save interval old.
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
- Current schema versions: device registry **1**, device state store **1**, diagnostic device
  state **1**, host block entity **1**. No migrations exist yet. The framework is unit-tested with
  synthetic chains.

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
| Missing registry entry for a loaded host | repaired from the host (`REPAIRED`) |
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
- When a device is removed (`Removed` event), its state is deleted with it. A copy that gets a
  new id starts with default state, so state is never duplicated by copying.

### 7.1 Energy state in the store (M3)
| Spec | Type | Content | Written |
|---|---|---|---|
| `EnergyStorageState.spec(type)` (v1) | battery | `stored`, `remainder` (micro-FE) | `BEFORE_SAVE` and when the device stops being live. The live value is owned by `EnergyWorld`'s cache meanwhile |
| `BreakerState.spec(type)` (v1) | circuit breaker | `tripped`, `reason`, `tripped_at`, `load` | at once on every change |

Both codecs validate their values. An invalid entry decodes to the default (empty battery or
closed breaker), stays in raw form, is logged, and is quarantined if it is ever overwritten (§7).
Values are never applied to another UUID, because the store is keyed by device id and a copied
device gets a new id.
