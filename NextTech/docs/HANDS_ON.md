# Building by hand: the design

Decided with the user on 2026-12-26: players do not mount finished parts, they bring raw materials to the frame and build the machine there, piece by piece. **Built.** How it is played and how an addon
uses it: [MACHINE_KIT.md](MACHINE_KIT.md).

## Why it is like this

- **The work is on the machine, not on a board.** The bolts, hoses and seams are real places of the piece, and everybody sees each of them get done.
- **Nobody has to be good at it.** Holding the use key anywhere on the machine does the work slowly by itself. A server can turn it off.
- **The client plays, the server checks.** It believes a spot is done only after a shortest time, only for the spot the player said they work at, and only near the machine.
- **The older blocks stay ordinary blocks.** Melter, mixer, bottler, crusher, electric furnace, solar panel, battery and generator are built at a *building site* in one frame, which then becomes the block. So old
  worlds, twin and quad generators, battery banks and the cost on the server are untouched.
- **Many at once stay bearable.** After three by hand a player builds that block in one go. The recipes on the crafting table stay too; by hand it is cheaper.
- Pump, tank, charging pad, pipes, cables, switches, sensors, laptop and server are placed as before: they are used by the dozen.

## Open

Whether 19 pieces for a generator are too many in a long game, and whether the amounts are right. Both are only numbers in the build plans.
