"""Summarise combat-sim.csv from the combat simulation GameTests.

Usage: python3 tools/combat-summary.py build/run/gameTest/combat-sim.csv
Columns in the file: first patron, second patron, kit, winner, ticks, first health, second health,
damage dealt by first, damage dealt by second.
"""
import collections
import csv
import sys

rows = list(csv.reader(open(sys.argv[1])))
wins = collections.defaultdict(lambda: [0, 0, 0])  # patron, kit -> wins, losses, draws
time = collections.defaultdict(list)
vs = collections.defaultdict(lambda: [0, 0])
for a, b, kit, winner, ticks, *_ in rows:
    time[kit].append(int(ticks))
    for me, other, mine in ((a, b, "first"), (b, a, "second")):
        key = (me, kit)
        if winner == mine:
            wins[key][0] += 1
            vs[(me, other)][0] += 1
        elif winner in ("first", "second"):
            wins[key][1] += 1
            vs[(me, other)][1] += 1
        else:
            wins[key][2] += 1
print("Wins / losses / draws by patron and kit (both orders):")
for (me, kit), (w, l, d) in sorted(wins.items()):
    print(f"  {me:9} {kit:10} {w:2} / {l:2} / {d}")
print("Average duel length (seconds):", {k: round(sum(v) / len(v) / 20, 1) for k, v in time.items()})
print("Head to head (wins for the row against the column, all kits):")
names = sorted({m for m, _ in vs})
print("          " + " ".join(f"{n:9}" for n in names))
for me in names:
    print(f"  {me:9}" + " ".join(f"{vs[(me, o)][0]:2}-{vs[(me, o)][1]:<6}" for o in names))
