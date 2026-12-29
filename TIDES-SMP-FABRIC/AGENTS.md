> **Note:** the sections below on Totems, stages, Shrines and Domains describe the original design. The current build (Fabric and NeoForge alike) replaced them with Glyphs and a chosen loadout; see [README.md](README.md).

# TIDES SMP — Agent Instructions

## Project
- Minecraft 1.21.9 (ported from 26.4)
- Fabric Loader
- Java 21
- Language: Java
- Mod ID: tides
- Package: dev.grimm.tides

## Core Rules
- Server-authoritative gameplay.
- Separate client presentation from gameplay logic.
- Keep systems modular and maintainable.
- Minimise Mixins; prefer stable Fabric APIs.
- Keep Minecraft/Fabric-specific code isolated where practical.
- Design for future Minecraft version migration.
- Never invent gameplay mechanics or design decisions.

## Where Things Live
- `HANDOFF.md`: **read first.** Current state, what was verified, open questions, next steps. Update
  it before ending a session.
- `docs/PATRON_DESIGN.md`: agreed ability design and its numbers.
- `docs/LIFESTEAL.md`: heart rules and their reasons.
- `docs/ADDING_CONTENT.md`: how to add patrons, Totems, abilities, Frames and Mythics.
- `docs/VISUAL_ASSETS.md`: the effect format and the artist's Blockbench workflow.
- `logs/dev_journal.md`: history of changes and API sources. `LESSONS.md`: traps already hit.
- `tools/multiplayer/`: two-client test harness. `tools/testkit/`: in-game test datapack.
- The project owner makes the final models, textures and animations. Keep visuals in asset files;
  never bake geometry or effect shapes into Java. Keep placeholders simple.
- Judge visual work by looking at screenshots from a running client, not by a successful build.
- `docs/DESIGN_QUESTIONS.md`: undecided behaviour. Update it instead of guessing.
- Never rename registered IDs or saved field names; existing saves depend on them.

## Gameplay
TIDES SMP is a multiplayer mod built around animalistic mythological totem patrons.

Core systems include:
- Totem patrons and their contracts.
- Personal ally relationships.
- Frames — unique Mythic items that frame the Totem slot.
- Progression through Passive, Utility, Active and Avatar stages.
- Domains — Totem structures that empower the one Totem that established them.
- Death degradation — repeated deaths remove progression items from a Totem.

### Totem Patrons (CONFIRMED)

**Four confirmed animalistic mythological patrons:**
- **Cerberus (Greek):** Guardian / Defense
- **Fenrir (Norse):** Aggression / Pursuit
- **Raijū (Japanese):** Mobility / Lightning
- **Bennu (Egyptian):** Regeneration / Renewal

**Constraints:**
- All patrons must be animalistic creatures. No humanoid patrons.
- Each patron must have distinct, non-overlapping abilities.

### Totem Equipment (CONFIRMED)
- A Totem is a physical item.
- It occupies a custom equipment slot.
- It is upgradeable.
- The Totem menu is inaccessible during combat, and returns 15 minutes after combat ends.
- Combat is damage between non-allied players or with a boss (15 minutes), or involving another mob
  (1 minute, a delegated decision). Environment and ally damage do not count. Death ends combat.

**Totem Visual Manifestation**
- While a Totem is equipped, a visual copy of the actual Totem item floats above the player's head.
- The item continuously rotates while floating.
- The displayed object must visually match the equipped Totem.
- The manifestation is purely cosmetic and does not create a separate gameplay entity.
- It disappears when the Totem is unequipped.

**Resonance, Wounds, Lifesteal switch (owner, 2026-12-18)**
- Abilities are mainly for solo fighting. Group abilities (Cerberus's guardian heads) are an extra.
  Combined attacks between allies are not wanted.
- Base abilities always work on their timers. **Resonance** fills when you fight and, when full,
  charges your next ability for a stronger version. It is a bonus, never a requirement.
- **Primed:** a utility ability used first gives the active ability one extra effect for 6 s.
- **Wounds replace death degradation.** Dying (to a player, by default) adds a wound: longer cooldowns
  and slower Resonance. Nothing is taken. Wounds are healed only by Ash of Mending, used on the Totem
  Shrine that holds your Totem, with a long effect.
- Boons were judged too complicated and are not built.
- Lifesteal is a game rule: `/gamerule tides:lifesteal true|false`.
- Everything should be editable in the config.

**Visuals and creative mode (owner, 2026-12-17)**
- No effects around a player who has not activated an ability. The Avatar state shows as a soft glow
  outlining the floating Totem, not the Glowing status effect.
- Abilities do not share animations.
- Creative mode skips cooldowns.
- The first Totem appears with the Totem of Undying's item pop-up.
- The Totem menu explains each stage's ability when hovering its unlock slot.

**Getting a Totem (owner, 2026-12-17)**
- Totems are not crafted. Each player receives one of a random patron the first time they join.
- An item rerolls the equipped Totem. Built as the Rune of Fate.

### Ability Structure (CONFIRMED)
Each patron has:
- One passive ability.
- One primary active ability.
- One utility active ability.

Abilities should interact meaningfully with vanilla Minecraft mechanics rather than relying on generic damage or buffs.

### Contracts (PROPOSAL / IN PROGRESS)

**Core Concept**
Contracts are formal, player-created agreements recognised and witnessed by the deities associated with the Totem Patrons. They establish obligations between participants. Their purpose is to give promises, alliances, trades, services and other agreements an official, persistent and publicly recognisable form within the SMP. Contracts are built around honour and personal responsibility, not automatic game-enforced obedience.

**Contract Structure**
Every contract contains:
- A title.
- A creator.
- All participating parties.
- Clearly defined terms and obligations.
- A duration or expiration condition.
- Agreed consequences for breaking the contract.
- Optional witnesses.

All participants must explicitly agree before a contract becomes active.

**Visibility and Recognition**
- Contracts are universally visible to players.
- Their status and terms can be inspected.
- The relevant deity witnesses the agreement.
- Contract changes must be acknowledged by all affected participants.
- No participant can secretly alter an active agreement.

**Lifecycle**
Contracts follow this lifecycle:
`Proposed → Accepted → Active → Fulfilled / Broken / Expired`

- **Proposed:** An agreement has been created and awaits acceptance.
- **Accepted:** All required participants have agreed.
- **Active:** The agreement is in effect.
- **Fulfilled:** All obligations have been completed.
- **Broken:** A participant has violated the agreed terms.
- **Expired:** The contract has reached its expiration condition.

**Breaches and Consequences**
- Breaking a contract is publicly recorded.
- Relevant participants are notified.
- Consequences are defined by the agreement itself.
- The system does not automatically punish players for breaking contracts.
- The deity acts as a witness, not an automatic enforcement mechanism.

**Design Philosophy**
Contracts should encourage meaningful player interaction, trust, negotiation and accountability. They should not become an automated quest system or remove player freedom. A player may break a promise, but cannot erase the fact that the promise was made.

**Unresolved (TBD):**
- The relationship between Totem selection and patron contracts.
- Implementation format (command, GUI item, inventory-based, etc.).
- Contract persistence (bound to player, chunk, or independent entity).
- Technical storage and retrieval mechanism.
- UI/UX for contract creation, viewing, and acceptance.

**Implementation Status:**
Treat the above as the intended design direction. Preserve the existing distinction between confirmed mechanics and unresolved implementation details. Do not invent additional punishment mechanics, deity powers, contract categories or rewards without explicit specification.

### Ally System (CONFIRMED DESIGN)

**Core Concept**
Players can establish personal ally relationships with other players. The system has no maximum ally limit.

**Requests and Commands**
Ally relationships are request-based and managed through chat commands.

**Command structure:**
- `/ally request <player>` — Send an ally request.
- `/ally accept <player>` — Accept an incoming request.
- `/ally deny <player>` — Reject an incoming request.
- `/ally remove <player>` — Remove an existing ally. The alliance ends for both players.
- `/ally list` — Display current allies.

Both players must agree to establish an ally relationship. Requests must not automatically establish relationships without acceptance.

**Ability Interaction**
All patron abilities must respect ally relationships.

- Beneficial AoE effects include allies.
- Harmful AoE effects exclude allies.
- Hostile target selection must exclude allies.
- Abilities must not accidentally cause friendly fire against allies.

These rules apply consistently across all patrons and their abilities.

**Technical Requirements**
- Ally relationships must be server-authoritative.
- Relationships must persist across player disconnections and server restarts.
- Pending requests must be handled safely when players are offline.
- Prevent players from sending ally requests to themselves.
- Prevent duplicate or conflicting requests.

### Lifesteal (CONFIRMED CONCEPT, delegated rules)

Killing a player moves one heart of maximum health from them to you. The owner asked for the concept
and delegated the limits and anti-farming rules; they are in `docs/LIFESTEAL.md`. Keep lifesteal
code separate from Patron code.

### Totem Progression (CONFIRMED DESIGN)

#### Stage I — Passive
- Initial Totem stage.
- Grants the patron's passive ability.

#### Stage II — Utility
- Unlocked by installing a Seed of Life in the Totem's first progression slot.
- Grants the patron's utility ability.

**Seed of Life crafting recipe:**
- Centre: 1 Golden Apple.
- Four corners: 4 Moss Blocks.
- Remaining four slots: 4 Glow Berries.

The recipe represents Overworld life and natural growth.

#### Stage III — Active
- Unlocked by installing a Demon Heart in the Totem's second progression slot.
- Grants the patron's primary active ability.

**Demon Heart crafting recipe:**
- Centre: 1 Nether Star.
- Four corners: 4 Magma Cream.
- Remaining four slots: 4 Blaze Powder.

The Nether Star makes this a substantial late-game upgrade.

#### Stage IV — Avatar
- Reached by applying the Soul of the End to an Active Totem.
- This is a temporary ascended state, not a permanent upgrade.
- The Totem reverts to Active immediately when the Soul is removed.
- The Soul remains a physical item and can be transferred between players.

**Soul of the End acquisition:**
- The Ender Dragon drops exactly one Soul of the End per world.
- Persist this availability state in server-side world data.
- Respawning and defeating the Ender Dragon again must not generate another Soul.

**Avatar Design Philosophy**
Avatar should feel like temporarily embodying the patron. It should provide a meaningful increase in power without simply being a permanent collection of stronger statistics.

**Implementation Requirements**
- Seed of Life and Demon Heart are not used up. They sit in progression slots and leave them only
  through death degradation, as real items. A Totem's stage always matches the items installed.
- The Soul of the End is not consumed by applying it. It has its own equipment slot, separate from
  the Totem slot and the Frame slots. It is never a Frame and is never bound to a player.
- The equipped Totem manifests a visual copy of the actual Totem item floating above the player's head. The item continuously rotates while floating. The displayed object must visually match the equipped Totem. The manifestation is purely cosmetic and does not create a separate gameplay entity. It disappears when the Totem is unequipped.

### Death: Wounds (CONFIRMED, replaces degradation 2026-12-18)

- Dying while a Totem is equipped, to a player by default (`wounds.cause`), adds a wound, up to three.
- Each wound makes cooldowns 10% longer and Resonance 20% slower. Stage, items, Boons and the Soul are
  never touched. The equipped Totem stays with its bearer.
- Wounds are healed by Ash of Mending used on the Totem Shrine holding the bearer's own Totem, and by
  nothing else.
- The earlier degradation rule (items removed at 3, 5 and 7 deaths) is gone, with its open question
  about the seventh death.

### Domains (CONFIRMED DESIGN)

A Domain is established by constructing its designated Totem structure. Domains are **not** tied to
dimensions or to pairs of patrons.

- A player places their Totem inside the completed structure.
- The Totem must remain inside for five uninterrupted minutes. An interruption must never complete
  the charge.
- The Totem then becomes charged and establishes the Domain, with a radius of 64 blocks.
- The Domain belongs to that specific Totem. Within the radius only that Totem gets slightly shorter
  cooldowns and enhanced effects. Other Totems get nothing.
- Ownership persists across restarts and disconnects, and never passes to another Totem. No
  transfer mechanic exists; do not invent one.
- The system must allow future Domain expansion.

**Unresolved (TBD):** the structure, how the Totem is put in and taken out, the cooldown reduction,
the effect enhancements, rebinding, destruction and removal. Details are in
`docs/DESIGN_QUESTIONS.md`.

### Frames and Mythics (CONFIRMED DESIGN)

**Frames**
- Frames are physical, mythical, globally unique items. Each Frame is a unique Mythic.
- Their purpose is to literally frame the Totem equipment slot: they are independent equipment items
  in slots surrounding it.
- Future Frames must not require rewriting the equipment system.
- Equipment slots are not storage.

**The Heart of Ladon (owner, 2026-12-17)** — the first Frame, after the dragon of Greek myth that
guarded the golden apples. Frames are boosts for the Totem. Crafted once per world; boosts chosen by
the developer to fit Ladon: slow healing, immunity to Poison, immunity to Blindness and Darkness.

**Mythic storage**
- Mythics are globally unique physical items.
- Unique items must not be storable in Ender Chests.
- Shulker Boxes must not provide a workaround for this restriction.

**Mythic Tracking Ritual**
A previously discussed ritual tracks Mythics hidden in chests and selects one random Mythic.
Preserve this as an established design concept, but do not invent its implementation details.

**Unresolved (TBD):**
- Number of Frame slots.
- Individual Frames and their effects and restrictions.
- How Frames and other Mythics are obtained.
- Exact mechanics and requirements of the tracking ritual.
- Whether Frames can be upgraded or modified.

**Important:** Clearly distinguish confirmed decisions from proposals and unresolved questions. Do not fill gaps with assumptions.

## Documentation Lookup (Mandatory)

Before using any Minecraft, Fabric Loader, Fabric API or Loom API:

1. Search the local documentation library at `/mnt/tides-ai/reference/`.
2. Use `/mnt/tides-ai/reference/SOURCES.md` to identify the correct documentation source and version.
3. Prefer exact-version source code and Javadocs over examples from other Minecraft versions.
4. Verify that classes, methods, signatures and events actually exist before using them.
5. Never invent API names or assume an API exists because it sounds plausible.
6. If documentation is insufficient, report the uncertainty instead of guessing.
7. Keep documentation lookup separate from implementation.
8. When implementing something substantial, record the relevant documentation sources in the development journal.

## Development Rules
- Write clean, documented Java.
- Add tests for core gameplay logic.
- Build after meaningful changes.
- Fix errors before proceeding.
- Document architectural decisions.
- Avoid unnecessary dependencies.
- Do not use deprecated APIs when stable alternatives exist.

## Agent Safety
- Work only inside this project unless explicitly authorised.
- Never modify personal files or system configuration.
- Never delete project data or overwrite existing work without approval.
- Never push to remote repositories.
- Never install software or dependencies without approval.
- Never deploy to external servers.
- Ask before destructive or irreversible actions.
- Do not claim tests passed unless they were actually executed.
- Report completed work, test results and unresolved issues.
