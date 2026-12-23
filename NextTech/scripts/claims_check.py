#!/usr/bin/env python3
"""Checks one /nextechclaim audit (scripts/claims-crash-test.sh), and reads F from disk.

    python3 -I scripts/claims_check.py audit <E0> <expectations...>   < audit lines
    python3 -I scripts/claims_check.py disk <world dir>               (prints F's claims as JSON)

Audit invariants (docs/BATTERY_BANKS.md §4.2, §12 C), always checked:
  EF <= E0                      (E(F) after reload <= E(F) of the newest F snapshot)
  placed <= E0                  (the world holds no more than there was)
  placed + reachable ISSUED <= E0  (no FE in two places: an ISSUED claim counts once if any item carries it)
Expectations, each "key=value": placed, issued, redeemed, quarantine, items, S1, S2, S5 (counts of stranded
classes), unknown (items whose claim is unknown).
Prints one line per check, "PASS ..." or "FAIL ...".
"""
import gzip
import importlib.util
import json
import os
import re
import sys


def audit(e0, expect):
    lines = [l.split("cc: ", 1)[1].strip() for l in sys.stdin if "cc: " in l]
    cells, claims, states, items = [], {}, [], []
    total = None
    quarantine = 0
    for l in lines:
        p = l.split()
        if p[0] == "cell":
            cells.append({"pos": p[1], "id": p[2], "stored": int(p[3]), "mode": p[4], "ref": p[6]})
        elif p[0] == "claim":
            c = {"state": p[2], "stored": int(p[3]), "by": p[6]}
            if c["by"] != "none":
                c["destlive"] = p[8] == "true"
            claims[p[1]] = c
        elif p[0] == "state":
            states.append({"id": p[1], "stored": int(p[2]), "recorded": p[4] == "true", "live": p[6] == "true"})
        elif p[0] == "item":
            items.append({"where": p[1], "claim": p[2], "state": p[3] if len(p) > 3 else ""})
        elif p[0] == "quarantine":
            quarantine = int(p[1])
        elif p[0] == "audit":
            total = dict(zip(p[1::2], map(int, p[2::2])))
    ok = True

    def check(name, cond):
        nonlocal ok
        print(("PASS " if cond else "FAIL ") + name)
        ok = ok and cond

    if total is None:
        check("audit output complete", False)
        return 1
    reachable = {i["claim"] for i in items if i["state"] == "ISSUED"}
    reach_fe = sum(claims[c]["stored"] for c in reachable if c in claims)
    check(f"E(F) {total['EF']} <= E0 {e0}", total["EF"] <= e0)
    check(f"placed {total['placed']} <= E0", total["placed"] <= e0)
    check(f"placed {total['placed']} + reachable ISSUED {reach_fe} <= E0 (no FE in two places)", total["placed"] + reach_fe <= e0)
    live = {c["id"] for c in cells}
    got = {
        "placed": total["placed"], "issued": total["issued"], "items": total["items"], "quarantine": quarantine,
        "redeemed": sum(1 for c in claims.values() if c["state"] == "REDEEMED"),
        "S1": sum(1 for k, c in claims.items() if c["state"] == "ISSUED" and k not in reachable),
        "S2": sum(1 for c in claims.values() if c["state"] == "REDEEMED" and not c.get("destlive", True)),
        "S5": sum(1 for s in states if s["stored"] > 0 and not s["live"] and not s["recorded"]),
        "unknown": sum(1 for i in items if i["state"] == "UNKNOWN"),
    }
    for e in expect:
        k, v = e.split("=")
        check(f"{k} = {v} (got {got[k]})", got[k] == int(v))
    return 0 if ok else 1


def disk(world):
    spec = importlib.util.spec_from_file_location("ccd", os.path.join(os.path.dirname(os.path.abspath(__file__)), "cable_compat_dump.py"))
    ccd = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(ccd)
    path = os.path.join(world, "data", "nextech_device_state.dat")
    with gzip.open(path, "rb") as f:
        root = ccd.Reader(f.read()).root()
    t, data = ccd.child(root, "data")
    d = ccd.plain(t, data)
    out = {"claims": {c["id"]: {"state": c["state"], "stored": c["stored"], "redeemed_by": c.get("redeemed_by")} for c in d.get("claims", [])},
           "quarantine": len(d.get("claims_quarantine", []))}
    print(json.dumps(out, sort_keys=True))
    return 0


if __name__ == "__main__":
    if sys.argv[1] == "audit":
        sys.exit(audit(int(sys.argv[2]), sys.argv[3:]))
    sys.exit(disk(sys.argv[2]))
