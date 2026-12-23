#!/usr/bin/env python3
"""Ownership evidence as it is on disk (scripts/ownership-crash-test.sh).

    python3 -I scripts/ownership_dump.py <world dir> <device id>

Reads data/nextech_devices.dat (R) and data/nextech_device_state.dat (F) of the world directly from
the files (no server) and prints one JSON object: the device's registry entry, its ownership snapshot
and its ownership conflict entries, or null for what is missing. Reuses the NBT reader of
cable_compat_dump.py.
"""
import gzip
import importlib.util
import json
import os
import sys

spec = importlib.util.spec_from_file_location("ccd", os.path.join(os.path.dirname(os.path.abspath(__file__)), "cable_compat_dump.py"))
ccd = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ccd)


def load(path):
    if not os.path.exists(path):
        return None
    with gzip.open(path, "rb") as f:
        root = ccd.Reader(f.read()).root()
    t, data = ccd.child(root, "data")
    return ccd.plain(t, data) if data is not None else None


def main():
    world, device = sys.argv[1], sys.argv[2]
    r = load(os.path.join(world, "data", "nextech_devices.dat"))
    f = load(os.path.join(world, "data", "nextech_device_state.dat"))
    out = {"r_schema": r and r.get("schema_version"), "f_schema": f and f.get("schema_version"),
           "record": None, "snapshot": None, "conflicts": None, "tombstoned": False}
    for e in (r or {}).get("devices", []):
        if e.get("id") == device:
            out["record"] = e
    for e in (f or {}).get("provenance", []):
        if e.get("id") == device:
            out["snapshot"] = e
    for e in (f or {}).get("ownership_conflicts", []):
        if e.get("id") == device:
            out["conflicts"] = e.get("conflicts")
    out["tombstoned"] = any(e.get("id") == device for e in (f or {}).get("removed", []))
    print(json.dumps(out, sort_keys=True))


if __name__ == "__main__":
    main()
