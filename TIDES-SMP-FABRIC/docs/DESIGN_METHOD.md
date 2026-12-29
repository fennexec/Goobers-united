# How I'll build this well (my own prompt, written down)

This is the brief I give myself for every class and system. It exists because the last rework failed
on feel: numbers were tuned in isolation, abilities lacked a visible payoff, and nobody had played them.

## Before writing code (per ability)
1. **One-sentence fantasy**, taken from the Nightreign move it adapts. Ask "would a fan recognise it?"
2. **Verb and payoff**: what does the player *press*, what do they *see* within 0.3 s, what do they *feel*?
3. **Counterplay**: who beats it, and how can a bystander see that it's happening?
4. **Solo and group value**: works alone; better with allies.
5. **Scaling** by vessel level in config, with the Awakened form noticeably powerful.
6. **Failure modes**: what if the target logs out, dies, changes dimension, is a mob, is an ally, is in creative?

## While building
- Server-authoritative; tick work is O(active effects), never O(players x entities).
- Every moment gets its own model, animation and sound (one VFX file per moment).
- Config for every number; ship loose.
- Write the GameTest first for the rule ("parry stores 8 damage and boosts the next hit by it").

## Before calling it done
- Server GameTests and unit tests pass; client GameTest screenshots reviewed by eye.
- **Duel simulation** across all pairs (movement included this time: the old sim had none); no class wins
  or loses more than ~65% against any other; time-to-kill within a band.
- **Playtest** with two real clients using the test course (`/totem course`, to be renamed).
- The report says exactly what was tested, what was only compiled, and what I couldn't verify.

## Feel checklist (applied to every skill and ultimate)
- Telegraph: a visible and audible wind-up.
- Impact: hit-stop, particles, sound, screen cue for the victim.
- Recovery: the user is briefly exposed (the trade).
- Readable from 20 blocks.
- Never invisible-and-lethal.

## Known gaps in my research
- Rank, Glitch and Unstable SMPs have no primary design write-ups online; I relied on plugin listings.
- Some Nightreign pages are marked stubs; ability numbers here are adapted, not copied.
