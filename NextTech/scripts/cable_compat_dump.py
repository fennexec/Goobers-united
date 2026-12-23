#!/usr/bin/env python3
"""Dumps NexTech cable attachments and saved network links from a world folder, independent of any
NexTech build (scripts/cable-compat-test.sh compares dumps taken before and after other builds ran).

Usage: cable_compat_dump.py <world folder> <chunkX,chunkZ> [<chunkX,chunkZ> ...]

Prints JSON: for each chunk, the raw `nextech:cables` attachment (every key with its NBT tag type and
value, in stored order), the region file's save timestamp of that chunk, and the chunk's other
attachment keys; and the `wired` list of data/nextech_network.dat.
"""
import gzip
import json
import os
import struct
import sys
import zlib

TAG_NAMES = {1: "byte", 2: "short", 3: "int", 4: "long", 5: "float", 6: "double", 7: "byte_array", 8: "string",
             9: "list", 10: "compound", 11: "int_array", 12: "long_array"}


class Reader:
    def __init__(self, data):
        self.data = data
        self.pos = 0

    def take(self, fmt):
        size = struct.calcsize(fmt)
        value = struct.unpack_from(fmt, self.data, self.pos)
        self.pos += size
        return value[0] if len(value) == 1 else value

    def string(self):
        n = self.take(">H")
        s = self.data[self.pos:self.pos + n].decode("utf-8", "replace")
        self.pos += n
        return s

    def payload(self, tag):
        if tag == 1: return self.take(">b")
        if tag == 2: return self.take(">h")
        if tag == 3: return self.take(">i")
        if tag == 4: return self.take(">q")
        if tag == 5: return self.take(">f")
        if tag == 6: return self.take(">d")
        if tag == 7:
            n = self.take(">i"); v = list(self.data[self.pos:self.pos + n]); self.pos += n; return v
        if tag == 8: return self.string()
        if tag == 9:
            inner = self.take(">b"); n = self.take(">i")
            return {"list_of": TAG_NAMES.get(inner, inner), "items": [self.payload(inner) for _ in range(n)]}
        if tag == 10:
            out = []
            while True:
                t = self.take(">b")
                if t == 0:
                    return out
                name = self.string()
                out.append((name, t, self.payload(t)))
        if tag == 11:
            n = self.take(">i"); return [self.take(">i") for _ in range(n)]
        if tag == 12:
            n = self.take(">i"); return [self.take(">q") for _ in range(n)]
        raise ValueError("unknown tag %s" % tag)

    def root(self):
        t = self.take(">b")
        self.string()
        return self.payload(t)


def child(compound, name):
    for n, t, v in compound or []:
        if n == name:
            return t, v
    return None, None


def plain(t, v):
    if t == 10:
        return {n: plain(tt, vv) for n, tt, vv in v}
    if t == 9:
        inner = {y: x for x, y in TAG_NAMES.items()}.get(v["list_of"], 0)
        return [plain(inner, i) for i in v["items"]]
    return v


def chunk(world, cx, cz):
    path = os.path.join(world, "region", "r.%d.%d.mca" % (cx >> 5, cz >> 5))
    if not os.path.exists(path):
        return {"present": False}
    with open(path, "rb") as f:
        region = f.read()
    i = (cx & 31) + (cz & 31) * 32
    loc = struct.unpack_from(">I", region, i * 4)[0]
    stamp = struct.unpack_from(">I", region, 4096 + i * 4)[0]
    if loc == 0:
        return {"present": False}
    offset = (loc >> 8) * 4096
    length, kind = struct.unpack_from(">IB", region, offset)
    raw = region[offset + 5:offset + 4 + length]
    data = {1: gzip.decompress, 2: zlib.decompress, 3: lambda b: b}[kind](raw)
    root = Reader(data).root()
    _, attachments = child(root, "fabric:attachments")
    t, cables = child(attachments, "nextech:cables")
    out = {"present": True, "timestamp": stamp, "attachments": sorted(n for n, _, _ in attachments or [])}
    if cables is None:
        out["cables"] = None
    else:
        out["cables"] = [{"key": n, "type": TAG_NAMES.get(tt, tt), "value": plain(tt, vv)} for n, tt, vv in cables]
    return out


def wired(world):
    path = os.path.join(world, "data", "nextech_network.dat")
    if not os.path.exists(path):
        return None
    with open(path, "rb") as f:
        root = Reader(gzip.decompress(f.read())).root()
    _, data = child(root, "data")
    t, v = child(data, "wired")
    return plain(t, v) if t else None


def main():
    world = sys.argv[1]
    result = {"chunks": {}, "wired": wired(world)}
    for arg in sys.argv[2:]:
        cx, cz = (int(p) for p in arg.split(","))
        result["chunks"][arg] = chunk(world, cx, cz)
    json.dump(result, sys.stdout, indent=1, sort_keys=True)
    print()


if __name__ == "__main__":
    main()
