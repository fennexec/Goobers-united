"""Writes every 32x32 texture into the mod. Run from tools/art:  python3 -I apply_hi.py
(The older 16x16 generators are kept for reference; this script overrides their output.)"""
import sys
sys.path.insert(0, '.')
import hi_totems, hi_hud, hi_items, hires
T = '../../src/main/resources/assets/tides/textures/'
n = 0
for cls, f in hi_totems.TOTEMS.items():
    f().image().save(f'{T}item/{cls}_totem.png'); n += 1
for name, f in hi_hud.HUD.items():
    f().image().save(f'{T}gui/sprites/hud/ability/{name}.png'); n += 1
for name, f in hi_items.ITEMS.items():
    f().image().save(f'{T}item/{name}.png'); n += 1
for name, f in hires.OUT.items():
    f().save(f'{T}item/{name}.png'); n += 1
print(n, '32x32 textures written')
