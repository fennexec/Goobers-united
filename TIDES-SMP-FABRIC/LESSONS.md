# TIDES SMP — Engineering Lessons

## Purpose
This document captures engineering lessons learned from implementation mistakes and design decisions. It serves as a reference for future work and must be consulted before undertaking substantial implementation tasks.

---

## 1. API Verification — Never Assume

### Lesson 1.1: Distinguish Verified vs. Assumed APIs
**Context:** Previously treated Fabric API capabilities as verified when they were only assumptions from web searches.

**Rule:** Never use an API name, class, method, or registry without:
1. Inspecting official documentation for the exact version being used.
2. Inspecting dependency JARs or source code when documentation is insufficient.
3. Explicitly marking unverified capabilities as "assumed" until proven.

**Procedure:**
- Consult `https://docs.fabricmc.net/` for version-appropriate documentation.
- Inspect `build.gradle` and `gradle.properties` to confirm exact versions.
- Search Fabric API JAR contents for actual class/method names.
- Never invent method names, class names, registries, or capabilities.

**Incorrect:** "Use `EquipmentSlot` enum — it's extendable through Fabric"
**Correct:** "Verify `EquipmentSlot` extendability through actual API inspection before implementation"

---

### Lesson 1.2: Minecraft Enums Are Not Extendable
**Context:** Previously assumed vanilla `EquipmentSlot` enum could be extended through Fabric.

**Fact:** Vanilla Minecraft enums (including `EquipmentSlot`) are **not** extendable through modding. Adding custom equipment slots requires:
- Data-driven approaches (configurable slots via datapack)
- Third-party APIs (Curios, Accessories Slot API)
- Custom inventory/slot systems

**Rule:** Never assume vanilla types are extendable. Always verify or use established alternatives.

---

## 2. Rendering Architecture — Respect Design Constraints

### Lesson 2.1: Cosmetic-Only Requirements Must Be Implemented as Such
**Context:** Proposed an invisible "TotemFloatingEntity" entity despite confirmed requirement that manifestation is "purely cosmetic and does not create a separate gameplay entity."

**Rule:** Confirmed gameplay design is authoritative. Technical convenience does not justify changing gameplay design.

**Constraint:** If design specifies "cosmetic only, no separate gameplay entity," implement via:
- Client-side renderer (item stack rendering)
- Particle system
- Custom model attachment
- **Not** via `Entity` classes with physics/collision/AI

---

### Lesson 2.2: Separate Client Presentation from Gameplay Logic
**Context:** Core rule states "Separate client presentation from gameplay logic."

**Rule:** Client-side code must never:
- Contain gameplay mechanics
- Modify game state
- Store persistent data
- Make authoritative decisions

**Correct separation:**
- **Server:** Gameplay logic, state management, persistence
- **Client:** Rendering, sound, particle effects, input handling
- **Network:** Packets for state synchronization only

---

## 3. Data Persistence — Understand API Capabilities

### Lesson 3.1: Data Attachments Do Not Auto-Sync to Clients
**Context:** Previously conflated persistent data attachments with automatic client synchronization.

**Fact:** Fabric Data Attachments API:
- Stores data server-side with persistence across restarts
- Does **not** automatically sync to clients
- Requires explicit networking for client visibility

**Rule:** When designing data systems:
1. Identify where data lives (server, client, both).
2. Design explicit synchronization if client needs server data.
3. Never assume persistence implies synchronization.

---

### Lesson 3.2: Networking Requires Explicit Server-Client Separation
**Context:** Mixed `ClientPlayNetworking` and server-side APIs incorrectly.

**Fact:** Fabric networking has strict boundaries:
- **Server-side:** `ServerPlayNetworking` for receiving client packets, sending to players
- **Client-side:** `ClientPlayNetworking` for sending to server, receiving from server
- **Global:** `FabricNetworking` for both directions

**Rule:** Always use the correct API for the environment. Never mix client and server networking APIs.

**Incorrect:** Using `ClientPlayNetworking.send()` on server (should be `ServerPlayNetworking.sendToPlayer()`)
**Correct:** Use environment-specific APIs

---

## 4. Dependency Awareness — Prerequisites Before Implementation

### Lesson 4.1: Identify Prerequisites Before Starting Implementation
**Context:** Previously proposed implementing Totem Abilities before Ally System, despite Abilities depending on Ally exclusion logic.

**Rule:** Before any implementation task:
1. List all required interfaces, classes, and systems.
2. Verify each prerequisite exists or is planned.
3. Do not proceed if prerequisites are missing without explicit approval.

**Dependency Check Example:**
- Totem Abilities → requires Ally System for hostile exclusion
- Ally System → requires Networking API for requests
- Networking → requires PacketHandlers
- **Order of implementation:** Networking → Ally System → Totem Abilities

---

### Lesson 4.2: Respect System Dependencies
**Context:** Ally System must be implemented before Totem Abilities (due to ally exclusion).

**Rule:** Map all system dependencies before implementation planning. Implement in dependency order.

**Dependency Graph Example:**
```
Networking (base)
    ↓
Ally System (uses Networking)
    ↓
Totem Abilities (uses Ally System for exclusion)
```

---

## 5. Design Preservation — Confirmed Design Is Authoritative

### Lesson 5.1: Confirmed Mechanics Cannot Be Silently Changed
**Context:** Previously proposed alternative rendering approach that would change confirmed "cosmetic-only, no entity" requirement.

**Rule:** 
- Confirmed gameplay mechanics are **authoritative**.
- Technical convenience does not justify changing design.
- Proposals must remain clearly marked as "PROPOSAL" until explicitly approved.
- Architectural decisions must not override confirmed requirements.

---

### Lesson 5.2: Clearly Distinguish Confirmed vs. Proposals
**Context:** AGENTS.md uses "(CONFIRMED DESIGN)", "(PROPOSAL / IN PROGRESS)", and "(TBD)" tags.

**Rule:** 
- **CONFIRMED:** Can be implemented as specified.
- **PROPOSAL / IN PROGRESS:** Design direction established, but specific implementation details TBD.
- **TBD:** Specific details need specification before implementation.
- **NEVER:** Treat unverified items as confirmed or invent missing details.

---

## 6. Pre-Implementation Review — Mandatory for Substantial Tasks

### Lesson 6.1: Require Pre-Implementation Review
**Context:** Large implementation tasks should undergo review before code changes.

**Rule:** Before implementing substantial tasks, produce a review covering:
1. **Requirements:** What confirmed design must be satisfied?
2. **Dependencies:** What systems/interfaces must exist first?
3. **API Verification:** Which APIs are used, and how were they verified?
4. **Acceptance Criteria:** How will success be measured?

**Format:** Brief document or comment block before implementation begins.

---

## 7. Correction Protocol — Convert Mistakes Into Lessons

### Lesson 7.1: User Corrections Become Lessons
**Rule:** When a user corrects an implementation mistake or design assumption:
1. Document the mistake in LESSONS.md.
2. Ensure the lesson is actionable and specific.
3. Reference the lesson in future work.
4. Never make the same mistake again.

**Process:**
- User identifies mistake → Agent documents it → Lesson added to LESSONS.md → Future prevention

---

## 8. Verification Procedure

### Lesson 8.1: Mandatory Verification Steps
Before using any API or implementation approach:

1. **Inspect project dependencies:** Check `build.gradle`, `gradle.properties`, and `fabric.mod.json` for exact versions.
2. **Consult official documentation:** Use `https://docs.fabricmc.net/` for version-appropriate docs.
3. **Inspect source code:** When documentation is insufficient, check actual API implementations.
4. **Distinguish verified vs. assumed:** Explicitly mark unverified capabilities.
5. **Never invent:** Do not create method names, class names, registries, or capabilities.

---

## Appendix: Common Fabric 26.4 APIs (To Be Verified)

### Networking
- `fabric-api-networking` — For packet handling
- Environment-specific: `ServerPlayNetworking`, `ClientPlayNetworking`

### Data Persistence
- `fabric-api-attachments` — For player/entity data persistence
- **Note:** Requires explicit networking for client sync

### Rendering (Client)
- `fabric-api-rendering` — For entity/item rendering
- **Note:** Must respect "cosmetic only" constraints

### Equipment
- `EquipmentSlot` (vanilla) — **NOT EXTENDABLE**
- **Alternatives:** Accessories Slot API, Curios, custom inventory

---

## Future Use

This document must be:
1. Consulted before any substantial implementation.
2. Updated with new lessons when mistakes are made.
3. Referenced when design decisions are questioned.

**OpenCode will encounter this document when:**
- The user references `LESSONS.md` or engineering lessons.
- The user asks for implementation planning or API verification.
- A correction is made that should become a lesson.

**OpenCode must:**
- Read and internalize LESSONS.md before implementing.
- Reference relevant lessons when proposing implementation approaches.
- Convert user corrections into lessons when appropriate.

---

## 9. Ally System (2026-12-17)

- Alliances are mutual, and removal ends them for both players. Do not change tests or docs to
  describe whatever the code happens to do; AGENTS.md is authoritative.
- Re-run the build after the last edit, and only report results from that run.
- Test behaviour through the service that commands will call, not only its data classes.
- A GameTest only runs if its class is listed under the `fabric-gametest` entrypoint. Check that
  the reported test count matches the tests you wrote.
- The GameTest world survives between runs; tests must reset the state they depend on.
- 26.4 commands reject Brigadier's `StringArgumentType` and custom lambdas as suggestion providers.
  Use `StringArgument` and `SuggestionProviders.serverOnly`. Only a running server reveals this.
- A new 26.4 dedicated server defaults to `white-list=true`. Test dev tooling by actually connecting a client.

---

## 10. Content systems (2026-12-17)

- Launch the game without test content and read the log for errors. A test mod that registers
  something can hide that the empty case is broken (an empty Minecraft registry logs an error).
- The Ender Dragon never calls `die()`, so death events do not fire. Watch for removal with
  `RemovalReason.KILLED`.
- Look at client screenshots; a passing client test does not show that anything drew correctly.
- `pkill -f <pattern>` also matches the shell running it if the pattern is in its command line.

---

## 11. Multiplayer testing (2026-12-17)

- `/difficulty` does not survive a dev server restart; set it in `server.properties`, or mobs kill
  the test players and change the result.
- With no living player nearby the area unloads. Anything that needs ticking will stop.
- After changing a menu's slot count, recompute slot indices in test scripts.

---

## 12. Visuals and dependencies (2026-12-17)

- A dependency named in `fabric.mod.json` must be on the dedicated server's classpath too.
  GameTests passed while `runServer` refused to start. Start the dev server after dependency changes.
- Codec constants must be declared before the codecs that read them; static initialisation order
  turns a later constant into `null`.
- When photographing effects, check the test scene: a target summoned along a downward look is
  underground and hides everything drawn at its feet.
- A check must be able to fail for the thing it claims: confirm the swapped asset is the one on screen.

---

## 13. Players across death and disconnect (2026-12-17)

- Fabric copies attachments to the respawned player inside `AFTER_RESPAWN`. Anything that reads them
  there must register in a later event phase. Test with `PlayerList.respawn`.
- `ServerPlayConnectionEvents.DISCONNECT` can run on a network thread. Use
  `ServerPlayerEvents.LEAVE` to touch player or world data.
- GameTest mock players are invulnerable until sent `ServerboundPlayerLoadedPacket`, and report
  `isCreative()` in any game mode.

---

## 14. Abilities in a real game (2026-12-17)

- Peaceful regeneration does not go through `healNaturally`; a rule about regeneration needs both
  paths. A GameTest that calls the hooked method cannot show the game calls it.
- Particles spawned at the caster's body fill their first-person view; spawn at the feet.
- `broadcastEntityEvent(35)` plays vanilla's whole Totem of Undying animation.
- Mock players do not tick: clear `hurtTime` by hand, and set the head yaw as well as the body yaw.
- Upgrades are refused in combat; a test that damages a player must end combat before equipping.

---

## 15. Editing by script (2026-12-17)

- Check a file does not exist before creating it with a heredoc: a new `SlotMixin.java` silently
  replaced the one guarding the Ender Chest. A test caught it.
- An image re-read under the same path may be a stale copy; save screenshot sheets under new names.
- `TidesConfig` reloads on server start: a test must change values after the server has started.
- `pkill -f` also matches the shell running a command that mentions the pattern.

---

## Minecraft 1.21.9 port (2026-12-29)

- **`DimensionDataStorage` does not create sub-folders.** 26.4 does. Data saved as `tides/allies` was lost
  without `DimensionDataStorageMixin`, which creates the folder first.
- Tags are not bound when default item components are modified, so swords are recognised by their tool
  rules there (`Arbiter.madeAsSword`).
- Fabric API 0.134.1 has no world rendering events; `LevelRendererMixin` submits the effect models.
- Container screens must call `renderTooltip` themselves.
- Game rules: `tides:lifesteal` and `tides:charge_speed` keep their names; vanilla's have the old names
  (`doMobSpawning`, `doDaylightCycle`).
- The elixirs carry a consumable component and leave a glass bottle. The 26.4 source has neither, so a
  right-click there does nothing, although the README says they are drunk.
- GeckoLib is the 1.21.10 build with its version check changed: `tools/geckolib/README.md`.
- The sections above that name 26.4 describe the original project.
