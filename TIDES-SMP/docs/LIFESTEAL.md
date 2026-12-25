# Lifesteal

Hearts move between players on PvP kills. They are **only moved, never created**: there is no
crafted heart and no heart from the environment. Code is in `lifesteal/` and knows nothing about
Totems or Patrons.

## Rules
| | |
|---|---|
| Start / minimum / maximum | 10 / 5 / 20 hearts |
| Kill a player | they lose 1, you gain 1 |
| You are already at 20 | their heart falls as a **Stolen Heart**; anyone below 20 can use it |
| They are at 5 | nothing moves. No elimination or ban |
| Mob, fall, lava death | costs nothing, unless a player hit you in the last 30 s |
| Leaving within 15 s of a player's hit | counts as being killed by them (hearts only) |

**Why these limits.** A floor instead of elimination keeps a losing player in the game. A ceiling of
15 keeps the leader beatable, especially with Cerberus and Domain health bonuses still to come on
top.

## Against farming
| Abuse | Protection |
|---|---|
| Killing the same player again, or trading kills | one heart per pair per 24 h, either direction |
| Many players or alts feeding one | a killer gains at most 3 per 24 h |
| Ganging up on one player | a player loses at most 2 per 24 h |
| Throwaway accounts | players with under 2 hours played cannot lose hearts |
| Second account on your own connection | no transfer between the same address (loopback excepted) |
| Friends feeding each other | allies, and allies who parted within 24 h, transfer nothing |
| Logging out to keep a heart | the combat-log rule above |

Address matching also stops real housemates; `blockSameAddress` turns it off. Behind a proxy that
does not forward addresses every player looks the same, so turn it off there too. Addresses are
compared live and never stored.

## With other systems
- A **Totem of Undying**, or a rebirth ability, means there was no death: nothing moves and no
  death is counted against a Totem.
- **Death degradation** is separate and unchanged: it counts every death, farmed or not.
- Hearts are a flat change to maximum health, so percentage bonuses apply on top of them.
- Creative and spectator players are ignored.

## Commands and settings
`/hearts` shows yours; operators use `/hearts set <player> <n>`. Every number above is in
`config/tides.json` on the server (see `TidesConfig`); the development server uses short ones.
State: hearts are saved with each player, history in `<world>/data/tides/lifesteal.dat`.

## Known limits
- A determined group of separate, aged accounts on different connections can still move up to three
  hearts a day to one player. No automatic rule can tell that from honest fighting.
- There is no way to hand a heart to someone, except a Stolen Heart already on the ground.
- A player at 5 hearts can only climb back by killing or by finding a Stolen Heart.
- A crash or lost connection within 15 s of a player's hit is treated as combat logging.
