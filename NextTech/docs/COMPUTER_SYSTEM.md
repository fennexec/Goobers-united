# NexTech — Computer System Architecture

Status: **Design only.** Nothing here is implemented in M0/M1. Implementation starts in M6.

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

## 2. Application framework (planned API)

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

## 3. Multiplayer
- Several players may watch the same computer. Each receives the same view-model diffs.
- Only the logged-in session's input is accepted. Others are spectators unless permitted.
- State changes use revision counters to reject stale actions (ARCHITECTURE.md R13).

## 4. What M1 already provides for this
- Persistent `DeviceId` for each computer (identity survives restarts and unloads, and copies get new ids).
- The capability system that hardware and peripherals will use.
- Versioned, migrating, quarantining persistence (the base for `ComputerState` and `DataVolume`).
- The server-authoritative sync foundation (block-entity sync plus a typed S2C payload).
