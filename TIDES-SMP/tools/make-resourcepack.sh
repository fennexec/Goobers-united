#!/usr/bin/env bash
# Builds a ready-to-edit resource pack with every Tides texture, at the given folder (default ~/tides-resourcepack).
# Re-running it adds new textures but never overwrites ones you have already changed.
set -euo pipefail
cd "$(dirname "$0")/.."
dest="${1:-$HOME/tides-resourcepack}"
src=src/main/resources/assets/tides
mkdir -p "$dest/assets/tides"
cat > "$dest/pack.mcmeta" <<'JSON'
{
  "pack": {
    "description": "Tides SMP textures: edit the PNGs, then press F3+T in game",
    "min_format": 104,
    "max_format": 104
  }
}
JSON
[ -e "$dest/pack.png" ] || cp "$src/icon.png" "$dest/pack.png"
# -n: keep anything already there (your edits).
cp -rn "$src/textures" "$dest/assets/tides/"
cat > "$dest/README.txt" <<'TXT'
TIDES SMP TEXTURE PACK
======================
Edit the PNGs under assets/tides/textures/ . Keep each file's name and size.

  item/                           Sigil icons and upgrade items (16x16)
  gui/sprites/hud/ability/        HUD icons: <class>_passive / _skill / _ultimate (16x16)
  gui/container/equipment/        the equipment menu (panel, slots, sockets, medallions)
  gui/container/equipment/themes/ each class's menu backdrop and seal
  entity/totem_glow/              rim of the floating Totem in the Avatar state (20x20)
  entity/vfx/common/              ground ring, sigil and mending textures of the effects
  block/  particle/               the shrine and the custom particles

In game: Options > Resource Packs > move "tides-resourcepack" to the right, Done.
After saving a PNG, press F3+T to reload without restarting.
TXT
echo "Pack ready at $dest"
