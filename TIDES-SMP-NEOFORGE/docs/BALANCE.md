# Balance: damage and timing against the bosses

Measured by `BossBalanceGameTest` (`./gradlew runGameTestServer`; it writes `build/run/gameTestServer/boss-balance.csv`).
Each ability is used on its own from a clean start (full health boss that stands still three blocks ahead, no cooldowns,
no other ability, empty gauge unless it is an ultimate) and the health it takes off is read after its effect has run.
The Dragon is held perched (its "sitting" phase) so that its parts move with it. Numbers are for the default config.

Boss health: Warden 500, Wither 300 (armour 4), Ender Dragon 200. Damage to the Dragon's **body** is divided by four
(plus one) by the game itself and only its head takes full damage; every ability here hits the body.

The player has a Sharpness V netherite sword (11 damage a swing) and swings 1.67 times a second, as fast as the
cooldown allows. Real swings that crit would do more.

## Damage per use

| Ability | Warden | Wither | Dragon | Interval |
|---|---|---|---|---|
| Sword, 5 swings (3 s): the baseline | 55.0 | 53.2 | 18.8 | none |
| Primal Aspect: the same 5 swings after using it | 75.0 | 72.6 | 23.8 | gauge |
| bulwark/windburst | 9.0 | 7.8 | 8.2 | 14 s |
| bulwark/sanctuary_dive (tap) | 30.0 | 29.0 | 8.5 | gauge |
| drifter/siege_spike | 18.0 | 17.4 | 5.5 | gauge |
| mirage/echo (after one sword hit) | 11.0 | 10.7 | 1.9 | 15 s |
| mirage/echo (after 5 sword hits) | 55.0 | 53.2 | 5.7 | 15 s |
| marauder/counterpunch | 14.0 | 13.6 | 4.5 | 12 s |
| marauder/grave_banner (20 s) | 46.0 | 40.8 | 34.5 | gauge |
| farsight/mark_dash | 5.0 | 4.7 | 2.2 | 10 s |
| farsight/piercing_shot | 30.8 | 30.8 | 8.8 | gauge |
| hermit/cocktail (0 residue) | 6.6 | 6.4 | 2.8 | 8 s |
| hermit/cocktail (1 residue) | 11.0 | 10.7 | 3.9 | 8 s |
| hermit/cocktail (2 residue) | 14.0 | 13.6 | 4.5 | 8 s |
| hermit/cocktail (3 residue) | 18.0 | 17.4 | 5.5 | 8 s |
| drifter/grapple_claw | 0.0 | 0.0 | 0.0 | 8 s |
| mirage/vanishing_act | 0.0 | 0.0 | 0.0 | gauge |
| hermit/threaded_pages | 0.0 | 0.0 | 0.0 | gauge |

"Interval" is the cooldown the use started; an ultimate has none but needs a full gauge (100). The gauge fills
**4.3 a second while fighting** (two a hit at 1.67 hits a second, plus one passive) so an ultimate comes about every
**23 s in a fight** and every **100 s with no fighting**. Wounds, Frames and elixirs change this.
Keen Guard, Vanishing Act, Threaded Pages and Grapple Claw do no damage by themselves; Keen Guard's charged blow is knockback and
a gold flourish, no extra damage.

## What it comes to (Warden, per minute, abilities used as often as they allow)

Sword alone: **1100 damage a minute** (18.3 a second).

| Ability | Extra damage a minute | Note |
|---|---|---|
| Primal Aspect (extra damage over its 20 s) | 347 (+32%) | ultimate, 133 per use |
| Grave Banner | 120 (+11%) | ultimate, 46 per use, and +15% to allies |
| Piercing Shot | 80 (+7%) | ultimate |
| Sanctuary Dive (smash) | 78 (+7%) | ultimate |
| Siege Spike | 47 (+4%) | ultimate |
| Echo after 5 hits | 220 (+20%) | skill; repeats the last 5 s of damage (3 s here, so about 91 in a long fight) |
| Cocktail, 3 residue | 135 (+12%) | skill |
| Counterpunch | 70 (+6%) | skill, plus a 1.5 s stun |
| Mark Dash | 30 (+3%) | skill, plus 10% more damage taken for 10 s (about +18 with the sword) |
| Windburst | 39 (+4%) | skill, a trap more than a weapon |

## Findings

Fixed while testing:
1. **Primal Aspect did nothing unless Keen Guard was also chosen.** Its tick removed the buff when the Keen Guard passive was missing, which broke "every ability works alone". Fixed in `Arbiter`.
2. **Aimed and area abilities missed the Ender Dragon.** Drifter's aim clipped the Dragon's 16 block box (and finds nothing from inside it), and area checks measured to the Dragon's middle. Siege Spike and Cocktail now aim at its parts, and the rest measure to the nearest part (`Powers.reach`). Before: Siege Spike, Cocktail, Banner and Dive did 0 to the Dragon unless you stood in its middle.
3. **A flaky test**: a zombie in the Sanctuary test sometimes lost its helmet and burned (about 1 in 5 runs once the boss tests ran alongside it). It is now fire resistant. The cause of the lost helmet is not found.

Balance observations (no numbers were changed):
- **Primal Aspect is far ahead of every other ultimate**: about +130 a use against 30 to 46 for the others, even though it needs the same gauge. It is the only ultimate that scales with how long you keep fighting.
- **Echo is the strongest skill by a wide margin** once you have been hitting for a few seconds, because it repeats everything from the last 5 s with no limit. Against the Dragon it repeats damage that was already cut to a quarter and cuts it again, so it does about half of what the hits did (1.9 against 3.75 per hit).
- **Windburst and Mark Dash are weak as damage** (under 1 damage a second each). Windburst is meant to hold enemies in place; bosses are not moved (bosses were not tested for being pulled).
- **Ultimates against the Dragon do 5 to 35** out of 200 health because only the head takes full damage. Piercing Shot's 28 becomes 8.8; Grave Banner, which ticks, is the best at 34.5.
- **Piercing Shot is a 28 damage hit** for a full gauge: about one second of sword. Raise it, or let it hit the Dragon's head.
- A kit of one ultimate and one skill adds about 30 to 50% to the sword against the Warden (Primal Aspect with Echo is the top at about +52%, Banner with Counterpunch about +17%); against the Dragon much less.

Not tested here: arrows (Keen Eye), the Wither below half health (it blocks arrows), the Warden's sonic boom and its reaction to hits, Wraith spirits, Frames, other players buffed by the Banner, and fights that move.
