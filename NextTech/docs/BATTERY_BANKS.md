# NexTech — Battery Banks and Charged Battery Items (specification)

**Status: done. Phases 0–8 implemented and accepted by the user, the last on 2026-12-22 (results in §11 and §16).** Short descriptions are in POWER_SYSTEM.md §13.4,
DATA_SYSTEM.md §7.3–7.4, COMPUTER_SYSTEM.md and DEVICE_API.md §4; this document holds the full rules. Approved in principle (approach A), revised to resolve
transaction durability, ownership, PARTIAL and OVERSIZED behaviour, and corrected after the phase 0
verification (§14: ownership provenance, netted pass-through, placement). "Today" in this document means the
behaviour before battery banks. Implementation follows §11 in phases, each reviewed on its own.
Revision 2 of §8 (B1–B6, N1–N7) makes ownership provenance explicit, absorbing and operator-resolved.
**Bank grouping must not be implemented before ownership provenance (§8, phase 2) is built and accepted.**

Units throughout: energy in **FE** (`long`), rates in **FE/t** (`long`), charge remainders in **micro-FE**
(`long`, `[0, EnergyUnits.PPM)`). Bounds: `EnergyUnits.MAX_ENERGY = 2^60`, `MAX_RATE = 2^40`, `PPM = 10^6`.

## 1. Facts this specification builds on (verified in code, 2026-12-13)

| Fact | Where |
|---|---|
| A battery is one DEVICE node: 100,000 FE, 512 FE/t in and out, lossless (`SimpleEnergyStorage(capacity, rate, rate)` = PPM efficiencies) | `BatteryBlockEntity` |
| While a storage device is live, `EnergyWorld`'s cached `SimpleEnergyStorage` is authoritative; it is written to the device state store in `BEFORE_SAVE` and when the device stops being live | `EnergyWorld` (class doc, `flush`, `flushAll`) |
| Storage state: `stored`, `remainder`, `mode` (`EnergyStorageState`, schema 1), keyed by device UUID in `nextech_device_state` | `EnergyStorageState`, DATA_SYSTEM.md §7.1 |
| Devices never relay energy; storage never charges from storage; a storage never charges and discharges in one tick (only the net is applied) | POWER_SYSTEM.md §2, §5 rule 7; `NetworkSolver.allocate` |
| Two connectors connect only if both agree; devices connect to anything; a connector's `transferCapacity()` limits the **total** through it | POWER_SYSTEM.md §2 |
| Neighbours are found only in `EnergyWorld`'s index of loaded, active nodes; no chunk is ever loaded | `EnergyWorld` class doc |
| Device removal (`Removed` event) deletes the device's state; nothing else deletes state records. Orphaning keeps the state | `DeviceManager.onRegistryEvent`, DATA_SYSTEM.md §7 |
| A record whose chunk loads without its host is marked `ORPHANED(HOST_MISSING)` | `DeviceRegistry.reconcileChunk` |
| A copy that claims an existing id gets a new id and default state | DATA_SYSTEM.md §7 |
| Registry records carry `owner` (optional), `status`, `created`, `last_seen` in `nextech_devices.dat`, a different file from `nextech_device_state` | DATA_SYSTEM.md §3 |
| Saved data is written in place by vanilla; NexTech keeps a verified last-known-good copy and loads it if the main file is unreadable | DATA_SYSTEM.md §4.1 |
| Today, breaking a battery deletes its energy (the loot table drops a plain item) | `loot_table/blocks/battery.json`, `Removed` |
| Permission: `mayConfigure(player, device)` = the device's owner, or an operator now (level 2) | `Automations.mayConfigure` |
| No code changes a device's owner after registration | search, 2026-12-13 |
| `EnergyMath.mulDivFloor` / `mulDivCeil` are overflow-safe (`multiplyHigh`, `BigInteger` fallback) | `EnergyMath` |
| `pendingOwner` is set only by `DeviceHostBlock.setPlacedBy`, is **not** saved in block-entity NBT (only `nextech:device_id` and the host version are), and is cleared by `bind()` | `DeviceHostBlockEntity` (phase 0) |
| Registry repair (`reconcileHost`, record missing → `REPAIRED`) creates the record with the host's reported owner, which is always null for a host loaded from disk: **repair loses the owner**. Reload, reactivation, orphan reclaim, `relocate` and `restore` keep it; copies (`DUPLICATE_REASSIGNED`, `TYPE_MISMATCH_REASSIGNED`) take the reported owner (null, or the placing player); a malformed owner quarantines the whole record | `DeviceRegistry`, `DeviceRecordNbt` (phase 0, `DeviceRegistryOwnerTest`, `DeviceRecordOwnerNbtTest`) |
| The device state store holds **one entry per device id**, of one type; a second per-device record needs its own section (as the claims section does) | `DeviceStateSavedData` |
| Netting is per storage **grid node**: limits read once per tick, one `charge(net)` or `discharge(−net)` call; storage arcs are per node, not per link. The solver can route into and out of one storage in the same tick, so a storage between two cable groups carries energy across in that tick (only the net is applied) | `EnergyGrid.tick`, `CompiledNetwork` (phase 0, `StorageNettingTest`) |
| Saved data is written asynchronously by autosave (`DimensionDataStorage.scheduleSave` on the IO pool); only a flushing save (`saveAndJoin`: server stop, `save-all flush`) waits for the write. Chunks and entities are saved on their own schedule (chunk unload saves a chunk at once). A change made in memory is therefore not on disk until some later, unknown moment | vanilla 1.21.9 `ServerLevel.saveLevelData`, `DimensionDataStorage` |
| `level.dat` (which holds the game time) is written **synchronously** during a save (`LevelStorageSource.saveDataTag`: temp file and replace), while saved data is written asynchronously; after a crash, game time restarts from the last saved `level.dat` | vanilla 1.21.9 |
| An `ORPHANED` record can be taken over by a host with the same id at **another** position (`RECLAIMED_ORPHAN`); the record keeps its owner and the device's F state follows the identity. If the original host reappears later, its id is held elsewhere and not orphaned, so it gets `DUPLICATE_REASSIGNED` | `DeviceRegistry.reconcileHost` (phase 0, `reclaimedOrphanKeepsTheRecordOwner`) |
| Today an item placement whose item carries block-entity data with a device id (creative pick-block) keeps that id and reconciles it: `DUPLICATE_REASSIGNED` if the id is held elsewhere, otherwise `REPAIRED` with the copied id | `DeviceHostBlockEntity.loadAdditional`, `BlockItem.place` (`updateCustomBlockEntityTag` before `setPlacedBy`) |
| In `BEFORE_SAVE`, NexTech reads each of its files back from disk (`DataFiles.refreshKnownGood`), i.e. the previous save's content, before vanilla writes the new one | `NexTech`, `DataFiles` |
| Transfer limits for comparison: copper cable 256 FE/t, reinforced cable 4,096 FE/t, breaker 1,024 FE/t (default `energy.breakerCapacity`), battery 512 FE/t each way | `CableTier`, `NexTechConfig`, `BatteryBlockEntity` |

## 2. Architecture

- **Energy authority.** Every cell keeps its own `SimpleEnergyStorage` / `EnergyStorageState`. A bank holds
  no energy of its own.
- **Bank.** A derived, in-memory grouping that `EnergyWorld` rebuilds from loaded cells. No persistent or
  exported identity (§2.3).
- **Group key.** `(family, ownership)`: family `nextech:battery` (the only member type now); ownership is the
  record's provenance (§8.1): `KNOWN_OWNER(uuid)` or `KNOWN_UNOWNED`. A cell whose ownership is
  `OWNERSHIP_UNKNOWN` has **no** group key: it never joins any group and works as a single battery (§8.2).
- **Group.** A maximal set of loaded, ACTIVE, bound cells with the same key, connected through faces.
- **Status** of a group, a pure function of the set of loaded cells (§5): `COMPLETE`, `PARTIAL` or
  `OVERSIZED`.
- **Grid representation.**
  - COMPLETE and PARTIAL groups: one DEVICE node whose single endpoint is a `StorageBank` over the
    members' storages (§6).
  - OVERSIZED groups and OWNERSHIP_UNKNOWN cells: every cell is its own DEVICE node with its own storage,
    exactly as today.

### 2.1 New and changed components

| Component | Module | Role |
|---|---|---|
| `StorageBank` | core (`dev.nextech.core.energy`) | `EnergyStorage` over member `SimpleEnergyStorage`s; allocation (§6) |
| `EnergyMath.mulDivFloorRem` | core | quotient and remainder of `a·b/c`, overflow-safe (§6.3) |
| `BatteryBanks` | mod (`dev.nextech.mod.energy`) | group index, status, budgeted splits, contact maps (§7) |
| `EnergyWorld` | mod | one node per bank, edge reconciliation, `takeForClaim`, redemption hook, per-bank sync |
| `BatteryClaims` | mod (`dev.nextech.mod.device.state`) | the `claims` section of `nextech_device_state` (§3) |
| ownership provenance (internal, not in `nextech-api`) | core `DeviceRecord`/`DeviceRegistry`, mod registry codec, `provenance`, `removed` and `ownership_conflicts` sections of `nextech_device_state`, `DeviceHostBlock`/`DeviceHostBlockEntity` (placement claim, fresh id on item placement) | §8 |
| `BatteryClaimFunction` | mod | loot function issuing claims |
| `nextech:battery_claim` | mod | item data component (§3.1) |
| `BatteryBlock` / `BatteryBlockEntity` | mod | `claimRef`, placement check, block-state mirrors (six faces, fault), comparator |
| `Automations`, `Automation.ActionKind.BATTERY_BANK` | mod | aggregate observation, bank action (§9) |
| `/nextech energy claims …`, `/nextech energy strand …` | mod | operator recovery (§10) |

### 2.2 Tick data flow (inside the existing phases)

1. **Vanilla tick.**
   - Placement: the check of §5.3; `claimRef` copied from the item.
   - Removal: `BatteryClaimFunction` during the loot roll.
   - Chunk load and unload.
   - All of these only mark cells dirty, or mark the banks bordering a chunk for a status check.
2. **LIFECYCLE** (`DeviceManager.tick`): binding and unbinding, as today.
3. **TOPOLOGY** (`EnergyWorld.tickTopology`):
   1. Dirty battery cells update `BatteryBanks`: add/merge, or remove plus a split check under the work budget.
   2. Statuses are recomputed.
   3. Bank nodes are created, replaced or removed.
   4. Contact maps and grid edges are reconciled (§7).
   5. A newly bound cell's storage is created; redemption happens here (§3.3).
   6. Storages of cells no longer live are flushed and evicted, as today.
4. **POWER** (`grid.tick`): reads each `StorageBank`'s limits; applies at most one netted `charge` or
   `discharge` per bank.
5. **SYNC.**
   - Once per bank: totals.
   - Members' block states (`charge` from the bank's displayed level, six face flags, `fault`) and
     comparators, written only when changed.
   - `batteryObserved` for watched members (§9).
6. **BEFORE_SAVE:** each member's storage is flushed, as today. The claims section is saved inside
   `nextech_device_state`.

### 2.3 Bank identity

- **Runtime serial.** Each bank has a session-local `int` serial (monotonic per server start), used only as
  a map key in `BatteryBanks` and `EnergyWorld`. It is never persisted, synchronised, shown, logged as an
  identifier, accepted as command input, or used for permission checks.
  - Merge: the larger group keeps its serial; ties go to the group containing the lowest device id.
  - Split: the piece containing the lowest device id keeps it; the others get new serials.
  - These rules only keep bookkeeping stable within a session; nothing outside the classes depends on them.
- **Display anchor.** Players see "Battery bank at x y z (n cells)". The position is the member with the
  lowest device id, chosen again for every view. It may change between views (merge, split, unload) and is
  never stored.
- **Everything that acts on a bank** names a member cell (device id or position), resolves its current bank
  at that moment, and checks permissions on the members.

## 3. Charged battery items: claims

### 3.1 Item

- **Component** `nextech:battery_claim`: `{ claim: UUID, shown_stored: long, shown_mode: StorageMode }`.
  - The server reads only `claim`.
  - `shown_*` are a display snapshot for the tooltip ("71,000 FE · charge only — claimed on placement").
- **Which cells produce a claimed item:** only cells with `stored > 0` or `mode ≠ BOTH`. An empty cell in
  normal mode drops the plain `nextech:battery`, which stacks as today.
- **Stacking:** claimed items never stack, because each claim UUID is unique.
- **Claim id:** generated with `UUID.randomUUID()` (122 random bits). It is a bearer reference to one
  redemption and grants nothing else.

### 3.2 Claim records (inside `nextech_device_state`, new `claims` section)

```
claims: [ { id: uuid, state: "ISSUED"|"REDEEMED",
            stored: long, remainder: long, mode: string, type: "nextech:battery",
            source: uuid, source_dim: string, source_pos: [x,y,z], source_owner: uuid?, issued_at: <game time>,
            redeemed_by: uuid?, redeemed_dim: string?, redeemed_pos: [x,y,z]?, redeemed_at: <game time>? } ],
claims_quarantine: [ { reason, time, data: <original tag> } ]
```

- ISSUED records hold energy.
- REDEEMED records are tombstones: `stored`/`remainder` are kept for the audit trail but **count as zero**.
- Malformed entries are moved to `claims_quarantine` with their raw tag. They are never dropped.
- The section has its own schema version and migration chain, like the other stores.

### 3.3 Claim state transitions

All transitions run on the server thread and edit only F. There is no save point inside a transition.

| From | Event | To | Effects in F (one step) |
|---|---|---|---|
| — | loot roll for a cell with `stored > 0` or `mode ≠ BOTH`, no `claimRef` set by this removal | ISSUED | cache flushed; claim record created with the cell's `stored`, `remainder`, `mode`; cached storage set to 0; source block entity `claimRef := id`. The `Removed` event later deletes the source state (today's rule) |
| ISSUED | another loot roll in the same removal | ISSUED | none; the same `claimRef` goes on the drop |
| ISSUED | bind of a cell with `claimRef = id` | REDEEMED | destination state := claim values (clamped to capacity, excess logged); `redeemed_by/dim/pos/at` set |
| REDEEMED | bind of the cell named in `redeemed_by` | REDEEMED | none (idempotent) |
| REDEEMED | bind of any other cell with `claimRef = id` | REDEEMED | none; the cell starts empty in normal mode; one log line; action-bar message "This battery's charge was already claimed" |
| (unknown id) | bind with `claimRef = id` | — | none; empty normal cell; log; message "Unknown battery charge claim; placed empty" |
| ISSUED | operator `claims purge --state issued --confirm` | (deleted) | energy destroyed; FE logged |
| REDEEMED | operator `claims purge --state redeemed --confirm` | (deleted) | none (tombstone only) |
| (malformed) | load | QUARANTINED | raw tag kept in `claims_quarantine`; not redeemable |
| QUARANTINED | operator `claims restore <id> <stored> <mode> --confirm` | ISSUED | new ISSUED record with operator-given values; logged as an operator assertion (§4.2) |

**`claimRef` on a block entity.**
- Set from the item at placement (`setPlacedBy`, like `pendingOwner`) and saved in block-entity NBT.
- **Kept permanently**, also after redemption; replaced only when the cell issues a new claim on its next
  break.
- On every bind, the redemption check above runs, so a retry after any rollback is idempotent.
- Loot rolls on an *unbound* cell (broken before it first bound) put its existing `claimRef` on the drop
  without issuing anything.

**Removal without a drop.** Explosions whose drop roll fails, creative breaks, `/setblock … air`, `/fill`
replacement and other removals with no loot roll never call the loot function. The `Removed` event deletes
the state as today. If `stored > 0`, a WARN line records `Battery <id> at <dim> <pos> removed without a
drop: <n> FE lost`.

## 4. Energy conservation and crash semantics

### 4.1 Save boundaries

| Name | Content | Saved by |
|---|---|---|
| **F** | `nextech_device_state`: device states, claims, claim quarantine | vanilla saved data (in place) + NexTech last-known-good copy |
| **R** | `nextech_devices.dat`: registry (identity, owner, status) | the same, separately |
| **C** | region chunks: blocks, block-entity NBT (`claimRef`), containers | vanilla chunk saving (asynchronous I/O) |
| **E** | entity chunks: dropped item entities | vanilla entity storage |
| **P** | player data: inventories | vanilla player data |

**Nothing is atomic across these files.** After a crash, each loads independently from its own last
successful save. F, specifically, loads as one complete snapshot: the latest save, or (if unreadable) the
last-known-good copy, which is one save older.

### 4.2 The invariant

For a loaded F snapshot, let

```
E(F) = Σ stored over battery device-state records  +  Σ stored over ISSUED claims
```

REDEEMED tombstones, quarantined raw data and remainders are not counted. Charge remainders follow the same
rules but are below 1 FE.

1. **Transitions conserve E.** Take (state → ISSUED claim) and redeem (ISSUED claim → state) leave E unchanged.
   Grid charge and discharge change E by exactly the metered exchange, as today.
2. **Single holder.** Every transition is one server-thread step inside F, and F loads as one snapshot of
   some sequence of whole steps. So in any loaded F, a given quantum of energy is held by **at most one**
   record: a device state or one ISSUED claim.
3. **The other boundaries hold no energy.** C, E, P and R hold references only (`claimRef`, item components,
   device ids, owners). Rolling any of them back or forward changes which world objects point at a record,
   never how many records hold the energy.
4. **Hence no save order and no crash point can duplicate energy.** Redemption happens at most once per
   claim. Delivery is **not** exactly-once: some orders leave energy in F that no world object reaches. That
   energy is **stranded** and recoverable by an operator (§10).

**Exceptions: energy is lost, not stranded.**
- Both the F main file and its last-known-good copy are unreadable. Every device state and claim is lost,
  as all device state already is today. ERROR logged.
- An operator purges an ISSUED claim (`--confirm`, FE logged).
- An operator restores a quarantined claim with wrong values, or otherwise explicitly destroys or invents
  energy. `claims restore` is an operator assertion and is logged as such.
- A removal without a drop (§3.3). WARN logged.
- Rollback to an older F snapshot: energy exchanged since that snapshot is undone, as it is for all saved
  data today. This is ordinary crash rollback and is not counted as loss.

**No automatic pruning.** Device-state records are never deleted except by the existing `Removed` event and
by operator commands. A missing block or a missing registry record is not proof that a record is safe to
delete.

### 4.3 Crash and save-order cases

"Older" means that boundary's last save precedes the step.

| # | Situation | State after reload | Result |
|---|---|---|---|
| 1 | crash after take, before any save | source intact with its last saved energy; no claim; no item | normal rollback |
| 2 | take; F older, C and E saved | F: source state still holds the energy, no claim. C: block gone. E: item whose claim is unknown | item places empty (log). **S5**: energy in the state of a removed device |
| 3 | take; C older, F saved | block back; its state was deleted, so it starts empty; claim ISSUED; item present or not | no duplication. If the item wasn't saved: **S1** |
| 4 | take; E or P older, F saved | claim ISSUED, no item | **S1** |
| 5 | **break with no drop** | state deleted, WARN with FE | lost by design (§3.3) |
| 6 | **item never saved** (E/P never written after the drop) | claim ISSUED in F | **S1** |
| 7 | item moved, picked up or put away; any of E/P/C older | the item in an older place, in several places, or nowhere | copies compete; first redemption wins. None left: **S1** |
| 8 | placement started (block + `claimRef` set), crash before bind; C older | no block; item in hand if P was saved before the use | none. If P was saved after the use: **S1** |
| 9 | same; C saved, P older | block with `claimRef` *and* the item back in the inventory | whichever binds first redeems; the other gets nothing |
| 10 | **destination block saved, F rolled back** (redemption not in the loaded F) | block with `claimRef`; claim ISSUED | the bind redeems again: correct, nothing stranded |
| 11 | **F saved the redemption, destination chunk not saved** | claim REDEEMED to device D; D's block absent; item back if P older (places empty) | **S2**: energy in D's state record |
| 12 | **same item placed repeatedly, or copied** (creative stack, `/give`, `/clone` of a block with `claimRef`) | one redemption; the rest empty with a message | no duplication |
| 13 | **claim malformed** | QUARANTINED; item places empty | **S7** |
| 14 | **claim missing** (unknown id: another world, a purged claim, an older F) | item places empty | if the energy is still in a source state (row 2): **S5**; otherwise lost (purge) or rolled back |
| 15 | F main file unreadable → last-known-good copy | any row above, from one save earlier | no duplication |
| 16 | **world restored from a backup with mismatched F and item/chunk snapshots** | any combination of rows 2–14 | no duplication by §4.2; strands listed by `strand list` / `claims list` |
| 17 | operator reclaim (§10), F/P orders | see §10.4 | no duplication |

**Stranded classes:**
- **S1:** an ISSUED claim with no reachable item.
- **S2:** a REDEEMED claim whose destination device has no block.
- **S5:** a state record holding energy for a device whose block is gone.
- **S7:** a quarantined claim.

## 5. Status, PARTIAL and OVERSIZED

### 5.1 Status (evaluated in this order)

1. **OVERSIZED:** the group has more than 64 loaded cells.
2. **PARTIAL:** some member face looks at a position whose membership cannot be established without
   loading or binding. That is either:
   - a position in an unloaded chunk (`ServerLevel.isLoaded(pos)` false; this never loads), or
   - a loaded position holding a battery block that is not yet bound and ACTIVE (its registry owner is
     unknown).

   An OWNERSHIP_UNKNOWN cell next to a group does **not** make it PARTIAL: its state is known (it is not a
   member), so it is treated like any non-member neighbour.
3. **COMPLETE:** otherwise.

**When it is re-evaluated:**
- when a group's membership changes;
- when a chunk bordering a member loads or unloads (`BatteryBanks` keeps a chunk → members index);
- when a pending neighbour binds (it is marked dirty like any device).

### 5.2 Behaviour by status

| | COMPLETE | PARTIAL | OVERSIZED |
|---|---|---|---|
| Grid | one bank node; limits = min(sum of members, `BANK_MAX_RATE`) | one bank node over the **loaded** members | every cell its own node: today's per-cell storage and transfer |
| Inspection | "Battery bank — n cells: X / Y FE (Z%)", plus this cell's line | "Battery bank — **n loaded cells; more may be in unloaded chunks**: X / Y FE (Z%) **of loaded cells**", plus this cell | "**Battery group too large** (n loaded cells, limit 64): cells work separately", plus this cell's values as today |
| Laptop / `/nextech energy node` | bank row: "bank total" | bank row tagged *partial*: "loaded cells" | per-cell rows, each tagged *oversized group* |
| Gauges (`charge`) | bank level | loaded-members level | this cell's level (today) |
| `fault` block state | false | false | true (red light) |
| Comparator | bank level | loaded-members level (documented: a comparator outputs a number) | this cell's level (today) |
| Battery trigger on a member | bank totals | suspended (no observations); fresh baseline when COMPLETE | this cell's values (today's behaviour) |
| Battery condition on a member | bank totals | skipped: "condition unavailable (bank partly unloaded)" | this cell's values (today) |
| `BATTERY` action (per cell) | applies to the cell | applies to the cell | applies to the cell |
| `BATTERY_BANK` action | applies (§9) | skipped: "bank partly unloaded" | skipped: "battery group too large" |
| Player placement adjacent | allowed if the result is ≤ 64 known loaded cells | the same rule | refused (the known count is already > 64) |

OWNERSHIP_UNKNOWN cells behave like the OVERSIZED column for grid, gauges, comparator, triggers, conditions
and the per-cell action; `BATTERY_BANK` is skipped ("battery ownership unknown"); inspection says "**Ownership
unknown** (<reason>): works as a single battery until an operator resolves it"; `fault` is false and a
separate `unknown` diagnostic is shown in inspection and on the laptop (no block-state change).

Every status or membership change of a member's group resets the threshold baselines of rules watching that
member (§9), including OVERSIZED ↔ COMPLETE and a cell leaving or entering OWNERSHIP_UNKNOWN.

### 5.3 Placement (player)

Checked in `BatteryBlock.getStateForPlacement` (returning `null` refuses), server side, before the block is set:

1. The placer's group key: `(battery, KNOWN_OWNER(placer UUID))`. OWNERSHIP_UNKNOWN neighbours and
   neighbours of other keys are ignored (never counted, never merged).
2. Collect the face-adjacent loaded, bound battery cells with that key, and walk their groups through
   `BatteryBanks`, stopping at 65 cells.
3. **Refuse** if `1 + Σ distinct neighbouring groups' known loaded members > 64`, or if any neighbouring
   same-key group is OVERSIZED: "This battery bank is at its limit (64 cells)".
4. Otherwise **allow**, including next to a PARTIAL group, next to an unloaded chunk, or next to an unbound
   battery.
   - The new cell's group is PARTIAL if any rule of §5.1 applies to it.
   - An unbound neighbour is not counted, not merged and not assumed to share the placer's owner. It joins
     only after it binds, by its ownership provenance (§8).

A refusal keeps the item in the hand. `claimRef` is never written and the claim is untouched, because
redemption happens only at bind. Placement by non-players (commands, structures, other mods' placers) is not
checked; §5.4 applies.

**What phase 0 verified, and what it did not** (§14). Verified: an ordinary refused placement through the
server's real pipeline (`ServerPlayerGameMode.useItemOn` → `BlockItem.place`) leaves the stack unchanged,
count and components, in survival and creative, for an occupied target, an obstructed target and
`getStateForPlacement` returning null (the hook used here); `setPlacedBy` and `consume` run only after a
successful `placeBlock`. **Not verified, and acceptance requirements of the claims and groups phases (§12):**
claim-bearing placement (not built); client-side prediction and inventory resynchronisation after a refusal
decided only on the server (the client computes its own `getStateForPlacement` without the server's group
index); spawn protection; adventure-mode refusal.

### 5.4 Oversized groups: legacy and new

**Requirement.** Existing groups over 64 keep working as single cells, while *new* construction is limited
to 64.

**Distinguishing legacy groups from newly extended ones is not reliable with existing world data:**
- Registry `created` game times survive, but:
  - a registry repair (lost record) gets a new `created`;
  - `/clone` copies and re-placed cells get new ids and new `created`;
  - an F or R rollback can make the times inconsistent;
  - world game time is per world and is moved by backups.
- A "banks introduced at game time T" marker would still classify a legacy group extended by one new cell
  ambiguously.
- Anything stronger would need persistent per-group state, which this design rules out.

**Resolution: one deterministic rule.**
- *Any* group with more than 64 loaded cells is OVERSIZED and works as independent cells (§5.2).
- The limit on new construction is enforced at player placement (§5.3).
- Together these meet both requirements without telling old from new:
  - legacy groups and command-built groups keep today's per-cell behaviour with a visible diagnostic;
  - players cannot build past 64.
- This **supersedes** the earlier draft's "OVERSIZED = limits 0" for command-built groups, which would have
  disabled legacy infrastructure.

**Remaining effects** (accepted, documented):
- A player may extend the loaded part of a PARTIAL group (≤ 64 known) that later loads to more than 64. It
  then becomes OVERSIZED and keeps working as single cells. Nothing is disabled or lost; the diagnostic says
  why.
- A group of about 64 cells crossing chunk borders can switch between bank and OVERSIZED as different sets
  load. Each switch resets automation baselines, so no false triggers fire. The switch depends only on
  which chunks are loaded, never on their order.

## 6. `StorageBank`: allocation contract (lossless only)

### 6.1 Contract

- **Members:** `SimpleEnergyStorage`s of family `nextech:battery`, all **lossless** (charge and discharge
  efficiency = `PPM`).
  - `StorageBank` rejects a non-lossless member at construction: `IllegalArgumentException`, and the cell is
    then treated as its own node, logged.
  - This needs two read-only accessors on `SimpleEnergyStorage` (`chargeEfficiencyPpm()`,
    `dischargeEfficiencyPpm()`).
  - Lossy members are **not supported**. Supporting them later needs its own contract (grid-side vs
    stored-side energy, rounding, loss accounting); it is not attempted here.
- **Capacity bound:** the family declares `maxCellCapacity`. The family is accepted only if
  `64 × maxCellCapacity ≤ MAX_ENERGY` (static check at registration; battery: 6,400,000 FE).
  `stored()` and `capacity()` are then exact `long` sums.
- **Member limits:** `Lᵢ = member.chargeLimit()` or `dischargeLimit()`, which already include mode, rate
  (512), free room or stored energy (lossless: room in FE = network-side FE).
- **Rate limits, three levels.**
  1. *Per member:* `Lᵢ = member.chargeLimit()` / `dischargeLimit()`, at most the cell rate `BatteryBlockEntity.RATE`
     (512 FE/t) and further limited by mode and by free room / stored energy.
  2. *Sum of members:* `Σ Lᵢ`.
  3. *Bank maximum:* `BANK_MAX_RATE = MAX_CELLS × cellRate = 64 × 512 = 32,768 FE/t` each way, an explicit
     constant of the family (derived, not a coincidence of the sum), checked at family registration to be
     `≤ EnergyUnits.MAX_RATE` (2^40).

  **Decided (2026-12-13):** `BANK_MAX_RATE = 32,768 FE/t` is the aggregate cap for the whole logical bank in
  each direction, not an allowance per contact or per face; per-cell limits stay 512 FE/t; the bank obeys
  `EnergyUnits.MAX_RATE`. Constants checked in code (2026-12-13): `BatteryBlockEntity.RATE = 512`,
  `CAPACITY = 100,000`, `EnergyUnits.MAX_RATE = 2^40` (so 32,768 is far inside it), `MAX_ENERGY = 2^60`
  (64 × 100,000 inside it); no conflict. Phase 1 must re-verify them in a test before accepting the value.

  Bank limit: `L = min(Σ Lᵢ, BANK_MAX_RATE)`. Throughput grows with members only up to 64 cells; it can never
  grow further, because a group above 64 loaded cells is OVERSIZED and never forms a bank (§5.4). Values to
  re-verify when building phase 1: `BatteryBlockEntity.RATE` (512) and `CAPACITY` (100,000), `MAX_RATE`.
  For comparison (§1): one reinforced cable carries 4,096 FE/t, a breaker 1,024 FE/t by default, so the
  bank limit binds only when many separate connectors touch one bank. Cable and breaker limits are limits of
  those connectors and are documented separately; they are never part of the bank's storage limits.
- **Weights:**
  - charge: `wᵢ = capacityᵢ − storedᵢ` (free room);
  - discharge: `wᵢ = storedᵢ`.

  Members with `Lᵢ = 0` take no part.
- **Calls:** the grid reads `L` (charge) and `L` (discharge) once per tick, may route up to the charge limit
  in and up to the discharge limit out in the same tick, and then calls `charge(x)` with `1 ≤ x ≤ L` **or**
  `discharge(y)` likewise with the net, at most once per tick (netting, §7.2). `StorageBank` therefore only
  ever allocates a net amount; members never see the gross in and out. `StorageBank` splits the amount (§6.2) and calls `member.charge(aᵢ)` / `discharge(aᵢ)` for each
  `aᵢ > 0`.
- **Guarantees:**
  - `Σ aᵢ = x` exactly;
  - `0 ≤ aᵢ ≤ Lᵢ` (so each member call is valid);
  - the result depends only on the members' (id, Lᵢ, wᵢ) set, never on insertion order;
  - lossless, so stored energy changes by exactly `aᵢ` per member.

### 6.2 Algorithm

Input: the active members sorted by device id, each with `(Lᵢ, wᵢ)`; amount `x`.

```
rem := x;  A := active members
loop:
  W := Σ_{i∈A} wᵢ                      # ≤ Σ capacities ≤ MAX_ENERGY (§6.1)
  if W = 0: wᵢ := 1 for i ∈ A; W := |A|
  for i ∈ A: (qᵢ, rᵢ) := mulDivFloorRem(rem, wᵢ, W)     # rem·wᵢ = qᵢ·W + rᵢ
  C := { i ∈ A : qᵢ ≥ Lᵢ }
  if C ≠ ∅:
     for i ∈ C: aᵢ := Lᵢ; rem −= Lᵢ
     A := A \ C
     continue loop                      # at most |members| rounds
  for i ∈ A: aᵢ := qᵢ
  r := rem − Σ_{i∈A} qᵢ                  # 0 ≤ r < |A|
  give +1 to the r members of A with the largest rᵢ (ties: lower device id first)
  done
```

**Correctness:**
- Capped members get exactly `Lᵢ`.
- In the final round `qᵢ < Lᵢ`, so `qᵢ + 1 ≤ Lᵢ`.
- `Σ_{i∈A} qᵢ ≥ rem − |A| + 1`, so `r < |A|`.
- `rem ≥ 0` throughout: a capped member gets `Lᵢ ≤ qᵢ`, and `Σ qᵢ ≤ rem`.
- `rem ≤ Σ_{i∈A} Lᵢ` throughout: true at the start (`x ≤ L`), and each capped member removes exactly its
  `Lᵢ` from both sides. So the final round can always be completed.
- The loop ends because `A` shrinks every round that caps.
- Ordering depends only on device ids.
- Cost: O(n²) worst case, n ≤ 64.

### 6.3 Arithmetic safeguards

- **`mulDivFloorRem(a, b, c)`** (new in `EnergyMath`): `a, b ≥ 0`, `c > 0`.
  - Returns `q = ⌊a·b/c⌋` and `r = a·b − q·c`.
  - Uses the `multiplyHigh` fast path and a `BigInteger` fallback, like `mulDivFloor`.
  - `q ≤ a`, because `b ≤ c` here (wᵢ ≤ W), so `q` fits; `r < c ≤ MAX_ENERGY` fits.
- **Bounds:** `rem ≤ MAX_RATE` (2^40); `wᵢ ≤ W ≤ MAX_ENERGY` (2^60); the product can reach 2^100. That is
  why the helper is required: plain `long` multiplication is forbidden here.
- **Sums:** `Σ Lᵢ ≤ 64 · MAX_RATE < 2^47`, so plain addition; capped at `MAX_RATE` anyway. `Σ capacities`
  is bounded by the family check.
- **Remainder comparison** uses `rᵢ` directly (same `W` for all members in the round), so no division and
  no floating point.

### 6.4 Examples

| Case | Result |
|---|---|
| charge 1,200; room A 90,000, B 9,000, C 1,000; all `Lᵢ = 512` | round 1: q = 1,080 / 108 / 12 → A capped (512), rem 688. Round 2 over B, C (W 10,000): 619 / 68 → B capped (512), rem 176. Round 3: C 176. Total 1,200 |
| discharge 1,001; stored A 30,000, B 90,000 (`L` 1,000 each, for illustration) | W = 120,000. A: 1,001·30,000 = 250·W + 30,000; B: 1,001·90,000 = 750·W + 90,000. r = 1 → B (larger remainder) → 250 / 751 |
| discharge 1,000; A normal 50,000, B charge-only, C off | only A active, `L = 512` → the grid can ask at most 512 |
| charge with all members full | `L = 0`: the grid offers nothing; no call |

## 7. Grid topology lifecycle

### 7.1 Contact map

Per bank node:

```
contacts : Map<NodeRef, SortedSet<(memberPos, face)>>
```

`NodeRef` is the other node: a grid node id plus `EnergyWorld`'s node.

A **contact** exists for member position `p`, face `d`, neighbour node `n` at `p + d`, when all hold:
- `n` is a loaded, active node in `EnergyWorld`'s position index;
- `n` is not in the same bank (internal faces are never contacts);
- **reciprocal face acceptance:** the member accepts `d` and `n` accepts `d.opposite()` (`EnergyNodeHost.energyFace`, as `EnergyWorld.updateLinks` does today);
- the connector compatibility rule holds (devices connect to anything).

### 7.2 Edges

- **One logical edge per (bank, neighbour node) pair.**
  - `grid.connect(bank, n)` when `contacts[n]` goes from empty to non-empty.
  - `grid.disconnect(bank, n)` when it becomes empty.
  - The edge is created with `EnergyUnits.UNLIMITED` capacity, like every device link today.
- **No throughput multiplication.** A connector's limit is the total through the connector
  (`transferCapacity`). The bank's own limit is `StorageBank`'s `L`. Neither depends on the contact count,
  and there is never more than one edge per pair, so a connector touching a bank on three faces carries at
  most its own limit.
- **Neighbour is another bank** (always a different owner, or OVERSIZED cells): one edge between two
  DEVICE nodes. Storage never charges from storage, so nothing is transferred. Neither can use the other's
  energy.
- **Not a transparent relay, but netted same-tick pass-through** (corrected after phase 0, §14).
  - The bank is a DEVICE node: an output vertex fed by the source and an input vertex draining to the sink,
    with no arc between them. No path through the bank exists in the flow graph, so it never carries energy
    the way a cable does, and it never adds connectivity between connectors.
  - The solver may, in one tick, route energy *into* the bank (its charge side, only from producers'
    leftover) and *out of* it (its discharge side, to consumers), including on different external
    connections. It then applies only the net: one `charge(net)` or `discharge(−net)`. Today a single
    battery between two cable groups behaves exactly so (`StorageNettingTest`: producer 100 accepted,
    consumer 60 served, battery +40).
  - So a bank **may provide netted same-tick pass-through** across separate external connections. Per tick
    the energy that reaches the far side is at most `min(gross in, gross out)`, where gross in ≤ the bank's
    charge limit and gross out ≤ its discharge limit; both are bounded by member limits (rate, mode), by
    free capacity (in) and stored energy (out), and by `BANK_MAX_RATE` (§6.1). External connectors' own
    limits apply on each side as always.
  - With no stored energy (discharge limit 0) nothing is passed out; with no free capacity (charge limit 0)
    nothing is taken in (`StorageNettingTest`: empty battery → consumer gets 0; full battery → producer
    sends 0). A bank whose cells are all charge-only or all discharge-only passes nothing through.
  - Multiple contacts never create more storage operations or a higher limit: storage arcs exist per grid
    node, edges are one per neighbour pair, and the bank receives **at most one net storage operation per
    POWER phase**.
  - No solver change is needed or proposed: the existing per-node netting gives exactly these semantics
    when the bank is one storage node.

### 7.3 Changes

All changes happen in TOPOLOGY, in device-id order, so grid node ids come out the same every run.

| Change | Handling |
|---|---|
| cell added, no same-key neighbour group | new bank of 1: grid node created; contacts computed for its 6 faces |
| cell added, joins one group | member added; its own contacts added; the contact that existed *from the bank's other members to this cell* (if it was an OVERSIZED/foreign node) is removed |
| cell added, joins several groups | merge into the largest (ties: lowest member id). Contact maps are combined per `NodeRef`; for each `NodeRef` in both, one of the two grid edges is disconnected, leaving one. The absorbed banks' nodes are removed |
| cell removed | member removed (its storage leaves `StorageBank` at once); its contacts removed (edges whose set empties are disconnected); bank marked for a split check |
| split check finds k pieces | the piece with the lowest member id keeps the node; new nodes for the others, created in lowest-member-id order; contacts partitioned by member; edges re-created for the new nodes and removed from the old one where its set emptied |
| status becomes OVERSIZED | bank node removed (all its edges disconnected); every member becomes a per-cell node with today's `updateLinks` behaviour |
| OVERSIZED → COMPLETE/PARTIAL | per-cell nodes removed; one bank node created; contacts rebuilt from the members' faces |
| COMPLETE ↔ PARTIAL | no grid change (the loaded members are the same); display and automation behaviour changes only |
| neighbour node removed or replaced | `EnergyWorld` already marks neighbours dirty; that `NodeRef` is removed from every contact map; edges disconnected |
| neighbour's face acceptance changes | the neighbour is refreshed; the bank's contacts with it are recomputed |

**Work budget.** Shared by split checks and group walks: 4,096 member visits per tick (the same value as
`network.cableTraceBudgetPerTick`'s default).
- A bank whose split check is pending keeps its previous membership and node. It is never treated as larger
  than it was. A removed member's storage is still taken out at once, so energy stays exact; the only
  transient effect is that two pieces may share one node for a few ticks.
- Merges relabel the smaller group: amortised O(n log n).
- A walk at placement stops at 65.
- **Verification:** `EnergyWorld.verify()` gains checks:
  - no `NodeRef` appears twice;
  - every contact set is non-empty iff the grid has the edge;
  - every loaded battery is in exactly one group;
  - no group has two keys.

**No chunk loading anywhere:** positions are looked up in `EnergyWorld`'s index, statuses use `isLoaded`,
and the commands read records only.

## 8. Ownership, provenance and authorization

Phase 0 showed that a lost registry record is repaired **without its owner** (§1, §14). If the grouping key
were simply "the registry owner", cells of different former owners would all read as ownerless after such a
loss and could merge into one bank. Ownership therefore carries a **provenance**, and only known ownership
may group.

**Scope (N6).** Provenance applies to **every persistent device type** registered in the device registry:
batteries and every other energy device, laptops, servers, terminals, routers, switches, access points,
diagnostic devices and add-on types. Only batteries use it for grouping; for every type it decides who
`mayConfigure` and other owner checks see as owner (§8.8).

**Identity is not ownership.** The registry's identity rules (which host holds which device id, and with it
the device's persistent state in F) are unchanged by this section, except for item placement (§8.3 rule 6).
Recovering or transferring an identity never recovers or transfers ownership: ownership is decided only by
the evidence rules of §8.4 and by operator resolution (§8.6).

### 8.1 Provenance states

| State | Meaning | How a record gets it |
|---|---|---|
| `KNOWN_OWNER(uuid)` | owned by that player | created by an item placement whose placer is a real player (the fresh placement claim names the player, §8.3 rule 1); a missing record recovered from trusted, agreeing evidence (§8.4); operator resolution (§8.6) |
| `KNOWN_UNOWNED` | deliberately unowned | created without a real player and without copied identity: a fresh host with no device id and no placement claim (`/setblock`, `/fill`, an item placement by a non-player placer, including a Fabric `FakePlayer`); a missing record recovered from trusted, agreeing evidence; operator resolution |
| `OWNERSHIP_UNKNOWN` | the owner was lost or cannot be established | §8.5: repair without trusted evidence, conflicting evidence, an orphan reclaimed elsewhere, a copied identity loaded from block data (`/clone`, structures, a reappearing original) — **never** `KNOWN_UNOWNED` (decided), a legacy record without an owner (§8.9), a record quarantined and repaired from its host |

`OWNERSHIP_UNKNOWN` is an **explicit, stored, absorbing state** (B3): once R or F holds it, no automatic rule
changes it; only operator resolution (§8.6) does. It is distinct from *missing* or *malformed* evidence.
Provenance is otherwise write-once; there is still no feature that changes a known owner.

### 8.2 Effects

| Aspect | `KNOWN_OWNER(u)` | `KNOWN_UNOWNED` | `OWNERSHIP_UNKNOWN` |
|---|---|---|---|
| Grouping (batteries) | only with `KNOWN_OWNER(u)`, same family | only with `KNOWN_UNOWNED`, same family | **never**, not even with another unknown cell |
| Grid (batteries) | bank node (or single, if OVERSIZED) | bank node (or single) | single battery node, today's behaviour: its own storage only, no aggregation with anyone |
| `DeviceInfo.owner()` as seen by existing code | `u` | empty | empty (the record's `owner` field is cleared; earlier evidence lives in the conflict record, §8.7) |
| Configuration (`mayConfigure`) | owner or operator | operators only (as ownerless devices today) | operators only |
| Automation as source/target | existing owner check | operators' rules only | operators' rules only; a former owner's rules are skipped with "source not its owner's" (existing text) until resolved; `BATTERY_BANK` skipped ("battery ownership unknown") |
| Diagnostics | owner name | "unowned" | "ownership unknown" with the reason; listed by `/nextech device ownership list unknown` |
| Recovery | — | — | **none automatic**; operator resolution only (§8.6) |

Unknown ownership grants nothing: an unknown cell is never in anyone's `StorageBank`, never counted in anyone's
totals and never configured by a bank action. As a single battery it can be cabled like any battery today;
that is existing behaviour, not new access.

### 8.3 Snapshots, placement claims and confirmation

**Approved (2026-12-13):** the primary ownership snapshot is a `provenance` section in `nextech_device_state`
(F), keyed by the persistent device UUID; the registry record (R) keeps a redundant `owner_state`; three
states; unknown ownership never aggregates and never silently becomes `KNOWN_UNOWNED`; legacy devices without
reliable provenance are `OWNERSHIP_UNKNOWN`. Ownership provenance stays **internal** in the first
implementation (N5): `nextech-api` and `DeviceInfo` are not changed; the state is a field of the core
`DeviceRecord`, and `DeviceInfo.owner()` returns the owner only for `KNOWN_OWNER`.

Revision 1 compared three ways to close the crash window: a permanent owner snapshot in the block entity
(rejected: structure files and copies would carry it forever), F and R only (rejected: every crash with the
chunk saved before F/R loses the owner silently), and a short-lived placement claim confirmed against F on disk
(retained, below).

**Records.**
- **R:** `owner_state` (`KNOWN_OWNER`, `KNOWN_UNOWNED`, `OWNERSHIP_UNKNOWN`) and `owner` (present only for
  `KNOWN_OWNER`). Fallback fields, present only after a failed conflict write (§8.7): `prior_owner_state`,
  `prior_owner`, `evidence_status`. `DeviceInfo.owner()` returns `owner` only when `owner_state` is
  `KNOWN_OWNER`; fallback fields are never read as ownership.
- **F `provenance`:** `{ id, state, owner?, dim, x, y, z, placed_at?, origin, at }`. `origin` is `CREATED`,
  `RECOVERED`, `UNKNOWN_SET` or `RESOLVED`; `placed_at` is the placement claim's time for player-created
  devices; `at` is when the snapshot was written. Fallback fields, present only after a failed conflict write
  (§8.7): `prior` (the previous snapshot, verbatim), `prior_claim` (the host's claim, verbatim, when the host
  was loaded) and `evidence_status`. Fallback fields are never read as ownership. Positions are updated only
  by rule 7 below.
- **F `removed`:** `{ id, at }` tombstones (rule 4).
- **F `ownership_conflicts`:** §8.7.
- **C placement claim:** `nextech:placement_claim = { owner, dim, x, y, z, placed_at, id? }` in the block
  entity's saved NBT.

**Clock (N1).** Every time in this section (`placed_at`, `at`, tombstones, the trust window) is the
**overworld game time** (`server.overworld().getGameTime()`), a `long` that counts ticks and is saved in
`level.dat`. If it is unavailable (no server, no overworld: startup before levels exist, shutdown) or
negative, no claim is trusted, no tombstone is pruned, and no claim is created; a host that would need one
waits for its next bind. A stored time that is negative or missing makes its record malformed (§8.5).

**Rules.**
1. **Placement claim.** A host placed through an item (`BlockItem.place` → `setPlacedBy`) whose placer is a
   **real player** gets `{ owner: player UUID, dim, x, y, z, placed_at: now }`. A real player is
   `placer instanceof Player` and **not** `placer instanceof net.fabricmc.fabric.api.entity.FakePlayer` (the
   class is part of Fabric API, already a dependency; no new API and no trusted fake-player exception). A
   non-player placer — a `FakePlayer`, a non-player entity, or none — writes no claim, and the device is created
   `KNOWN_UNOWNED` (decided). This changes today's behaviour, in which `pendingOwner` is set for any `Player`,
   fake players included.
2. **Bind.** On `CREATED`, the record gets `KNOWN_OWNER(claim.owner)` (claim present) or `KNOWN_UNOWNED`
   (absent); R and the F snapshot are written in memory in the same tick. The claim is **kept** and gains
   `id`.
3. **Confirmation (B5, N2).** In `BEFORE_SAVE`, while NexTech already reads F back from disk (§1), it decodes
   the on-disk `provenance` section. That content is the previous save's, visible in the filesystem.
   - A live host's claim is confirmed only if the on-disk snapshot for `claim.id` exists, decodes, and
     **equals the claim exactly**: device UUID, state `KNOWN_OWNER`, owner UUID, dimension, x, y, z and
     `placed_at`. Then the host drops the claim (`setChanged`). A host loaded later is checked the same way
     against the most recent decoded set.
   - **Mismatch** (any field differs, or the snapshot is `OWNERSHIP_UNKNOWN`, or a different state): the claim
     **stays**; ownership becomes `OWNERSHIP_UNKNOWN` (R and F in memory); a conflict record (§8.7, reason
     `CONFIRMATION_MISMATCH`) keeps the on-disk F snapshot, the R record and the claim; operators see it in
     `ownership list conflicts` and must inspect it before resolving.
   - **Nothing confirms** when: the main file does not exist, fails to read or decode (a write in progress, a
     truncated file), the snapshot is absent, or only the known-good copy is readable. A failed or incomplete
     save never confirms a claim.
   - Claims of hosts whose ownership is already `OWNERSHIP_UNKNOWN` are never compared; they stay as evidence
     until an operator resolves the device, after which the next confirmation compares against the
     `RESOLVED` snapshot and drops the claim on a match **or** because the snapshot's origin is `RESOLVED`
     (an operator decision supersedes the claim; the claim is copied into the conflict record's audit first).
   - **Durability (N2)** here means *visible in the filesystem after the write*, not flushed to physical
     media. A power loss or OS crash (not a process crash) after confirmation can lose both the F write and,
     if the chunk was saved after the drop, the claim. Then the device repairs to `OWNERSHIP_UNKNOWN`. This is
     an accepted limitation.
4. **Removal tombstones.** When a device is removed (`Removed` event), F records `removed { id, at: now }` in
   the same step that deletes its state, and prunes it once `now − at > W`.
5. **Use of a claim at repair** (`REPAIRED`: the host's id is unknown to R and F has no explicit
   `OWNERSHIP_UNKNOWN` for it). The claim is trusted only if **all** hold:
   - well-formed (§8.5), with `id` present;
   - `claim.id` equals the host's id;
   - `claim.dim/x/y/z` equal the host's position;
   - F has no removal tombstone for that id;
   - **`0 ≤ now − placed_at ≤ W`** with `W = 72,000` ticks (B2). A claim dated in the future is never
     trusted.

   An untrusted but well-formed claim is not discarded: it is kept as evidence in a conflict record (reason
   `CLAIM_UNTRUSTED`, with the failed condition) and the result is `OWNERSHIP_UNKNOWN`.
6. **Item placement always creates a fresh identity (B6).** Every item-based placement (`BlockItem.place`,
   whatever the placer: a player's normal placement, creative pick-block with block data, another mod's
   placer that goes through `BlockItem.place`) clears, in `setPlacedBy` and before the first bind, any device
   id and any placement claim copied into the block entity from the item, then applies rule 1. The host binds
   as `CREATED` with a **fresh UUID**, and the new claim (real player) gains that UUID at bind; a non-player
   placement has no claim and is `KNOWN_UNOWNED` (rule 1). No copied id and no copied claim survives an item
   placement, so the copy never reaches the original's registry record or its registry-backed persistent state
   (the F entry keyed by the original's UUID: energy, laptop data, breaker state, …); it starts with that
   type's default state. Other block-entity data carried by the item is outside this rule and unchanged. The
   charged-item `claimRef` of §3 is a different field and is not cleared (its redemption rules already make
   copies harmless). (Today a copied id is kept and reconciled: `DUPLICATE_REASSIGNED` or
   `REPAIRED`. This is a deliberate production change for every device type in phase 2.)
   - Placement **not** through an item keeps today's identity rules: `/clone`, structure templates, other
     mods writing blocks with block-entity data. A host loaded with an existing id gets `UNCHANGED`,
     `ACTIVATED`, `REPAIRED`, `RECLAIMED_ORPHAN` or `DUPLICATE_REASSIGNED`/`TYPE_MISMATCH_REASSIGNED` as
     today; ownership follows §8.4–§8.5, never the copied data.
7. **Orphan reclaim elsewhere (B1).** The registry may still let a host at another position take over an
   `ORPHANED` record (`RECLAIMED_ORPHAN`, today's identity rule), and the device's persistent state in F
   follows the identity as today. **Ownership does not transfer.** In one step: the previous F snapshot and the
   previous R ownership are copied into a conflict record (reason `RECLAIMED_ELSEWHERE`, with old and new
   position); F's snapshot becomes `OWNERSHIP_UNKNOWN` at the **new** position (origin `UNKNOWN_SET`); R's
   `owner_state` becomes `OWNERSHIP_UNKNOWN` and its `owner` is cleared. An operator must resolve it.
   - The original host cannot remain a second active instance of the identity: an `ORPHANED` record is only
     reclaimed when its own chunk loaded without the host; if the original host reappears later (a chunk
     rollback), the record now lives elsewhere and is not orphaned, so the original gets
     `DUPLICATE_REASSIGNED` — a new id, and `OWNERSHIP_UNKNOWN` by §8.5. At most one live host holds an id at
     any time (the registry's existing invariant).
   - Reclaim at the **same** position (`ACTIVATED` of an orphaned record) is not a move: ownership is kept.

**The 7-step crash under these rules.** A player places a battery; it binds; R and F are written in memory;
the chunk is saved (for example on unload) with the claim; no autosave has run; the server crashes. After
restart R does not know the id → `REPAIRED`; F has no snapshot and no tombstone; the claim matches id and
position. Game time after restart is the value saved in `level.dat` at the **last** save — before the
placement — so `now − placed_at < 0` and the claim is **not** trusted (B2). Result: `OWNERSHIP_UNKNOWN`, with
the claim kept in a `CLAIM_UNTRUSTED` conflict record that names the placer, so an operator can resolve it in
one step. **Accepted (decided):** this sequence can leave a device unknown; there is no automatic trust
exception for it, and recovery requires operator resolution. (`level.dat` is written synchronously during a save, while F and R are written asynchronously:
`LevelStorageSource.saveDataTag` vs `DimensionDataStorage.scheduleSave`.)

**When a claim is trusted automatically.** When `level.dat` was saved after the placement but F does not hold
the snapshot: the asynchronous F write of that save did not complete before a crash, or F was later restored
from its known-good copy. Then `0 ≤ now − placed_at ≤ W` and the claim recovers the owner.

**Copies under these rules.**
- Item placement (pick-block, normal items, other item-based placers): fresh UUID, fresh claim for the
  placer (rule 6). Nothing copied survives.
- `/clone`, structures, reappearing originals with an id held elsewhere: `DUPLICATE_REASSIGNED` → new id,
  `OWNERSHIP_UNKNOWN` (§8.5); any copied claim is evidence only (its id is not the new id).
- A copy whose id is unknown to R (original removed, or R lost) at another position: the claim's position does
  not match → untrusted; F's snapshot is position-checked → `OWNERSHIP_UNKNOWN`.
- A copy at the original's exact position after removal: rejected by the tombstone within `W`, by age after.

**Precise limitation (residual).** If, within `W`, (a) a non-item copy carrying an unconfirmed claim (made
with `/clone` or a structure while the device was younger than about two autosaves) is placed at the
original's exact position after the original was removed, (b) a crash loses the removal (F not saved since),
and (c) `level.dat` was saved after the claim's placement, then no persisted fact distinguishes the copy from
the original, and it is recovered with the original's owner. This is the same ambiguity the device identity
itself has after such a rollback (the copy also takes the original's id and energy state).

**Other residual limits.** F and R both lost after confirmation → `OWNERSHIP_UNKNOWN`. A device whose chunk
stays unloaded keeps an unconfirmed claim in C; after `W` it is no longer trusted, by which time F normally
holds the snapshot.

### 8.4 Evidence and conflict resolution

Sources, each checked for its own trust conditions first:

| Source | Trusted when |
|---|---|
| R `owner_state` (redundant) | the record exists and decodes, and `owner_state` agrees with `owner` (`owner` present iff `KNOWN_OWNER`) |
| F snapshot (primary) | decodes, its id is the record's id, and its position equals the record's position (at repair: the host's position) |
| Placement claim | only at repair, under §8.3 rule 5 |

Decision, in order:

1. **Explicit `OWNERSHIP_UNKNOWN` in R or F** (well-formed) → `OWNERSHIP_UNKNOWN`. Absorbing (B3): no other
   source overrides it, and backfill writes `OWNERSHIP_UNKNOWN` into the other store, never a known state. If
   the other store holds a **known** value (a crash split the two writes), that value is evidence: it is first
   recorded in a conflict entry (reason `UNKNOWN_PROPAGATED`), then overwritten (§8.7 ordering; if the entry
   cannot be written, the §8.7 fallback applies, and if that fails too the store is left unchanged).
2. **Malformed sources** (N3) are treated as **absent**: their raw data is quarantined in the file's existing
   quarantine, an ERROR is logged, and the device is listed by `ownership list quarantined`. A malformed source
   never yields `KNOWN_UNOWNED` and never counts as explicit `OWNERSHIP_UNKNOWN`.
3. **An F snapshot whose position differs** from the record's (or host's) position is not absent but
   disagreeing evidence → `OWNERSHIP_UNKNOWN`, conflict record (`POSITION_MISMATCH`). Positions change only by
   §8.3 rule 7, which writes F and R in the same tick; if their saves split, the next load sees the mismatch
   and fails closed. (`DeviceRegistry.relocate` has no production caller today; a future caller must update the
   F snapshot's position in the same tick, or the device fails closed the same way.)
4. Remaining trusted known values:

| Trusted known values | Result |
|---|---|
| all agree on `KNOWN_OWNER(u)` | `KNOWN_OWNER(u)`; the missing stores are written with it (origin `RECOVERED`) |
| all agree on `KNOWN_UNOWNED` | `KNOWN_UNOWNED`; the same |
| exactly one present (R with F missing; F at repair; a trusted claim at repair) | that one; the same |
| any two disagree (different owners, or owner vs unowned) | `OWNERSHIP_UNKNOWN`; conflict record (`EVIDENCE_DISAGREES`) with every value; ERROR logged; no aggregation |
| none (all missing or malformed) | `OWNERSHIP_UNKNOWN` |

No file wins by precedence. A disagreement means corruption, editing or a crash between split writes, and is
resolved only by an operator (§8.6).

The **consistency pass at load** applies these rules to every registry record (R and F only; claims are seen
when their hosts load): backfills a missing F snapshot from R (never a known state over an explicit unknown),
writes conflicts, and never creates known ownership from nothing.

### 8.5 When ownership becomes `OWNERSHIP_UNKNOWN`

| Cause | Conflict record |
|---|---|
| repair with no trusted evidence (§8.4 "none") | only if some evidence existed but was rejected (`CLAIM_UNTRUSTED`, malformed sources are reported in quarantine) |
| evidence disagrees, or F position mismatch | `EVIDENCE_DISAGREES` / `POSITION_MISMATCH` |
| confirmation mismatch | `CONFIRMATION_MISMATCH` |
| orphan reclaimed elsewhere | `RECLAIMED_ELSEWHERE` |
| a host loaded from block data with an id held elsewhere (`DUPLICATE_REASSIGNED`) or of another type (`TYPE_MISMATCH_REASSIGNED`): `/clone`, structures, a reappearing original | `COPY_REASSIGNED` when a copied claim or a previous snapshot existed; otherwise none |
| explicit unknown in one store, known value in the other (§8.4 step 1) | `UNKNOWN_PROPAGATED` |
| legacy record without an owner (§8.9) | none |
| a quarantined registry record repaired from its host | none (the raw record stays in R's quarantine) |

In every case R's `owner` is cleared, R's `owner_state` and F's snapshot become `OWNERSHIP_UNKNOWN`, and any
earlier evidence is first copied into the conflict record. Item placements never reach this table: they are
`CREATED` (§8.3 rule 6).

### 8.6 Operator resolution (N4)

| Command | Effect |
|---|---|
| `/nextech device ownership list [unknown\|conflicts\|quarantined] [--near <pos> <radius>] [--page <n>]` | records with provenance and reason; reads R and F only; 20 per page |
| `/nextech device ownership show <device>` | the R record and F snapshot including their fallback fields, every conflict entry of the device with all preserved evidence, every quarantined conflict entry or evidence part that names the device, the evidence status (§8.7) and whether each item is confirmed on disk; marks every open entry and any fallback evidence as **inspected** by this operator |
| `/nextech device ownership resolve <device> owner <player> --confirm` | `OWNERSHIP_UNKNOWN` → `KNOWN_OWNER(player UUID)` |
| `/nextech device ownership resolve <device> unowned --confirm` | `OWNERSHIP_UNKNOWN` → `KNOWN_UNOWNED` |
| `/nextech device ownership resolve-area <from> <to> owner <player>\|unowned [--confirm]` | the same for up to **256** `OWNERSHIP_UNKNOWN` records located in the box, in id order; without `--confirm` a dry run listing them (paged); records with an **open conflict** are skipped and listed — they must be resolved one by one |

Rules:
- Level 2 only. Records only: nothing is loaded, no chunk is force-loaded.
- Implemented syntax (phase 2): Brigadier has no `--flags`, so `--confirm` is the literal last word `confirm`
  (`… resolve <device> owner <player> confirm`); without it the command is a dry run. `list` takes the filter and a
  page number; `--near` was not built. The `claims` and `strand` commands do take `--confirm` as written.
- **Players are resolved to UUIDs.** `<player>` accepts a UUID, or a name looked up in the server's existing
  profile cache (`server.getProfileCache()`; online players first). An unknown or ambiguous name is refused;
  the stored value is always the UUID.
- **Inspection before resolution.** `resolve` is refused for a device with any open conflict entry (or
  fallback evidence, §8.7) not yet `show`n by the resolving operator ("inspect the conflict first"), including entries
  added after the last `show`.
- `resolve` is refused for any state other than `OWNERSHIP_UNKNOWN`. It writes R and the F snapshot (origin
  `RESOLVED`) in the same tick, closes **all** open entries of the device with one audit (§8.7), never moves
  energy and marks the device dirty (a battery is regrouped in phase 4).
- Every resolution is logged (operator, device, old and new state, conflict id).

### 8.7 Ownership conflict records (B4)

**Storage.** A new F section `ownership_conflicts`, keyed by device UUID:

```
{ id: uuid, dim, x, y, z,
  conflicts: [ { seq: int, reason: EVIDENCE_DISAGREES|POSITION_MISMATCH|CONFIRMATION_MISMATCH|
                 RECLAIMED_ELSEWHERE|CLAIM_UNTRUSTED|COPY_REASSIGNED|UNKNOWN_PROPAGATED,
                 detected_at: <overworld game time>, last_seen_at, seen: int, detail: string (≤ 256 chars),
                 f_evidence: <F snapshot tag>?, r_evidence: <R ownership tag>?, claim: <claim tag>?,
                 status: OPEN|RESOLVED, inspected_by: [uuid]?,
                 resolution: { operator: uuid, at, result: <state + owner?> }? } ] }
```

- **Ordering.** Evidence is **copied into the conflict entry before** any ownership evidence is changed; then,
  in the same F step, F's snapshot becomes `OWNERSHIP_UNKNOWN`, and R's `owner_state` is set to
  `OWNERSHIP_UNKNOWN` (owner cleared) in memory in the same tick. Nothing in a conflict entry is ever
  overwritten; only `last_seen_at`, `seen` and `inspected_by` are updated.
- **Crash orders.** F saved, R not → F's explicit unknown absorbs and R's known value is recorded as
  `UNKNOWN_PROPAGATED` evidence before it is cleared (§8.4 step 1); R saved, F not → R's explicit unknown
  absorbs and F's on-disk snapshot is recorded the same way before it is overwritten; neither → detected again
  at the next load. In no order does known ownership come back automatically.
- **Deduplication.** A detection is a duplicate of an existing **open** entry of the same device if and only if
  the reason, the position, and the canonical encodings of all three evidence parts (F, R, claim; absent
  counts as absent) are identical. A duplicate updates that entry's `last_seen_at` and `seen` (saturating) and
  adds nothing else. Any materially different evidence — another claim, another snapshot, another position —
  creates a **new** open entry; entries are never merged. Repeated loads and saves of an unchanged conflict
  therefore add nothing (and an explicit unknown absorbs most re-detection anyway, §8.4 step 1).
- **Limits.**
  - Evidence: each part at most 1 KiB encoded; a larger part is not truncated but stored as a reference to an
    entry in F's existing quarantine (kept indefinitely, DATA_SYSTEM.md §6).
  - **Open entries are never pruned, discarded, overwritten or merged**, by any limit. There is no hard cap on
    open entries per device; more than 8 open entries on one device logs a WARN and is shown in `ownership
    list conflicts`. New open entries for an unknown device arise only from distinct identity events
    (another reclaim elsewhere, a split write), because explicit unknown absorbs everything else.
  - **Resolved history:** at most **8 resolved entries per device**; the oldest resolved entries beyond 8 are
    pruned. This limit never touches open entries.
  - **65,536 devices is a soft cap** on devices that hold only resolved history: above it, the devices whose
    entries are all resolved are pruned oldest-first until the count is back under the cap. Devices with an
    open entry are never pruned and may take the total above 65,536; that is logged as a WARN and reported at
    server start. It is not a hard cap on open conflicts.
- **Evidence status and durability.** Every transition to `OWNERSHIP_UNKNOWN` that overwrites existing
  evidence ends in exactly one of three outcomes, recorded as `evidence_status` and shown by `ownership show`
  and `ownership list conflicts`:

  | Outcome | Where the evidence is | Ownership | Listed as |
  |---|---|---|---|
  | **`RECORDED`** | a conflict entry in F's `ownership_conflicts` (normal path) | `OWNERSHIP_UNKNOWN` in R and F | "conflict recorded" + on-disk status |
  | **`FALLBACK_RETAINED`** | fallback fields in the R record and the F snapshot themselves (below) | `OWNERSHIP_UNKNOWN` in R and F | "conflict not recorded; evidence retained in the records" + on-disk status |
  | **`NOT_RETAINED`** | only where it already was (F's snapshot is **left unchanged**) and in the server log | `OWNERSHIP_UNKNOWN`: R is set unknown anyway (fail closed) and saved by the next save; an in-memory override marks the device until the read-back finds R unknown on disk | "evidence not recorded; ownership unknown" (+ "not yet confirmed on disk") |

  **Durability, stated exactly.** `RECORDED` and `FALLBACK_RETAINED` are changes to in-memory saved data. They
  are written by the same mechanism as everything else in R and F: vanilla's asynchronous save, in place, plus
  NexTech's verified last-known-good copy (§1, §4.1). Until a later save has written them and NexTech's
  read-back at the following `BEFORE_SAVE` has decoded them from the main file, they are **not durable**: a
  crash before then loses them, and the crash orders above apply. `ownership show` reports each item as
  "pending (in memory)" or "confirmed on disk at <time>", using the same read-back as claim confirmation
  (§8.3 rule 3); no new persistence mechanism is added. `NOT_RETAINED` evidence is never durable (it is only
  in the server log); its unknown state in R is durable once a save has written R and the read-back found it.

  **Shared failure modes.** The fallback fields in F live in the same file (`nextech_device_state`) as the
  conflict entries, and are written in the same save: a failed or lost F write loses both, and an unreadable F
  falls back to the same known-good copy for both. The fallback therefore protects against failures **in
  building or adding a conflict entry**, not against loss of the F file. The fallback fields in R live in a
  different file (`nextech_devices.dat`) with its own save and known-good copy, so R's own previous evidence
  (`prior_owner_state`, `prior_owner`) survives a lost F write and vice versa; R does not carry a copy of F's
  evidence.

- **Failure to record a conflict** (an evidence part that cannot be encoded even as a quarantine reference, a
  failure adding the entry or the quarantine reference, a malformed existing conflict section, or any
  exception in the conflict code) → **`FALLBACK_RETAINED`**, in this order, in the same server tick:
  1. Copy first, overwrite after: F snapshot gets `prior` = the previous snapshot tag verbatim (a raw NBT copy,
     no re-encoding), and `prior_claim` = the host's claim tag verbatim if the host is loaded and has one; R
     gets `prior_owner_state` and `prior_owner` = its previous values. Existing fallback fields are never
     overwritten: if a device already holds them, the new evidence is not stored inline and the outcome is
     `NOT_RETAINED` for this event (logged with the event's evidence in the server log).
  2. Then set `evidence_status: FALLBACK_RETAINED` and the failure reason in both, set both states to
     `OWNERSHIP_UNKNOWN`, and remove R's `owner` (its value is now in `prior_owner`).
  3. Log an ERROR naming the device, the reason and the failure.
  The claim also stays in the block entity itself (C) as long as the device is unknown (§8.3 rule 3), which is
  an independent third copy of that part of the evidence.
- **Failure of the fallback as well** (an exception while copying into the fallback fields) →
  **`NOT_RETAINED`** (implemented, phase 2): the evidence is written to the server log (ERROR); F's snapshot,
  whose content could not be copied, is **not** overwritten; R's state **is** set to `OWNERSHIP_UNKNOWN` (its
  owner cleared) anyway, so the device fails closed, and R is saved by the next save like any change. An
  in-memory override (`ownership list conflicts`: "evidence not recorded") stays until the read-back in
  `BEFORE_SAVE` finds R's entry `OWNERSHIP_UNKNOWN` on disk. Once R is on disk, its explicit unknown absorbs
  F's unchanged known snapshot at the next load (recorded then as `UNKNOWN_PROPAGATED`).
  **Durability limitation:** until that save, the unknown state exists only in memory. A crash before it
  loads the previous R, i.e. the state before the event (a rollback, as for every unsaved change); then every
  cause is detected again from the unchanged evidence (disagreement, F position mismatch, confirmation
  mismatch, an orphan reclaimed elsewhere, a store already holding explicit unknown) and fails closed again.
  No path turns the device into a *new* known owner because evidence retention failed.
  **Residual risk:** if F is also lost (both files unreadable and the known-good copy too old) before R's
  unknown was saved, an orphan reclaimed elsewhere could show R's previous known owner at the new position
  with nothing to contradict it. This needs a conflict-code failure, a fallback failure, a crash before the
  next save and the loss of F together; it is logged when the first two happen.
- **A failure of the file save itself** (disk error) is vanilla's: the save is logged as failed; the in-memory
  entries and fallback fields stay in memory and are written by the next save; nothing written by the failed
  save is reported as confirmed on disk; if the server stops first, the crash orders above apply.
- **No evidence failure ever restores or infers a known owner.** In all three outcomes the device is
  `OWNERSHIP_UNKNOWN` until an operator resolves it after `show`; fallback fields and quarantined data are never
  read as ownership.
- **Discovery.** `ownership list conflicts` lists every device that has an open conflict entry, fallback fields
  (`evidence_status` in R or F), a `NOT_RETAINED` override in this session, or a quarantined conflict entry or
  evidence part naming it. It reads R and F in memory and the quarantine lists; it does not depend on the
  conflict section being readable.
- **Resolution with fallback evidence.** `resolve` (after `show`) writes the new state and moves the fallback
  fields of both records into a resolved conflict entry when the conflict section is usable; otherwise it keeps
  them, marked `resolved` with the audit, so that evidence is never dropped by resolution.
- **Corruption.** A stored conflict entry that fails to decode is moved to F's quarantine (raw data kept,
  ERROR logged) and listed with its device id. Quarantining it **does not change** the device's ownership state:
  R and F are not touched, an `OWNERSHIP_UNKNOWN` device stays unknown, and nothing is recovered automatically.
  (A device whose quarantined entry was resolved history may be known; it stays as resolved.)
- **Retention.** Open entries until an operator resolves the device. Resolved entries keep their evidence and
  the resolution audit until pruned by the resolved-history limits, or until the device is removed (`Removed`
  deletes the device's conflict entries with its state); every resolution is also in the server log.
- **Inspection:** `ownership show` (§8.6).

### 8.8 Effects on existing owner checks, all device types (N6)

For existing code, `OWNERSHIP_UNKNOWN` is exactly today's ownerless device: `DeviceInfo.owner()` is empty.
Today a repaired record is already ownerless, so no owner-gated code sees a new case. The owner-reading code
(2026-12-13: `Automations`, `NexTechCommands`, `DiagnosticDeviceBlock`, `EnergyInspection`,
`LaptopBlockEntity`, `LaptopState`, `NetworkAnalyzerItem`, `ServerBlockEntity`, `DeviceManagerApp`,
`EnergySurvey`, `NetworkConfigApp`, `RedstoneAutomationApp`, `Site`, `ServerControls`, `LaptopScreenPayload`)
therefore keeps its behaviour:
- owner-only actions (configuration, automation sources and targets, laptop and server owner features, network
  configuration, "your devices" lists) become operator-only for unknown devices, as for ownerless ones;
- functions that do not read the owner (energy flow, routing, messaging, redstone, persistence of the device's
  own state) are unaffected;
- the difference from `KNOWN_UNOWNED` matters only for battery grouping and for operator diagnostics.

Phase 2 must check each listed file for any code that treats "no owner" as "anyone may" (none known) and list
the result in its review.

### 8.9 Migration of existing records (decided)

- Records with an owner → `KNOWN_OWNER(owner)`; the F snapshot is written by the consistency pass (origin
  `RECOVERED`).
- Records **without** an owner → `OWNERSHIP_UNKNOWN` (stored explicitly), never `KNOWN_UNOWNED`: the data cannot
  tell a deliberate command placement from an earlier repair. Existing behaviour is unchanged (both are
  ownerless to existing code); legacy unowned batteries work as single batteries until resolved.
- Legacy hosts carry no placement claim. Nothing is guessed from creation times, positions or neighbours.

### 8.10 Other rules

- **Adjacent cells of other keys, or unknown cells,** show their outer casing at the shared face, a visible
  seam. Inspection notes "next to a battery of another owner" or "next to a battery of unknown ownership".
  They connect only as separate nodes (§7.2), so neither can charge from, discharge through, or be counted in
  the other.
- **Charged items are bearer items.** Placing one is an item placement: fresh UUID, the placer becomes the
  new cell's owner (§8.3 rule 6). The charged-item claim's `source_owner` is informational (operators only). A
  charged-item claim UUID grants nothing but one redemption into one placed cell. (The *placement claim* of
  this section and the *charged-item claim* of §3 are different things.)
- **Provenance changes** (repair, unknown, operator resolution) mark the cell dirty and regroup it: the bank
  splits or joins by key, and **no energy moves** between member states.
- **Authorization** (existing `mayConfigure`: owner, or operator now):

| Operation | Rule |
|---|---|
| sneak-use mode, Device Manager, `BATTERY` action | per cell, unchanged |
| `BATTERY_BANK` action, laptop "Set whole bank" | the actor (automation owner, or laptop user) must pass `mayConfigure` for **every** member at run time; otherwise skipped with "bank has cells you may not configure". Members share one key, so for an owned bank this means: the owner, or an operator |
| `KNOWN_UNOWNED` bank | only operators pass `mayConfigure` (no owner to match), exactly as for ownerless devices today |
| `OWNERSHIP_UNKNOWN` cell | never in a bank; per-cell operations: operators only |
| conditions and triggers | the existing source check (`mayConfigure` on the member) applies, unchanged |
| operator recovery and resolution commands | level 2 |

A player cannot use another player's battery: it never joins their group, so it isn't in their
`StorageBank`, isn't counted in their totals, and can't be a member their bank action configures. This holds
after registry loss too, because lost ownership is `OWNERSHIP_UNKNOWN`, which groups with nothing.

## 9. Automation and UI

- **References stay member ids.** Rules store a member device id as source or target, never a bank.
- **Totals once per bank per tick.** In SYNC after POWER, `EnergyWorld` computes each bank's totals at most
  once, and only for banks that have a watched member or a mirror to update.
- **Trigger observation.**
  - For each watched member: `batteryObserved(memberId, stored, capacity)` with the values that §5.2 gives
    its status (bank totals, per-cell values for OVERSIZED, or none for PARTIAL).
  - A rule watches exactly one id, so it is evaluated at most once per tick.
  - Two rules on two members are two rules.
  - The per-battery call in `BatteryBlockEntity.mirror` is removed (moved into the per-bank pass).
- **Baselines.** Any change in a watched member's group (merge, split, member unload or load, status change)
  clears that rule's edge state, so the next observation is a fresh baseline and never a crossing.
- **Conditions** resolve the member to its current group when the action runs and use §5.2.
- **Actions:**
  - `BATTERY` is unchanged (one cell).
  - `BATTERY_BANK` (new kind; target = member id; carries a `StorageMode`): resolve the member's group at
    execution. It requires the member to be live, status COMPLETE, and authorization over every member (§8).
    Then each member's `setMode` is called. Result text: "bank of 6 cells set to charge only" or "bank
    already charge only".
  - Automation schema: version bump with a new action kind only; older data is unchanged.
- **Wording.** Every number says what it describes:
  - "this cell: 71,000 / 100,000 FE";
  - "bank (6 cells): 412,000 / 600,000 FE";
  - "loaded cells (6; more may be unloaded): …";
  - "oversized group: this cell …".
- **Laptop.**
  - The Energy app and Device Manager list banks with their members.
  - Per-cell controls ("Set this cell") and the whole-bank control ("Set whole bank", shown only when
    COMPLETE and authorized) are separate and labelled.
  - The Automate app offers "Battery (this cell)" and "Battery bank" as distinct actions.
- **Sneak-use and the Device Manager's mode control** stay per cell.
- **Visuals** (summary; detailed in the visual phase).
  - The block state holds six boolean face flags (true = joined to a same-bank member), `charge` and `fault`; the
    client's `BatteryModel` draws from the states of a cell and the 8 cells around each open face:
    - one frame around every flat surface of a bank, also around steps and inner corners;
    - one energy window per side surface, whatever its size, with the energy standing level across the bank;
    - one lid per top surface, a terminal at its corners, an inlay that lights up when energy reaches the top layer;
    - a red ring in every window and lid when OVERSIZED.
  - Flags are display mirrors, never authoritative. Old chunks without them load with defaults (open).

## 10. Operator recovery

All commands need permission level 2, read only F and R (never load chunks), print exact FE amounts, and log
the operator, ids, FE and decision.

### 10.1 Device-energy classification

For a device-state record with `stored > 0`:

| Class | Evidence (no loading) |
|---|---|
| **LIVE** | `DeviceManager.liveHost(id)` present |
| **ORPHANED** | either the registry record's status is `ORPHANED` (set when its chunk loaded without the host, or by a conflict), **or** a known location (registry location, a REDEEMED tombstone's `redeemed_pos`, or a claim's `source_pos`) is in a **currently loaded** chunk and the block entity there does not hold this id |
| **DORMANT** | everything else: a registry record with status DORMANT or ACTIVE-but-unloaded; **no registry record at all**; a known location in an unloaded chunk; no known location |

- A missing registry record alone is DORMANT, never ORPHANED.
- When classification would need loading a chunk, the case stays DORMANT and the listing says which chunk
  would have to be loaded to decide. An operator who loads it normally (for example by going there) turns
  the evidence into ORPHANED or LIVE on the next listing.

### 10.2 Commands

| Command | Effect |
|---|---|
| `/nextech energy claims list [issued\|redeemed\|quarantined] [--older-than <days>]` | lists id, state, FE, mode, source id/position/owner, issued age, destination if redeemed |
| `/nextech energy claims show <claim>` | one record, or the raw quarantined tag |
| `/nextech energy claims give <claim> <player>` | ISSUED only: a new claimed item carrying this claim id. Safe in every case: all copies compete for one redemption |
| `/nextech energy claims restore <quarantined> <stored> <mode> --confirm` | creates an ISSUED claim from operator-read values; prints the FE created; logged as an operator assertion |
| `/nextech energy claims purge --older-than <days> --state issued\|redeemed` | dry run: prints count and FE. With `--confirm`: deletes. ISSUED purges destroy that FE (logged) |
| `/nextech energy strand list` | state records with energy that are not LIVE, with class, evidence, location, last seen, and the chunk that would decide |
| `/nextech energy strand reclaim <device> [--uncertain] --confirm` | §10.3 |

### 10.3 `strand reclaim`

1. Refuse if the record is LIVE.
2. Refuse if it is DORMANT, unless `--uncertain` is given. With `--uncertain`, print the uncertainty (why it
   is DORMANT, which chunk would decide) and still require `--confirm`.
3. Refuse if the record has a `reclaimedInto` marker (already reclaimed).
4. ORPHANED requires `--confirm`.
5. In one F step:
   - create an ISSUED claim (`stored`, `remainder`, `mode`, `source = device`);
   - set the device's state to `stored 0, remainder 0`, keeping its mode;
   - add `reclaimedInto: <claim>`.
6. Give the operator the claimed item.
7. Log device id, FE, claim id, class, `--uncertain`, operator.

If the device later loads (it was merely unloaded), it has 0 FE, and inspection shows "charge reclaimed into
claim … by an operator". No duplication is possible: the energy moved within F. The worst outcome of a wrong
DORMANT reclaim is that a cell's energy sits in an operator's item, which is why it needs `--uncertain`.

### 10.4 Reclaim and F/P save orders

| Order | Outcome |
|---|---|
| neither saved | nothing happened |
| F saved, P older | claim ISSUED, item gone → **S1**; `claims give` again |
| P saved, F older | operator holds an item with an unknown claim (places empty); the state still holds the energy → reclaim again |
| both saved | done |

### 10.5 Procedure

1. Run `strand list` and `claims list issued`. The server-start log line gives the counts.
2. **ORPHANED records** (S2/S5): `strand reclaim <id> --confirm`, then hand the item to the owner
   (`source_owner` / registry owner).
3. **DORMANT records:** load the chunk the listing names by normal means, then list again. Use
   `--uncertain` only when that is impossible.
4. **S1** (ISSUED claims whose items are lost by the owner's account): `claims give`.
5. **S7:** `claims show`, then `claims restore` with the values read from the raw data.

## 11. Implementation phases

Each phase is reviewed and accepted before the next. Since 2026-12-22
(user's decision) a change runs only the tests it touches, not the full regression; phases 1–7 ran it in full.

| Phase | Content | Depends on | Acceptance |
|---|---|---|---|
| **0. Confirm facts** | **done** (§14): owner repair behaviour, storage netting, refused placement | — | recorded in §14; test-only changes |
| **1. `StorageBank` + `mulDivFloorRem`** (core) | allocation, lossless check, efficiency accessors, `BANK_MAX_RATE` | the bank rate cap confirmed (§15) | unit and property tests (§12 A) |
| **2. Ownership provenance** (all device types) | R `owner_state` + migration (§8.9); F `provenance`, `removed` and `ownership_conflicts` sections (§8.3, §8.7); placement claim, exact confirmation, tombstones, overworld clock (§8.3); fresh UUID on item placement (§8.3 rule 6); orphan reclaim elsewhere → unknown (rule 7); evidence rules and absorbing unknown (§8.4–§8.5); consistency pass; ownership commands (§8.6); owner-check review of §8.8; diagnostics | this revision approved; `W` checked against the autosave interval | §12 I, including the F provenance scan benchmark (I 6) and the required cases (I 10) |
| **3. Claims** | component, loot function, `claimRef`, F claims section with quarantine, redemption at bind, drop-less loss log, tooltip | — (independent of 1 and 2) | §12 B and crash harness §12 C, including the placement items not verified in phase 0 (§5.3) |
| **4. Groups, status and grid** | `BatteryBanks` keyed by provenance, bank nodes, contact maps, PARTIAL/OVERSIZED, unknown-ownership isolation, placement check, budget, `verify()` | 1 **and 2** | §12 D, E, I 3–4 |
| **5. Automation and UI** | per-bank observation, baselines, conditions, `BATTERY_BANK`, comparator, inspection, laptop, `/nextech energy node` | 4 | §12 F |
| **6. Operator recovery** | claims/strand commands, classification, reclaim | 3 | §12 G |
| **7. Visuals** | connected client model, generator, validator, client scenes | 4 | §12 H |
| **8. Documentation** | POWER_SYSTEM, DATA_SYSTEM, COMPUTER_SYSTEM, DEVICE_API, VISUAL_STYLE, TESTING | all | review |

Phases 1, 2 and 3 are independent of each other and may be built in any order; phase 3 alone already fixes
today's loss of charge on break. **Phase 4 (grouping) must not start before phase 2 is accepted**; until then
no code may group batteries, and every battery remains a single storage node.

**Status (implementation notes).** Phase 1: `StorageBank` and `StorageBankFamily` in `nextech-core`, not yet
used by the game. Phase 3: the `nextech:battery_claim` component and loot function, `claimRef` on the
battery block entity, the `claims` and `claims_quarantine` sections of F (`BatteryClaims`, schema 1),
redemption at bind, the drop-less loss WARN and the tooltip. Phase 3 also brings the `claims` subcommands of
phase 6 (`list`, `show`, `give`, `restore … --confirm`, `purge --state … [--older-than <days>] [--confirm]`),
because the §3.3 transitions name purge and restore; the `strand` commands came with phase 6. A claim is
taken only when the battery is really removed: drops rolled before the removal (explosions,
`Level.destroyBlock`) commit it at the removal in the same tick, and a loot evaluation that removes nothing
(`/loot … mine`) changes nothing. The crash and save-order harness §12 C is `scripts/claims-crash-test.sh`
(rows 2, 3, 4, 9, 10, 11, 13, 15, 17 (§10.4) and spawn protection, with the `strand list` classes).

Phase 4 (implemented 2026-12-14, acceptance tests 2026-12-15): `BatteryBanks` (mod, `dev.nextech.mod.energy`)
groups loaded, bound cells by `(battery, KNOWN_OWNER(u) | KNOWN_UNOWNED)`; `OWNERSHIP_UNKNOWN` cells have no key
and never group. A group of 2–64 loaded cells is one DEVICE node over a `StorageBank`; a group of one, a group
of more than 64 (OVERSIZED) and unknown cells keep their own nodes. Membership is never persisted. A cell that
is removed or changes its key leaves its bank at once (the bank node and its `StorageBank` are rebuilt without
it, so a removed member's storage stops at once and no bank ever holds two keys); additions and merges wait for
a walk, and until then every bank keeps its previous membership and is never larger than it was (§7.3; two
pieces of a split may share one node until their walk). Walks run in device-id order, each stops at 65 cells,
under the 4,096-visit budget. Grid edges are reference-counted per pair of grid nodes, so a bank has one edge
per neighbour however many faces touch it. Ownership changes are picked up by a per-tick key check. PARTIAL is
evaluated on demand from the members' faces (`getChunkNow` and the node index; never loads a chunk). `verify()`
has the §7.3 checks. Player placement is refused at the 65th known cell of the placer's key or next to an
OVERSIZED group of that key; the server then resends the player's inventory.

Phase 4 acceptance results (2026-12-15):

| Item | Test | Result |
|---|---|---|
| D1, D2, D4, removal, partial, 64/65, placement limit | `BatteryBankGameTests` (9) | pass |
| D3a connectors | `BatteryBankAcceptanceGameTests.oneConnector/threeConnectors/twelveConnectors`: a four-cell bank with charge limit 1,024 | pass: 1 connector 256 FE/t (cable limit), 3 → 768, 12 (1,536 offered) → exactly 1,024; 12 contacts = 12 edges; one storage call per tick over 20 ticks; every cable ≤ 256 |
| D3a netting | `nettedPassThrough` | pass: empty bank charges 256, lamps 0; then lamps 96 and net +160 per tick, one storage call per tick; full bank: generators 0, net −96 |
| D5 | `thousandCellFillIsWalkedOverSeveralTicksWithinTheBudget` (`/fill` of 1,000 cells, budget lowered to 200) | pass: 9–10 walking ticks, at most 260 visits in a tick (budget + one walk ≤ 265), invariants clean every tick, 1,000 cells OVERSIZED; carved: exactly the 27 expected banks |
| E4 | `fillAndLoadOrderDoNotChangeTheGroups` | pass: one `/fill` then cuts, 27 piece fills in reverse, and a shuffled unload/reload give the same 27 groups |
| E1 | `scripts/bank-world-test.sh E1` (dedicated server) | pass 11/11: chunk 65 below FULL → PARTIAL bank of 4 (10,000 FE), the other 4 DORMANT with their charge; 0 chunk loads while partial; back to one COMPLETE bank of 8 (36,000); a full unload (40 CHUNK_UNLOAD events), 0 loads while away, COMPLETE again |
| E2 | `BatteryBankClientTest` (client GameTest, survival) | pass: the client predicts the 65th cell, the server refuses; client block and stack corrected within the tick, totals 3/3 and 1/1 (claim-bearing); a control placement elsewhere goes 3 → 2. Without the server's inventory resend the client keeps 2 and the test fails |
| E5 | `scripts/bank-world-test.sh E5`: a world built by 0.1.0-alpha.1 | pass 19/19, also after a restart: owned groups keep owners and charge (alice's 3 = one bank of 60,000; bob's 2 = his own bank of 15,000); ownerless legacy cells OWNERSHIP_UNKNOWN and single; 70-cell group OVERSIZED, 70,000 FE kept; the lone cell single |

Remaining differences from the text above: a group of one keeps its single-battery node instead of a
one-member bank node (equivalent behaviour); `StorageBank` counts its charge/discharge calls (`operations()`,
read-only, for the D3a measurement); D3a measures the bank's own limit (1,024), because `BANK_MAX_RATE` (32,768)
cannot be reached with test generators; E1's partial case is the vanilla below-FULL level (a chunk next to a
FULL chunk never leaves memory), the full unload is tested separately; 0.1.0-alpha.1 did not persist battery
modes, so E5 checks charge and ownership, and legacy cells load in normal mode. Inspection, gauges, comparator,
`fault`, triggers, conditions and `BATTERY_BANK` per status were left to later phases (5 and 6 below, 7).

Phase 5, automation part (implemented 2026-12-15, accepted 2026-12-22):
- **`BATTERY_BANK`** (automation schema 14; a new kind only: schema-13 `BATTERY` actions read back unchanged and
  stay per cell). The target is one member cell; the bank is resolved when the action runs (`EnergyWorld.bankForAction`),
  never stored. It runs only for a COMPLETE bank (a lone cell is a bank of one), after checking the target as
  every action does and then `mayConfigure` for every member; then each member's own `setMode`. Results: "bank
  of 4 cells set to charge only", "bank already charge only", "skipped: bank partly unloaded", "skipped:
  battery group too large", "skipped: battery ownership unknown" (also for operators), "skipped: bank
  membership is being updated" (a cell waiting for its group walk), "skipped: its owner may not configure every
  cell of the bank". Known-unowned banks follow the existing rule (operators only). It changes modes only, no
  energy: the grid then applies the bank's limits (`StorageBank`, one storage call per tick).
- **Triggers:** the per-cell call in `BatteryBlockEntity.mirror` is gone; `EnergyWorld` observes watched cells
  in SYNC, bank totals computed once per bank per tick: bank totals for a COMPLETE member, nothing for a
  PARTIAL member (the gap re-baselines), the cell's own values for single, OVERSIZED and unknown-ownership
  cells. Every reading names what it describes; when that changes (merge, split, status change) the rule's
  edge state is cleared, so the reading is a fresh baseline, never a crossing.
- **Conditions** on a battery resolve it to its current group: bank totals when COMPLETE ("condition not met
  (bank of 2 cells 50%)"), "condition unavailable (bank partly unloaded)" when PARTIAL, the cell otherwise.
- Creating and editing `BATTERY_BANK` rules, the Energy app, Device Manager, inspection and `/nextech energy
  node` followed in phase 6 (below), gauges, comparator and `fault` in phase 7 (below).

Phase 5 results (2026-12-15): `BatteryBankAutomationGameTests` 9/9 — BATTERY one cell vs BATTERY_BANK every
member (energy unchanged, "already" on repeat, ran once); PARTIAL (bank action and condition skipped, per-cell
action applies); OVERSIZED (skipped; per-cell action with the cell's own condition); ownership (unknown skipped
even for an operator, known-unowned only an operator's, another player's bank refused, the owner's applies);
split then merge (2 cells, then 5); conditions on bank totals; one evaluation per tick for one and two rules
on a 64-cell bank (§12 F1); a falling trigger not fired by a merge or a split and fired once by a real
crossing (§12 F2; fails when the group check is removed); bank modes honoured by the grid (off: 0 FE/t;
charge only: 128 FE/t, one storage call per tick). `AutomationSavedDataTest` covers schema 14.

Multiplayer results (2026-12-15), `scripts/bank-multiplayer-test.sh` (a dedicated server and two real clients:
PlayerA operator, PlayerB not; every owned battery placed by the clients' own clicks): **40/40, twice**.
- F4: A's bank of 3 and B's bank of 2 touch and stay two banks; a cable and lamp on B's empty bank take nothing
  from A's 150,000 FE in 200 ticks.
- Authorization: B's bank action on A's bank is refused; on his own it applies ("bank of 2 cells set to charge
  only"); B's `BATTERY` changes one cell. A cell of B's bank that becomes A's leaves the bank at once, and B's
  next bank action changes only B's remaining cell ("bank of 1 cell …").
- F6: ownerless cells form their own bank; B's bank action on them is refused, the operator's applies. Unknown
  cells stay single even next to each other, and the bank action is refused for the operator ("battery ownership
  unknown") and for B.
- F7: a cell of A's bank becoming unknown leaves it (its neighbours single, 50,000 FE each kept); resolved to A,
  one bank of 150,000 FE again.
- Split and merge: an action on the merged bank of 3 changes all three and runs once; after the split the same
  kind of rule changes only the target's piece, and the earlier rule does not run again.
- F5: B places the claimed battery that came from A's broken cell: the cell is B's, with 40,000 FE and its
  charge-only mode, in a bank with B's cell only.
- Readings: a condition on an empty member reads its bank's 20 % ("condition not met (bank of 2 cells 20%)" at
  30 %); a falling trigger is not fired by a merge that drops the total to 40 %, and fires once on a real fall.

A bank never holds two owners (its members share one key), so the per-member permission refusal ("its owner may
not configure every cell of the bank") is a safeguard that no test can reach through gameplay.

Phase 6, laptop and operator recovery (implemented and tested 2026-12-15):
- **One path for bank-wide mode changes:** `BankModes`, used by the `BATTERY_BANK` action and the Device Manager.
  The bank is resolved from one member when it runs, must be COMPLETE with no group walk pending for any member,
  and every member must be configurable by the actor; otherwise nothing changes.
- **Automate app:** "Bank" is an action beside "Battery"; its list has one row per bank, naming its state ("bank of
  4, now normal", "bank partly unloaded", "battery group too large"). A rule for a bank that cannot be set right
  now is saved, and the feedback says why it would be skipped. "Set this cell to" / "Set whole bank to" tell the two
  apart. Battery triggers and conditions say when they read a bank.
- **Device Manager:** a cell's own charge and "Set this cell"; the bank's totals, "Set whole bank" (only when COMPLETE
  and every member is configurable), and the member cells. The request carries a fingerprint of the bank the page
  showed; the server uses it only to refuse ("The bank has changed (now 3 cells): nothing was set").
- **Energy app and Power Monitor:** one row per bank; a cell's page shows the cell, the bank and its cells. PARTIAL
  reads "Loaded cells (2; more may be unloaded)"; OVERSIZED, unknown and regrouping cells are listed singly, tagged.
- **Inspection and `/nextech energy node`:** "battery: … (this cell)", "battery exchange last tick: … (whole bank)", the group line, and
  "charge reclaimed into claim … by an operator".
- **Commands:** `strand list [orphaned|dormant] [page]` (every battery in an unloaded chunk is DORMANT, so the list is
  paged, ORPHANED first), `strand reclaim <device> [--uncertain] [--confirm]` (a dry run without `--confirm`),
  `claims list … --older-than <days>`; the server-start line with the counts of §10.5; `device purge-orphans` now says
  how much battery energy it destroyed.
- **Reclaim** is one step in F. The `reclaimedInto` marker is kept in F beside the claims (`reclaimed`, claims schema 2,
  absent in older data), not in the device's state, which the live storage rewrites; it is dropped when the cell is
  charged again or its state is removed. A reclaim is also refused while the energy world still holds the device's
  live storage (the tick it unloads): that charge would be written back after the claim took it.
- **Defects of phase 4 found and fixed:** the laptop counted a bank's exchange once per cell (a bank of 3 charging
  at 128 FE/t read 384), and grid traces saw only the one cell they started from, so a bank cell without a cable of
  its own read as connected to nothing.

Differences from §10: ORPHANED by position needs **every** known position to be in a loaded chunk without the id
(the text says "a" known position); a console reclaim makes the claim and leaves the item to `claims give`.

Phase 6 results (2026-12-15): `BankLaptopGameTests` (rules made and edited, strangers and forged requests refused,
changed, partial and oversized banks, one row and one exchange per bank), `StrandGameTests` (§12 G 1, 2, 4:
classes, refusals, marker, the later-loaded cell empty, no chunk load in any command; G 3 is in
`BatteryClaimGameTests`), `BankLaptopClientTest` (the pages on a real laptop screen, real clicks, server state),
and `scripts/claims-crash-test.sh` 245/245 with the new case R17 (§10.4, both save orders) and the `strand list`
classes of S2 and S5.

Phase 7, visuals (implemented and tested 2026-12-22, accepted 2026-12-22):
- **Block state:** `charge`, six face flags (`down` … `east`, true = joined to a member of the same bank) and `fault`,
  all display mirrors written in SYNC and never read back. Saved states without the flags load with open faces.
- **Values:** a member shows its bank's level (a PARTIAL bank's loaded cells); single, OVERSIZED and
  unknown-ownership cells show their own. A comparator at any member reads the same totals. Bank totals are summed
  once per bank per SYNC phase; the face flags are computed when a bank forms or dissolves, and `BatteryBanks` keeps
  the OVERSIZED mark of each cell's last walk, so displays never walk a group. While a large change is walked under
  the budget, a waiting cell keeps its previous mark. `verify()` compares every settled mark with a fresh walk.
- **One machine per bank** (revised 2026-12-22 at the user's request; the first version kept a gauge on every cell):
  `BatteryModel` (a Fabric custom block state model) with `BatteryFaces` for how surfaces continue, diagonals
  included, which JSON models cannot see. `charge` is 0–8: the cell's own part of a gauge over the bank's whole
  height (`BatteryBlock.level`, from the cell's layer and the bank's layers), so a tall bank fills from the bottom.
  Any charge shows, and only a full bank looks full. A cell in a wide bank changes state only when the energy's
  surface is in its layer. `generate_battery.py` paints the pictures (energy and warning are animated) and the item.
- **Limits:** a dormant cell (host unloaded, block still visible) keeps its last picture. The gauge counts layers from the
  lowest to the highest loaded cell and weighs them equally, so in an uneven bank (stairs) it shows the level, not volume.
- The custom model needs Fabric's renderer API, which is part of Fabric API; a renderer mod has to support it.

- **Defect found and fixed:** a display change at a chunk border loaded the unloaded chunk next door (`setBlock` asks the
  neighbours for shape updates; vanilla's comparator update looks through a solid neighbour), so a partly unloaded
  bank rejoined, the chunk dropped again, and so on (E1 failed 4 of 4). `EnergyWorld.tickSync` now skips the shape update
  beside an unloaded chunk, for every mirrored energy block, and `ComparatorOutput` reads loaded chunks only.

Phase 7 results (2026-12-22), all on the final code: `BatteryBankDisplayGameTests` 5/5 (bank level and comparator, split
and merge; other owners and unknown cells apart; 65 cells and the fault; PARTIAL; a wall's level over two layers and
how its surfaces continue), `BatteryBanksTest` (the kept mark against a fresh walk over 1,500 random changes),
`validate_assets.py --regen`, and `BatteryBankVisualClientTest` (client block states, and that the model loaded;
review set in `docs/screenshots/battery-banks/`). The full regression is in TESTING.md.

Phase 8, documentation (2026-12-22, accepted 2026-12-22): README (banks, charged items, commands, limits), POWER_SYSTEM,
DATA_SYSTEM, COMPUTER_SYSTEM, DEVICE_API, VISUAL_STYLE and TESTING describe what was built, checked against the
code. Text only, so no game tests were run.

## 12. Acceptance tests

Phase 5's multiplayer half of F (F4–F7, bank authorization, split/merge, readings) runs in
`scripts/bank-multiplayer-test.sh`; its general counterpart is `scripts/multiplayer-test.sh`.

Prefer targeted invariant tests and a small number of deterministic harness cases.

**A. Allocation (unit, core)**
1. Property test: random 1–64 members, random rates, rooms, stored and modes; random valid requests.
   Assert `Σ aᵢ = x`, `aᵢ ≤ Lᵢ`, results identical under 20 random insertion orders.
2. Fixed cases of §6.4, including multi-round capping.
3. Overflow: weights near `MAX_ENERGY`, `rem` near `MAX_RATE` → no exception; exact result against a
   `BigInteger` reference.
4. Lossy member rejected; full / empty / all-off banks → `L = 0`.
4a. Rate constants: a test reads `BatteryBlockEntity.RATE` (512), `CAPACITY` (100,000), `EnergyUnits.MAX_RATE`
   and asserts `BANK_MAX_RATE = 64 × 512 = 32,768 ≤ MAX_RATE` and `64 × CAPACITY ≤ MAX_ENERGY`; the sum of
   member limits is computed without overflow; with 64 full-rate members `L = 32,768`, never more; charge and
   discharge limits are computed and capped independently (a bank with 64 empty cells: charge 32,768,
   discharge 0).
5. Grid: a bank in normal, limited and overloaded networks keeps the energy balance; a bank touching a
   producer and a consumer network receives one net storage call per tick (gross in and out may both be
   non-zero, §7.2); with no room it takes nothing in, with no energy it gives nothing out.

**B. Claims (GameTests)**
1. Break and place again: same FE and mode; empty normal cells stack, claimed ones don't.
2. Creative copy, `/give` with the component, `/clone` of a block with `claimRef`: total FE across all
   placed cells equals the original.
3. Same item placed twice (creative): one charged cell, one empty with the message.
4. `claimRef` retained after redemption; a rebind (unload and reload) doesn't redeem again.
5. Break before bind passes the same `claimRef` on.
6. Explosion with a drop keeps FE; explosion without a drop, creative break and `/setblock air` log WARN
   with the FE.

**C. Crash and save-order harness** (server-integration script with snapshot copies of F, R, C, E, P;
`kill -9`)

One scripted scenario per row: §4.3 rows 2, 3, 4, 9, 10, 11, 13, 15, and §10.4. Each restores a chosen
mix of boundary snapshots, then asserts:
- `E(F)` after reload ≤ `E(F)` of the newest F snapshot taken;
- no FE appears in more than one place (Σ over placed cells + redeemable ISSUED claims);
- every stranded case shows in `strand list` / `claims list` with the expected class.

Plus: a truncated F loads the known-good copy without duplication; a malformed claim is quarantined, then
`claims restore` makes it redeemable.

**D. Groups and grid (GameTests)**
1. Line, L-shape, vertical stack, 2×2×2: one bank each; totals = Σ members.
2. Merge two banks; split by removing a bridging cell; `Σ stored` conserved; `verify()` clean.
3. A connector touching three faces of a bank: one grid edge; measured throughput = the connector's limit.
3a. Netted pass-through: a bank between a producer cable group and a consumer cable group passes at most
   `min(charge limit, discharge limit)` in a tick and applies only the net; an empty bank passes nothing out,
   a full bank takes nothing in; with 64 cells and enough connectors the limit is `BANK_MAX_RATE`, never more;
   exactly one storage call per tick (counting endpoint, as in `StorageNettingTest`); the same bank touched by
   1, 3 and 12 connectors never exceeds `BANK_MAX_RATE` in either direction, and the net applied equals what a
   single battery's netting would apply for the same gross flows. Cable (256 / 4,096) and breaker (1,024)
   limits are asserted on the connectors, separately from the bank's limits.
4. Two adjacent banks of different owners: one edge, no transfer over 200 ticks.
5. Split under budget: a 1,000-cell `/fill` structure splits over several ticks; status never flickers; no
   duplicate edges.

**E. Status (GameTests)**
1. A bank across a chunk border, one side unloaded: PARTIAL; displays say "loaded cells"; comparator shows
   the loaded level; condition skipped; `BATTERY_BANK` skipped. Reloaded: COMPLETE, same totals; trigger
   re-baselined, not fired. Chunk-load counter unchanged throughout.
2. Placement into the loaded part of a PARTIAL bank with ≤ 64 known cells is allowed; the 65th known is
   refused with item and claim untouched (survival and creative), including for a claim-bearing item; the
   client's stack and the block at the target are correct after the refusal (client GameTest: prediction
   corrected, inventory resynchronised); refusals by spawn protection and in adventure mode keep item and
   claim untouched.
3. An unbound neighbour is not merged until it binds; then it joins by its ownership provenance.
4. `/fill` of 100 same-owner cells: OVERSIZED, every cell works as a single battery (per-cell charge,
   comparator, trigger, condition as today), fault mark shown; the same result in two different load
   orders. Trimmed to 64 → a bank.
5. A legacy-style world (cells placed before the feature, adjacent, > 64): keeps working per cell after
   upgrade.

**F. Automation and ownership (GameTests + multiplayer script, PlayerA / PlayerB)**
1. A rule on a member of a 64-cell bank: evaluated once per tick (evaluation counter); two rules on two
   members: once each.
2. Trigger fires once per real crossing; not on merge, split, load or unload.
3. `BATTERY` still changes one cell; `BATTERY_BANK` changes all members; skipped when PARTIAL, OVERSIZED, or
   when the actor may not configure every member.
4. A's and B's cells adjacent: two banks, seam; a cable on B's cell draws nothing from A's bank.
5. B places a charged item from A: the cell is B's, holds the FE, joins only B's cells.
6. Ownerless cells group only with each other; only an operator's automation or laptop can run bank-wide
   actions on them.
7. A provenance change (repair to `OWNERSHIP_UNKNOWN`, recovery of a missing record from trusted evidence, operator resolution) regroups the cell; `Σ stored` conserved.

**G. Operator recovery (GameTests + server script)**
1. Classification: LIVE, ORPHANED (status, and loaded-location evidence), DORMANT (unloaded, no registry
   record).
2. Reclaim refuses LIVE; refuses DORMANT without `--uncertain`; refuses a second reclaim; works for
   ORPHANED with `--confirm`; the later-loaded cell shows 0 and the marker.
3. `claims give` recovers S1; purge dry run vs `--confirm` reports exact FE.
4. No chunk loads during any listing, show or reclaim (chunk-load counter).

**I. Ownership provenance (unit + GameTests + server script)**
1. Every `reconcileHost` outcome gets the state of §8.1/§8.5 (extends `DeviceRegistryOwnerTest`):
   `CREATED` with and without a player claim; `REPAIRED` with trusted, untrusted and no evidence;
   `RECLAIMED_ORPHAN` elsewhere → unknown, F position moved, old evidence in a `RECLAIMED_ELSEWHERE` conflict,
   original host reappearing → `DUPLICATE_REASSIGNED` and unknown, never two live hosts for one id;
   `ACTIVATED` at the same position keeps ownership; `DUPLICATE_REASSIGNED`/`TYPE_MISMATCH_REASSIGNED` from
   block data → unknown; legacy ownerless and malformed records → unknown, never `KNOWN_UNOWNED`.
2. Item placement (B6): normal placement, creative pick-block of a host with an id and a claim, and a non-player
   placer through `BlockItem.place` all bind `CREATED` with a fresh UUID and a fresh claim (or none); the copied
   id and claim are gone; the charged-item `claimRef` (§3) is untouched.
3. Save-order harness (R, F, C and `level.dat` snapshots, `kill -9`): the 7-step crash ends `OWNERSHIP_UNKNOWN`
   with a `CLAIM_UNTRUSTED` conflict naming the placer; `level.dat` newer than the placement with F's write lost
   → recovered from the claim; F-newer and R-newer orders → recovered from F/R; conflict written to F but not R
   and vice versa → unknown in both orders; R lost after confirmation → recovered from F; F and R both lost →
   unknown.
4. Trust and confirmation: `now − placed_at` of −1, 0, 72,000 and 72,001 (only 0 and 72,000 trusted); missing
   or unavailable clock → nothing trusted; confirmation drops a claim only on an exact match of all fields
   with a decoded on-disk snapshot; each single-field mismatch keeps the claim, sets unknown and writes a
   `CONFIRMATION_MISMATCH` conflict; an unreadable or absent main file confirms nothing; a `RESOLVED` snapshot
   supersedes the claim after it was copied to the audit.
5. Evidence (§8.4): explicit unknown in R or in F absorbs every other source and is never backfilled to known;
   malformed sources are quarantined and absent; agreeing sources; one source; disagreement and position
   mismatch → unknown and conflict; no evidence → unknown. Conflict limits: 1 KiB evidence (larger → quarantine
   reference), 8 resolved entries per device, 65,536 devices as a soft cap on resolved history, open entries
   never pruned; a corrupt conflict entry is
   quarantined.
6. **Benchmark (N7, acceptance requirement):** the `BEFORE_SAVE` decode and indexing of the on-disk
   `provenance` section and the load-time consistency pass, at 10,000, 100,000 and 1,000,000 records; the
   time and allocation per save are reported in TESTING.md and reviewed against the server-thread budget
   before phase 2 is accepted. If too slow, the design must change (for example indexing during the existing
   read, or confirming only claim-bearing ids) before acceptance, not after.
7. Grouping inputs: `KNOWN_OWNER(A)`, `KNOWN_OWNER(B)`, `KNOWN_UNOWNED` and two `OWNERSHIP_UNKNOWN` devices
   expose distinct keys and no key, respectively (grouping itself is tested in phase 4, §12 D).
8. Operator commands: resolve by UUID and by a cached name (an unknown or ambiguous name refused); `resolve`
   refused before `show` of an open conflict and for any known state; `resolve-area` capped at 256, skips
   devices with open conflicts, dry run without `--confirm`; R and F written together; the conflict closed with
   an audit entry; no chunk loads (chunk-load counter).
9. Owner checks (§8.8): an unknown laptop, server, router and battery behave like ownerless ones for every
   owner-gated action; non-owner functions unchanged.
10. Explicitly required cases (none of these tests exists yet; each must be written and pass for acceptance):
    - `/clone`, structure loading, and a reappearing original → `OWNERSHIP_UNKNOWN`, never `KNOWN_UNOWNED`;
      identity and state behave as today, ownership does not follow;
    - placement through `BlockItem.place` by a Fabric `FakePlayer` → no claim, `KNOWN_UNOWNED`;
    - ordinary player placement → fresh UUID and fresh claim naming the player;
    - pick-block of a device with registry-backed state (a charged battery, a laptop with files) → the copy has
      a fresh UUID and default state; the original's F entry is unchanged and not reachable from the copy;
    - the 7-step crash → `OWNERSHIP_UNKNOWN`, claim preserved in a `CLAIM_UNTRUSTED` entry naming the placer;
    - `level.dat` saved after the placement with F's asynchronous write lost → recovered from the claim;
    - deduplication: an unchanged conflict seen over many loads and saves stays one entry (`seen` grows);
      a conflict with a different claim or snapshot creates a second open entry; nothing is merged;
    - failure to record: a forced failure adding the entry → `FALLBACK_RETAINED`: F `prior` (+ `prior_claim`)
      and R `prior_owner_state`/`prior_owner` hold the previous values byte-for-byte, both states unknown,
      listed as "conflict not recorded"; reported "pending" until a save has been read back, then "confirmed on
      disk"; a forced fallback failure as well → `NOT_RETAINED`: F unchanged, R unknown in memory, override until
      R is read back unknown, R saved unknown absorbs F at the next load; not saved → detected again; a crash
      before the save → the crash orders of §8.7; a
      corrupt conflict entry is quarantined, still listed, ownership unchanged; in no case a known owner;
    - open entries survive a restart, are never pruned by the 8-resolved-entry or 65,536-device limits (fill
      both limits in a test), and resolved history is pruned oldest-first;
    - split-write crash orders → `UNKNOWN_PROPAGATED` evidence recorded before the known value is cleared.

**H. Visuals (client GameTest + validator)**
- Surfaces continue as the cells do, diagonals included; one level across the bank; fault light.
- Screenshots: line, 2×2×2, L-shape, mixed charge, PARTIAL at a border, OVERSIZED, before and after a
  split, the claimed item with tooltip, day and night.

**Regression:** all existing battery, comparator, automation, energy and network GameTests, the energy
benchmarks, dedicated-server, multiplayer and cable-compatibility scripts.

## 13. Risks and limitations

- **Delivery is at-most-once, not exactly-once.** Crash and save orders can strand energy (S1, S2, S5, S7).
  It stays recoverable from F by an operator, but players can lose access until then.
- **Unrecoverable cases:** F and its known-good copy both unreadable; operator purge; wrong operator restore;
  removal without a drop.
- **Claims and tombstones grow** with every charged break and placement (~100 bytes each) and are kept until
  purged. The server-start log reports counts.
- **Copies show the same tooltip** (display snapshot) but place empty. The message on placement explains
  it.
- **PARTIAL extension can later reveal an OVERSIZED group** (§5.4). It then works as single cells; nothing
  is lost.
- **Groups of about 64 at chunk borders** can switch between bank and OVERSIZED as chunks load and unload;
  baselines reset each time.
- **Comparators on PARTIAL banks** output the loaded-members level; only inspection and the laptop can carry
  the caveat.
- **Legacy and new oversized groups are not told apart** (§5.4); the uniform rule makes that unnecessary.
- **Replacing a bank node** on merge, split or status change triggers a network recompile. Frequent
  toggling at chunk borders costs recompiles, which are bounded by the topology budget.
- **Lossy cells are not supported.** A future lossy family needs its own contract.
- **Netted pass-through** (§7.2): a bank between separate cable groups can move up to `BANK_MAX_RATE` per tick
  from one side to the other, over the bank's extent, while it has both stored energy and free room. This is
  today's single-battery behaviour scaled to 64 cells.
- **Ownership becomes unknown, and needs an operator,** in more cases than before: the 7-step crash (B2 makes
  its claim untrusted), F and R both lost, copies made with `/clone` or structures, orphans reclaimed elsewhere,
  evidence conflicts, legacy ownerless records (§8.5, §8.9). Such devices behave as ownerless ones do today,
  and batteries never group.
- **Former owners' automations stop** on a device whose ownership became unknown, until an operator resolves it.
- **Durability is filesystem visibility** (N2): a power loss after confirmation can turn a recent device's
  ownership unknown.
- **Item placement now always creates a fresh identity** (§8.3 rule 6), for every device type: a pick-block
  copy no longer reuses the original's id or its persistent state. This is a deliberate behaviour change in
  phase 2.
- **The F provenance scan at every save** has a cost that must be measured (§12 I 6).
- **Devices placed by other mods' fake players are `KNOWN_UNOWNED`** (operator-only configuration), where today
  the fake player's UUID becomes the owner.
- **Evidence retention is only as durable as R and F** (§8.7): conflict entries and fallback fields are
  pending until a later save is read back; the F fallback shares the F file's failure modes; `NOT_RETAINED`
  keeps evidence only in the log, and its unknown state relies on R's next save or, before that, on
  re-detection, with a residual risk when F is also lost.
- **Open conflict entries are unbounded** in number (never pruned); growth needs repeated distinct identity
  events and is reported by WARN and at server start.

## 14. Phase 0 findings (2026-12-13)

Test-only changes; no production behaviour changed. Results:

| Check | Result | Evidence |
|---|---|---|
| Registry owner preservation | **PARTIALLY VERIFIED**: kept on reload, reactivation, orphan reclaim, relocation and restore; **lost on repair** (record missing), because `pendingOwner` is not saved and is cleared on bind; copies take the reporting placer or none; a malformed owner quarantines the record | `DeviceRegistryOwnerTest` (9), `DeviceRecordOwnerNbtTest` (3) |
| Storage netting | **PARTIALLY VERIFIED**: one net storage operation per storage node per tick, limits read once, no extra arcs for extra links; the solver **supports netted same-tick pass-through** through a storage touching two cable groups | `StorageNettingTest` (4) |
| Ordinary refused placement | **VERIFIED** for the tested survival and creative cases (occupied target, obstructed target, `getStateForPlacement` null): stack count and components unchanged | `BatteryPlacementGameTests` (2) |
| Claim-bearing placement | **not implemented, not verified**; client prediction/resync, spawn protection and adventure mode not tested | requirements in §5.3, §12 E 2 |

Consequences in this specification: §8 (provenance, isolation of unknown ownership, snapshot recommendation,
operator resolution), §7.2 and §6.1 (netted pass-through, three rate levels, `BANK_MAX_RATE`), §5.3 (what is
and is not verified), §11 (phase 2 gates grouping), §12 (I, D 3a, E 2).

## 15. Decisions and remaining blockers

Decided 2026-12-13:
- provenance in F keyed by device UUID as the primary snapshot, `owner_state` in R as the redundant one, three
  states; unknown ownership never aggregates and never silently becomes unowned; legacy devices without
  reliable provenance are unknown (§8.3, §8.9);
- B1 orphan reclaim elsewhere → unknown, identity and state follow as today, F position moved, evidence kept
  (§8.3 rule 7); B2 claims trusted only for `0 ≤ now − placed_at ≤ 72,000` (rule 5); B3 unknown is explicit
  and absorbing (§8.1, §8.4); B4 conflict records in F (§8.7); B5 exact confirmation (rule 3); B6 item
  placement always creates a fresh UUID and claim (rule 6);
- N1 overworld game time; N2 filesystem-visible durability; N3 malformed = absent, quarantined and reported;
  N4 operator commands; N5 provenance internal, no `nextech-api` change; N6 all device types; N7 benchmark
  as a phase 2 acceptance requirement;
- copied identities loaded from block data (`/clone`, structures, reappearing originals) are
  `OWNERSHIP_UNKNOWN`, never `KNOWN_UNOWNED` (§8.1, §8.5);
- a Fabric `FakePlayer` is a non-player placer: no claim, `KNOWN_UNOWNED` (§8.3 rule 1);
- the 7-step crash may leave a device unknown; the claim is kept as evidence; no automatic trust exception
  (§8.3);
- item placement: fresh UUID; fresh claim for a real player, none otherwise; no registry-backed state of the
  original reaches the copy; the charged-item `claimRef` keeps its own rules (§8.3 rule 6);
- conflict records: open entries never pruned or merged, deduplicated only when identical, 8 resolved entries
  per device, 65,536 devices as a soft cap on resolved history, fallback evidence in the R and F records when an
  entry cannot be written (§8.7);
- `BANK_MAX_RATE = 32,768 FE/t` aggregate per bank (§6.1); netted same-tick storage semantics kept (§7.2).

Open, for the final review:
1. **Evidence fallback** (§8.7): accepted in principle 2026-12-13; this revision fixes its fields
   (`prior`, `prior_claim`, `prior_owner_state`, `prior_owner`, `evidence_status`), its order (copy, then
   overwrite), the three outcomes (`RECORDED`, `FALLBACK_RETAINED`, `NOT_RETAINED`), and states that it is
   durable only after a read-back save and shares the F file's failure modes. Needs review of this wording.
2. **Blocker for phase 4 (grouping):** phase 2 must be built and accepted, including the benchmark (§12 I 6)
   and the required cases of §12 I 10.
3. ~~Read-back cost~~ decided 2026-12-14 and implemented: asynchronous, incremental read-back (§16.4).
4. ~~Case D~~ decided 2026-12-14 and implemented: a valid, uncontradicted persisted F snapshot recovers a
   repaired record even when the placement claim is outside its window; an expired or future-dated claim
   contributes no evidence and never recovers ownership on its own (§16.5).
5. ~~NetworkAnalyzerItem~~ decided 2026-12-14 and implemented: unknown devices are named and marked, without
   coordinates (§16.6).

## 16. Phase 2 hardening results (2026-12-14, accepted)

### 16.1 Owner-based matching (§8.8)

`OwnerKey` (mod, internal) replaces whole-`Optional` owner comparisons: `KNOWN_OWNER` matches only the same
owner, `KNOWN_UNOWNED` only `KNOWN_UNOWNED`, `OWNERSHIP_UNKNOWN` nothing (not even another unknown device); an
absent owner is never proof of shared ownership. Applied in `Site.devices` (a laptop or server always lists
itself; everything else by key), `NetworkConfigApp` (non-reachable targets) and `EnergySurvey.visible`. Every
other owner check in the mod already requires a present owner (`Automations.mayConfigure`,
`DeviceManagerApp`, `ServerControls`, `ServerBlockEntity`, `NetworkConfigApp.mayChange`).
`NetworkAnalyzerItem` is unchanged: its energy trace names the coordinates of devices without an owner (now:
unowned and unknown) to any player, and "another player's …" otherwise; see §15.

### 16.2 Benchmark (§12 I 6, N7)

`./gradlew --offline :nextech-mod:ownershipBenchmark -PbenchSizes=… [-PbenchHeap=…]` (test classpath, not part
of `build`). Synthetic but representative files: 70 % owned (64 players), 20 % unowned, 10 % unknown; four
device types; a snapshot per device (20 % of owned ones with a claim time); 30 % with a small device state;
1 % open conflicts with evidence; 0.1 % tombstones. Three warm-up cycles at 10,000, then 5 repetitions per size
(median, max); allocation = bytes allocated by the measuring thread; peak heap = sum of heap pool peaks.
Machine: Intel Core Ultra 7 255H (16 threads), 15 GiB RAM, Linux 7.3.7, OpenJDK 21.0.13.1, 6 GiB heap.

| Phase (thread) | 10,000 | 100,000 | 200,000 |
|---|---|---|---|
| load: parse R+F (existing, server) | 9.9 ms | 117 ms | 243 ms |
| load: registry attach (existing, server) | 2.6 ms | 53 ms | 103 ms |
| **load: ownership consistency pass (new, server)** | **5.7 ms** | **70 ms** | **146 ms** |
| save: encode R+F (existing + new sections, server) | 11.6 ms | 187 ms | 370 ms |
| save: compress + write R+F (IO pool) | 94 ms | 920 ms | 1,594 ms |
| **BEFORE_SAVE: read R+F from disk (new, server)** | **21.8 ms** | **253 ms** | **436 ms** |
| **BEFORE_SAVE: ownership index of the read data (new, server)** | **15.7 ms** | **201 ms** | **378 ms** |
| allocation of read + index | 53 MiB | 541 MiB | 1,084 MiB |
| file size R+F | 1.0 MB | 10.3 MB | 20.5 MB |
| peak heap during the runs | 0.4 GiB | 2.7 GiB | 4.3 GiB |

Costs scale linearly. 1,000,000 records could not be measured on this machine: the JVM was killed by the
operating system (a 9 GiB heap on 15 GiB RAM) after loading; extrapolated from the linear scaling, the
read-back alone would be about 4.5 s per save and peak heap well above 20 GiB. **Assessment:** the new
`BEFORE_SAVE` read-back (a second full read of both files plus indexing, on the server thread) costs about 37 ms
per save at 10,000 devices (most of one tick), 0.45 s at 100,000 and 0.8 s at 200,000: not acceptable at
100,000 and beyond. The consistency pass (once per start) is acceptable. Proposed measured design change (not
implemented): reuse the single read `DataFiles.refreshKnownGood` already does, run the read and the indexing on
the IO pool and hand only the result (a set of confirmed ids and keys) to the server thread, and index only
what is pending (claim-bearing hosts, pending unknowns, unconfirmed conflict entries) instead of every
snapshot. To be measured with this benchmark before and after.

### 16.3 Process-level crash harness (§12 I 3)

`NEXTECH_GRADLE_FLAGS=--offline scripts/ownership-crash-test.sh [case …]`: a real dedicated server (gametest
source set, `-Dnextech.ownershipcrash=true`), fresh flat world per case, `/save-off`, a battery placed through
`setPlacedBy` by a real (non-fake) player object, exactly the chosen boundaries written with vanilla's own
in-place writes (`/nextechcrash save chunks|r|f|leveldat`), the server JVM killed with `kill -9`, restarted,
ownership read with `/nextech device ownership show`, and R and F read back from the files on disk
(`scripts/ownership_dump.py`). Result 2026-12-14 (first run): 24 passed, 0 failed; after §16.4–§16.5 (case D
updated): 25 passed, 0 failed; after §16.7 (case C extended): **27 passed, 0 failed**:

| Case | Written before `kill -9` | Outcome after restart (console and files) |
|---|---|---|
| A seven-step | C | unknown; F holds a `CLAIM_UNTRUSTED` entry with the placer's claim |
| B | C, `level.dat` | owner recovered from the claim; R and F rebuilt |
| C | C, R | owner kept; F snapshot backfilled from R |
| D | C, F (R lost, `level.dat` older) | before §16.5: unknown; **after §16.5: owner recovered from the persisted F snapshot, no conflict** |
| D2 | C, F, `level.dat` | owner recovered (F and claim agree) |
| E | everything, after a forced conflict-write failure | unknown; fallback fields (`prior_claim`, `evidence_status`) in F and R on disk |
| F1 | nothing after a NOT_RETAINED event | unknown again: detected again from the unchanged evidence and recorded |
| F2 | everything after a NOT_RETAINED event | R's explicit unknown absorbs F's known snapshot (`UNKNOWN_PROPAGATED`) |

### 16.4 Asynchronous, incremental read-back (decided and implemented 2026-12-14)

- `BEFORE_SAVE`, server thread: `OwnershipService.prepareReadBack` builds an immutable `OwnershipReadBack.Request`
  with a new generation number, containing only pending work: bound claims of loaded hosts whose ownership is
  known (each with the store's per-device change counter), pending unknown states (R not yet confirmed
  unknown on disk, NOT_RETAINED overrides), unconfirmed conflict entries, and the content keys of the
  snapshots concerned. Tombstones are pruned there.
- IO pool: F, then R, are each read **once** (`DataFiles.readVerifyAndRefresh`): the bytes are decoded, and
  only if they decode are those same bytes written to the known-good copy (unique temporary file, atomic
  move). This read replaces `refreshKnownGood` for R and F (it is kept for the network file). A read that fails
  (vanilla writes the same file in place on the IO pool, so a read can meet a write in progress) is retried
  after 1 s and 3 s without blocking a thread; a file still unreadable after that keeps its known-good copy
  and is logged as an ERROR ("failed verification; the previous known-good copy is kept"). Then
  `OwnershipReadBack.compute` (pure; it touches only its arguments) scans the decoded data, decoding only
  entries whose id is pending. Read-back tasks are chained, so two never run at once.
- Server thread (`MinecraftServer.execute`): `OwnershipService.applyReadBack` discards a result older than the
  last applied one (overlapping saves); applies a claim result only if the host still holds the same claim,
  the device's change counter is unchanged and its ownership is still known (anything else changed while the
  read was in flight: nothing confirmed); a failed read (`fRead` / `rRead` false) confirms nothing; a match
  drops the claim; a current mismatch fails closed (§8.3 rule 3). Completion of the task confirms nothing by
  itself; only what the file contained does.
- Claims are no longer confirmed at bind from a cached full index: a host loaded later is confirmed by the
  next read-back.
- Tests: `OwnershipReadBackTest` (3), `OwnershipServiceTest` (stale and overlapping results, failed and
  incomplete reads, state changes in flight, current mismatch), GameTest
  `asynchronousReadBackConfirmsAClaim` (the real path in a running server).

Benchmark, same methodology, machine and JVM as §16.2 (the "before" columns are §16.2's measurements):

| Phase (thread) | 10k before | 10k after | 100k before | 100k after | 200k before | 200k after |
|---|---|---|---|---|---|---|
| BEFORE_SAVE server thread: read + index (before) / prepare + apply (after) | 37.5 ms | **0.3 ms** | 454 ms | **1.9 ms** | 814 ms | **3.0 ms** |
| BEFORE_SAVE IO pool: read + verify + known-good refresh + compute (after) | — | 20.3 ms | — | 259 ms | — | 457 ms |
| allocation, read-back | 53 MiB | 30 MiB | 541 MiB | 304 MiB | 1,084 MiB | 609 MiB |
| peak heap during the runs | 0.4 GiB | 0.2 GiB | 2.7 GiB | 1.8 GiB | 4.3 GiB | 3.1 GiB |
| load: consistency pass (server, once) | 5.7 ms | 5.3 ms | 70 ms | 71 ms | 146 ms | 164 ms |
| save: encode (server) | 11.6 ms | 9.3 ms | 187 ms | 176 ms | 370 ms | 374 ms |
| save: compress + write (IO pool) | 94 ms | 78 ms | 920 ms | 782 ms | 1,594 ms | 1,593 ms |

Before, the server thread also ran the existing `refreshKnownGood` read of R and F (not separately measured;
about the cost of the read row); it now runs on the IO pool as part of the single read. 1,000,000 records:
see §16.8 (not run). Remaining limits: the encode step of a save (vanilla's, plus the ownership
sections) and the startup consistency pass stay on the server thread and are linear in the record count; the
IO-pool read still decompresses and parses the whole files.

### 16.5 Case D: persisted provenance versus placement claims (decided and implemented 2026-12-14)

At a repair (`OwnershipService.repair`), the persisted F snapshot recovers ownership when it decodes, names
the device, is at exactly the host's dimension and position, and nothing contradicts it: no explicit unknown,
no removal tombstone, no open ownership conflict, no other record holding the host's position (duplicate
identity). A placement claim counts only inside `0 <= now - placed_at <= 72,000`; an expired or future-dated
claim contributes nothing and never recovers ownership on its own (crash case A, unit tests). A trusted claim
that disagrees with a trusted snapshot makes the device unknown; a contradicted snapshot is never overridden by
a trusted claim. Other paths are consistent with the distinction: `CREATED` uses only an in-window claim of the
same position (the unload-before-bind case); the consistency pass compares R with F only; read-back
confirmation compares a claim with the on-disk snapshot and never treats the claim as trusted evidence.

### 16.6 Network Analyzer trace (decided and implemented 2026-12-14)

`TraceLabels.label` (used by the analyzer's energy trace): `KNOWN_OWNER` – the player's own devices with
coordinates, another player's as "another player's …" without them (unchanged behaviour); `KNOWN_UNOWNED` –
with coordinates (unchanged); `OWNERSHIP_UNKNOWN` – "… (ownership unknown)", without coordinates. Operators see
coordinates through `/nextech device ownership show`. `TraceLabelsTest` (3) covers all three states.

### 16.7 Final acceptance review (2026-12-14)

**Cross-file consistency of the read-back.** R and F are read separately, and vanilla may write them in place
meanwhile. The read-back never needs the two files to be one consistent generation, because no confirmation
combines them:
- a claim is confirmed only from F: the on-disk snapshot equals the claim exactly (or is an operator's
  resolution, or a snapshot rebuilt from R that agrees, below);
- a pending unknown state ends only from R: R's entry on disk is `OWNERSHIP_UNKNOWN`;
- conflict entries and snapshots are confirmed from F by key (snapshots by content).

Each fact is true of the file read, whatever generation the other file is from; a mixed pair can only
confirm facts that are each on disk, which is what "confirmed" means (§8.3 rule 3, N2). After a crash each
file is loaded independently anyway (§4.1). A file is used only if it decodes completely: vanilla truncates and
rewrites in place, so a read that meets a write sees a prefix of the new file, and a length-prefixed NBT
prefix fails to decode; the known-good copy is written only from bytes that decoded, through a unique
temporary file and an atomic move. Read-back tasks are chained (one at a time, retries inside a task), so a
later task always reads later content, and an older result arriving late is discarded by its generation;
items whose host claim or store version changed while in flight are skipped. A failed, incomplete or
mismatched read confirms nothing (`OwnershipReadBackTest`, `OwnershipServiceTest`).

**Defect found and corrected.** After crash case C (R saved, F lost) the consistency pass rebuilds F's
snapshot from R; it cannot know the claim time (`placed_at` absent, origin `RECOVERED`). The next read-back
compared that snapshot with the host's claim, found the missing claim time, and made the device
`OWNERSHIP_UNKNOWN` — a false conflict. Correction (`OwnershipService.applyReadBack`): a `RECOVERED` snapshot
without a claim time that agrees with the claim on device, owner and position, and with the registry, is
agreeing persisted provenance: the claim is dropped; any disagreement still fails closed. Tests:
`OwnershipServiceTest.aSnapshotBackfilledFromTheRegistryDoesNotTurnTheClaimIntoAConflict` (failed before the
correction), crash case C extended (read-back of the backfilled snapshot: still owned, claim dropped).

**Server integration, session 3.** The check of a log line was replaced by checks of the persistence
invariant. The registry file is corrupted and made read-only right after the server has recovered from the
known-good copy, so vanilla cannot repair it and every read-back attempt (with both retries) meets the corrupt
bytes. Checks: the known-good copy exists before the corruption, decodes (gzip CRC) and holds the device;
the source is still the corrupt bytes after the read-back and its retries; the known-good copy is
byte-identical to before (nothing promoted) and still holds the device; after the source is writable again
and vanilla has rewritten it, the copy is valid, holds the device and is never the corrupt bytes. A mutant
that writes the copy before verifying fails three of these checks.

### 16.8 1,000,000-record benchmark: deferred

Measured (§16.2, §16.4): 10,000, 100,000 and 200,000 records on an Intel Core Ultra 7 255H (16 threads),
15 GiB RAM, Linux 7.3.7, OpenJDK 21.0.13.1, `-Xmx6g` (§16.2's 1,000,000 attempt used `-Xmx9g`). Peak heap
during the runs after §16.4: 0.2, 1.8 and 3.1 GiB.

**Extrapolation, not a measurement:** peak heap grows about linearly with the record count (1.8 GiB per
100,000 at 100,000; 1.55 GiB per 100,000 at 200,000), so 1,000,000 records would need roughly 15 GiB of heap,
plus the JVM and the operating system: the whole memory of this machine. The one earlier attempt (§16.2,
before §16.4, `-Xmx9g`) was killed by the operating system after loading the data. A 1,000,000-record run was
therefore not attempted again; no 1,000,000 result exists, measured or verified. It remains an outstanding
benchmark, to be run with
`./gradlew --offline :nextech-mod:ownershipBenchmark -PbenchSizes=1000000 -PbenchHeap=<size>` on a machine with
enough memory (at least 24 GiB of heap suggested), and its results added here.

### 16.9 Cross-store precedence in the read-back (2026-12-14)

The read-back never sets ownership: it only drops a confirmed claim, marks keys confirmed on disk, ends a
pending-unknown marker, or makes a device unknown on a current mismatch. Effective ownership is the in-memory
R record and F snapshot; repairs and the evidence rules (§8.4, §16.5: explicit unknown, tombstones, duplicate
identity, open conflicts) read memory, never a read-back result. Claims of devices unknown in memory are never
compared. Tracing claim confirmation against mixed F/R generations found two issues, both corrected:
1. **An older F on disk could revert a resolution.** An operator resolved an unknown device while its host
   was unloaded (claim kept); the next read-back read the previous F (still `OWNERSHIP_UNKNOWN`), found a
   mismatch, and made the device unknown again. Correction: a claim is compared only when the on-disk
   snapshot is exactly the in-memory snapshot captured in the request (content key); otherwise the outcome is
   `STALE` and nothing happens.
2. **Explicit unknown in R did not block an F confirmation.** Correction: a claim is confirmed only if R was
   read in the same read-back and R on disk does not hold `OWNERSHIP_UNKNOWN` for the device (a malformed R
   state counts as unknown).

Pending-unknown confirmation needs only R (an explicit unknown in R is durable whatever F says). Mixed
generations are still allowed; every confirmation now respects "explicit unknown in either store wins".
Tests (`OwnershipServiceTest`, `OwnershipReadBackTest`): F match with R unknown on disk; F unknown with R
known; an older F never reverting a resolution; tombstone, open conflict and duplicate identity not bypassed by
a mixed read; R-backfilled snapshot without claim time (§16.7); stale and overlapping results. A mutant without
the two corrections fails three of them.
